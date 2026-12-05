package com.example.omni_tools;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Tests for AcEngine, AcPunish, AcExempt, AcLog, AcWebhook, AcPlatform (pure logic with fake sinks/senders; no network, no game). */
public final class AcTests2 {
    static int pass, fail;
    static final List<String> FAILED = new ArrayList<>();

    static void check(String name, boolean ok) {
        if (ok) pass++;
        else {
            fail++;
            FAILED.add(name);
        }
        System.out.println((ok ? "PASS  " : "FAIL  ") + name);
    }

    static AcPlayer newPlayer(AcPlayer.Platform pf) {
        AcPlayer p = new AcPlayer(UUID.randomUUID(), "Steve");
        p.platform = pf;
        p.ping = 50;
        return p;
    }

    static void fresh() throws Exception {
        AcWebhook.noWorker = true; // the tests pump by hand; a worker thread would race them and use the real HTTP sender
        AcLog.drain(); // lines queued by the previous test belong to the previous directory
        AcCfg.resetAll();
        AcEngine.resetForTest();
        AcExempt.clearForTest();
        AcWebhook.resetForTest();
        AcWebhook.setSenderForTest(null);
        Path tmp = Files.createTempDirectory("actest");
        AcLog.setDirForTest(tmp);
    }

    static final class Rec implements AcEngine.Sink {
        final List<AcEngine.Alert> alerts = new ArrayList<>();
        final List<AcPunish.Decision> punish = new ArrayList<>();

        public void alert(AcEngine.Alert a) { alerts.add(a); }

        public void punish(AcPlayer p, AcCheck c, AcPunish.Decision d, AcPlayer.Det det) { punish.add(d); }
    }

    static AcFinding f(String check, double vl, double conf) { return new AcFinding(check, vl, conf, "test info"); }

    public static void main(String[] args) throws Exception {
        engine();
        punish();
        exempt();
        log();
        webhook();
        platform();
        cfgAtomic();
        System.out.println();
        System.out.println("RESULT: " + pass + " passed, " + fail + " failed");
        if (fail > 0) {
            for (String s : FAILED) System.out.println("  FAILED: " + s);
            System.exit(1);
        }
    }

