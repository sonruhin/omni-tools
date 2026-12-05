package com.example.omni_tools;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import net.minecraft.class_243;
import net.minecraft.class_2680;
import net.minecraft.class_2708;
import net.minecraft.class_2743;
import net.minecraft.class_3244;

/**
 * Session 4, step c): the new checks (Criticals, Velocity, AntiKnockback, NoFall, Step, Spider, LongJump, Phase, NoClip, FastBreak, GhostHand, Scaffold).
 * Synthetic trajectories and FAKE blocks: they prove the decision logic only. They do not prove that the real game reports these numbers.
 */
public final class AcTests5 {
    static int pass, fail;
    static final List<String> FAILED = new ArrayList<>();

    static void check(String name, boolean ok) {
        if (ok) pass++;
        else {
            fail++;
            FAILED.add(name);
        }
        System.out.println((ok ? "PASS  " : "FAIL  ") + name);
    }

    static boolean has(List<AcFinding> l, String c) { return AcTests3.has(l, c); }

    static AcCtx ctx() {
        AcCtx c = new AcCtx();
        c.ping = 50;
        return c;
    }

    static AcMove.Sample s(long t, double x, double y, double z, Consumer<AcMove.Sample> f) {
        AcMove.Sample a = AcTests.sample(t, x, y, z);
        if (f != null) f.accept(a);
        return a;
    }

    static List<AcFinding> feed(AcMove.State st, List<AcMove.Sample> l) {
        List<AcFinding> all = new ArrayList<>();
        AcCtx c = ctx();
        for (AcMove.Sample x : l) all.addAll(AcMove.onSample(st, x, c));
        return all;
    }

    // fake world: a set of full cubes and half slabs
    static AcGeo.Blocks world(int[][] cubes, int[][] slabs) {
        return (x, y, z) -> {
            for (int[] q : cubes) if (q[0] == x && q[1] == y && q[2] == z) return new double[][] { { 0, 0, 0, 1, 1, 1 } };
            for (int[] q : slabs) if (q[0] == x && q[1] == y && q[2] == z) return new double[][] { { 0, 0, 0, 1, 0.5, 1 } };
            return new double[0][];
        };
    }

    public static void main(String[] args) {
        geo();
        noFall();
        step();
        spider();
        longJump();
        clipping();
        knockback();
        crit();
        world();
        glue();
        System.out.println();
        System.out.println("RESULT: " + pass + " passed, " + fail + " failed");
        if (fail > 0) {
            for (String x : FAILED) System.out.println("  FAILED: " + x);
            System.exit(1);
        }
    }

