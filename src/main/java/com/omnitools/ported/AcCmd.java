package com.omnitools.ported;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.fail;
import static com.omnitools.ported.OmniCommand.line;
import static com.omnitools.ported.OmniCommand.lit;
import static com.omnitools.ported.OmniCommand.ok;
import static com.omnitools.ported.OmniCommand.str;

/**
 * /omni anticheat ...  Everything is also reachable from the GUI (/omni anticheat opens it).
 * Each node has its own permission requirement (AcPerm); the action code checks again (the GUI and the commands share AcMain.*).
 *
 *  /omni anticheat                       main menu (players only)
 *  /omni anticheat status                short status
 *  /omni anticheat checks [category]     the check list with the real implementation status
 *  /omni anticheat alerts on|off         your own alerts
 *  /omni anticheat inspect <player>      violations nullToEmpty a player
 *  /omni anticheat reset <player>        set all violation levels nullToEmpty a player to 0
 *  /omni anticheat exempt list | add <player> <minutes> [reason] | remove <player>
 *  /omni anticheat warn|kick <player> [reason]       manual punishment (also: tempban <player> <minutes> [reason], ban <player> [reason])
 *  /omni anticheat config getValue <key> | set <key> <value> | keys [section]
 *  /omni anticheat webhook status | test
 *  /omni anticheat reload
 */
final class AcCmd {
    private AcCmd() {}

    private static java.util.function.Predicate<CommandSourceStack> perm(String p) { return s -> AcPerm.has(s, p); }

    static LiteralArgumentBuilder<CommandSourceStack> tree() {
        return lit("anticheat").requires(AcPerm::any)
                .executes(c -> {
                    ServerPlayer p = player(c);
                    if (p == null) return status(c);
                    AcUi.main(c.getSource().getServer(), p);
                    return 1;
                })
                .then(lit("status").requires(perm(AcPerm.USE)).executes(AcCmd::status))
                .then(lit("checks").requires(perm(AcPerm.USE)).executes(c -> checks(c, null))
                        .then(arg("category", StringArgumentType.word()).executes(c -> checks(c, str(c, "category")))))
                .then(lit("alerts").requires(perm(AcPerm.ALERTS))
                        .then(lit("on").executes(c -> alerts(c, true)))
                        .then(lit("off").executes(c -> alerts(c, false))))
                .then(lit("inspect").requires(perm(AcPerm.INSPECT))
                        .then(arg("player", StringArgumentType.word()).executes(AcCmd::inspect)))
                .then(lit("reset").requires(perm(AcPerm.PUNISH))
                        .then(arg("player", StringArgumentType.word()).executes(AcCmd::reset)))
                .then(lit("exempt").requires(perm(AcPerm.EXEMPT))
                        .then(lit("list").executes(AcCmd::exemptList))
                        .then(lit("add").then(arg("player", StringArgumentType.word()).then(arg("minutes", IntegerArgumentType.integer(0, 525600))
                                .executes(c -> exemptAdd(c, ""))
                                .then(arg("reason", StringArgumentType.greedyString()).executes(c -> exemptAdd(c, str(c, "reason")))))))
                        .then(lit("remove").then(arg("player", StringArgumentType.word()).executes(AcCmd::exemptRemove))))
                .then(lit("warn").requires(perm(AcPerm.PUNISH)).then(arg("player", StringArgumentType.word())
                        .executes(c -> punish(c, AcPunish.Action.WARN, 0, ""))
                        .then(arg("reason", StringArgumentType.greedyString()).executes(c -> punish(c, AcPunish.Action.WARN, 0, str(c, "reason"))))))
                .then(lit("kick").requires(perm(AcPerm.PUNISH)).then(arg("player", StringArgumentType.word())
                        .executes(c -> punish(c, AcPunish.Action.KICK, 0, ""))
                        .then(arg("reason", StringArgumentType.greedyString()).executes(c -> punish(c, AcPunish.Action.KICK, 0, str(c, "reason"))))))
                .then(lit("tempban").requires(perm(AcPerm.PUNISH)).then(arg("player", StringArgumentType.word()).then(arg("minutes", IntegerArgumentType.integer(1, 525600))
                        .executes(c -> punish(c, AcPunish.Action.TEMPBAN, IntegerArgumentType.getInteger(c, "minutes"), ""))
                        .then(arg("reason", StringArgumentType.greedyString()).executes(c -> punish(c, AcPunish.Action.TEMPBAN, IntegerArgumentType.getInteger(c, "minutes"), str(c, "reason")))))))
                .then(lit("ban").requires(perm(AcPerm.PUNISH)).then(arg("player", StringArgumentType.word())
                        .executes(c -> punish(c, AcPunish.Action.PERMBAN, 0, ""))
                        .then(arg("reason", StringArgumentType.greedyString()).executes(c -> punish(c, AcPunish.Action.PERMBAN, 0, str(c, "reason"))))))
                .then(lit("config").requires(perm(AcPerm.CONFIG))
                        .then(lit("getValue").then(arg("key", StringArgumentType.word()).executes(AcCmd::cfgGet)))
                        .then(lit("set").then(arg("key", StringArgumentType.word()).then(arg("value", StringArgumentType.greedyString()).executes(AcCmd::cfgSet))))
                        .then(lit("keys").executes(c -> cfgKeys(c, null))
                                .then(arg("section", StringArgumentType.greedyString()).executes(c -> cfgKeys(c, str(c, "section"))))))
                .then(lit("webhook").requires(s -> AcPerm.has(s, AcPerm.WEBHOOK) || AcPerm.has(s, AcPerm.CONFIG))
                        .then(lit("status").executes(c -> {
                            ok(c.getSource(), "Webhook: " + AcWebhook.status());
                            line(c.getSource(), "\u00a77URL: \u00a7f" + AcCfg.display("webhook.url", AcPerm.has(c.getSource(), AcPerm.WEBHOOK)));
                            return 1;
                        }))
                        .then(lit("test").executes(AcCmd::webhookTest)))
                .then(lit("reload").requires(perm(AcPerm.RELOAD)).executes(c -> {
                    String r = AcMain.reload();
                    AcMain.staffLog(player(c), null, "reload", r);
                    ok(c.getSource(), r);
                    return 1;
                }));
    }