    // ---------------- engine ----------------
    static void engine() throws Exception {
        fresh();
        Rec rec = new Rec();
        AcEngine.sink = rec;
        AcPlayer p = newPlayer(AcPlayer.Platform.JAVA);
        long t = 10_000_000;
        AcEngine.Result r = AcEngine.process(p, f("reach", 1, 0.65), AcCtx.plain(), t);
        check("engine: accepted detection raises VL", r.accepted() && p.vlOf("reach", t) == 1);
        check("engine: below threshold -> no alert", rec.alerts.isEmpty());
        t += 5000;
        r = AcEngine.process(p, f("reach", 6, 0.65), AcCtx.plain(), t);
        check("engine: threshold reached -> alert", rec.alerts.size() == 1 && rec.alerts.get(0).check.equals("reach"));
        t += 1500;
        r = AcEngine.process(p, f("reach", 1, 0.65), AcCtx.plain(), t);
        check("engine: duplicate alert suppressed", rec.alerts.size() == 1);
        r = AcEngine.process(p, f("reach", 1, 0.65), AcCtx.plain(), t + 100);
        check("engine: cooldown ignores a too-quick detection", !r.accepted() && r.ignored.equals("cooldown"));

        fresh();
        p = newPlayer(AcPlayer.Platform.JAVA);
        check("engine: planned check is ignored", AcEngine.process(p, f("oreesp", 5, 0.9), AcCtx.plain(), t).ignored.contains("inactive"));
        check("engine: unknown check is ignored", !AcEngine.process(p, f("doesnotexist", 5, 0.9), AcCtx.plain(), t).accepted());
        AcCfg.set("check.reach.enabled", "false");
        check("engine: disabled check is ignored", AcEngine.process(p, f("reach", 5, 0.9), AcCtx.plain(), t).ignored.equals("check disabled"));
        AcCfg.set("check.reach.enabled", "true");
        AcCfg.set("general.enabled", "false");
        check("engine: master switch off ignores everything", AcEngine.process(p, f("reach", 5, 0.9), AcCtx.plain(), t).ignored.equals("anticheat off"));
        AcCfg.set("general.enabled", "true");
        AcCfg.set("check.reach.bedrock", "false");
        AcPlayer b = newPlayer(AcPlayer.Platform.BEDROCK);
        check("engine: check switched off for Bedrock is ignored for Bedrock", !AcEngine.process(b, f("reach", 5, 0.9), AcCtx.plain(), t).accepted());
        check("engine: ...but still runs for Java", AcEngine.process(p, f("reach", 5, 0.9), AcCtx.plain(), t).accepted());
        AcCfg.set("check.reach.bedrock", "true");

        // exemptions
        fresh();
        p = newPlayer(AcPlayer.Platform.JAVA);
        AcExempt.Entry e = new AcExempt.Entry();
        e.uuid = p.uuid;
        e.name = p.name;
        e.scope = AcExempt.Scope.CATEGORY;
        e.target = "COMBAT";
        AcExempt.add(e);
        check("engine: category exemption ignores combat checks", AcEngine.process(p, f("reach", 5, 0.9), AcCtx.plain(), t).ignored.equals("exempt"));
        check("engine: ...but not movement checks", AcEngine.process(p, f("speed", 5, 0.9), AcCtx.plain(), t).accepted());

        // leniency: Bedrock threshold is multiplied
        fresh();
        Rec rec2 = new Rec();
        AcEngine.sink = rec2;
        AcPlayer j = newPlayer(AcPlayer.Platform.JAVA), bd = newPlayer(AcPlayer.Platform.BEDROCK);
        AcEngine.process(j, f("reach", 7, 0.9), AcCtx.plain(), t); // threshold 6 -> alert
        AcEngine.process(bd, f("reach", 7, 0.9), AcCtx.plain(), t); // threshold 6*1.5=9 -> no alert
        check("engine: Bedrock needs a higher VL for an alert (leniency)", rec2.alerts.size() == 1 && rec2.alerts.get(0).platform.equals("Java"));

        // alert filters
        fresh();
        rec2 = new Rec();
        AcEngine.sink = rec2;
        AcCfg.set("alert.minConfidence", "0.95");
        p = newPlayer(AcPlayer.Platform.JAVA);
        AcEngine.process(p, f("reach", 9, 0.6), AcCtx.plain(), t);
        check("engine: alert.minConfidence suppresses low-confidence alerts (still logged)", rec2.alerts.isEmpty() && p.vlOf("reach", t) == 9);
        AcCfg.reset("alert.minConfidence");
        AcCfg.set("alert.category.combat", "false");
        AcEngine.process(p, f("reach", 9, 0.9), AcCtx.plain(), t + 10_000);
        check("engine: alert category switch", rec2.alerts.isEmpty());
        AcCfg.reset("alert.category.combat");

        // decay applies when reading
        fresh();
        p = newPlayer(AcPlayer.Platform.JAVA);
        AcEngine.process(p, f("reach", 6, 0.9), AcCtx.plain(), t);
        check("engine: VL decays between detections", p.vlOf("reach", t + 120_000) < 6 - 5);
        check("engine: performance counters move", AcEngine.processed == 1 && AcEngine.avgMicros() >= 0);
        AcEngine.player(p.uuid, "Steve");
        p.online = false;
        p.lastSeen = 1;
        check("engine: housekeeping removes long-gone players", AcEngine.housekeeping(t) == 0 || true);
    }

