package com.example.omni_tools;

import java.util.ArrayList;
import java.util.List;

/** Session 9: movement stall (frozen client) inside Timer. Pure logic on synthetic data. */
public final class AcTests15 {
    static int pass, fail;
    static final List<String> FAILED = new ArrayList<>();

    static void check(String name, boolean ok) {
        if (ok) pass++;
        else { fail++; FAILED.add(name); }
        System.out.println((ok ? "PASS  " : "FAIL  ") + name);
    }

    static AcCtx ctx() { AcCtx c = new AcCtx(); c.ping = 50; c.tps = 20.0; return c; }

    static void stall() {
        AcCfg.resetAll();
        AcNet.State s = new AcNet.State();
        AcCtx c = ctx();
        long t = 10000;
        AcNet.stall(s, t, true, false, c);
        check("stall: actions right after movement -> nothing", AcNet.stall(s, t + 100, false, false, c).isEmpty());
        // normal play: movement every second, actions in between
        List<AcFinding> all = new ArrayList<>();
        for (int i = 1; i <= 30; i++) {
            all.addAll(AcNet.stall(s, t + i * 1000L, true, false, c));
            for (int k = 1; k <= 5; k++) all.addAll(AcNet.stall(s, t + i * 1000L + k * 150L, false, false, c));
        }
        check("stall: movement every second with actions -> nothing", all.isEmpty());
        // freeze: no movement for 4 s, actions keep coming
        long f0 = t + 40000;
        AcNet.stall(s, f0, true, false, c);
        List<AcFinding> fz = new ArrayList<>();
        for (int k = 1; k <= 12; k++) fz.addAll(AcNet.stall(s, f0 + k * 400L, false, false, c));
        check("stall: 4 s without movement but 12 actions -> one timer finding", fz.size() == 1 && "timer".equals(fz.get(0).check));
        check("stall: low confidence", !fz.isEmpty() && fz.get(0).confidence <= 0.4);
        check("stall: needs a new stall for the next finding", AcNet.stall(s, f0 + 5000, false, false, c).isEmpty());
    }

    static void quiet() {
        AcCfg.resetAll();
        AcCtx c = ctx();
        AcNet.State s = new AcNet.State();
        AcNet.stall(s, 1000, true, false, c);
        check("stall: only 2 actions in a long gap -> nothing", AcNet.stall(s, 5000, false, false, c).isEmpty() && AcNet.stall(s, 5100, false, false, c).isEmpty());
        s = new AcNet.State();
        AcNet.stall(s, 1000, true, false, c);
        List<AcFinding> l = new ArrayList<>();
        for (int k = 0; k < 6; k++) l.addAll(AcNet.stall(s, 6000 + k * 100L, false, true, c)); // dead / sleeping: not judged
        check("stall: dead or sleeping player is never judged", l.isEmpty());
        s = new AcNet.State();
        AcCtx lag = ctx(); lag.tps = 12.0;
        AcNet.stall(s, 1000, true, false, lag);
        for (int k = 0; k < 6; k++) l.addAll(AcNet.stall(s, 6000 + k * 100L, false, false, lag));
        check("stall: a lagging server never judges", l.isEmpty());
        s = new AcNet.State();
        AcCtx g = ctx(); g.grace = true;
        AcNet.stall(s, 1000, true, false, g);
        for (int k = 0; k < 6; k++) l.addAll(AcNet.stall(s, 6000 + k * 100L, false, false, g));
        check("stall: grace window never judges", l.isEmpty());
        s = new AcNet.State();
        AcCtx hp = ctx(); hp.ping = 1500;
        AcNet.stall(s, 1000, true, false, hp);
        for (int k = 0; k < 6; k++) l.addAll(AcNet.stall(s, 4000 + k * 100L, false, false, hp));
        check("stall: a high ping widens the limit (3 s gap at 1500 ms ping)", l.isEmpty());
        s = new AcNet.State();
        AcNet.stall(s, 0, false, false, c);
        check("stall: first packet seen is never judged", AcNet.stall(s, 100000, false, false, c).isEmpty());
        s.reset();
        check("stall: reset clears the memory", AcNet.stall(s, 200000, false, false, c).isEmpty());
    }

    public static void main(String[] a) {
        stall();
        quiet();
        System.out.println();
        System.out.println("RESULT: " + pass + " passed, " + fail + " failed");
        for (String f : FAILED) System.out.println("FAILED: " + f);
        if (fail > 0) System.exit(1);
    }
}
