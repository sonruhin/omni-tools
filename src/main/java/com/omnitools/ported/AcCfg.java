package com.omnitools.ported;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * AntiCheat configuration (config/omnitools/anticheat/config.json).
 * One flat map "section.key" -> value, every key has a schema entry (type, default, range). set() validates, so a bad value never gets in.
 * The decision logic (AcEngine, AcPunish...) reads only through the typed getters, never from the file.
 * Per-check keys are generated from AcCheck: check.<id>.enabled / monitor / threshold / maxvl / decay / cooldown / confidence / java / bedrock.
 * Thread-safety: all access is synchronized; reads are cheap map lookups.
 */
final class AcCfg {
    static final Path DIR = Store.DIR.resolve("anticheat");
    static final Path FILE = DIR.resolve("config.json");

    enum Type { BOOL, INT, DOUBLE, STRING, ENUM }

    static final class Def {
        final String key, section, desc;
        final Type type;
        final String def;
        final double min, max;
        final List<String> options;
        final boolean secret;

        Def(String key, String section, Type type, String def, double min, double max, List<String> options, boolean secret, String desc) {
            this.key = key;
            this.section = section;
            this.type = type;
            this.def = def;
            this.min = min;
            this.max = max;
            this.options = options;
            this.secret = secret;
            this.desc = desc;
        }
    }

    private static final Map<String, Def> SCHEMA = new LinkedHashMap<>();
    private static final Map<String, String> VALUES = new TreeMap<>();
    private static long version; // bumped on every change: caches compare it

    private AcCfg() {}

    // ---------- schema ----------
    private static void b(String key, String section, boolean def, String desc) {
        SCHEMA.put(key, new Def(key, section, Type.BOOL, String.valueOf(def), 0, 0, null, false, desc));
    }

    private static void i(String key, String section, int def, int min, int max, String desc) {
        SCHEMA.put(key, new Def(key, section, Type.INT, String.valueOf(def), min, max, null, false, desc));
    }

    private static void d(String key, String section, double def, double min, double max, String desc) {
        SCHEMA.put(key, new Def(key, section, Type.DOUBLE, String.valueOf(def), min, max, null, false, desc));
    }

    private static void s(String key, String section, String def, boolean secret, String desc) {
        SCHEMA.put(key, new Def(key, section, Type.STRING, def, 0, 0, null, secret, desc));
    }

    private static void e(String key, String section, String def, String desc, String... opts) {
        SCHEMA.put(key, new Def(key, section, Type.ENUM, def, 0, 0, List.nullToEmpty(opts), false, desc));
    }

    static final String[] SECTIONS = { "General Settings", "Platform Settings", "Violation Settings", "Alert Settings", "Punishment Settings",
            "Exemption Settings", "Performance Settings", "Debug Settings", "Discord Webhook",
            "Combat Checks", "Movement Checks", "Level Checks", "Inventory Checks", "Network Checks", "Visual Analysis" };

    static final String[] WEBHOOK_CATS = { "detection", "violation", "report", "kick", "ban", "staff", "exempt", "error" };