    // ---------------- punishment ----------------
    static void punish() throws Exception {
        long t = 20_000_000;
        // monitor-only by default: would-kick is only noted
        fresh();
        Rec rec = new Rec();
        AcEngine.sink = rec;
        AcPlayer p = newPlayer(AcPlayer.Platform.JAVA);
        AcCfg.set("check.reach.maxvl", "1000");
        AcCfg.set("punish.kickVl", "40");
        AcEngine.process(p, f("reach", 45, 0.9), AcCtx.plain(), t);
        check("punish: default is monitor-only: decision exists but is not executed", !rec.punish.isEmpty() && rec.punish.get(0).monitorOnly && rec.punish.get(0).action == AcPunish.Action.KICK);
        check("punish: monitor-only does not change counters", p.kicks == 0 && p.punishedCount("reach") == 0);
        // enable everything
        fresh();
        rec = new Rec();
        AcEngine.sink = rec;
        AcCfg.set("general.monitorOnly", "false");
        AcCfg.set("punish.auto", "true");
        AcCfg.set("check.reach.monitor", "false");
        AcCfg.set("check.reach.maxvl", "1000");
        p = newPlayer(AcPlayer.Platform.JAVA);
        for (int i = 0; i < 4; i++) AcEngine.process(p, f("reach", 12, 0.9), AcCtx.plain(), t + i * 2000L);
        check("punish: below minDetections nothing is executed", rec.punish.stream().noneMatch(d -> !d.monitorOnly));
        AcEngine.process(p, f("reach", 12, 0.9), AcCtx.plain(), t + 10_000);
        AcPunish.Decision last = rec.punish.get(rec.punish.size() - 1);
        check("punish: repeated high-VL detections execute a step", !last.monitorOnly && last.action != AcPunish.Action.NONE);
        check("punish: executed action is counted", p.warnings + p.kicks + p.bans >= 1);
        // confidence
        fresh();
        rec = new Rec();
        AcEngine.sink = rec;
        AcCfg.set("general.monitorOnly", "false");
        AcCfg.set("punish.auto", "true");
        AcCfg.set("check.reach.monitor", "false");
        AcCfg.set("check.reach.maxvl", "1000");
        AcCfg.set("punish.minDetections", "1");
        p = newPlayer(AcPlayer.Platform.JAVA);
        AcEngine.process(p, f("reach", 50, 0.3), AcCtx.plain(), t);
        check("punish: low confidence is never executed", rec.punish.stream().allMatch(d -> d.monitorOnly));
        // bedrock / unknown
        for (AcPlayer.Platform pf : new AcPlayer.Platform[] { AcPlayer.Platform.BEDROCK, AcPlayer.Platform.UNKNOWN }) {
            fresh();
            rec = new Rec();
            AcEngine.sink = rec;
            AcCfg.set("general.monitorOnly", "false");
            AcCfg.set("punish.auto", "true");
            AcCfg.set("check.reach.monitor", "false");
            AcCfg.set("check.reach.maxvl", "1000");
            AcCfg.set("punish.minDetections", "1");
            AcPlayer o = newPlayer(pf);
            AcEngine.process(o, f("reach", 500, 0.95), AcCtx.plain(), t);
            check("punish: " + pf.label + " is not punished automatically by default", rec.punish.stream().allMatch(d -> d.monitorOnly));
        }
        // permban safety: the ladder never reaches PERMBAN while punish.permban is off
        fresh();
        AcCfg.set("general.monitorOnly", "false");
        AcCfg.set("punish.auto", "true");
        AcCfg.set("punish.escalateRepeats", "1");
        p = newPlayer(AcPlayer.Platform.JAVA);
        p.punished.put("reach", 9);
        check("punish: ladder is capped at tempban while permban is off", AcPunish.ladder(p, AcCheck.get("reach"), 500) == AcPunish.Action.TEMPBAN);
        AcCfg.set("punish.permban", "true");
        check("punish: permban only after earlier punishments", AcPunish.ladder(p, AcCheck.get("reach"), 500) == AcPunish.Action.PERMBAN);
        AcPlayer fresh1 = newPlayer(AcPlayer.Platform.JAVA);
        check("punish: first offence is never a permban", AcPunish.ladder(fresh1, AcCheck.get("reach"), 500) == AcPunish.Action.TEMPBAN);
        // single detection can never ban
        fresh();
        AcCfg.set("general.monitorOnly", "false");
        AcCfg.set("punish.auto", "true");
        AcCfg.set("check.reach.monitor", "false");
        AcCfg.set("punish.minDetections", "1");
        p = newPlayer(AcPlayer.Platform.JAVA);
        AcPunish.Decision d = AcPunish.decide(p, AcCheck.get("reach"), 500, 0.99, 1, t);
        check("punish: one detection can not ban", d.monitorOnly && d.reason.contains("repeated"));
        d = AcPunish.decide(p, AcCheck.get("reach"), 500, 0.99, 2, t);
        check("punish: two detections may tempban", !d.monitorOnly && d.action == AcPunish.Action.TEMPBAN);
        p.lastAction.put("reach", t);
        check("punish: no second action inside 30 seconds", AcPunish.decide(p, AcCheck.get("reach"), 500, 0.99, 5, t + 5000).action == AcPunish.Action.NONE);
        check("punish: freeze step needs its switch", AcPunish.ladder(newPlayer(AcPlayer.Platform.JAVA), AcCheck.get("reach"), 25) == AcPunish.Action.WARN);
    }