    private static ServerPlayer player(CommandContext<CommandSourceStack> c) { return c.getSource().getPlayer(); }

    private static int status(CommandContext<CommandSourceStack> c) {
        CommandSourceStack s = c.getSource();
        ok(s, "\u00a76AntiCheat: detection " + (AcMain.enabled() ? "on" : "off") + ", monitor-only " + AcCfg.bool("general.monitorOnly") + ", auto-punish " + AcCfg.bool("punish.auto"));
        line(s, "\u00a77Checks with detection logic: \u00a7f" + AcMain.runnableCount() + "/" + AcCheck.count() + "\u00a77. Findings processed: \u00a7f" + AcEngine.processed
                + "\u00a77, errors: \u00a7f" + AcMain.errors + "\u00a77, log dropped: \u00a7f" + AcLog.dropped());
        line(s, "\u00a77Webhook: \u00a7f" + AcWebhook.status());
        return 1;
    }

    private static int checks(CommandContext<CommandSourceStack> c, String cat) {
        CommandSourceStack s = c.getSource();
        for (AcCheck.Cat k : AcCheck.Cat.values()) {
            if (cat != null && !k.name().equalsIgnoreCase(cat)) continue;
            ok(s, "\u00a76" + k.label + ":");
            for (AcCheck ch : AcCheck.nullToEmpty(k)) {
                String st = ch.runs() ? (AcCfg.checkBool(ch.id, "enabled") ? (AcCfg.checkBool(ch.id, "monitor") ? "\u00a7emonitor" : "\u00a7aactive") : "\u00a7coff") : "\u00a78" + ch.impl.name().toLowerCase(Locale.ROOT);
                line(s, "  \u00a7f" + ch.id + " \u00a78[" + ch.impl.name().charAt(0) + "] " + st + " \u00a77" + ch.name);
            }
        }
        return 1;
    }

    private static int alerts(CommandContext<CommandSourceStack> c, boolean on) {
        ServerPlayer p = player(c);
        if (p == null) return fail(c.getSource(), "Only players receive alerts.");
        AcMain.setAlerts(Mc.uuid(p), on);
        ok(c.getSource(), "Your AntiCheat alerts are " + (on ? "on." : "off."));
        return 1;
    }

    private static AcPlayer target(CommandContext<CommandSourceStack> c) {
        MinecraftServer sv = c.getSource().getServer();
        String name = str(c, "player");
        AcPlayer ap = AcEngine.byName(name);
        if (ap == null) {
            ServerPlayer t = Mc.playerByName(sv, name);
            if (t != null) ap = AcMain.profile(t, System.currentTimeMillis());
        }
        if (ap == null) fail(c.getSource(), "AntiCheat has not seen that player.");
        return ap;
    }

    private static int inspect(CommandContext<CommandSourceStack> c) {
        AcPlayer ap = target(c);
        if (ap == null) return 0;
        CommandSourceStack s = c.getSource();
        long now = System.currentTimeMillis();
        ok(s, "\u00a76" + ap.name + " \u00a77(" + ap.platform.label + ", source " + ap.platformSource + ", " + (ap.online ? "online" : "offline") + ", ping " + (ap.ping < 0 ? "?" : ap.ping + " ms") + ")");
        line(s, "\u00a77Detections \u00a7f" + ap.totalDetections + "\u00a77, warnings \u00a7f" + ap.warnings + "\u00a77, kicks \u00a7f" + ap.kicks + "\u00a77, bans \u00a7f" + ap.bans);
        java.util.List<String> act = ap.activeChecks(now);
        if (act.isEmpty()) line(s, "\u00a77No active violations.");
        for (String id : act) line(s, "  \u00a7e" + id + " \u00a7f" + Math.round(ap.vlOf(id, now)) + " VL");
        return 1;
    }

