package com.example.omni_tools;

import java.util.ArrayList;
import java.util.List;

/**
 * Session 7: inbound checks BadPackets, Packet Sequence Violations, Inventory Manipulation (drag order). Synthetic data: they prove the decision
 * logic only, not what a real client sends (button encoding of the drag, sequence numbers: ASSUMPTIONS, not verified in the game).
 */
public final class AcTests10 {
    static int pass, fail;
    static final List<String> FAILED = new ArrayList<>();

    static void check(String name, boolean ok) {
        if (ok) pass++;
        else { fail++; FAILED.add(name); }
        System.out.println((ok ? "PASS  " : "FAIL  ") + name);
    }

    static boolean has(List<AcFinding> l, String c) { return AcTests3.has(l, c); }

    static final int NONE = Integer.MIN_VALUE;

    static int drag(int stage, int type) { return stage | (type << 2); }

    static void bad() {
        AcNet.State s = new AcNet.State();
        AcCtx c = AcTests5.ctx();
        check("bad: normal input is silent", AcNet.bad(s, 1000, true, true, false, true, false, NONE, NONE, c).isEmpty());
        check("bad: forward + backward", has(AcNet.bad(s, 1100, true, true, true, false, false, NONE, NONE, c), "badpackets"));
        check("bad: left + right", has(AcNet.bad(s, 1200, true, false, false, true, true, NONE, NONE, c), "badpackets"));
        check("bad: hotbar slot 9", has(AcNet.bad(s, 1300, false, false, false, false, false, 9, NONE, c), "badpackets"));
        check("bad: hotbar slot -1", has(AcNet.bad(s, 1400, false, false, false, false, false, -1, NONE, c), "badpackets"));
        check("bad: hotbar slot 8 is fine", AcNet.bad(s, 1500, false, false, false, false, false, 8, NONE, c).isEmpty());
        check("bad: negative sequence", has(AcNet.bad(s, 1600, false, false, false, false, false, NONE, -3, c), "badpackets"));
        check("bad: sequence 0 is fine", AcNet.bad(s, 1700, false, false, false, false, false, NONE, 0, c).isEmpty());
        check("bad: a non-input packet never judges the keys", AcNet.bad(s, 1800, false, true, true, true, true, NONE, NONE, c).isEmpty());
        AcNet.State s2 = new AcNet.State();
        AcFinding first = AcNet.bad(s2, 1000, true, true, true, false, false, NONE, NONE, c).get(0);
        AcNet.bad(s2, 1100, true, true, true, false, false, NONE, NONE, c);
        AcFinding third = AcNet.bad(s2, 1200, true, true, true, false, false, NONE, NONE, c).get(0);
        check("bad: confidence is low at first and grows with repeats", first.confidence < third.confidence && first.confidence <= 0.4 && third.confidence >= 0.6);
        AcCtx g = AcTests5.ctx();
        g.grace = true;
        check("bad: grace window is silent", AcNet.bad(new AcNet.State(), 1000, true, true, true, false, false, NONE, NONE, g).isEmpty());
        // window: old events age out
        AcNet.State s3 = new AcNet.State();
        AcNet.bad(s3, 1000, true, true, true, false, false, NONE, NONE, c);
        AcNet.bad(s3, 2000, true, true, true, false, false, NONE, NONE, c);
        AcFinding late = AcNet.bad(s3, 60000, true, true, true, false, false, NONE, NONE, c).get(0);
        check("bad: events older than 10 s do not count", late.confidence <= 0.4);
    }