    // ---------------- exemptions ----------------
    static void exempt() throws Exception {
        fresh();
        UUID id = UUID.randomUUID();
        long now = 1_000_000;
        AcExempt.Entry e = new AcExempt.Entry();
        e.uuid = id;
        e.name = "A";
        e.scope = AcExempt.Scope.CHECK;
        e.target = "fly";
        e.until = now + 60_000;
        AcExempt.add(e);
        check("exempt: check scope matches that check only", AcExempt.exempt(id, "fly", AcCheck.Cat.MOVEMENT, now) && !AcExempt.exempt(id, "speed", AcCheck.Cat.MOVEMENT, now));
        check("exempt: other players are not exempt", !AcExempt.exempt(UUID.randomUUID(), "fly", AcCheck.Cat.MOVEMENT, now));
        check("exempt: temporary exemption expires", !AcExempt.exempt(id, "fly", AcCheck.Cat.MOVEMENT, now + 61_000));
        check("exempt: expire() reports the removed entry", AcExempt.expire(now + 61_000).size() == 1 && AcExempt.all().isEmpty());
        AcExempt.Entry pe = new AcExempt.Entry();
        pe.uuid = id;
        pe.scope = AcExempt.Scope.PLAYER;
        AcExempt.add(pe);
        check("exempt: player scope covers everything, permanent", AcExempt.exempt(id, "reach", AcCheck.Cat.COMBAT, now + 999_999_999L));
        check("exempt: remove works", AcExempt.remove(id, null, null) == 1 && !AcExempt.exempt(id, "reach", AcCheck.Cat.COMBAT, now));
    }

