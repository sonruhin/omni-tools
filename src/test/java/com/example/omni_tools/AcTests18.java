package com.example.omni_tools;

import java.util.ArrayList;
import java.util.List;

/** Session 9 part 3: tower speed under Scaffold. Pure logic on synthetic data. */
public final class AcTests18 {
    static int pass, fail;
    static final List<String> FAILED = new ArrayList<>();

    static void check(String name, boolean ok) {
        if (ok) pass++;
        else { fail++; FAILED.add(name); }
        System.out.println((ok ? "PASS  " : "FAIL  ") + name);
    }

    static AcCtx ctx() { AcCtx c = new AcCtx(); c.ping = 50; c.tps = 20.0; return c; }

    static List<AcFinding> tower(int n, long stepMs, double stepY, boolean under, AcCtx c) {
        AcCfg.resetAll();
        AcWorld.State s = new AcWorld.State();
        List<AcFinding> out = new ArrayList<>();
        for (int i = 0; i < n; i++) out.addAll(AcWorld.onTower(s, 1000 + i * stepMs, under, 64 + i * stepY, c));
        return out;
    }

    static void run() {
        check("tower: a hand pillar (1 block per 500 ms) for 20 blocks -> nothing", tower(20, 500, 1.0, true, ctx()).isEmpty());
        List<AcFinding> f = tower(8, 250, 1.0, true, ctx());
        check("tower: 8 blocks in 2 s rising 7 -> one scaffold finding", f.size() == 1 && "scaffold".equals(f.get(0).check) && f.get(0).confidence <= 0.4);
        check("tower: flat bridging with many blocks never counts (no rise)", tower(20, 100, 0.0, true, ctx()).isEmpty());
        check("tower: blocks not under the feet never count", tower(20, 100, 1.0, false, ctx()).isEmpty());
        check("tower: falling while placing never counts", tower(20, 100, -1.0, true, ctx()).isEmpty());
        AcCtx g = ctx(); g.grace = true;
        check("tower: grace window never judges", tower(10, 200, 1.0, true, g).isEmpty());
        AcCtx lag = ctx(); lag.tps = 10.0;
        check("tower: a lagging server never judges", tower(10, 200, 1.0, true, lag).isEmpty());
        check("tower: 5 blocks in 2 s is below the limit of 6", tower(5, 400, 1.0, true, ctx()).isEmpty());
    }

    public static void main(String[] a) {
        run();
        System.out.println();
        System.out.println("RESULT: " + pass + " passed, " + fail + " failed");
        for (String f : FAILED) System.out.println("FAILED: " + f);
        if (fail > 0) System.exit(1);
    }
}