    static void sequence() {
        AcCtx c = AcTests5.ctx();
        AcNet.State s = new AcNet.State();
        List<AcFinding> all = new ArrayList<>();
        for (int i = 0; i < 20; i++) all.addAll(AcNet.sequence(s, 1000 + i * 100L, i, c));
        check("seq: rising numbers are silent", all.isEmpty());
        check("seq: repeating the same number is silent", AcNet.sequence(s, 5000, 19, c).isEmpty());
        check("seq: one step back is silent (reordered packet)", AcNet.sequence(s, 5100, 10, c).isEmpty());
        check("seq: second step back is silent", AcNet.sequence(s, 5200, 9, c).isEmpty());
        check("seq: third step back inside 30 s is reported", has(AcNet.sequence(s, 5300, 8, c), "packetseq"));
        check("seq: the counter was cleared after a report", AcNet.sequence(s, 5400, 7, c).isEmpty());
        AcNet.State s2 = new AcNet.State();
        AcNet.sequence(s2, 1000, 50, c);
        AcNet.sequence(s2, 2000, 40, c);
        AcNet.sequence(s2, 3000, 40, c);
        check("seq: steps back more than 30 s apart do not add up", AcNet.sequence(s2, 100000, 40, c).isEmpty());
        check("seq: negative numbers are left to BadPackets", AcNet.sequence(new AcNet.State(), 1000, -1, c).isEmpty());
        check("seq: the first packet is never judged", AcNet.sequence(new AcNet.State(), 1000, 0, c).isEmpty());
        AcNet.State r = new AcNet.State();
        AcNet.sequence(r, 1000, 100, c);
        r.reset();
        check("seq: reset forgets the last number", AcNet.sequence(r, 1100, 1, c).isEmpty() && AcNet.sequence(r, 1200, 0, c).isEmpty());
        AcCtx g = AcTests5.ctx();
        g.grace = true;
        AcNet.State gs = new AcNet.State();
        AcNet.sequence(gs, 1000, 100, g);
        List<AcFinding> gg = new ArrayList<>();
        for (int i = 0; i < 6; i++) gg.addAll(AcNet.sequence(gs, 2000 + i * 100L, i, g));
        check("seq: grace window is silent", gg.isEmpty());
    }

    static void dragOrder() {
        AcCtx c = AcTests5.ctx();
        AcNet.State s = new AcNet.State();
        List<AcFinding> all = new ArrayList<>();
        long t = 1000;
        for (int round = 0; round < 5; round++) {
            all.addAll(AcNet.drag(s, t += 50, AcNet.QUICK_CRAFT, drag(0, 0), c));
            for (int k = 0; k < 4; k++) all.addAll(AcNet.drag(s, t += 50, AcNet.QUICK_CRAFT, drag(1, 0), c));
            all.addAll(AcNet.drag(s, t += 50, AcNet.QUICK_CRAFT, drag(2, 0), c));
        }
        check("drag: a normal drag (start, slots, end) is silent", all.isEmpty());
        AcNet.State s2 = new AcNet.State();
        all.clear();
        for (int i = 0; i < 3; i++) all.addAll(AcNet.drag(s2, 1000 + i * 100L, AcNet.QUICK_CRAFT, drag(1, 0), c));
        check("drag: three 'add slot' without a start are reported", has(all, "invmanip"));
        AcNet.State s3 = new AcNet.State();
        all.clear();
        for (int i = 0; i < 2; i++) all.addAll(AcNet.drag(s3, 1000 + i * 100L, AcNet.QUICK_CRAFT, drag(2, 1), c));
        check("drag: two violations are still below the limit", all.isEmpty());
        AcNet.State s4 = new AcNet.State();
        AcNet.drag(s4, 1000, AcNet.QUICK_CRAFT, drag(0, 1), c);
        all.clear();
        for (int i = 0; i < 3; i++) all.addAll(AcNet.drag(s4, 1100 + i * 100L, AcNet.QUICK_CRAFT, drag(1, 2), c));
        check("drag: a drag type that changes in the middle is reported", has(all, "invmanip"));
        AcNet.State s5 = new AcNet.State();
        all.clear();
        for (int i = 0; i < 4; i++) {
            AcNet.drag(s5, 1000 + i * 400L, AcNet.QUICK_CRAFT, drag(0, 0), c);
            AcNet.drag(s5, 1100 + i * 400L, AcNet.PICKUP, 0, c); // another action ends the drag
            all.addAll(AcNet.drag(s5, 1200 + i * 400L, AcNet.QUICK_CRAFT, drag(1, 0), c));
        }
        check("drag: another click action ends the drag, so a later 'add slot' is a violation", has(all, "invmanip"));
        AcNet.State s6 = new AcNet.State();
        all.clear();
        for (int i = 0; i < 6; i++) {
            all.addAll(AcNet.drag(s6, 1000 + i * 100L, AcNet.QUICK_CRAFT, drag(0, 0), c));
        }
        check("drag: repeated starts (dropped drags) are silent", all.isEmpty());
        AcNet.State s7 = new AcNet.State();
        all.clear();
        for (int i = 0; i < 3; i++) all.addAll(AcNet.drag(s7, 1000 + i * 100L, AcNet.QUICK_CRAFT, 3, c));
        check("drag: stage 3 does not exist", has(all, "invmanip"));
        AcNet.State s8 = new AcNet.State();
        check("drag: unknown action (-1) neither judges nor resets", AcNet.drag(s8, 1000, -1, 0, c).isEmpty());
        AcCtx g = AcTests5.ctx();
        g.grace = true;
        all.clear();
        for (int i = 0; i < 5; i++) all.addAll(AcNet.drag(new AcNet.State(), 1000 + i * 100L, AcNet.QUICK_CRAFT, drag(1, 0), g));
        check("drag: grace window is silent", all.isEmpty());
        AcNet.State s9 = new AcNet.State();
        AcNet.drag(s9, 1000, AcNet.QUICK_CRAFT, drag(1, 0), c);
        AcNet.drag(s9, 1100, AcNet.QUICK_CRAFT, drag(1, 0), c);
        AcNet.drag(s9, 40000, AcNet.QUICK_CRAFT, drag(1, 0), c);
        check("drag: violations 30 s apart do not add up", AcNet.drag(s9, 80000, AcNet.QUICK_CRAFT, drag(1, 0), c).isEmpty());
    }