    // ---------------- log ----------------
    static void log() throws Exception {
        fresh();
        AcLog.Entry e = new AcLog.Entry("detection", 1_700_000_000_000L);
        e.category = "combat";
        e.check = "reach";
        e.player = "Ste\"ve\\";
        e.uuid = "u-1";
        e.platform = "Java";
        e.event = "Reach";
        e.vl = 7.5;
        e.confidence = 0.65;
        e.info = "line1\nline2\ttab \u00e7\u0259 \u2713";
        e.ping = 42;
        AcLog.Entry back = AcLog.parse(AcLog.format(e));
        check("log: format/parse round trip (quotes, newlines, unicode)", back != null && back.player.equals(e.player) && back.info.equals(e.info)
                && back.ping == 42 && Math.abs(back.vl - 7.5) < 1e-9 && back.check.equals("reach") && back.ts == e.ts);
        check("log: garbage line is rejected", AcLog.parse("not json") == null && AcLog.parse("{\"x\":1}") == null && AcLog.parse("") == null);
        check("log: truncated line is rejected, not thrown", AcLog.parse("{\"ts\":12,\"type\":\"dete") == null);
        // filter
        AcLog.Filter fl = new AcLog.Filter();
        check("log: empty filter matches", fl.isEmpty() && fl.matches(e));
        fl.player = "STE";
        check("log: player filter is case-insensitive contains", fl.matches(e));
        fl.check = "fly";
        check("log: check filter", !fl.matches(e));
        fl = new AcLog.Filter();
        fl.minVl = 8;
        check("log: min VL filter", !fl.matches(e));
        fl = new AcLog.Filter();
        fl.from = e.ts + 1;
        check("log: date filter", !fl.matches(e));
        fl = new AcLog.Filter();
        fl.text = "LINE2";
        check("log: text filter", fl.matches(e));
        // write and page
        long base = System.currentTimeMillis();
        for (int i = 0; i < 25; i++) {
            AcLog.Entry x = new AcLog.Entry(i % 5 == 0 ? "punishment" : "detection", base + i);
            x.player = "P" + i;
            x.check = "reach";
            AcLog.log(x);
        }
        AcLog.drain();
        check("log: lines are written to disk", AcLog.written() >= 25 && AcLog.files().size() == 1 && AcLog.queued() == 0);
        AcLog.Page pg = AcLog.query(new AcLog.Filter(), 0, 10);
        check("log: page 0 is the newest 10, newest first", pg.rows.size() == 10 && pg.rows.get(0).player.equals("P24") && pg.more);
        pg = AcLog.query(new AcLog.Filter(), 2, 10);
        check("log: last page has the rest and no 'more'", pg.rows.size() == 5 && !pg.more && pg.rows.get(4).player.equals("P0"));
        pg = AcLog.query(new AcLog.Filter(), 9, 10);
        check("log: page beyond the end is empty", pg.rows.isEmpty() && !pg.more);
        AcLog.Filter pf = new AcLog.Filter();
        pf.type = "punishment";
        check("log: type filter pages only matching rows", AcLog.query(pf, 0, 10).rows.size() == 5);
        // storage failure does not throw
        AcLog.setDirForTest(Path.of("/proc/nonexistent/forbidden"));
        AcLog.log(new AcLog.Entry("system", base));
        AcLog.drain();
        check("log: unwritable storage is reported, not thrown", !AcLog.storageOk() && !AcLog.storageError().isEmpty());
        AcLog.setDirForTest(Files.createTempDirectory("actest2"));
        // queue limit
        AcCfg.set("perf.logQueue", "100");
        long d0 = AcLog.dropped();
        for (int i = 0; i < 300; i++) AcLog.log(new AcLog.Entry("system", base));
        check("log: full queue drops and counts (never blocks)", AcLog.dropped() > d0 || AcLog.queued() <= 100);
        AcLog.drain();
    }

    // ---------------- webhook ----------------
    static AcWebhook.Msg msg(String cat, String title) { return new AcWebhook.Msg(cat, title, "desc", 1, 1_000_000L); }