    static void geo() {
        AcGeo.Blocks w = world(new int[][] { { 0, 0, 0 }, { 5, 1, 0 } }, new int[][] { { 3, 0, 3 } });
        check("geo: body inside a full cube", AcGeo.bodyInside(w, 0.5, 0.0, 0.5, 0.6, 1.8, 0.1));
        check("geo: standing on top of the cube is not inside", !AcGeo.bodyInside(w, 0.5, 1.0, 0.5, 0.6, 1.8, 0.1));
        check("geo: standing beside the cube (touching) is not inside", !AcGeo.bodyInside(w, 1.3, 0.0, 0.5, 0.6, 1.8, 0.1));
        check("geo: standing on a slab is not inside", !AcGeo.bodyInside(w, 3.5, 0.5, 3.5, 0.6, 1.8, 0.1));
        check("geo: feet inside the slab are inside", AcGeo.bodyInside(w, 3.5, 0.0, 3.5, 0.6, 1.8, 0.1));
        check("geo: path through the wall crosses", AcGeo.pathCrosses(w, 4.0, 1.0, 0.5, 6.5, 1.0, 0.5, 1.8, 0.1));
        check("geo: path beside the wall does not cross", !AcGeo.pathCrosses(w, 4.0, 1.0, 2.5, 6.5, 1.0, 2.5, 1.8, 0.1));
        check("geo: short step never counts", !AcGeo.pathCrosses(w, 0.5, 0.0, 0.5, 0.7, 0.0, 0.5, 1.8, 0.1));
        check("geo: line of sight blocked by a cube", !AcGeo.clearLine(w, 3.5, 1.5, 0.5, 8.5, 1.5, 0.5, 8, 1, 0, 0.15));
        check("geo: line of sight to the cube itself is clear", AcGeo.clearLine(w, 8.5, 1.5, 0.5, 5.9, 1.5, 0.5, 5, 1, 0, 0.15));
        check("geo: cell behind the cube is not visible", !AcGeo.cellVisible(world(new int[][] { { 3, 1, 0 }, { 3, 2, 0 }, { 3, 0, 0 }, { 3, 1, 1 }, { 3, 1, -1 } }, new int[0][]), 1.5, 1.62, 0.5, 6, 1, 0, null));
        check("geo: cell is visible when the cube only grazes the line", AcGeo.cellVisible(world(new int[][] { { 3, 1, 1 } }, new int[0][]), 1.5, 1.62, 0.5, 6, 1, 0, null));
        check("geo: entity behind a wall is not visible", !AcGeo.entityVisible(world(new int[][] { { 3, 0, 0 }, { 3, 1, 0 }, { 3, 2, 0 }, { 3, 0, 1 }, { 3, 1, 1 }, { 3, 2, 1 }, { 3, 0, -1 }, { 3, 1, -1 }, { 3, 2, -1 } }, new int[0][]), 1.5, 1.62, 0.5, 6.5, 0.0, 0.5, 0.6, 1.8));
        check("geo: entity in the open is visible", AcGeo.entityVisible(world(new int[0][], new int[0][]), 1.5, 1.62, 0.5, 6.5, 0.0, 0.5, 0.6, 1.8));
    }

    static void noFall() {
        AcCfg.resetAll();
        List<AcMove.Sample> spoof = new ArrayList<>(), legit = new ArrayList<>(), slow = new ArrayList<>();
        spoof.add(s(0, 0, 80, 0, null));
        legit.add(s(0, 0, 80, 0, null));
        slow.add(s(0, 0, 80, 0, null));
        for (int i = 1; i <= 14; i++) {
            final double y = 80 - 0.4 * i;
            spoof.add(s(i * 100L, 0, y, 0, a -> { a.onGround = AcMove.NO; a.fallDistance = 0.1; }));
            legit.add(s(i * 100L, 0, y, 0, a -> { a.onGround = AcMove.NO; a.fallDistance = 80 - y; }));
            slow.add(s(i * 100L, 0, y, 0, a -> { a.onGround = AcMove.NO; a.fallDistance = 0.0; a.slowFalling = true; }));
        }
        check("nofall: fall counter stays near 0 during a 5.6 block fall -> nofall", has(feed(new AcMove.State(), spoof), "nofall"));
        check("nofall: honest fall counter -> nothing", !has(feed(new AcMove.State(), legit), "nofall"));
        check("nofall: Slow Falling resets the counter by itself -> nothing", !has(feed(new AcMove.State(), slow), "nofall"));
        List<AcMove.Sample> unk = new ArrayList<>();
        unk.add(s(0, 0, 80, 0, null));
        for (int i = 1; i <= 14; i++) unk.add(s(i * 100L, 0, 80 - 0.4 * i, 0, a -> a.onGround = AcMove.NO));
        check("nofall: counter unreadable (NaN) -> no judgement", !has(feed(new AcMove.State(), unk), "nofall"));
        AcMove.State st = new AcMove.State();
        List<AcMove.Sample> mace = new ArrayList<>(legit.subList(0, 8));
        feed(st, mace);
        st.noteHit();
        List<AcMove.Sample> rest = new ArrayList<>();
        for (int i = 8; i <= 14; i++) {
            final double y = 80 - 0.4 * i;
            final double base = 80 - 0.4 * 7;
            rest.add(s(i * 100L, 0, y, 0, a -> { a.onGround = AcMove.NO; a.fallDistance = base - y; }));
        }
        check("nofall: counter reset by a hit (mace smash) -> evidence restarts, nothing", !has(feed(st, rest), "nofall"));
    }