    static void timing() {
        AcCtx c = AcTests5.ctx();
        AcNet.State s = new AcNet.State();
        List<AcFinding> all = new ArrayList<>();
        for (int i = 0; i < 14; i++) all.addAll(AcNet.useTiming(s, 1000 + i * 70L, c));
        check("timing: 14 uses in a second is silent (limit 16)", all.isEmpty());
        AcNet.State s2 = new AcNet.State();
        all.clear();
        for (int i = 0; i < 40; i++) all.addAll(AcNet.useTiming(s2, 1000 + i * 10L, c));
        check("timing: 40 uses in 0.4 s is reported", has(all, "invtiming"));
        AcNet.State s3 = new AcNet.State();
        all.clear();
        for (int i = 0; i < 40; i++) all.addAll(AcNet.useTiming(s3, 1000 + i * 100L, c));
        check("timing: 10 per second over a long time is silent", all.isEmpty());
        AcCtx g = AcTests5.ctx();
        g.grace = true;
        all.clear();
        for (int i = 0; i < 40; i++) all.addAll(AcNet.useTiming(new AcNet.State(), 1000 + i * 10L, g));
        check("timing: grace window is silent", all.isEmpty());
    }

    static void stack() {
        AcCtx c = AcTests5.ctx();
        AcNet.State s = new AcNet.State();
        check("stack: no oversize is silent", AcNet.stack(s, 1000, 0, c).isEmpty());
        check("stack: one hit is below the limit", AcNet.stack(s, 2000, 5, c).isEmpty());
        check("stack: second hit inside 60 s is reported", has(AcNet.stack(s, 3000, 5, c), "invstack"));
        check("stack: counter cleared after a report", AcNet.stack(s, 4000, 5, c).isEmpty());
        AcNet.State s2 = new AcNet.State();
        AcNet.stack(s2, 1000, 3, c);
        check("stack: hits more than 60 s apart do not add up", AcNet.stack(s2, 100000, 3, c).isEmpty());
        AcCtx g = AcTests5.ctx();
        g.grace = true;
        AcNet.State s3 = new AcNet.State();
        AcNet.stack(s3, 1000, 3, g);
        check("stack: grace window is silent", AcNet.stack(s3, 1100, 3, g).isEmpty());
    }

    static void container() {
        AcCtx c = AcTests5.ctx();
        AcNet.State s = new AcNet.State();
        List<AcFinding> all = new ArrayList<>();
        for (int i = 0; i < 10; i++) all.addAll(AcNet.container(s, 1000 + i * 100L, 3, 3, 10 + i * 0.1, 64, 10, c));
        check("container: staying near the container is silent", all.isEmpty());
        AcNet.State s2 = new AcNet.State();
        AcNet.container(s2, 1000, 5, 5, 0, 64, 0, c);
        all.clear();
        for (int i = 0; i < 3; i++) all.addAll(AcNet.container(s2, 1100 + i * 100L, 5, 5, 20, 64, 0, c));
        check("container: three clicks from 20 blocks away are reported", has(all, "invcontainer"));
        AcNet.State s3 = new AcNet.State();
        AcNet.container(s3, 1000, 5, 5, 0, 64, 0, c);
        all.clear();
        for (int i = 0; i < 2; i++) all.addAll(AcNet.container(s3, 1100 + i * 100L, 5, 5, 20, 64, 0, c));
        check("container: two far clicks are below the limit", all.isEmpty());
        AcNet.State s4 = new AcNet.State();
        all.clear();
        for (int i = 0; i < 6; i++) all.addAll(AcNet.container(s4, 1000 + i * 100L, 0, 0, i * 10.0, 64, 0, c));
        check("container: the own window (id 0) is never judged", all.isEmpty());
        AcNet.State s5 = new AcNet.State();
        AcNet.container(s5, 1000, 5, 5, 0, 64, 0, c);
        all.clear();
        for (int i = 0; i < 5; i++) all.addAll(AcNet.container(s5, 1100 + i * 100L, 4, 5, 50, 64, 0, c));
        check("container: clicks on another window id are left to invimpossible", all.isEmpty());
        AcNet.State s6 = new AcNet.State();
        AcNet.container(s6, 1000, 5, 5, 0, 64, 0, c);
        AcNet.container(s6, 1100, 0, 0, 50, 64, 0, c); // window closed
        all.clear();
        for (int i = 0; i < 4; i++) all.addAll(AcNet.container(s6, 1200 + i * 100L, 6, 6, 50 + i * 0.1, 64, 0, c));
        check("container: a new window remembers its own opening position", all.isEmpty());
        AcCtx g = AcTests5.ctx();
        g.grace = true;
        AcNet.State s7 = new AcNet.State();
        AcNet.container(s7, 1000, 5, 5, 0, 64, 0, g);
        all.clear();
        for (int i = 0; i < 4; i++) all.addAll(AcNet.container(s7, 1100 + i * 100L, 5, 5, 30, 64, 0, g));
        check("container: grace window (teleport) is silent", all.isEmpty());
    }