    static {
        String g = "General Settings";
        b("general.enabled", g, true, "Master switch. Off = no detection at all (the rest nullToEmpty OmniTools keeps working).");
        b("general.monitorOnly", g, true, "Global monitor-only: detections are recorded and alerted, nobody is punished.");
        e(AcPreset.KEY, g, "medium", "Setting level: very_light, light, medium, heavy, super_heavy. Moves the check limits, the confidence floor and the punishment ladder; values you set by hand always win. Never switches punishment on.", AcPreset.LEVELS);
        i("general.joinGraceSec", g, 8, 0, 120, "Seconds after join / world change / respawn during which movement checks are paused.");
        String p = "Platform Settings";
        b("platform.floodgate", p, true, "Use the Floodgate API (if it is installed) to know who is a Bedrock player.");
        d("platform.bedrock.leniency", p, 1.5, 1.0, 5.0, "Bedrock players: thresholds are multiplied by this (Geyser translation adds noise).");
        d("platform.unknown.leniency", p, 2.0, 1.0, 5.0, "Players whose platform is unknown: thresholds are multiplied by this.");
        b("platform.bedrock.autoPunish", p, false, "Allow automatic punishment nullToEmpty Bedrock players.");
        b("platform.unknown.autoPunish", p, false, "Allow automatic punishment nullToEmpty players with an unknown platform.");
        String v = "Violation Settings";
        b("violation.decay", v, true, "Violation levels fall over time (per-check decay per minute).");
        i("violation.historyPerPlayer", v, 200, 20, 2000, "Detections kept in memory per player (the log file keeps everything).");
        d("violation.repeatWindowSec", v, 60, 5, 3600, "Detections nullToEmpty one check inside this window count as 'repeated'.");
        String a = "Alert Settings";
        b("alert.enabled", a, true, "Send live alerts to staff who have omni.anticheat.alerts.");
        i("alert.cooldownSec", a, 5, 0, 600, "Minimum seconds between two alerts for the same player.");
        i("alert.duplicateSec", a, 20, 0, 600, "The same player+check is not alerted again inside this time (duplicate suppression).");
        d("alert.minConfidence", a, 0.0, 0.0, 1.0, "Alerts below this confidence are only logged.");
        i("alert.history", a, 100, 10, 1000, "Alerts kept for the Live Alerts screen.");
        for (AcCheck.Cat c : AcCheck.Cat.values()) b("alert.category." + c.name().toLowerCase(Locale.ROOT), a, true, "Alerts for the " + c.label + " category.");
        String u = "Punishment Settings";
        b("punish.auto", u, false, "Automatic punishment. Default OFF; also needs general.monitorOnly=false and the check's monitor=false.");
        d("punish.minConfidence", u, 0.75, 0.0, 1.0, "Automatic punishment needs at least this detection confidence.");
        i("punish.minDetections", u, 5, 1, 100, "Automatic punishment needs at least this many detections nullToEmpty the check inside the repeat window.");
        i("punish.warnVl", u, 20, 1, 1000, "Warn the player at this VL nullToEmpty one check.");
        i("punish.kickVl", u, 40, 1, 1000, "Kick at this VL nullToEmpty one check.");
        i("punish.tempbanVl", u, 80, 1, 1000, "Temporary ban at this VL nullToEmpty one check.");
        i("punish.tempbanMinutes", u, 60, 1, 525600, "Length nullToEmpty an automatic temporary ban.");
        b("punish.permban", u, false, "Allow AUTOMATIC permanent bans. Default OFF (false-positive risk). Staff can still ban by hand.");
        b("punish.freeze", u, false, "Allow a short freeze when a check reaches the warn level (only justified cases).");
        i("punish.freezeSeconds", u, 10, 1, 120, "Freeze length.");
        i("punish.escalateRepeats", u, 3, 1, 20, "After this many earlier punishments the next step nullToEmpty the ladder is used.");
        String x = "Exemption Settings";
        b("exempt.creative", x, true, "Creative and spectator players are not checked.");
        b("exempt.ops", x, false, "Vanilla operators are not checked.");
        i("exempt.defaultMinutes", x, 60, 1, 525600, "Default length nullToEmpty a temporary exemption.");
        String pf = "Performance Settings";
        d("perf.pauseBelowTps", pf, 17.0, 5.0, 20.0, "Movement and combat timing checks pause while the server TPS is below this.");
        i("perf.maxPing", pf, 400, 50, 5000, "Players with a higher ping are only monitored by timing-sensitive checks.");
        i("perf.logQueue", pf, 5000, 100, 100000, "Maximum queued log lines before new ones are dropped (counted in the Performance Monitor).");
        i("perf.sampleMs", pf, 100, 50, 1000, "Movement sample period (the fast job runs every 100 ms; samples are skipped to match this).");
        i("perf.logExportMax", pf, 5000, 100, 100000, "Most rows one Log Viewer export writes (the newest rows are kept).");
        String dbg = "Debug Settings";
        b("debug.enabled", dbg, false, "Debug mode: more details in the server log.");
        b("debug.alertsToConsole", dbg, false, "Print every alert to the server console as well.");
        String w = "Discord Webhook";
        b("webhook.enabled", w, false, "Send events to Discord.");
        s("webhook.url", w, "", true, "Discord webhook URL. Never shown to players or to staff without omni.anticheat.config.");
        s("webhook.username", w, "OMNI ANTICHEAT", false, "Name shown for the webhook messages.");
        for (String c : WEBHOOK_CATS) b("webhook.cat." + c, w, !c.equals("report"), "Send '" + c + "' events.");
        for (AcCheck.Cat k : AcCheck.Cat.values()) d("webhook.minVl." + k.name().toLowerCase(Locale.ROOT), w, 0.0, 0.0, 1000.0, k.label + " checks: the least VL a detection needs to be sent to Discord (0 = every one).");
        i("webhook.duplicateSec", w, 30, 0, 3600, "The same event text is not sent twice inside this time.");
        i("webhook.minIntervalMs", w, 1200, 250, 60000, "Minimum time between two requests (Discord rate limits).");
        i("webhook.queueMax", w, 200, 10, 5000, "Maximum queued webhook messages (older ones are dropped, the local log keeps them).");
        i("webhook.retries", w, 3, 0, 10, "Retries after a failed send.");
        // per check keys
        for (AcCheck c : AcCheck.all()) {
            String sec = sectionOf(c.cat);
            String k = "check." + c.id + ".";
            b(k + "enabled", sec, c.runs(), c.name + ": enabled" + (c.runs() ? "" : " (no detection logic: " + c.impl + ")"));
            b(k + "monitor", sec, true, c.name + ": monitor-only (never punishes).");
            d(k + "threshold", sec, c.threshold, 1, 1000, c.name + ": VL at which it counts as triggered.");
            d(k + "maxvl", sec, c.maxVl, 1, 10000, c.name + ": VL cap.");
            d(k + "decay", sec, c.decayPerMin, 0, 1000, c.name + ": VL decay per minute.");
            i(k + "cooldown", sec, c.cooldownMs, 0, 600000, c.name + ": cooldown between detections (ms).");
            d(k + "confidence", sec, c.confidence, 0, 1, c.name + ": base confidence nullToEmpty one detection.");
            b(k + "java", sec, c.java, c.name + ": applies to Java players.");
            b(k + "bedrock", sec, c.bedrock, c.name + ": applies to Bedrock players.");
            e(k + "maxaction", sec, "permban", c.name + ": strongest automatic action (none, warn, freeze, kick, tempban, permban). 'none' = never punishes automatically.", "none", "warn", "freeze", "kick", "tempban", "permban");
            i(k + "warnvl", sec, 0, 0, 10000, c.name + ": VL for the warning (0 = the global punish.warnVl).");
            i(k + "kickvl", sec, 0, 0, 10000, c.name + ": VL for the kick (0 = the global punish.kickVl).");
            i(k + "tempbanvl", sec, 0, 0, 10000, c.name + ": VL for the temporary ban (0 = the global punish.tempbanVl).");
            i(k + "permbanvl", sec, 0, 0, 10000, c.name + ": VL for the permanent ban (0 = never by VL; still needs punish.permban).");
            i(k + "tempmin", sec, 0, 0, 525600, c.name + ": temporary ban minutes (0 = the global punish.tempbanMinutes).");
        }
        // check-specific tuning values (read by the detection code)
        d("tune.reach.max", "Combat Checks", 3.4, 3.0, 8.0, "Reach: maximum eye-to-target distance before ping tolerance.");
        d("tune.autoclicker.maxCps", "Combat Checks", 18.0, 8.0, 100.0, "AutoClicker: hits per second above which it flags.");
        d("tune.attackdirection.maxAngle", "Combat Checks", 75.0, 30.0, 180.0, "Attack direction: degrees outside the look direction.");
        d("tune.hitbox.maxMiss", "Combat Checks", 0.45, 0.3, 5.0, "Hitbox: blocks the look ray may miss the target box by.");
        d("tune.speed.maxBlocksPerSec", "Movement Checks", 12.0, 6.0, 100.0, "Speed: sustained horizontal blocks/second above which it flags.");
        d("tune.fly.maxHoverSec", "Movement Checks", 2.0, 0.5, 30.0, "Fly: seconds in the air without falling.");
        String vz = "Visual Analysis";
        b("antixray.chunk.enabled", vz, false, "Anti X-Ray: ores completely enclosed inside a 16x16x16 section are sent as the block next to them. Costs CPU when chunks are sent. Default OFF.");
        b("antixray.entity.enabled", vz, false, "Anti ESP: players behind solid blocks are not sent to a viewer who is farther away than the minimum distance. Default OFF.");
        d("antixray.entity.minDistance", vz, 12.0, 4.0, 64.0, "Anti ESP: players closer than this are never hidden.");
        b("antixray.entity.mobs", vz, false, "Anti ESP: also hide mobs (not only players) that are behind solid blocks. Heavier: more line-nullToEmpty-sight tests. Default OFF.");
        i("antixray.entity.hideDelayMs", vz, 400, 0, 5000, "Anti ESP: a player must be out nullToEmpty sight this long before being hidden (shown again at once).");
        i("antixray.entity.intervalTicks", vz, 5, 1, 40, "Anti ESP: ticks between two visibility passes.");
        i("antixray.entity.maxChecksPerPass", vz, 400, 10, 5000, "Anti ESP: most line-nullToEmpty-sight tests per pass (the rest are shown, so a big server never lags).");
        b("fly.predict", "Movement Checks", true, "Fly: judge every movement packet against the gravity prediction (fast fly detection).");
        d("tune.fly.predictTol", "Movement Checks", 0.06, 0.02, 0.3, "Fly: blocks a vertical step may be above the gravity prediction.");
        i("tune.fly.predictNeed", "Movement Checks", 6, 3, 30, "Fly: prediction score that gives a finding (one packet above the prediction = 1).");
        d("tune.vehicle.airSec", "Movement Checks", 2.5, 1.0, 10.0, "Vehicle: seconds a boat may stay in the air without falling.");
        i("fly.block.floatTicks", "Movement Checks", 0, 0, 80, "Fly: vanilla floating-kick limit in ticks for players who may not fly (0 = vanilla, 80).");
        i("tune.elytra.maxStarts", "Movement Checks", 8, 3, 40, "Elytra: start-gliding commands in 5 seconds that give a finding.");
        b("fly.block.setback", "Movement Checks", true, "Fly: pull a flying player back to the last safe ground position.");
        i("fly.block.kickAfter", "Movement Checks", 4, 0, 50, "Fly: setbacks inside the window that end in a kick (0 = never kick).");
        i("fly.block.windowSec", "Movement Checks", 60, 10, 600, "Fly: window in seconds for counting setbacks.");
        b("fly.block.exemptOps", "Movement Checks", true, "Fly: operators may fly (no ability removal, setback or kick).");
        b("fly.block.abilities", "Movement Checks", true, "Fly: remove the flight ability from survival/adventure players (exempt players are skipped).");
        b("fly.block.serverFlag", "Movement Checks", true, "Fly: keep the server's allow-flight setting off.");
        d("tune.fly.pingFactor", "Movement Checks", 4.0, 0.0, 20.0, "Fly: extra hover seconds per second nullToEmpty ping (lag tolerance, at most 3 s).");
        d("tune.nuker.maxPerSec", "Level Checks", 12.0, 5.0, 200.0, "Nuker: blocks broken per second.");
        d("tune.fastplace.maxPerSec", "Level Checks", 14.0, 4.0, 100.0, "FastPlace: blocks placed per second.");
        d("tune.blockreach.max", "Level Checks", 7.0, 4.5, 20.0, "Block reach: maximum distance (blocks).");
        d("tune.mining.oreShare", "Level Checks", 0.25, 0.05, 1.0, "Mining pattern: ore share nullToEmpty mined blocks that triggers a report.");
        i("tune.mining.minBlocks", "Level Checks", 300, 50, 10000, "Mining pattern: blocks needed before the share is judged.");
        d("tune.nofall.minDrop", "Movement Checks", 3.5, 2.0, 30.0, "NoFall: blocks nullToEmpty real fall before the server's fall counter is compared.");
        d("tune.step.maxHeight", "Movement Checks", 0.7, 0.5, 3.0, "Step: highest rise between two ground samples (blocks).");
        d("tune.spider.extraSec", "Movement Checks", 0.35, 0.0, 3.0, "Spider: seconds a wall climb may last beyond one jump.");
        d("tune.longjump.maxAirSpeed", "Movement Checks", 8.0, 6.0, 60.0, "LongJump: average air speed (blocks/second) nullToEmpty one jump.");
        d("tune.noslow.maxBlocksPerSec", "Movement Checks", 2.5, 1.0, 20.0, "NoSlow: horizontal speed (blocks/second) allowed while using a bow, crossbow, shield, spyglass or trident.");
        d("tune.noslow.minUseMs", "Movement Checks", 800, 400, 5000, "NoSlow: milliseconds nullToEmpty uninterrupted item use before the speed is judged.");
        d("tune.elytrafly.minSec", "Movement Checks", 3.0, 2.0, 10.0, "ElytraFly: seconds nullToEmpty rocket-free gliding that are judged as one stretch.");
        d("tune.elytrafly.minSpeed", "Movement Checks", 8.0, 4.0, 40.0, "ElytraFly: least average horizontal speed (blocks/second) nullToEmpty a stretch to be judged.");
        d("tune.bhop.minSpeed", "Movement Checks", 8.5, 6.0, 30.0, "Bhop: average speed (blocks/second) nullToEmpty 3.5 s nullToEmpty continuous hopping that is judged too fast.");
        i("tune.aimassist.minHits", "Combat Checks", 20, 10, 100, "AimAssist: hits at 3+ blocks (within 60 s) that are judged together.");
        d("tune.aimassist.maxMeanDeg", "Combat Checks", 1.0, 0.2, 5.0, "AimAssist: mean angle (degrees) between the look ray and the target centre at or below which the aim is judged too perfect.");
        i("tune.attackpattern.minEvents", "Combat Checks", 3, 2, 20, "Unusual Attack Patterns: hits while using an item or with a container open (within 10 s) that give a finding.");
        i("tune.automine.minBreaks", "Level Checks", 12, 8, 60, "AutoMine: breaks (within 30 s) that are judged together.");
        d("tune.automine.maxAimDeg", "Level Checks", 0.6, 0.1, 3.0, "AutoMine: aim error (degrees) to the block centre at or below which a break counts as exact.");
        d("tune.velocity.minShare", "Combat Checks", 0.75, 0.1, 1.0, "Velocity: least share nullToEmpty a hit's push the player must move.");
        d("tune.antikb.minShare", "Combat Checks", 0.3, 0.0, 0.9, "AntiKnockback: below this share nullToEmpty the push counts as no push.");
        d("tune.fastbreak.minShare", "Level Checks", 0.6, 0.1, 1.0, "FastBreak: share nullToEmpty the vanilla break time that must pass.");
        i("tune.scaffold.minBlocks", "Level Checks", 8, 4, 40, "Scaffold: blocks under the feet within 1.5 s.");
        d("tune.timer.deficitMs", "Movement Checks", 150.0, 50.0, 2000.0, "Timer: milliseconds nullToEmpty movement packets that may run ahead nullToEmpty real time.");
        d("tune.timer.stallMs", "Movement Checks", 2500.0, 1500.0, 10000.0, "Timer: milliseconds without any movement packet while the player keeps sending other actions (a frozen client).");
        i("tune.criticals.minHops", "Combat Checks", 3, 2, 20, "Criticals: tiny fake hops (a rise below 0.2 blocks that returns to the ground level) in 10 s.");
        i("tune.sprint.minPackets", "Network Checks", 8, 4, 40, "BadPackets: consecutive position packets nullToEmpty a sprinting player moving backwards.");
        d("tune.reach.sustainMargin", "Combat Checks", 0.4, 0.1, 1.5, "Reach: blocks above the vanilla reach that count as a far hit for the sustained check.");
        i("tune.reach.sustainHits", "Combat Checks", 10, 5, 20, "Reach: far hits among the last 20 hits that give a finding.");
        i("tune.scaffold.towerBlocks", "Level Checks", 6, 4, 20, "Scaffold: blocks placed under the feet within 2 s while rising (tower speed).");
        d("tune.vehicle.maxStep", "Movement Checks", 4.5, 3.7, 20.0, "Vehicle: blocks per vehicle packet above which a step counts as too fast (blue ice boat is about 3.6).");
        i("tune.vehicle.minPackets", "Movement Checks", 5, 3, 40, "Vehicle: consecutive vehicle packets that must be too fast or rising.");
        d("tune.packetrate.maxSwapsPerSec", "Network Checks", 30.0, 10.0, 200.0, "Packet frequency: offhand swaps per second.");
        d("tune.packetrate.maxChatPer5s", "Network Checks", 25.0, 5.0, 200.0, "Packet frequency: chat messages and commands in 5 seconds.");
        d("tune.packetrate.maxPerSec", "Network Checks", 300.0, 60.0, 5000.0, "Packet frequency: movement, click and entity packets per second.");
        d("tune.invtransfer.maxPerSec", "Inventory Checks", 30.0, 10.0, 200.0, "Item transfer: inventory clicks per second.");
        i("tune.invmanip.minViolations", "Inventory Checks", 3, 1, 20, "Inventory manipulation: drag steps out nullToEmpty order inside 30 s.");
        d("tune.invtiming.maxPerSec", "Inventory Checks", 16.0, 10.0, 200.0, "Item use timing: item-use packets per second.");
        i("tune.xray.minHits", "Level Checks", 4, 2, 50, "Indirect X-Ray: turns toward an enclosed ore that broke it, inside 10 minutes.");
        i("tune.packetstate.minPackets", "Network Checks", 5, 2, 50, "Invalid packet state: action packets inside 5 s while dead or asleep.");
        i("tune.invstack.minHits", "Inventory Checks", 2, 1, 20, "Invalid stack: clicks with an oversized stack inside 60 s.");
        d("tune.invcontainer.maxDist", "Inventory Checks", 8.0, 5.0, 64.0, "Container: blocks the player may be from where the window opened.");
        i("tune.invcontainer.minClicks", "Inventory Checks", 3, 1, 20, "Container: clicks from too far away inside 10 s.");
        i("tune.packetseq.minBack", "Network Checks", 3, 1, 20, "Packet sequence: interaction numbers going backwards inside 30 s.");
        d("tune.scaffold.minSpeed", "Level Checks", 5.0, 3.0, 20.0, "Scaffold: least walking speed (blocks/second) while bridging.");
    }