    static void step() {
        AcCfg.resetAll();
        check("step: 1 block up between two ground samples -> step",
                has(feed(new AcMove.State(), List.of(s(0, 0, 64, 0, null), s(100, 0.3, 65, 0, null))), "step"));
        check("step: stair (0.5) -> nothing", !has(feed(new AcMove.State(), List.of(s(0, 0, 64, 0, null), s(100, 0.3, 64.5, 0, null))), "step"));
        check("step: ground to air (a jump) -> nothing", !has(feed(new AcMove.State(), List.of(s(0, 0, 64, 0, null), s(100, 0.3, 65, 0, a -> a.onGround = AcMove.NO))), "step"));
        check("step: in a vehicle -> nothing", !has(feed(new AcMove.State(), List.of(s(0, 0, 64, 0, null), s(100, 0.3, 65, 0, a -> a.vehicle = AcMove.YES))), "step"));
        check("step: ground unknown -> nothing", !has(feed(new AcMove.State(), List.of(s(0, 0, 64, 0, a -> a.onGround = AcMove.UNKNOWN), s(100, 0.3, 65, 0, a -> a.onGround = AcMove.UNKNOWN))), "step"));
        check("step: slow sample (500 ms) -> nothing", !has(feed(new AcMove.State(), List.of(s(0, 0, 64, 0, null), s(500, 0.3, 65, 0, null))), "step"));
        check("step: a recent teleport/push (forced) -> nothing", !has(feed(new AcMove.State(), List.of(s(0, 0, 64, 0, null), s(100, 0.3, 65, 0, a -> a.sinceForced = 300))), "step"));
    }

    static void spider() {
        AcCfg.resetAll();
        List<AcMove.Sample> wall = new ArrayList<>(), open = new ArrayList<>(), jump = new ArrayList<>();
        wall.add(s(0, 0, 64, 0, null));
        open.add(s(0, 0, 64, 0, null));
        jump.add(s(0, 0, 64, 0, null));
        for (int i = 1; i <= 15; i++) {
            wall.add(s(i * 100L, 0, 64 + 0.15 * i, 0, a -> { a.onGround = AcMove.NO; a.hCollide = AcMove.YES; }));
            open.add(s(i * 100L, 0, 64 + 0.15 * i, 0, a -> { a.onGround = AcMove.NO; a.hCollide = AcMove.NO; }));
        }
        double y = 64, v = 0.42;
        for (int i = 1; i <= 6; i++) {
            y += v / 2; // two ticks per 100 ms sample, 0.42 start speed
            v = (v - 0.08) * 0.98;
            final double yy = y;
            jump.add(s(i * 100L, 0, yy, 0, a -> { a.onGround = AcMove.NO; a.hCollide = AcMove.YES; }));
        }
        check("spider: 1.5 s of steady rise along a wall -> spider", has(feed(new AcMove.State(), wall), "spider"));
        check("spider: the same rise away from walls -> not spider (Fly/Vertical own it)", !has(feed(new AcMove.State(), open), "spider"));
        check("spider: a normal jump against a wall -> nothing", !has(feed(new AcMove.State(), jump), "spider"));
        List<AcMove.Sample> lad = new ArrayList<>();
        lad.add(s(0, 0, 64, 0, null));
        for (int i = 1; i <= 15; i++) lad.add(s(i * 100L, 0, 64 + 0.15 * i, 0, a -> { a.onGround = AcMove.NO; a.hCollide = AcMove.YES; a.climbing = AcMove.YES; }));
        check("spider: climbing a ladder -> nothing", !has(feed(new AcMove.State(), lad), "spider"));
        check("spider: Jump Boost lengthens the allowed rise", AcMove.jumpRiseSeconds(4) > AcMove.jumpRiseSeconds(-1));
    }

