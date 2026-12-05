package com.example.omni_tools;

import java.util.ArrayList;
import java.util.List;

/**
 * Session 8: fly rework. Synthetic data: proves the decision logic and the block-shape support test only, not what the real game reports
 * for fences, walls and gates (ASSUMPTION: the player's y equals the collision-box top while standing).
 */
public final class AcTests11 {
    static int pass, fail;
    static final List<String> FAILED = new ArrayList<>();

    static void check(String name, boolean ok) {
        if (ok) pass++;
        else { fail++; FAILED.add(name); }
        System.out.println((ok ? "PASS  " : "FAIL  ") + name);
    }


    static final double[][] FENCE = { { 0.375, 0, 0.375, 0.625, 1.5, 0.625 } };
    static final double[][] FULL = { { 0, 0, 0, 1, 1, 1 } };
    static final double[][] SLAB = { { 0, 0, 0, 1, 0.5, 1 } };

    static void stands() {
        AcGeo.Blocks fence = (x, y, z) -> x == 0 && y == 64 && z == 0 ? FENCE : null;
        check("stand: on a fence post (top 65.5), feet exactly on top", AcGeo.standsOn(fence, 0.5, 65.5, 0.5));
        check("stand: on a fence post, feet 0.04 above", AcGeo.standsOn(fence, 0.5, 65.54, 0.5));
        check("stand: 0.5 above a fence post is air", !AcGeo.standsOn(fence, 0.5, 66.0, 0.5));
        check("stand: beside the fence post (0.9 away) is not support", !AcGeo.standsOn(fence, 1.9, 65.5, 0.5));
        AcGeo.Blocks wall = (x, y, z) -> y == 64 && x >= 0 && x <= 3 && z == 0 ? new double[][] { { 0.25, 0, 0.25, 0.75, 1.5, 0.75 } } : null;
        check("stand: on a wall row", AcGeo.standsOn(wall, 2.5, 65.5, 0.5));
        AcGeo.Blocks full = (x, y, z) -> y == 63 ? FULL : null;
        check("stand: on a full block", AcGeo.standsOn(full, 0.5, 64.0, 0.5));
        check("stand: 1 block above a full block is air", !AcGeo.standsOn(full, 0.5, 65.0, 0.5));
        AcGeo.Blocks slab = (x, y, z) -> y == 63 ? SLAB : null;
        check("stand: on a bottom slab", AcGeo.standsOn(slab, 0.5, 63.5, 0.5));
        AcGeo.Blocks edge = (x, y, z) -> x == 0 && y == 63 && z == 0 ? FULL : null;
        check("stand: footprint edge on the block still counts (x 1.2, width 0.6)", AcGeo.standsOn(edge, 1.2, 64.0, 0.5));
        check("stand: only a sliver of overlap does not count", !AcGeo.standsOn(edge, 1.3005, 64.0, 0.5));
        AcGeo.Blocks nothing = (x, y, z) -> null;
        check("stand: no boxes at all = no support", !AcGeo.standsOn(nothing, 0.5, 64.0, 0.5));
        AcGeo.Blocks empty = (x, y, z) -> new double[0][];
        check("stand: empty box list = no support", !AcGeo.standsOn(empty, 0.5, 64.0, 0.5));
    }

    static List<AcFinding> hover(double pingSec, int ping, boolean grace, double seconds) {
        AcMove.State st = new AcMove.State();
        AcCtx c = new AcCtx();
        c.ping = ping;
        c.grace = grace;
        List<AcFinding> all = new ArrayList<>();
        for (int i = 0; i <= (int) (seconds * 10); i++) {
            AcMove.Sample s = AcTests.sample(1000 + i * 100L, 0, 64, 0);
            s.onGround = AcMove.NO;
            all.addAll(AcMove.onSample(st, s, c));
        }
        return all;
    }