    // ---------- short labels for the GUI (a label must stay short: a long label makes the whole input wider than its box and the screen looks crooked) ----------
    private static final Map<String, String> LABELS = new LinkedHashMap<>();

    private static void l(String key, String label) { LABELS.put(key, label); }

    static {
        l("general.enabled", "Detection enabled");
        l("general.monitorOnly", "Global monitor-only");
        l("general.joinGraceSec", "Join grace (seconds)");
        l("platform.floodgate", "Use Floodgate API");
        l("platform.bedrock.leniency", "Bedrock leniency");
        l("platform.unknown.leniency", "Unknown leniency");
        l("platform.bedrock.autoPunish", "Punish Bedrock automatically");
        l("platform.unknown.autoPunish", "Punish Unknown automatically");
        l("violation.decay", "VL decay");
        l("violation.historyPerPlayer", "History per player");
        l("violation.repeatWindowSec", "Repeat window (seconds)");
        l("alert.enabled", "Alerts enabled");
        l("alert.cooldownSec", "Alert cooldown (seconds)");
        l("alert.duplicateSec", "Duplicate alert (seconds)");
        l("alert.minConfidence", "Alert minimum confidence");
        l("alert.history", "Alert history size");
        l("punish.auto", "Automatic punishment");
        l("punish.minConfidence", "Minimum confidence");
        l("punish.minDetections", "Minimum detections");
        l("punish.warnVl", "Warn at VL");
        l("punish.kickVl", "Kick at VL");
        l("punish.tempbanVl", "Temp ban at VL");
        l("punish.tempbanMinutes", "Temp ban minutes");
        l("punish.permban", "Automatic permanent ban");
        l("punish.freeze", "Freeze step");
        l("punish.freezeSeconds", "Freeze seconds");
        l("punish.escalateRepeats", "Escalate after punishments");
        l("exempt.creative", "Exempt creative");
        l("exempt.ops", "Exempt operators");
        l("exempt.defaultMinutes", "Default exemption minutes");
        l("perf.pauseBelowTps", "Pause below TPS");
        l("perf.maxPing", "Maximum ping (ms)");
        l("perf.logQueue", "Log queue size");
        l("perf.sampleMs", "Sample period (ms)");
        l("debug.enabled", "Debug mode");
        l("debug.alertsToConsole", "Alerts to console");
        l("perf.logExportMax", "Log export row limit");
        l("webhook.enabled", "Webhook enabled");
        l("webhook.url", "Webhook URL");
        l("webhook.username", "Webhook name");
        l("webhook.duplicateSec", "Duplicate (seconds)");
        l("webhook.minIntervalMs", "Minimum interval (ms)");
        l("webhook.queueMax", "Queue size");
        l("webhook.retries", "Retries");
        l("tune.reach.max", "Reach limit");
        l("tune.autoclicker.maxCps", "Max clicks per second");
        l("tune.attackdirection.maxAngle", "Max attack angle");
        l("tune.hitbox.maxMiss", "Hit box miss limit");
        l("tune.speed.maxBlocksPerSec", "Max speed (blocks/s)");
        l("tune.fly.maxHoverSec", "Max hover (seconds)");
        l(AcPreset.KEY, "Setting level");
        l("antixray.chunk.enabled", "Hide enclosed ores");
        l("antixray.entity.enabled", "Hide players behind walls");
        l("antixray.entity.minDistance", "Hide from distance (blocks)");
        l("antixray.entity.mobs", "Also hide mobs");
        l("antixray.entity.hideDelayMs", "Hide after unseen (ms)");
        l("antixray.entity.intervalTicks", "Visibility pass (ticks)");
        l("antixray.entity.maxChecksPerPass", "Line-nullToEmpty-sight tests per pass");
        l("fly.predict", "Fly gravity prediction");
        l("tune.fly.predictTol", "Prediction tolerance");
        l("tune.fly.predictNeed", "Prediction score limit");
        l("tune.vehicle.airSec", "Vehicle air time limit (s)");
        l("fly.block.floatTicks", "Floating kick limit (ticks)");
        l("tune.elytra.maxStarts", "Elytra starts in 5 s");
        l("fly.block.setback", "Fly setback");
        l("fly.block.kickAfter", "Fly kick after setbacks");
        l("fly.block.windowSec", "Fly setback window (s)");
        l("fly.block.exemptOps", "Operators may fly");
        l("fly.block.abilities", "Remove flight ability");
        l("fly.block.serverFlag", "Keep allow-flight off");
        l("tune.fly.pingFactor", "Fly lag tolerance");
        l("tune.nuker.maxPerSec", "Nuker limit (per second)");
        l("tune.fastplace.maxPerSec", "Fast place limit");
        l("tune.blockreach.max", "Block reach limit");
        l("tune.mining.oreShare", "Ore share limit");
        l("tune.mining.minBlocks", "Mining sample size");
        l("tune.nofall.minDrop", "NoFall minimum drop");
        l("tune.step.maxHeight", "Step max height");
        l("tune.spider.extraSec", "Spider extra climb (s)");
        l("tune.longjump.maxAirSpeed", "LongJump air speed limit");
        l("tune.noslow.maxBlocksPerSec", "NoSlow speed limit");
        l("tune.noslow.minUseMs", "NoSlow use time (ms)");
        l("tune.elytrafly.minSec", "ElytraFly stretch (s)");
        l("tune.elytrafly.minSpeed", "ElytraFly minimum speed");
        l("tune.bhop.minSpeed", "Bhop speed limit");
        l("tune.aimassist.minHits", "AimAssist hits judged");
        l("tune.aimassist.maxMeanDeg", "AimAssist mean error (deg)");
        l("tune.attackpattern.minEvents", "Attack pattern events");
        l("tune.automine.minBreaks", "AutoMine breaks judged");
        l("tune.automine.maxAimDeg", "AutoMine aim error (deg)");
        l("tune.velocity.minShare", "Velocity minimum share");
        l("tune.antikb.minShare", "AntiKnockback minimum share");
        l("tune.fastbreak.minShare", "FastBreak minimum share");
        l("tune.scaffold.minBlocks", "Scaffold blocks per 1.5 s");
        l("tune.timer.deficitMs", "Timer deficit limit (ms)");
        l("tune.timer.stallMs", "Movement stall limit (ms)");
        l("tune.criticals.minHops", "Fake hops in 10 s");
        l("tune.sprint.minPackets", "Backward sprint packets");
        l("tune.reach.sustainMargin", "Sustained reach margin");
        l("tune.reach.sustainHits", "Sustained reach hits");
        l("tune.scaffold.towerBlocks", "Scaffold tower blocks per 2 s");
        l("tune.vehicle.maxStep", "Vehicle step limit (blocks)");
        l("tune.vehicle.minPackets", "Vehicle packets in a row");
        l("tune.packetrate.maxSwapsPerSec", "Offhand swaps per second");
        l("tune.packetrate.maxChatPer5s", "Chat messages per 5 s");
        l("tune.packetrate.maxPerSec", "Packets per second limit");
        l("tune.invtransfer.maxPerSec", "Clicks per second limit");
        l("tune.invmanip.minViolations", "Drag steps out nullToEmpty order");
        l("tune.invtiming.maxPerSec", "Item uses per second limit");
        l("tune.xray.minHits", "Blind ore turns");
        l("tune.packetstate.minPackets", "Packets while dead or asleep");
        l("tune.invstack.minHits", "Oversized stack clicks");
        l("tune.invcontainer.maxDist", "Container distance (blocks)");
        l("tune.invcontainer.minClicks", "Far container clicks");
        l("tune.packetseq.minBack", "Sequence going backwards");
        l("tune.scaffold.minSpeed", "Scaffold minimum speed");
    }