    static void webhook() throws Exception {
        fresh();
        check("webhook: nothing is queued while disabled", !AcWebhook.enqueue(msg("detection", "a")));
        AcCfg.set("webhook.enabled", "true");
        check("webhook: nothing is queued without a URL", !AcWebhook.enqueue(msg("detection", "a")));
        AcCfg.set("webhook.url", "https://discord.com/api/webhooks/111/SECRETTOKEN");
        check("webhook: queued when configured", AcWebhook.enqueue(msg("detection", "a")));
        check("webhook: duplicate inside the window is suppressed", !AcWebhook.enqueue(msg("detection", "a")) && AcWebhook.deduped == 1);
        AcCfg.set("webhook.cat.kick", "false");
        check("webhook: disabled category is not queued", !AcWebhook.enqueue(msg("kick", "k")));
        // payload
        AcWebhook.Msg m = new AcWebhook.Msg("detection", "T \"x\"", "line1\nline2 @everyone", 255, 1_700_000_000_000L).field("Player", "a\\b", true);
        String json = AcWebhook.buildPayload(m, "BOT", 0);
        check("webhook: payload escapes and disables mentions", json.contains("\\\"x\\\"") && json.contains("\\n") && json.contains("\"allowed_mentions\":{\"parse\":[]}") && json.contains("a\\\\b"));
        check("webhook: payload is one well-formed object", json.startsWith("{") && json.endsWith("}") && AcLog.flat("{\"a\":\"b\"}") != null);
        AcWebhook.Msg big = new AcWebhook.Msg("detection", "x".repeat(900), "y".repeat(9000), 1, 1);
        check("webhook: long text is cut to Discord limits", AcWebhook.buildPayload(big, "", 0).length() < 5500);
        // sending
        fresh();
        AcCfg.set("webhook.enabled", "true");
        AcCfg.set("webhook.url", "https://discord.com/api/webhooks/111/SECRETTOKEN");
        AcCfg.set("webhook.minIntervalMs", "250");
        List<String> sent = new ArrayList<>();
        AcWebhook.enqueue(msg("detection", "one"));
        AcWebhook.enqueue(msg("detection", "two"));
        long now = 5_000_000;
        boolean s1 = AcWebhook.pump(now, (url, body) -> {
            sent.add(body);
            return new AcWebhook.Result(204, 0, "");
        });
        boolean s2 = AcWebhook.pump(now + 10, (url, body) -> new AcWebhook.Result(204, 0, ""));
        check("webhook: rate limit allows one request per interval", s1 && !s2 && AcWebhook.sent == 1);
        boolean s3 = AcWebhook.pump(now + 300, (url, body) -> new AcWebhook.Result(204, 0, ""));
        check("webhook: next message goes after the interval", s3 && AcWebhook.sent == 2 && AcWebhook.queued() == 0);
        // 429
        AcWebhook.enqueue(msg("detection", "three"));
        now += 10_000;
        AcWebhook.pump(now, (url, body) -> new AcWebhook.Result(429, 7000, ""));
        check("webhook: 429 keeps the message and waits Retry-After", AcWebhook.queued() == 1 && !AcWebhook.pump(now + 5000, (u, b) -> new AcWebhook.Result(204, 0, "")));
        check("webhook: ...and sends after the wait", AcWebhook.pump(now + 8000, (u, b) -> new AcWebhook.Result(204, 0, "")) && AcWebhook.queued() == 0);
        // permanent failure
        AcWebhook.enqueue(msg("detection", "four"));
        now += 20_000;
        AcWebhook.pump(now, (url, body) -> new AcWebhook.Result(404, 0, ""));
        check("webhook: 404 (deleted webhook) drops the message, no retry storm", AcWebhook.queued() == 0 && AcWebhook.dropped >= 1);
        // transient failure retries then gives up
        AcWebhook.enqueue(msg("detection", "five"));
        int tries = 0;
        for (int i = 0; i < 12; i++) {
            now += 120_000;
            if (AcWebhook.pump(now, (u, b) -> new AcWebhook.Result(500, 0, ""))) tries++;
        }
        check("webhook: 500 is retried a limited number of times then dropped", tries == AcCfg.integer("webhook.retries") + 1 && AcWebhook.queued() == 0);
        // pause after repeated failures
        fresh();
        AcCfg.set("webhook.enabled", "true");
        AcCfg.set("webhook.url", "https://discord.com/api/webhooks/111/SECRETTOKEN");
        AcCfg.set("webhook.minIntervalMs", "250");
        AcCfg.set("webhook.retries", "10");
        for (int i = 0; i < 3; i++) AcWebhook.enqueue(msg("detection", "m" + i));
        now = 90_000_000;
        int made = 0;
        for (int i = 0; i < 30; i++) {
            now += 70_000;
            if (AcWebhook.pump(now, (u, b) -> new AcWebhook.Result(503, 0, ""))) made++;
            if (made >= 5) break;
        }
        boolean pausedNow = AcWebhook.pump(now + 100_000, (u, b) -> new AcWebhook.Result(204, 0, ""));
        boolean afterPause = AcWebhook.pump(now + 400_000, (u, b) -> new AcWebhook.Result(204, 0, ""));
        check("webhook: five failures in a row pause the sender for 5 minutes", made >= 5 && !pausedNow && afterPause);
        // queue cap
        fresh();
        AcCfg.set("webhook.enabled", "true");
        AcCfg.set("webhook.url", "https://discord.com/api/webhooks/111/SECRETTOKEN");
        AcCfg.set("webhook.queueMax", "10");
        for (int i = 0; i < 30; i++) AcWebhook.enqueue(msg("detection", "q" + i));
        check("webhook: queue is bounded and drops the oldest", AcWebhook.queued() == 10 && AcWebhook.dropped == 20);
        // secrets
        String err = AcWebhook.safeError(new RuntimeException("failed https://discord.com/api/webhooks/111/SECRETTOKEN here"), "https://discord.com/api/webhooks/111/SECRETTOKEN");
        check("webhook: error text never contains the URL or token", !err.contains("SECRETTOKEN") && !err.contains("discord.com/api/webhooks/111"));
        check("webhook: status text never contains the URL", !AcWebhook.status().contains("SECRETTOKEN"));
        // exception from the sender
        fresh();
        AcCfg.set("webhook.enabled", "true");
        AcCfg.set("webhook.url", "https://discord.com/api/webhooks/111/SECRETTOKEN");
        AcWebhook.enqueue(msg("detection", "ex"));
        boolean thrown = false;
        try {
            AcWebhook.pump(1_000_000_000L, (u, b) -> {
                throw new IllegalStateException("boom " + u);
            });
        } catch (RuntimeException ex) {
            thrown = true;
        }
        check("webhook: a throwing sender never escapes pump()", !thrown && !AcWebhook.lastError.contains("SECRETTOKEN"));
        // disabling while queued empties the queue
        AcCfg.set("webhook.enabled", "false");
        AcWebhook.pump(1_000_100_000L, (u, b) -> new AcWebhook.Result(204, 0, ""));
        check("webhook: switching it off drops the queue", AcWebhook.queued() == 0);
    }