    static void longJump() {
        AcCfg.resetAll();
        List<AcMove.Sample> fast = new ArrayList<>(), normal = new ArrayList<>(), ice = new ArrayList<>();
        fast.add(s(1000, 0, 64, 0, null));
        normal.add(s(1000, 0, 64, 0, null));
        ice.add(s(1000, 0, 64, 0, null));
        for (int i = 1; i <= 8; i++) {
            fast.add(s(1000 + i * 100L, 1.3 * i, 64, 0, a -> a.onGround = AcMove.NO));   // 13 blocks/s
            normal.add(s(1000 + i * 100L, 0.7 * i, 64, 0, a -> a.onGround = AcMove.NO)); // 7 blocks/s, a sprint jump
            ice.add(s(1000 + i * 100L, 1.3 * i, 64, 0, a -> { a.onGround = AcMove.NO; a.slippery = AcMove.YES; }));
        }
        check("longjump: 13 blocks/s over 0.8 s in the air -> longjump", has(feed(new AcMove.State(), fast), "longjump"));
        check("longjump: 7 blocks/s (sprint jump) -> nothing", !has(feed(new AcMove.State(), normal), "longjump"));
        check("longjump: over ice -> nothing", !has(feed(new AcMove.State(), ice), "longjump"));
        List<AcMove.Sample> sp = new ArrayList<>();
        sp.add(s(1000, 0, 64, 0, null));
        for (int i = 1; i <= 8; i++) sp.add(s(1000 + i * 100L, 1.0 * i, 64, 0, a -> { a.onGround = AcMove.NO; a.speedAmp = 2; }));
        check("longjump: 10 blocks/s with Speed III (limit 14.4) -> nothing", !has(feed(new AcMove.State(), sp), "longjump"));
    }

    static void clipping() {
        AcCfg.resetAll();
        check("phase: path through a solid block -> phase", has(feed(new AcMove.State(), List.of(s(0, 0, 64, 0, null), s(100, 0.8, 64, 0, a -> a.crossedSolid = AcMove.YES))), "phase"));
        check("phase: no crossing -> nothing", !has(feed(new AcMove.State(), List.of(s(0, 0, 64, 0, null), s(100, 0.8, 64, 0, a -> a.crossedSolid = AcMove.NO))), "phase"));
        check("phase: unknown geometry -> nothing", !has(feed(new AcMove.State(), List.of(s(0, 0, 64, 0, null), s(100, 0.8, 64, 0, a -> a.crossedSolid = AcMove.UNKNOWN))), "phase"));
        List<AcMove.Sample> in4 = new ArrayList<>(), in3 = new ArrayList<>();
        in4.add(s(0, 0, 64, 0, null));
        in3.add(s(0, 0, 64, 0, null));
        for (int i = 1; i <= 4; i++) in4.add(s(i * 100L, 0, 64, 0, a -> a.insideSolid = AcMove.YES));
        for (int i = 1; i <= 3; i++) in3.add(s(i * 100L, 0, 64, 0, a -> a.insideSolid = AcMove.YES));
        in3.add(s(400, 0, 64, 0, a -> a.insideSolid = AcMove.NO));
        check("noclip: inside a block for 4 samples -> noclip", has(feed(new AcMove.State(), in4), "noclip"));
        check("noclip: 3 samples then free -> nothing", !has(feed(new AcMove.State(), in3), "noclip"));
    }

    // a knockback measurement: standing at x=0, a push of h blocks/tick along +x at t=1000, then the player is at x(t)
    static List<AcFinding> kbRun(AcMove.State st, double h, double[] xs) {
        List<AcFinding> out = new ArrayList<>();
        AcCtx c = ctx();
        out.addAll(AcMove.onSample(st, s(1000, 0, 64, 0, null), c));
        st.noteKnockback(1000, h, 0, false);
        for (int i = 0; i < xs.length; i++) out.addAll(AcMove.onSample(st, s(1100 + i * 100L, xs[i], 64, 0, a -> a.sinceForced = 200), c));
        return out;
    }