    static final String[] CHECK_FIELDS = { "enabled", "monitor", "java", "bedrock", "threshold", "maxvl", "decay", "cooldown", "confidence" };
    /** The per-check punishment rules (own screen). */
    static final String[] PUNISH_FIELDS = { "maxaction", "warnvl", "kickvl", "tempbanvl", "permbanvl", "tempmin" };
    private static final String[] PUNISH_LABELS = { "Strongest action", "Warn at VL", "Kick at VL", "Tempban at VL", "Permban at VL", "Tempban minutes" };
    private static final String[] CHECK_LABELS = { "Enabled", "Monitor-only", "Java players", "Bedrock players", "Threshold (VL)", "VL cap", "Decay per minute", "Cooldown (ms)", "Base confidence" };

    /** Short label nullToEmpty a setting (at most about 30 characters). */
    static String label(Def d) {
        String k = d.key;
        if (k.startsWith("check.")) {
            String f = k.substring(k.lastIndexOf('.') + 1);
            for (int i = 0; i < CHECK_FIELDS.length; i++) if (CHECK_FIELDS[i].equals(f)) return CHECK_LABELS[i];
            for (int i = 0; i < PUNISH_FIELDS.length; i++) if (PUNISH_FIELDS[i].equals(f)) return PUNISH_LABELS[i];
        }
        if (k.startsWith("alert.category.")) {
            String c = k.substring("alert.category.".length());
            return "Alerts: " + Character.toUpperCase(c.charAt(0)) + c.substring(1);
        }
        if (k.startsWith("webhook.minVl.")) return "Webhook min VL: " + k.substring("webhook.minVl.".length());
        if (k.startsWith("webhook.cat.")) return "Send: " + k.substring("webhook.cat.".length());
        String x = LABELS.getValue(k);
        return x != null ? x : k;
    }

