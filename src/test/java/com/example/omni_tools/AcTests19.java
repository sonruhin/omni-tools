package com.example.omni_tools;

import java.util.ArrayList;
import java.util.List;

/** Session 9 part 4: vehicle movement. Pure logic on synthetic data. */
public final class AcTests19 {
    static int pass, fail;
    static final List<String> FAILED = new ArrayList<>();

    static void check(String name, boolean ok) {
        if (ok) pass++;
        else { fail++; FAILED.add(name); }
        System.out.println((ok ? "PASS  " : "FAIL  ") + name);
    }

    static AcCtx ctx() { AcCtx c = new AcCtx(); c.ping = 50; c.tps = 20.0; return c; }

    static List<AcFinding> drive(int n, double stepX, double stepY, AcCtx c) {
        AcCfg.resetAll();
        AcNet.State s = new AcNet.State();
        List<AcFinding> out = new ArrayList<>();
        for (int i = 0; i <= n; i++) out.addAll(AcNet.vehicle(s, 1000 + i * 50L, 100 + i * stepX, 64 + i * stepY, 100, c));
        return out;
    }

    static void run() {
        check("vehicle: blue ice boat 3.6 blocks per packet for 100 packets -> nothing", drive(100, 3.6, 0, ctx()).isEmpty());
        List<AcFinding> f = drive(10, 6.0, 0, ctx());
        check("vehicle: 6 blocks per packet -> one speed finding", f.size() >= 1 && "speed".equals(f.get(0).check) && f.get(0).confidence <= 0.5);
        List<AcFinding> r = drive(10, 0.2, 1.5, ctx());
        check("vehicle: rising 1.5 blocks per packet -> vertical finding", r.size() >= 1 && "vertical".equals(r.get(0).check));
        check("vehicle: falling fast never counts", drive(40, 0.2, -3.0, ctx()).isEmpty());
        check("vehicle: 3 fast packets are below the limit of 5", drive(3, 6.0, 0, ctx()).isEmpty());
        check("vehicle: one teleport-sized jump never counts", drive(1, 50.0, 0, ctx()).isEmpty());
        check("vehicle: constant 20-block steps (teleport size) never count", drive(20, 20.0, 0, ctx()).isEmpty());
        AcCtx g = ctx(); g.grace = true;
        check("vehicle: grace window never judges", drive(30, 6.0, 0, g).isEmpty());
        AcCfg.resetAll();
        AcNet.State s = new AcNet.State();
        check("vehicle: NaN is ignored", AcNet.vehicle(s, 1, Double.NaN, 1, 1, ctx()).isEmpty());
    }

    public static void main(String[] a) {
        run();
        System.out.println();
        System.out.println("RESULT: " + pass + " passed, " + fail + " failed");
        for (String f : FAILED) System.out.println("FAILED: " + f);
        if (fail > 0) System.exit(1);
    }
}