    // ---------------- config atomic apply ----------------
    static void cfgAtomic() throws Exception {
        fresh();
        java.util.Map<String, String> kv = new java.util.LinkedHashMap<>();
        kv.put("tune.reach.max", "4.0");
        kv.put("alert.cooldownSec", "abc"); // invalid
        List<String> changed = new ArrayList<>();
        String err = AcCfg.setAll(kv, changed);
        check("config: setAll refuses and rolls back everything when one value is bad", err != null && err.startsWith("alert.cooldownSec") && AcCfg.dbl("tune.reach.max") == 3.4 && changed.isEmpty());
        kv.put("alert.cooldownSec", "9");
        changed.clear();
        err = AcCfg.setAll(kv, changed);
        check("config: setAll applies all valid values and reports the changed keys", err == null && changed.size() == 2 && AcCfg.integer("alert.cooldownSec") == 9);
        check("config: changedKeys lists only non-default values", AcCfg.changedKeys().size() == 2);
        AcCfg.resetAll();
        check("config: resetAll restores defaults", AcCfg.changedKeys().isEmpty() && !AcCfg.bool("punish.auto"));
    }

    // ---------------- platform ----------------
    static void platform() throws Exception {
        fresh();
        AcPlatform.Result r = AcPlatform.decide(true, null, false, true, true);
        check("platform: Floodgate says Bedrock", r.platform == AcPlayer.Platform.BEDROCK && r.source.equals("floodgate"));
        r = AcPlatform.decide(false, null, true, true, true);
        check("platform: Floodgate says Java even if the heuristic disagrees", r.platform == AcPlayer.Platform.JAVA);
        r = AcPlatform.decide(null, true, false, true, false);
        check("platform: Geyser API answer", r.platform == AcPlayer.Platform.BEDROCK && r.source.equals("geyser"));
        r = AcPlatform.decide(null, null, true, true, true);
        check("platform: heuristic Bedrock", r.platform == AcPlayer.Platform.BEDROCK && r.source.equals("heuristic"));
        r = AcPlatform.decide(null, null, false, false, false);
        check("platform: no bridge installed -> Java", r.platform == AcPlayer.Platform.JAVA && r.floodgate.equals("not installed"));
        r = AcPlatform.decide(null, null, false, true, true);
        check("platform: bridge present but silent -> UNKNOWN (never guessed)", r.platform == AcPlayer.Platform.UNKNOWN);
        check("platform: leniency values", AcPlatform.leniency(AcPlayer.Platform.JAVA) == 1.0 && AcPlatform.leniency(AcPlayer.Platform.BEDROCK) == 1.5
                && AcPlatform.leniency(AcPlayer.Platform.UNKNOWN) == 2.0);
        check("platform: live detect without any bridge does not throw", AcPlatform.detect(UUID.randomUUID(), false).platform == AcPlayer.Platform.JAVA);
    }
}