    static void lag() {
        check("lag: 4 s hover at ping 20 still flags", AcTests.has(hover(0, 20, false, 4), "fly"));
        check("lag: 2.6 s hover at ping 20 flags", AcTests.has(hover(0, 20, false, 2.6), "fly"));
        check("lag: 2.6 s hover at ping 300 does not (limit 2 + 1.2 s)", !AcTests.has(hover(0, 300, false, 2.6), "fly"));
        check("lag: 6 s hover at ping 300 flags", AcTests.has(hover(0, 300, false, 6), "fly"));
        check("lag: ping above perf.maxPing (500) is never judged", !AcTests.has(hover(0, 500, false, 10), "fly"));
        check("lag: unknown ping adds only 0.5 s (4 s hover flags, 2.3 s does not)", AcTests.has(hover(0, -1, false, 4), "fly") && !AcTests.has(hover(0, -1, false, 2.3), "fly"));
        check("lag: grace period never judges", !AcTests.has(hover(0, 20, true, 6), "fly"));
        check("lag: extra is capped at 3 s", AcMove.flyPingExtra(5000) == 3.0);
        check("lag: zero ping adds nothing", AcMove.flyPingExtra(0) == 0.0);
    }

    static AcMove.Sample ground(double x, double y, double z, int world) {
        AcMove.Sample s = new AcMove.Sample();
        s.x = x;
        s.y = y;
        s.z = z;
        s.worldKey = world;
        s.onGround = AcMove.YES;
        s.inLiquid = AcMove.NO;
        s.vehicle = AcMove.NO;
        s.climbing = AcMove.NO;
        s.special = AcMove.NO;
        return s;
    }

    static void guard() {
        AcFlyGuard.State st = new AcFlyGuard.State();
        check("guard: no safe position yet = nothing to set back to", AcFlyGuard.onFly(st, 1000, 5, true, 0, 60).act == AcFlyGuard.Act.NONE);
        AcFlyGuard.noteGround(st, ground(10, 64, 20, 5));
        AcFlyGuard.Result r = AcFlyGuard.onFly(st, 2000, 5, true, 0, 60);
        check("guard: setback goes to the remembered ground", r.act == AcFlyGuard.Act.SETBACK && r.x == 10 && r.y == 64 && r.z == 20);
        check("guard: another world = no setback", AcFlyGuard.onFly(st, 3000, 6, true, 0, 60).act == AcFlyGuard.Act.NONE);
        check("guard: switch off = nothing", AcFlyGuard.onFly(st, 4000, 5, false, 3, 60).act == AcFlyGuard.Act.NONE);
        AcFlyGuard.State k = new AcFlyGuard.State();
        AcFlyGuard.noteGround(k, ground(0, 64, 0, 1));
        boolean kicked = false;
        for (int i = 0; i < 3; i++) kicked = AcFlyGuard.onFly(k, 1000 + i * 1000L, 1, true, 3, 60).act == AcFlyGuard.Act.KICK;
        check("guard: the third setback inside the window kicks", kicked);
        AcFlyGuard.State w = new AcFlyGuard.State();
        AcFlyGuard.noteGround(w, ground(0, 64, 0, 1));
        AcFlyGuard.onFly(w, 1000, 1, true, 3, 60);
        AcFlyGuard.onFly(w, 2000, 1, true, 3, 60);
        check("guard: old setbacks leave the window", AcFlyGuard.onFly(w, 200_000, 1, true, 3, 60).act == AcFlyGuard.Act.SETBACK);
        check("guard: kickAfter 0 never kicks", AcFlyGuard.onFly(w, 201_000, 1, true, 0, 60).act == AcFlyGuard.Act.SETBACK);
        AcFlyGuard.State n = new AcFlyGuard.State();
        AcMove.Sample liq = ground(1, 64, 1, 1);
        liq.inLiquid = AcMove.YES;
        AcFlyGuard.noteGround(n, liq);
        AcMove.Sample air = ground(2, 64, 2, 1);
        air.onGround = AcMove.NO;
        AcFlyGuard.noteGround(n, air);
        check("guard: liquid and air are never remembered as safe", !n.hasSafe);
    }

    public static void main(String[] a) {
        stands();
        lag();
        guard();
        System.out.println("\nRESULT: " + pass + " passed, " + fail + " failed");
        if (fail > 0) {
            System.out.println("FAILED: " + FAILED);
            System.exit(1);
        }
    }
}