    static void session7Extras() {
        // webhook minimum VL per category
        check("webhook: default minimum VL is 0 (every detection)", AcWebhook.vlAllowed(AcCheck.Cat.COMBAT, 0.5));
        check("webhook: setting exists for every category", AcCfg.def("webhook.minVl.combat") != null && AcCfg.def("webhook.minVl.visual") != null);
        AcCfg.set("webhook.minVl.combat", "10");
        check("webhook: below the minimum is not sent", !AcWebhook.vlAllowed(AcCheck.Cat.COMBAT, 9.9));
        check("webhook: at the minimum is sent", AcWebhook.vlAllowed(AcCheck.Cat.COMBAT, 10));
        check("webhook: other categories are not affected", AcWebhook.vlAllowed(AcCheck.Cat.MOVEMENT, 0.1));
        check("webhook: unknown category is sent", AcWebhook.vlAllowed(null, 0));
        check("webhook: negative value rejected", AcCfg.set("webhook.minVl.combat", "-1") != null);
        AcCfg.reset("webhook.minVl.combat");
        check("webhook: reset returns to 0", AcWebhook.vlAllowed(AcCheck.Cat.COMBAT, 0));
        // alert filter text encoding (the file itself is plain Gson work: not testable with the stubs)
        java.util.Set<AcCheck.Cat> m = java.util.EnumSet.of(AcCheck.Cat.COMBAT, AcCheck.Cat.WORLD);
        String enc = AcAlertPref.encodeMuted(m);
        check("filters: encode", enc.equals("COMBAT,WORLD"));
        check("filters: decode round trip", AcAlertPref.decodeMuted(enc).equals(m));
        check("filters: decode skips unknown names and case", AcAlertPref.decodeMuted("combat, Nonsense ,visual").equals(java.util.EnumSet.of(AcCheck.Cat.COMBAT, AcCheck.Cat.VISUAL)));
        check("filters: decode of empty / null", AcAlertPref.decodeMuted("").isEmpty() && AcAlertPref.decodeMuted(null).isEmpty());
        check("filters: encode of empty", AcAlertPref.encodeMuted(java.util.EnumSet.noneOf(AcCheck.Cat.class)).isEmpty());
        check("filters: load without a file keeps memory untouched", loadMissing());
    }

    static boolean loadMissing() {
        java.util.UUID id = java.util.UUID.randomUUID();
        AcAlertPref.setMinVl(id, 7);
        AcAlertPref.FILE = java.nio.file.Path.of("definitely", "missing", "alertprefs.json");
        AcAlertPref.load();
        boolean ok = AcAlertPref.minVl(id) == 7;
        AcAlertPref.clear(id);
        return ok;
    }


