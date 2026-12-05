package com.example.omni_tools;

import java.util.ArrayList;
import java.util.List;

/** Session 9 part 2: fake hops (criticals via packets) and backward sprint (badpackets). Pure logic on synthetic data. */
public final class AcTests16 {
    static int pass, fail;
    static final List<String> FAILED = new ArrayList<>();

    static void check(String name, boolean ok) {
        if (ok) pass++;
        else { fail++; FAILED.add(name); }
        System.out.println((ok ? "PASS  " : "FAIL  ") + name);
    }

    static AcCtx ctx() { AcCtx c = new AcCtx(); c.ping = 50; c.tps = 20.0; return c; }

    static List<AcFinding> hop(AcNet.State s, long t, AcCtx c) {
        List<AcFinding> o = new ArrayList<>();
        o.addAll(AcNet.hops(s, t, true, 64.0, true, c));
        o.addAll(AcNet.hops(s, t + 50, true, 64.0625, false, c));
        o.addAll(AcNet.hops(s, t + 100, true, 64.0, false, c));
        return o;
    }

    static void hops() {
        AcCfg.resetAll();
        AcCtx c = ctx();
        AcNet.State s = new AcNet.State();
        List<AcFinding> all = new ArrayList<>();
        all.addAll(hop(s, 1000, c));
        all.addAll(hop(s, 2000, c));
        check("hops: 2 fake hops are below the limit of 3", all.isEmpty());
        all.addAll(hop(s, 3000, c));
        check("hops: 3 fake hops in 10 s -> one criticals finding", all.size() == 1 && "criticals".equals(all.get(0).check) && all.get(0).confidence <= 0.4);
        // real jump: first packet rises 0.42, then more
        s = new AcNet.State();
        List<AcFinding> j = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            long t = 1000 + i * 2000L;
            j.addAll(AcNet.hops(s, t, true, 64.0, true, c));
            j.addAll(AcNet.hops(s, t + 50, true, 64.42, false, c));
            j.addAll(AcNet.hops(s, t + 100, true, 64.75, false, c));
            j.addAll(AcNet.hops(s, t + 150, true, 64.0, true, c));
        }
        check("hops: real jumps (0.42 first) never count", j.isEmpty());
        // falling off an edge
        s = new AcNet.State();
        List<AcFinding> f = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            long t = 1000 + i * 2000L;
            f.addAll(AcNet.hops(s, t, true, 64.0, true, c));
            f.addAll(AcNet.hops(s, t + 50, true, 63.92, false, c));
            f.addAll(AcNet.hops(s, t + 100, true, 63.7, false, c));
        }
        check("hops: stepping off an edge (going down) never counts", f.isEmpty());
        // slow rise that does not return
        s = new AcNet.State();
        List<AcFinding> r = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            long t = 1000 + i * 2000L;
            r.addAll(AcNet.hops(s, t, true, 64.0, true, c));
            r.addAll(AcNet.hops(s, t + 50, true, 64.1, false, c));
            r.addAll(AcNet.hops(s, t + 100, true, 64.3, false, c));
            r.addAll(AcNet.hops(s, t + 150, true, 64.5, false, c));
            r.addAll(AcNet.hops(s, t + 200, true, 64.6, false, c));
        }
        check("hops: a rise that keeps going never counts", r.isEmpty());
        s = new AcNet.State();
        AcCtx g = ctx(); g.grace = true;
        List<AcFinding> gg = new ArrayList<>();
        for (int i = 0; i < 5; i++) gg.addAll(hop(s, 1000 + i * 500L, g));
        check("hops: grace window never judges", gg.isEmpty());
        s = new AcNet.State();
        List<AcFinding> slow = new ArrayList<>();
        for (int i = 0; i < 5; i++) slow.addAll(hop(s, 1000 + i * 6000L, c));
        check("hops: 5 hops spread over 30 s -> nothing", slow.isEmpty());
        check("hops: no position in the packet -> nothing", AcNet.hops(new AcNet.State(), 1, false, 0, true, c).isEmpty());
    }

    static List<AcFinding> run(AcNet.State s, int n, double yawDeg, boolean back, AcCtx c) {
        List<AcFinding> o = new ArrayList<>();
        double yr = Math.toRadians(yawDeg);
        double fx = -Math.sin(yr), fz = Math.cos(yr);
        double sgn = back ? -1 : 1;
        double x = 100, z = 100;
        o.addAll(AcNet.backSprint(s, 1, true, x, z, true, (float) yawDeg, c));
        for (int i = 0; i < n; i++) {
            x += sgn * fx * 0.28;
            z += sgn * fz * 0.28;
            o.addAll(AcNet.backSprint(s, 10 + i * 50L, true, x, z, false, 0f, c));
        }
        return o;
    }

    static void sprint() {
        AcCfg.resetAll();
        AcCtx c = ctx();
        AcNet.State s = new AcNet.State();
        AcNet.sprintFlag(s, true);
        check("sprint: moving forward with the flag -> nothing", run(s, 40, 45, false, c).isEmpty());
        s = new AcNet.State();
        AcNet.sprintFlag(s, true);
        List<AcFinding> b = run(s, 12, 200, true, c);
        check("sprint: 12 packets backwards with the flag -> one badpackets finding", b.size() == 1 && "badpackets".equals(b.get(0).check) && b.get(0).confidence <= 0.4);
        s = new AcNet.State();
        check("sprint: backwards without the flag is normal walking -> nothing", run(s, 40, 200, true, c).isEmpty());
        s = new AcNet.State();
        AcNet.sprintFlag(s, true);
        AcNet.sprintFlag(s, false);
        check("sprint: stop-sprinting clears the flag", run(s, 40, 10, true, c).isEmpty());
        s = new AcNet.State();
        AcNet.sprintFlag(s, true);
        check("sprint: 5 packets backwards are below the limit of 8", run(s, 5, 90, true, c).isEmpty());
        s = new AcNet.State();
        AcNet.sprintFlag(s, true);
        AcCtx g = ctx(); g.grace = true;
        check("sprint: grace window never judges", run(s, 30, 200, true, g).isEmpty());
        s = new AcNet.State();
        AcNet.sprintFlag(s, true);
        List<AcFinding> sl = new ArrayList<>();
        sl.addAll(AcNet.backSprint(s, 1, true, 100, 100, true, 0f, c));
        for (int i = 0; i < 30; i++) sl.addAll(AcNet.backSprint(s, 10 + i * 50L, true, 100 + (i % 2 == 0 ? 0.05 : -0.05), 100, false, 0f, c));
        check("sprint: standing still / tiny moves never count", sl.isEmpty());
    }

    public static void main(String[] a) {
        hops();
        sprint();
        System.out.println();
        System.out.println("RESULT: " + pass + " passed, " + fail + " failed");
        for (String f : FAILED) System.out.println("FAILED: " + f);
        if (fail > 0) System.exit(1);
    }
}
