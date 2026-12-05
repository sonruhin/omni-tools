package com.example.omni_tools;

import java.util.ArrayList;
import java.util.List;

/** Session 9 part 5: offhand swap and chat flood (packetrate). Pure logic on synthetic data. */
public final class AcTests20 {
    static int pass, fail;
    static final List<String> FAILED = new ArrayList<>();

    static void check(String name, boolean ok) {
        if (ok) pass++;
        else { fail++; FAILED.add(name); }
        System.out.println((ok ? "PASS  " : "FAIL  ") + name);
    }

    static AcCtx ctx() { AcCtx c = new AcCtx(); c.ping = 50; c.tps = 20.0; return c; }

    static List<AcFinding> burst(int kind, int n, long stepMs, AcCtx c) {
        AcCfg.resetAll();
        AcNet.State s = new AcNet.State();
        List<AcFinding> out = new ArrayList<>();
        for (int i = 0; i < n; i++) out.addAll(AcNet.burst(s, 1000 + i * stepMs, kind, c));
        return out;
    }

    static void run() {
        check("burst: 5 swaps per second for a minute -> nothing", burst(1, 300, 200, ctx()).isEmpty());
        List<AcFinding> f = burst(1, 200, 5, ctx());
        check("burst: 200 swaps per second -> packetrate finding", !f.isEmpty() && "packetrate".equals(f.get(0).check) && f.get(0).confidence <= 0.5);
        check("burst: 1 chat message per second -> nothing", burst(2, 60, 1000, ctx()).isEmpty());
        List<AcFinding> ch = burst(2, 60, 100, ctx());
        check("burst: 10 chat messages per second -> packetrate finding", !ch.isEmpty() && "packetrate".equals(ch.get(0).check) && ch.get(0).confidence <= 0.3);
        check("burst: 20 chat messages in 5 s is below the limit of 25", burst(2, 20, 250, ctx()).isEmpty());
        AcCtx g = ctx(); g.grace = true;
        check("burst: grace window never judges", burst(1, 200, 5, g).isEmpty());
        AcCtx lag = ctx(); lag.tps = 10.0;
        check("burst: a lagging server never judges", burst(2, 60, 50, lag).isEmpty());
        check("burst: unknown kind -> nothing", burst(9, 100, 1, ctx()).isEmpty());
    }

    public static void main(String[] a) {
        run();
        System.out.println();
        System.out.println("RESULT: " + pass + " passed, " + fail + " failed");
        for (String f : FAILED) System.out.println("FAILED: " + f);
        if (fail > 0) System.exit(1);
    }
}