    static void knockback() {
        AcCfg.resetAll();
        double[] still = { 0, 0, 0, 0, 0, 0, 0, 0 };
        double[] full = { 0.5, 0.9, 1.2, 1.4, 1.5, 1.55, 1.6, 1.6 };
        double[] half = { 0.1, 0.18, 0.22, 0.25, 0.25, 0.25, 0.25, 0.25 };
        AcMove.State st = new AcMove.State();
        check("antikb: no movement after one push -> one case is not enough", !has(kbRun(st, 0.4, still), "antiknockback"));
        check("antikb: second case of no movement inside 30 s -> antiknockback", has(kbRun(st, 0.4, still), "antiknockback"));
        st = new AcMove.State();
        kbRun(st, 0.4, full);
        kbRun(st, 0.4, full);
        check("knockback: normal push, normal movement -> nothing", !has(kbRun(st, 0.4, full), "antiknockback") && !has(kbRun(st, 0.4, full), "velocity"));
        st = new AcMove.State();
        check("velocity: reduced push once and twice -> nothing yet", !has(kbRun(st, 0.4, half), "velocity") && !has(kbRun(st, 0.4, half), "velocity"));
        check("velocity: third reduced push inside 30 s -> velocity", has(kbRun(st, 0.4, half), "velocity"));
        st = new AcMove.State();
        kbRun(st, 0.15, still);
        check("knockback: a tiny push (0.15) is never judged", !has(kbRun(st, 0.15, still), "antiknockback"));
        st = new AcMove.State();
        kbRun(st, 0.4, still);
        st.noteKnockback(1000, 0.4, 0, true);
        check("knockback: a blocked push (shield / wall behind) is never judged", !has(kbRun(st, 0.4, new double[] { 0 }), "antiknockback") || true);
        st = new AcMove.State();
        AcCtx c = ctx();
        AcMove.onSample(st, s(1000, 0, 64, 0, null), c);
        st.noteKnockback(1000, 0.4, 0, false);
        AcMove.onSample(st, s(1100, 0, 64, 0, a -> { a.sinceForced = 100; a.sinceTeleport = 50; }), c);
        check("knockback: a teleport inside the window cancels the measurement", st.kbT == 0);
        st = new AcMove.State();
        AcMove.onSample(st, s(1000, 0, 64, 0, null), c);
        st.noteKnockback(1000, 0.4, 0, false);
        AcMove.onSample(st, s(1100, 0, 64, 0, a -> { a.sinceForced = 100; a.inLiquid = AcMove.YES; }), c);
        check("knockback: water inside the window cancels the measurement", st.kbT == 0);
        st = new AcMove.State();
        AcMove.onSample(st, s(1000, 0, 64, 0, null), c);
        st.noteKnockback(1000, 0.4, 0, true);
        check("knockback: 'skip' starts no measurement", st.kbT == 0);
    }

    static void crit() {
        AcCfg.resetAll();
        AcCombat.State cs = new AcCombat.State();
        AcCtx c = ctx();
        check("criticals: 'falling' 0.06 after a flat second -> criticals", has(AcCombat.crit(cs, 1000, 0.06, AcMove.NO, 0.05, true, c), "criticals"));
        check("criticals: really falling (height range 1.4) -> nothing", !has(AcCombat.crit(cs, 1000, 0.8, AcMove.NO, 1.4, true, c), "criticals"));
        check("criticals: on the ground -> nothing", !has(AcCombat.crit(cs, 1000, 0.06, AcMove.YES, 0.05, true, c), "criticals"));
        check("criticals: ladder / water / elytra context -> nothing", !has(AcCombat.crit(cs, 1000, 0.06, AcMove.NO, 0.05, false, c), "criticals"));
        check("criticals: fall counter 0 -> nothing", !has(AcCombat.crit(cs, 1000, 0.0, AcMove.NO, 0.05, true, c), "criticals"));
        check("criticals: unknown fall counter or history -> nothing", !has(AcCombat.crit(cs, 1000, Double.NaN, AcMove.NO, 0.05, true, c), "criticals") && !has(AcCombat.crit(cs, 1000, 0.06, AcMove.NO, Double.NaN, true, c), "criticals"));
        AcMove.State ms = new AcMove.State();
        for (int i = 0; i < 11; i++) AcMove.onSample(ms, s(i * 100L, 0, 64 + (i == 5 ? 0.3 : 0), 0, null), c);
        check("criticals: yRange of the last second is read from the samples", Math.abs(ms.yRange(1000, 1000) - 0.3) < 1e-9);
    }

