package com.example.omni_tools;

import java.util.ArrayList;
import java.util.List;

/** Session 8: indirect X-Ray (blind ore turns) and Protocol Violations. Pure logic on synthetic data. */
public final class AcTests14 {
    static int pass, fail;
    static final List<String> FAILED = new ArrayList<>();

    static void check(String name, boolean ok) {
        if (ok) pass++;
        else { fail++; FAILED.add(name); }
        System.out.println((ok ? "PASS  " : "FAIL  ") + name);
    }

    static AcCtx ctx() { return new AcCtx(); }

    /** breaks a straight tunnel along +x, then a block, then an ore to the side (+z) */
    static List<AcFinding> turn(AcWorld.State s, long t, int baseX, boolean blind, AcWorld.Kind beforeKind) {
        List<AcFinding> out = new ArrayList<>();
        out.addAll(AcWorld.onBlindOre(s, t, AcWorld.Kind.STONE, baseX, 10, 0, false, ctx()));
        out.addAll(AcWorld.onBlindOre(s, t + 600, AcWorld.Kind.STONE, baseX + 1, 10, 0, false, ctx()));
        out.addAll(AcWorld.onBlindOre(s, t + 1200, beforeKind, baseX + 2, 10, 0, false, ctx()));
        out.addAll(AcWorld.onBlindOre(s, t + 1800, AcWorld.Kind.ORE, baseX + 2, 10, 1, blind, ctx()));
        return out;
    }

    static void blind() {
        AcCfg.resetAll();
        AcWorld.State s = new AcWorld.State();
        List<AcFinding> all = new ArrayList<>();
        for (int i = 0; i < 3; i++) all.addAll(turn(s, 1000 + i * 20000L, i * 100, true, AcWorld.Kind.STONE));
        check("blind: 3 blind turns are below the limit of 4", all.isEmpty());
        all.addAll(turn(s, 1000 + 3 * 20000L, 300, true, AcWorld.Kind.STONE));
        check("blind: the 4th blind turn inside 10 minutes is reported as xray", AcTests.has(all, "xray"));
        AcWorld.State v = new AcWorld.State();
        List<AcFinding> vis = new ArrayList<>();
        for (int i = 0; i < 12; i++) vis.addAll(turn(v, 1000 + i * 20000L, i * 100, false, AcWorld.Kind.STONE));
        check("blind: ores that were visible never count", vis.isEmpty());
        AcWorld.State o = new AcWorld.State();
        List<AcFinding> after = new ArrayList<>();
        for (int i = 0; i < 12; i++) after.addAll(turn(o, 1000 + i * 20000L, i * 100, true, AcWorld.Kind.ORE));
        check("blind: clearing a vein (previous block was ore) never counts", after.isEmpty());
        AcWorld.State st = new AcWorld.State();
        List<AcFinding> straight = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            straight.addAll(AcWorld.onBlindOre(st, 1000 + i * 600L, AcWorld.Kind.STONE, i, 10, 0, false, ctx()));
            if (i % 5 == 4) straight.addAll(AcWorld.onBlindOre(st, 1000 + i * 600L + 300, AcWorld.Kind.ORE, i + 1, 10, 0, true, ctx()));
        }
        check("blind: an ore straight ahead in the tunnel is no turn", straight.isEmpty());
        AcWorld.State slow = new AcWorld.State();
        List<AcFinding> gap = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            gap.addAll(AcWorld.onBlindOre(slow, 1000 + i * 100000L, AcWorld.Kind.STONE, 0, 10, 0, false, ctx()));
            gap.addAll(AcWorld.onBlindOre(slow, 1000 + i * 100000L + 600, AcWorld.Kind.STONE, 1, 10, 0, false, ctx()));
            gap.addAll(AcWorld.onBlindOre(slow, 1000 + i * 100000L + 1200, AcWorld.Kind.STONE, 2, 10, 0, false, ctx()));
            gap.addAll(AcWorld.onBlindOre(slow, 1000 + i * 100000L + 9000, AcWorld.Kind.ORE, 2, 10, 1, true, ctx()));
        }
        check("blind: a long pause before the ore breaks the chain", gap.isEmpty());
        AcWorld.State g = new AcWorld.State();
        AcCtx gc = ctx();
        gc.grace = true;
        List<AcFinding> gr = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            gr.addAll(AcWorld.onBlindOre(g, 1000 + i * 20000L, AcWorld.Kind.STONE, 0, 10, 0, false, gc));
            gr.addAll(AcWorld.onBlindOre(g, 1000 + i * 20000L + 600, AcWorld.Kind.STONE, 1, 10, 0, false, gc));
            gr.addAll(AcWorld.onBlindOre(g, 1000 + i * 20000L + 1200, AcWorld.Kind.STONE, 2, 10, 0, false, gc));
            gr.addAll(AcWorld.onBlindOre(g, 1000 + i * 20000L + 1800, AcWorld.Kind.ORE, 2, 10, 1, true, gc));
        }
        check("blind: grace period never reports", gr.isEmpty());
        AcWorld.State l = new AcWorld.State();
        AcWorld.onBlindOre(l, 1000, AcWorld.Kind.STONE, 5, 6, 7, false, ctx());
        check("blind: last break position is remembered", AcWorld.lastBreak(l)[0] == 5 && AcWorld.lastBreak(l)[2] == 7);
        check("blind: the check now has detection logic", AcCheck.get("xray").runs() && AcCheck.get("xray").impl == AcCheck.Impl.LIMITED);
    }

    static void protocol() {
        check("protocol: same version is fine", AcProtocol.judge(774, 774) == null);
        AcFinding f = AcProtocol.judge(773, 774);
        check("protocol: a different version is reported at low confidence", f != null && f.check.equals("protocol") && f.confidence <= 0.25);
        check("protocol: unreadable versions (0 / negative) are never judged", AcProtocol.judge(0, 774) == null && AcProtocol.judge(774, -1) == null);
        check("protocol: the check now has detection logic", AcCheck.get("protocol").runs());
        check("protocol: no check is PLANNED any more", noPlanned());
    }

    static boolean noPlanned() {
        for (AcCheck c : AcCheck.all()) if (c.impl == AcCheck.Impl.PLANNED) return false;
        return true;
    }

    public static void main(String[] a) {
        blind();
        protocol();
        System.out.println("\nRESULT: " + pass + " passed, " + fail + " failed");
        if (fail > 0) {
            System.out.println("FAILED: " + FAILED);
            System.exit(1);
        }
    }
}