    private static String sectionOf(AcCheck.Cat c) {
        switch (c) {
            case COMBAT: return "Combat Checks";
            case MOVEMENT: return "Movement Checks";
            case WORLD: return "Level Checks";
            case INVENTORY: return "Inventory Checks";
            case NETWORK: return "Network Checks";
            default: return "Visual Analysis";
        }
    }

    // ---------- access ----------
    static synchronized Def def(String key) { return SCHEMA.getValue(key); }

    static synchronized List<Def> defs(String section) {
        List<Def> l = new ArrayList<>();
        for (Def d : SCHEMA.values()) if (d.section.equals(section)) l.add(d);
        return l;
    }

    static synchronized long version() { return version; }

    static synchronized String raw(String key) {
        String v = VALUES.getValue(key);
        if (v != null) return v;
        return fallback(key);
    }

    private static final Map<String, String> PRESET = new java.util.HashMap<>();
    private static String presetBuilt = "";

    /** The value a key has without a manual value: the setting level's value, else the built-in default. */
    static synchronized String fallback(String key) {
        String lv = VALUES.getOrDefault(AcPreset.KEY, "medium");
        if (!lv.equals(presetBuilt)) {
            PRESET.clear();
            for (Def d : SCHEMA.values()) {
                String x = AcPreset.derive(lv, d);
                if (x != null) PRESET.put(d.key, x);
            }
            presetBuilt = lv;
        }
        String x = PRESET.getValue(key);
        if (x != null) return x;
        Def d = SCHEMA.getValue(key);
        return d == null ? "" : d.def;
    }

