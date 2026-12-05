package com.example.omni_tools;

/** Build 27 pure-logic tests (run: java -cp out com.example.omni_tools.Build27Tests). */
public class Build27Tests {
    static int fails;

    static void eq(String n, Object a, Object b) {
        boolean ok = String.valueOf(a).equals(String.valueOf(b));
        if (!ok) fails++;
        System.out.println((ok ? "PASS " : "FAIL ") + n + (ok ? "" : "  got " + a + " expected " + b));
    }

    public static void main(String[] args) {
        long hour = 3_600_000L;
        // key timer: nothing before the interval, one key at the interval, never two at once
        eq("kt before", KeyLogic.advance(0, 30_000, hour)[1], 0);
        eq("kt exact", KeyLogic.advance(hour - 5_000, 5_000, hour)[1], 1);
        eq("kt exact leftover", KeyLogic.advance(hour - 5_000, 5_000, hour)[0], 0);
        eq("kt lag spike is capped", KeyLogic.advance(0, 10 * hour, hour)[0], 60_000);
        eq("kt zero interval", KeyLogic.advance(5, 5, 0)[1], 0);
        eq("kt remaining", KeyLogic.remainingMs(hour - 90_000, hour), 90_000);
        eq("clock m:ss", KeyLogic.clock(65_000), "1:05");
        eq("clock h:mm:ss", KeyLogic.clock(hour + 65_000), "1:01:05");
        eq("clock rounds up", KeyLogic.clock(1), "0:01");
        // clear warnings: once per round
        long w = Long.MAX_VALUE;
        eq("cw 31", ClearLogic.dueWarning(31, w), 0);
        eq("cw 30", ClearLogic.dueWarning(30, w), 30);
        w = 30;
        eq("cw 30 again (late beat) -> nothing", ClearLogic.dueWarning(30, w), 0);
        eq("cw 29 nothing", ClearLogic.dueWarning(29, w), 0);
        eq("cw 10", ClearLogic.dueWarning(10, w), 10);
        w = 10;
        eq("cw 10 twice -> nothing", ClearLogic.dueWarning(10, w), 0);
        eq("cw 5", ClearLogic.dueWarning(5, w), 5);
        eq("cw skipped 30 and 10 says 10 once", ClearLogic.dueWarning(9, Long.MAX_VALUE), 10);
        // Hunter Pro rules
        eq("elo equal teams", Math.round(HProLogic.expected(1000, 1000) * 100), 50);
        eq("elo stronger side", HProLogic.expected(1400, 1000) > 0.9, true);
        eq("elo win equal, score 0.5", HProLogic.delta(true, 1000, 1000, 0.5, 32, true), 16);
        eq("elo win vs stronger is worth more", HProLogic.delta(true, 1000, 1400, 0.5, 32, true) > 16, true);
        eq("elo win min 1", HProLogic.delta(true, 2000, 1000, 0.0, 32, true), 1);
        eq("elo loss equal, score 0.5", HProLogic.delta(false, 1000, 1000, 0.5, 32, true), -16);
        eq("elo loss off", HProLogic.delta(false, 1000, 1000, 0.5, 32, false), 0);
        eq("elo better score loses less", HProLogic.delta(false, 1000, 1000, 1.0, 32, true) > HProLogic.delta(false, 1000, 1000, 0.0, 32, true), true);
        eq("elo never below 0", HProLogic.apply(5, -16), 0);
        eq("score all damage", HProLogic.score(10, 10, 0, 0, 50, 50), 0.5);
        eq("score all", HProLogic.score(10, 10, 2, 2, 50, 50), 1.0);
        eq("score weights 0", HProLogic.score(5, 10, 1, 4, 0, 0), 0.5);
        eq("pick empty", HProLogic.pick(java.util.List.of(), new java.util.Random(1)), -1);
        int[] cnt = new int[2];
        java.util.Random rr = new java.util.Random(7);
        for (int i = 0; i < 4000; i++) cnt[HProLogic.pick(java.util.List.of(1, 3), rr)]++;
        eq("pick weights ~1:3", cnt[1] > cnt[0] * 2 && cnt[1] < cnt[0] * 4, true);
        eq("clock", HProLogic.clock(900), "15:00");
        eq("time winner alive", HProLogic.timeWinner(3, 2, 0, 50), 0);
        eq("time winner damage", HProLogic.timeWinner(2, 2, 10, 50), 1);
        eq("time winner draw", HProLogic.timeWinner(2, 2, 10, 10), -1);
        eq("rank", HProLogic.rankOf(1100, java.util.List.of(1300, 1100, 900)), 2);
        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
