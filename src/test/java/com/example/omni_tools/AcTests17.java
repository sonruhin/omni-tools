package com.example.omni_tools;

import java.util.ArrayList;
import java.util.List;

/** Session 9 part 3: sustained reach margin. Pure logic on synthetic data. */
public final class AcTests17 {
    static int pass, fail;
    static final List<String> FAILED = new ArrayList<>();

    static void check(String name, boolean ok) {
        if (ok) pass++;
        else { fail++; FAILED.add(name); }
        System.out.println((ok ? "PASS  " : "FAIL  ") + name);
    }

    static AcCtx ctx(int ping) { AcCtx c = new AcCtx(); c.ping = ping; c.tps = 20.0; return c; }

    static List<AcFinding> hits(double[] dists, int ping) {
        AcCfg.resetAll();
        AcCombat.State s = new AcCombat.State();
        AcCtx c = ctx(ping);
        List<AcFinding> out = new ArrayList<>();
        for (int i = 0; i < dists.length; i++) AcCombat.sustainedReach(s, 1000 + i * 500L, dists[i], c.pingAllowance(0.004, 1.2), c, out);
        return out;
    }

    static double[] fill(int n, double v) { double[] a = new double[n]; java.util.Arrays.fill(a, v); return a; }

    static void reach() {
        check("sustained: 30 hits at 2.6 blocks -> nothing", hits(fill(30, 2.6), 50).isEmpty());
        check("sustained: 30 hits at 3.2 blocks (inside vanilla + margin) -> nothing", hits(fill(30, 3.2), 50).isEmpty());
        List<AcFinding> f = hits(fill(12, 3.7), 50);
        check("sustained: 10 hits at 3.7 blocks -> one reach finding", f.size() == 1 && "reach".equals(f.get(0).check) && f.get(0).confidence <= 0.4);
        double[] mix = new double[20];
        for (int i = 0; i < 20; i++) mix[i] = i % 2 == 0 ? 3.7 : 2.5;
        check("sustained: half far, half near (10 of 20) -> finding", hits(mix, 50).size() == 1);
        double[] few = new double[20];
        for (int i = 0; i < 20; i++) few[i] = i % 4 == 0 ? 3.7 : 2.5;
        check("sustained: 5 far of 20 -> nothing", hits(few, 50).isEmpty());
        check("sustained: a high ping widens the threshold (3.7 at 250 ms ping)", hits(fill(30, 3.7), 250).isEmpty());
        check("sustained: fewer than 10 hits -> nothing", hits(fill(9, 3.9), 50).isEmpty());
        AcCfg.resetAll();
        AcCombat.State s = new AcCombat.State();
        AcCtx c = ctx(50);
        List<AcFinding> o = new ArrayList<>();
        for (int i = 0; i < 12; i++) AcCombat.sustainedReach(s, 1000 + i * 100000L, 3.9, 0.2, c, o);
        check("sustained: hits spread over minutes never add up", o.isEmpty());
    }

    public static void main(String[] a) {
        reach();
        System.out.println();
        System.out.println("RESULT: " + pass + " passed, " + fail + " failed");
        for (String f : FAILED) System.out.println("FAILED: " + f);
        if (fail > 0) System.exit(1);
    }
}