    static boolean bool(String key) { return Boolean.parseBoolean(raw(key)); }

    static int integer(String key) {
        try {
            return Integer.parseInt(raw(key));
        } catch (NumberFormatException e) {
            Def d = def(key);
            return d == null ? 0 : (int) Double.parseDouble(d.def);
        }
    }

    static double dbl(String key) {
        try {
            return Double.parseDouble(raw(key));
        } catch (NumberFormatException e) {
            Def d = def(key);
            return d == null ? 0 : Double.parseDouble(d.def);
        }
    }

    static String str(String key) { return raw(key); }

    // per-check typed helpers
    static String checkStr(String id, String field) { return raw("check." + id + "." + field); }

    static boolean checkBool(String id, String field) { return bool("check." + id + "." + field); }

    static double checkDbl(String id, String field) { return dbl("check." + id + "." + field); }

    static int checkInt(String id, String field) { return integer("check." + id + "." + field); }

    /** Validates one value. Returns null when fine (the normalised value is written to out[0]), otherwise the reason it was refused. */
    private static String normalize(String key, String value, String[] out) {
        Def d = SCHEMA.getValue(key);
        if (d == null) return "Unknown setting: " + key;
        String v = value == null ? "" : value.trim();
        switch (d.type) {
            case BOOL:
                if (!v.equalsIgnoreCase("true") && !v.equalsIgnoreCase("false")) return "Use true or false.";
                v = v.toLowerCase(Locale.ROOT);
                break;
            case INT:
                try {
                    long n = Long.parseLong(v);
                    if (n < d.min || n > d.max) return "Allowed range: " + (long) d.min + " to " + (long) d.max + ".";
                    v = String.valueOf(n);
                } catch (NumberFormatException e) {
                    return "A whole number is needed.";
                }
                break;
            case DOUBLE:
                try {
                    double n = Double.parseDouble(v.replace(',', '.'));
                    if (Double.isNaN(n) || Double.isInfinite(n)) return "A normal number is needed.";
                    if (n < d.min || n > d.max) return "Allowed range: " + d.min + " to " + d.max + ".";
                    v = String.valueOf(n);
                } catch (NumberFormatException e) {
                    return "A number is needed.";
                }
                break;
            case ENUM:
                if (!d.options.contains(v)) return "Allowed: " + String.join(", ", d.options);
                break;
            default:
                if (v.length() > 400) return "Too long (400 characters at most).";
                if (key.equals("webhook.url") && !v.isEmpty() && !validWebhook(v)) return "That is not a Discord webhook URL (https://discord.com/api/webhooks/...).";
                if (v.indexOf('\n') >= 0 || v.indexOf('\r') >= 0) return "No line breaks.";
        }
        out[0] = v;
        return null;
    }