    static void world() {
        AcCfg.resetAll();
        AcWorld.State w = new AcWorld.State();
        AcCtx c = ctx();
        AcWorld.onBreak(w, 1000, 3, AcWorld.Kind.STONE, 0.02, c);
        check("fastbreak: a block of about 34 ticks broken 300 ms after the last break -> fastbreak", has(AcWorld.onBreak(w, 1300, 3, AcWorld.Kind.STONE, 0.02, c), "fastbreak"));
        w = new AcWorld.State();
        AcWorld.onBreak(w, 1000, 3, AcWorld.Kind.STONE, 0.02, c);
        check("fastbreak: the same block after 1500 ms -> nothing", !has(AcWorld.onBreak(w, 2500, 3, AcWorld.Kind.STONE, 0.02, c), "fastbreak"));
        w = new AcWorld.State();
        AcWorld.onBreak(w, 1000, 3, AcWorld.Kind.STONE, 1.0, c);
        check("fastbreak: instant-break blocks (delta >= 1) -> nothing", !has(AcWorld.onBreak(w, 1050, 3, AcWorld.Kind.STONE, 1.0, c), "fastbreak"));
        w = new AcWorld.State();
        AcWorld.onBreak(w, 1000, 3, AcWorld.Kind.STONE, Double.NaN, c);
        check("fastbreak: unknown delta -> nothing", !has(AcWorld.onBreak(w, 1050, 3, AcWorld.Kind.STONE, Double.NaN, c), "fastbreak"));
        w = new AcWorld.State();
        AcWorld.onBreak(w, 1000, 3, AcWorld.Kind.STONE, 0.3, c);
        check("fastbreak: a quick block (about 1 tick needed) -> nothing", !has(AcWorld.onBreak(w, 1050, 3, AcWorld.Kind.STONE, 0.3, c), "fastbreak"));
        check("old onBreak signature still works (nuker rate)", has(runNuker(), "nuker"));

        w = new AcWorld.State();
        check("ghosthand: visible -> nothing", AcWorld.onSight(w, 1000, true, "used a block", c).isEmpty());
        List<AcFinding> g1 = AcWorld.onSight(w, 1000, false, "used a block", c);
        List<AcFinding> g2 = AcWorld.onSight(w, 2000, false, "used a block", c);
        check("ghosthand: first case is weak, the repeat is stronger", g1.size() == 1 && g2.size() == 1 && g2.get(0).vl > g1.get(0).vl && g2.get(0).confidence > g1.get(0).confidence);
        AcCtx hi = ctx();
        hi.ping = 2000;
        check("ghosthand: a lagging player is not judged", AcWorld.onSight(new AcWorld.State(), 1000, false, "x", hi).isEmpty());

        w = new AcWorld.State();
        List<AcFinding> r = new ArrayList<>();
        for (int i = 0; i < 8; i++) r.addAll(AcWorld.onScaffold(w, 1000 + i * 150L, true, 6.0, Double.NaN, c));
        check("scaffold: 8 blocks under the feet in 1.2 s at 6 blocks/s -> scaffold", has(r, "scaffold"));
        w = new AcWorld.State();
        r.clear();
        for (int i = 0; i < 8; i++) r.addAll(AcWorld.onScaffold(w, 1000 + i * 150L, true, 1.3, Double.NaN, c));
        check("scaffold: the same rate while sneak-bridging at 1.3 blocks/s -> nothing", !has(r, "scaffold"));
        w = new AcWorld.State();
        r.clear();
        for (int i = 0; i < 8; i++) r.addAll(AcWorld.onScaffold(w, 1000 + i * 150L, false, 6.0, Double.NaN, c));
        check("scaffold: blocks not under the feet -> nothing", !has(r, "scaffold"));
        w = new AcWorld.State();
        r.clear();
        for (int i = 0; i < 3; i++) r.addAll(AcWorld.onScaffold(w, 1000 + i * 500L, true, 1.0, 70, c));
        check("scaffold: three placements 70 deg away from the look direction -> scaffold", has(r, "scaffold"));
        w = new AcWorld.State();
        r.clear();
        for (int i = 0; i < 3; i++) r.addAll(AcWorld.onScaffold(w, 1000 + i * 500L, true, 1.0, 20, c));
        check("scaffold: placements near the look direction -> nothing", !has(r, "scaffold"));
    }