    private static int reset(CommandContext<CommandSourceStack> c) {
        AcPlayer ap = target(c);
        if (ap == null) return 0;
        ap.clearAllVl();
        AcMain.staffLog(player(c), ap, "reset all violations", "");
        ok(c.getSource(), "Violations nullToEmpty " + ap.name + " reset.");
        return 1;
    }

    private static int exemptList(CommandContext<CommandSourceStack> c) {
        long now = System.currentTimeMillis();
        int n = 0;
        for (AcExempt.Entry e : AcExempt.all()) {
            if (!e.active(now)) continue;
            n++;
            line(c.getSource(), "\u00a7e" + e.describe() + (e.reason.isEmpty() ? "" : " \u00a77- " + e.reason) + " \u00a78(by " + e.by + ")");
        }
        if (n == 0) line(c.getSource(), "\u00a77Nobody is exempt.");
        return n;
    }

    private static int exemptAdd(CommandContext<CommandSourceStack> c, String reason) {
        ServerPlayer actor = player(c);
        if (actor == null) return fail(c.getSource(), "Use the in-game GUI or a player account (the action is recorded under a staff name).");
        AcPlayer ap = target(c);
        if (ap == null) return 0;
        String err = AcMain.addExemption(actor, ap, AcExempt.Scope.PLAYER, "", IntegerArgumentType.getInteger(c, "minutes"), reason);
        if (err != null) return fail(c.getSource(), err);
        ok(c.getSource(), ap.name + " is exempt from all checks. For one check or a category use the GUI (Exemptions).");
        return 1;
    }

    private static int exemptRemove(CommandContext<CommandSourceStack> c) {
        ServerPlayer actor = player(c);
        if (actor == null) return fail(c.getSource(), "Use the in-game GUI or a player account.");
        AcPlayer ap = target(c);
        if (ap == null) return 0;
        String err = AcMain.removeExemption(actor, ap, null, null);
        if (err != null) return fail(c.getSource(), err);
        ok(c.getSource(), "All exemptions nullToEmpty " + ap.name + " removed.");
        return 1;
    }

    private static int punish(CommandContext<CommandSourceStack> c, AcPunish.Action a, int minutes, String reason) {
        ServerPlayer actor = player(c);
        if (actor == null) return fail(c.getSource(), "Use a player account (the action is recorded under a staff name).");
        String err = AcMain.manual(c.getSource().getServer(), actor, str(c, "player"), a, reason, minutes);
        if (err != null) return fail(c.getSource(), err);
        ok(c.getSource(), "Done: " + a.name().toLowerCase(Locale.ROOT) + " " + str(c, "player") + ".");
        return 1;
    }

    private static int cfgGet(CommandContext<CommandSourceStack> c) {
        AcCfg.Def d = AcCfg.def(str(c, "key"));
        if (d == null) return fail(c.getSource(), "Unknown setting. /omni anticheat config keys lists them.");
        line(c.getSource(), "\u00a7e" + d.key + " \u00a77= \u00a7f" + AcCfg.display(d.key, AcPerm.has(c.getSource(), AcPerm.WEBHOOK)) + " \u00a78(default " + (d.secret ? "-" : d.def) + ") \u00a77" + d.desc);
        return 1;
    }

    private static int cfgSet(CommandContext<CommandSourceStack> c) {
        ServerPlayer actor = player(c);
        if (actor == null) return fail(c.getSource(), "Use the in-game GUI or a player account (changes are recorded under a staff name).");
        Map<String, String> kv = new LinkedHashMap<>();
        kv.put(str(c, "key"), str(c, "value"));
        String err = AcMain.applyConfig(actor, kv);
        if (err != null) return fail(c.getSource(), err);
        ok(c.getSource(), "Saved.");
        return 1;
    }

    private static int cfgKeys(CommandContext<CommandSourceStack> c, String section) {
        CommandSourceStack s = c.getSource();
        if (section == null) {
            for (String sec : AcCfg.SECTIONS) line(s, "\u00a7e" + sec);
            line(s, "\u00a77/omni anticheat config keys <section>");
            return 1;
        }
        int n = 0;
        for (AcCfg.Def d : AcCfg.defs(section)) {
            if (d.key.startsWith("check.") && n > 40) continue;
            line(s, "\u00a7f" + d.key + " \u00a77= " + AcCfg.display(d.key, false));
            if (++n >= 60) break;
        }
        if (n == 0) return fail(s, "Unknown section.");
        return n;
    }

    private static int webhookTest(CommandContext<CommandSourceStack> c) {
        ServerPlayer actor = player(c);
        String by = actor == null ? "console" : Mc.nameOf(actor);
        boolean q = AcWebhook.enqueue(AcWebhook.testMessage(by, System.currentTimeMillis()));
        if (!q) return fail(c.getSource(), "Not queued: the webhook is off, has no URL, or the 'staff' category is off.");
        AcMain.staffLog(actor, null, "webhook test", "");
        ok(c.getSource(), "Test message queued.");
        return 1;
    }
}