    static void logExport() throws Exception {
        check("export: plain cell unchanged", AcLog.csvCell("abc").equals("abc"));
        check("export: comma gets quotes", AcLog.csvCell("a,b").equals("\"a,b\""));
        check("export: quote is doubled", AcLog.csvCell("a\"b").equals("\"a\"\"b\""));
        check("export: line breaks flattened", !AcLog.csvCell("a\nb\r\nc").contains("\n") && !AcLog.csvCell("a\nb").contains("\r"));
        check("export: formula start is made harmless", AcLog.csvCell("=1+1").startsWith("'") && AcLog.csvCell("@x").startsWith("'") && AcLog.csvCell("-5").startsWith("'") && AcLog.csvCell("+1").startsWith("'"));
        check("export: null cell is empty", AcLog.csvCell(null).isEmpty());
        java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("acexport");
        AcLog.setDirForTest(dir);
        try {
            java.nio.file.Path day1 = dir.resolve("ac-2026-11-04.jsonl");
            java.nio.file.Path day2 = dir.resolve("ac-2026-11-05.jsonl");
            StringBuilder a = new StringBuilder(), b = new StringBuilder();
            for (int i = 0; i < 5; i++) {
                AcLog.Entry e = new AcLog.Entry("detection", 1000L + i);
                e.player = "Alex";
                e.check = "noslow";
                e.category = "movement";
                e.vl = 3 + i;
                e.info = i == 0 ? "=SUM(1,2)" : "row " + i;
                a.append(AcLog.format(e)).append('\n');
            }
            for (int i = 0; i < 4; i++) {
                AcLog.Entry e = new AcLog.Entry(i % 2 == 0 ? "alert" : "detection", 100000L + i);
                e.player = "Bob";
                e.check = "bhop";
                e.category = "movement";
                e.vl = 10 + i;
                e.info = "later \"" + i + "\"";
                b.append(AcLog.format(e)).append('\n');
            }
            java.nio.file.Files.writeString(day1, a.toString());
            java.nio.file.Files.writeString(day2, b.toString());
            AcLog.Export all = AcLog.export(new AcLog.Filter(), true, 100);
            check("export: all 9 rows written", all.file != null && all.rows == 9 && !all.truncated);
            java.util.List<String> lines = java.nio.file.Files.readAllLines(all.file);
            check("export: header + 9 rows", lines.size() == 10 && lines.get(0).endsWith(AcLog.CSV_HEADER));
            check("export: newest first", lines.get(1).contains("Bob") && lines.get(9).contains("Alex"));
            check("export: file name is built by the server", all.file.getFileName().toString().matches("ac-export-\\d{8}-\\d{6}(-\\d+)?\\.csv"));
            check("export: formula text is quoted and harmless", java.nio.file.Files.readString(all.file).contains("'=SUM"));
            AcLog.Filter f = new AcLog.Filter();
            f.player = "alex";
            AcLog.Export onlyAlex = AcLog.export(f, false, 100);
            check("export: filter applies (JSONL)", onlyAlex.rows == 5 && onlyAlex.file.getFileName().toString().endsWith(".jsonl") && java.nio.file.Files.readAllLines(onlyAlex.file).size() == 5);
            AcLog.Export lim = AcLog.export(new AcLog.Filter(), true, 3);
            check("export: row limit keeps the newest and says so", lim.rows == 3 && lim.truncated && java.nio.file.Files.readString(lim.file).contains("Bob") && !java.nio.file.Files.readString(lim.file).contains("Alex"));
            AcLog.Filter none = new AcLog.Filter();
            none.player = "nobody";
            AcLog.Export empty = AcLog.export(none, true, 100);
            check("export: no match writes no file and no error", empty.file == null && empty.rows == 0 && empty.error.isEmpty());
            AcLog.Export again = AcLog.export(new AcLog.Filter(), true, 100);
            check("export: a second export never overwrites the first", !again.file.equals(all.file) && java.nio.file.Files.exists(all.file));
            check("export: export folder is not read as a log", AcLog.files().size() == 2);
        } finally {
            AcLog.setDirForTest(null);
        }
    }

    static void registry() {
        for (String id : new String[] { "badpackets", "packetseq", "invmanip", "invtiming", "invstack", "invcontainer" }) {
            AcCheck ck = AcCheck.get(id);
            check("registry: " + id + " is no longer PLANNED", ck != null && ck.impl != AcCheck.Impl.PLANNED);
        }
        check("registry: tune.packetseq.minBack exists", AcCfg.def("tune.packetseq.minBack") != null);
        check("registry: tune.invmanip.minViolations exists", AcCfg.def("tune.invmanip.minViolations") != null);
    }

    public static void main(String[] args) {
        bad();
        sequence();
        dragOrder();
        timing();
        stack();
        container();
        session7Extras();
        try {
            logExport();
        } catch (Exception ex) {
            check("export: threw " + ex, false);
        }
        registry();
        System.out.println();
        System.out.println("RESULT: " + pass + " passed, " + fail + " failed");
        if (fail > 0) {
            for (String x : FAILED) System.out.println("  FAILED: " + x);
            System.exit(1);
        }
    }
}