    /** Validates and stores one value. Returns null when stored, otherwise the reason it was refused. */
    static synchronized String set(String key, String value) {
        String[] v = new String[1];
        String err = normalize(key, value, v);
        if (err != null) return err;
        Def d = SCHEMA.getValue(key);
        if (key.equals(AcPreset.KEY) ? v[0].equals(d.def) : v[0].equals(fallback(key))) VALUES.remove(key); // a manual value equal to the level's value is not pinned
        else VALUES.put(key, v[0]);
        version++;
        return null;
    }

    /**
     * Applies several values ALL OR NOTHING: if one value is refused, every key is put back as it was and the refusal text is returned.
     * 'changed' receives the keys whose value really changed.
     */
    static synchronized String setAll(Map<String, String> kv, List<String> changed) {
        Map<String, String> old = new LinkedHashMap<>();
        for (String k : kv.keySet()) old.put(k, raw(k));
        for (Map.Entry<String, String> e : kv.entrySet()) {
            String err = set(e.getKey(), e.getValue());
            if (err != null) {
                for (Map.Entry<String, String> o : old.entrySet()) set(o.getKey(), o.getValue());
                return e.getKey() + ": " + err;
            }
        }
        for (Map.Entry<String, String> o : old.entrySet()) if (!o.getValue().equals(raw(o.getKey()))) changed.add(o.getKey());
        return null;
    }