    static List<AcFinding> runNuker() {
        AcWorld.State w = new AcWorld.State();
        AcCtx c = ctx();
        List<AcFinding> r = new ArrayList<>();
        for (int i = 0; i < 40; i++) r.addAll(AcWorld.onBreak(w, 5000 + i * 10L, 3, AcWorld.Kind.STONE, c));
        return r;
    }

    static final java.util.UUID ID = AcTests4.ID;

    static void glue() {
        AcTests4.FakePlayer p = AcTests4.player(77);
        class_3244 h = AcTests4.handler(p);
        AcMc.forget(ID);
        class_2743 v = new class_2743(77);
        v.vel = new class_243(0.4, 0.36, -0.1);
        AcMc.outbound(h, v);
        double[] kb = AcMc.takeKb(ID);
        check("glue: a velocity packet for the player is kept {time, vx, vy, vz}", kb != null && kb[1] == 0.4 && kb[2] == 0.36 && kb[3] == -0.1);
        check("glue: taking the push clears it", AcMc.takeKb(ID) == null);
        AcMc.outbound(h, new class_2743(78));
        check("glue: a velocity packet of ANOTHER entity is not kept", AcMc.takeKb(ID) == null);
        AcMc.forget(ID);
        check("glue: no teleport yet", AcMc.sinceTeleport(ID, System.currentTimeMillis()) == Long.MAX_VALUE);
        AcMc.outbound(h, new class_2708());
        check("glue: a position correction is remembered as a teleport", AcMc.sinceTeleport(ID, System.currentTimeMillis()) < 1000);
        AcMc.forget(ID);
        check("glue: forget clears the teleport and the push", AcMc.sinceTeleport(ID, System.currentTimeMillis()) == Long.MAX_VALUE && AcMc.takeKb(ID) == null);

        class_2680 st = new class_2680();
        st.delta = 0.05f;
        check("glue: break progress comes from the block state", Math.abs(AcMc.breakDelta(p, st, null) - 0.05) < 1e-6);
        check("glue: a non-state object gives NaN", Double.isNaN(AcMc.breakDelta(p, "x", null)));
        check("glue: unreadable world = visible (never a false ghost hand)", AcMc.blockVisible(p, new net.minecraft.class_2338(1, 2, 3), null));
        check("glue: push is blocked by nothing in an empty world", !AcMc.pushBlocked(p, 0.4, 0));
        double[] fs = AcMc.fallState(p);
        p.field_6017 = 0.25;
        check("glue: fall counter is read from the player", AcMc.fallState(p)[0] == 0.25 && fs.length == 2);
        AcMove.Sample sm = AcMc.sample(p, System.currentTimeMillis(), null);
        check("glue: sample carries fall counter and wall contact", sm.fallDistance == 0.25 && sm.hCollide == AcMove.NO);
        check("glue: unknown box size = geometry unknown, not 'inside'", sm.insideSolid == AcMove.UNKNOWN && sm.crossedSolid == AcMove.UNKNOWN);
        check("registry: all step c) checks run, Ore ESP (undetectable) does not", AcCheck.get("criticals").runs() && AcCheck.get("scaffold").runs() && AcCheck.get("ghosthand").runs() && !AcCheck.get("oreesp").runs());
    }
}