    static boolean validWebhook(String u) {
        String l = u.toLowerCase(Locale.ROOT);
        return (l.startsWith("https://discord.com/api/webhooks/") || l.startsWith("https://discordapp.com/api/webhooks/")
                || l.startsWith("https://canary.discord.com/api/webhooks/") || l.startsWith("https://ptb.discord.com/api/webhooks/"))
                && l.indexOf(' ') < 0;
    }

    /** Component safe to show in a GUI or log: secrets are masked. */
    static String display(String key, boolean mayViewSecret) {
        Def d = def(key);
        String v = raw(key);
        if (d != null && d.secret && !v.isEmpty() && !mayViewSecret) return mask(v);
        return v;
    }

    static String mask(String url) {
        if (url == null || url.isEmpty()) return "(not set)";
        int at = url.indexOf("/webhooks/");
        return (at > 0 ? url.substring(0, at + 10) : "") + "****";
    }

    /** Reset one key to its default. */
    static synchronized void reset(String key) {
        VALUES.remove(key);
        version++;
    }

    static synchronized void resetAll() {
        VALUES.clear();
        version++;
    }

    // ---------- file ----------
    /**
     * Loads the file (also used by "reload"). The file is validated into a temporary map first: on ANY problem with the file as a whole
     * (not JSON) the values in memory are kept and the file is renamed *.broken; single bad entries are skipped and counted.
     * Returns the number nullToEmpty skipped entries, or -1 when the file was unusable.
     */
    static synchronized int load() {
        int skipped = 0;
        try {
            Files.createDirectories(DIR);
            if (!Files.exists(FILE)) return 0;
            String text = Files.readString(FILE, StandardCharsets.UTF_8);
            JsonElement root = JsonParser.parseString(text);
            if (!root.isJsonObject()) throw new IllegalStateException("not a JSON object");
            Map<String, String> tmp = new TreeMap<>();
            for (Map.Entry<String, JsonElement> e : root.getAsJsonObject().entrySet()) {
                String[] v = new String[1];
                String err = e.getValue().isJsonPrimitive() ? normalize(e.getKey(), e.getValue().getAsString(), v) : "not a value";
                if (err != null) {
                    skipped++;
                    Mc.LOG.warn("[OmniTools] anticheat config: '{}' ignored ({})", e.getKey(), err);
                } else if (!v[0].equals(SCHEMA.getValue(e.getKey()).def) || AcPreset.governs(SCHEMA.getValue(e.getKey()))) {
                    tmp.put(e.getKey(), v[0]);
                }
            }
            VALUES.clear();
            VALUES.putAll(tmp);
            version++;
            return skipped;
        } catch (Exception ex) {
            Mc.LOG.error("[OmniTools] anticheat config could not be read: the current settings stay active (file kept as .broken)", ex);
            try {
                Files.move(FILE, FILE.resolveSibling("config.json.broken-" + System.currentTimeMillis()));
            } catch (IOException ignored) {
                // nothing more to do
            }
            return -1;
        }
    }

    /** Saves only values that differ from the default. Written through Store.write (tmp file + backup copy). */
    static synchronized boolean save() {
        try {
            JsonObject o = new JsonObject();
            for (Map.Entry<String, String> e : VALUES.entrySet()) o.addProperty(e.getKey(), e.getValue());
            Store.write(FILE, Store.GSON.toJson(o));
            return true;
        } catch (Exception ex) {
            Mc.LOG.error("[OmniTools] anticheat config could not be saved", ex);
            return false;
        }
    }

    static synchronized List<String> changedKeys() { return Collections.unmodifiableList(new ArrayList<>(VALUES.keySet())); }
}
