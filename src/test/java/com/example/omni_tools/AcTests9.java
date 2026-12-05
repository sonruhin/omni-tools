package com.example.omni_tools;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * Session 5, part 3: Bhop, AimAssist, Unusual Attack Patterns, AutoMine. Synthetic data: they prove the decision logic only,
 * not what real players or real clients produce.
 */
public final class AcTests9 {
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

    // ---------- Bhop ----------
    static final double[] HOP = { 0, 0.5, 0.9, 1.1, 0.9, 0.5 }; // height over the ground, one hop = 6 samples = 0.6 s

    static List<AcFinding> hop(int n, double bps, double leniency, BiConsumer<Integer, AcMove.Sample> f, boolean hopping) {
        AcMove.State st = new AcMove.State();
        AcCtx c = AcTests5.ctx();
        c.leniency = leniency;
        List<AcFinding> all = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            AcMove.Sample a = AcTests.sample(1000 + i * 100L, i * bps * 0.1, 64 + (hopping ? HOP[i % 6] : 0), 0);
            a.onGround = !hopping || i % 6 == 0 ? AcMove.YES : AcMove.NO;
            if (f != null) f.accept(i, a);
            all.addAll(AcMove.onSample(st, a, c));
        }
        return all;
    }

    static void bhop() {
        check("bhop: config default and registry status", AcCfg.dbl("tune.bhop.minSpeed") == 8.5 && AcCheck.get("bhop").impl == AcCheck.Impl.LIMITED);
        check("bhop: hopping at 10 blocks/s for 4.5 s -> bhop", has(hop(45, 10, 1, null, true), "bhop"));
        check("bhop: sprint-jump speed 7 blocks/s -> nothing", !has(hop(45, 7, 1, null, true), "bhop"));
        check("bhop: 10 blocks/s on flat ground (no jumps) -> nothing", !has(hop(45, 10, 1, null, false), "bhop"));
        check("bhop: 10 blocks/s hopping with Speed II (limit 11.9) -> nothing", !has(hop(45, 10, 1, (i, a) -> {
            a.effectsKnown = true;
            a.speedAmp = 1;
        }, true), "bhop"));
        check("bhop: over ice -> nothing", !has(hop(45, 10, 1, (i, a) -> a.slippery = AcMove.YES, true), "bhop"));
        check("bhop: on-ground unknown -> nothing", !has(hop(45, 10, 1, (i, a) -> a.onGround = AcMove.UNKNOWN, true), "bhop"));
        check("bhop: gliding -> nothing", !has(hop(45, 10, 1, (i, a) -> a.gliding = AcMove.YES, true), "bhop"));
        check("bhop: only 3 s of hopping -> nothing", !has(hop(30, 10, 1, null, true), "bhop"));
        check("bhop: leniency 1.5 (limit 12.75) -> nothing", !has(hop(45, 10, 1.5, null, true), "bhop"));
        long n = hop(100, 10, 1, null, true).stream().filter(a -> a.check.equals("bhop")).count();
        check("bhop: 10 s of hopping gives one finding per stretch", n >= 2 && n <= 3);
    }

    // ---------- AimAssist ----------
    /** one hit on a target 5 blocks ahead; yawErr/pitchErr = how far the look is off the exact centre line */
    static List<AcFinding> hits(int n, long gapMs, double dist, double yawErr, java.util.function.IntToDoubleFunction err) {
        AcCombat.State st = new AcCombat.State();
        AcCtx c = AcTests5.ctx();
        List<AcFinding> all = new ArrayList<>();
        double pitch = Math.toDegrees(Math.atan2(0.72, dist));
        for (int i = 0; i < n; i++) {
            double e = err == null ? yawErr : err.applyAsDouble(i);
            all.addAll(AcCombat.onHit(st, 100000 + i * gapMs, 7, 0, 64, 0, (float) e, (float) pitch, 0, 64, dist, 0.6, 1.8, c));
        }
        return all;
    }

    static void aim() {
        check("aimassist: config defaults and registry status", AcCfg.integer("tune.aimassist.minHits") == 20 && AcCfg.dbl("tune.aimassist.maxMeanDeg") == 1.0
                && AcCheck.get("aimassist").impl == AcCheck.Impl.LIMITED);
        check("aimassist: 25 hits dead on the centre at 5 blocks -> aimassist", has(hits(25, 400, 5, 0, null), "aimassist"));
        check("aimassist: 25 hits with an error of 0.5 deg -> aimassist", has(hits(25, 400, 5, 0.5, null), "aimassist"));
        check("aimassist: 25 hits with human errors (2-9 deg) -> nothing", !has(hits(25, 400, 5, 0, i -> 2 + (i * 7) % 8), "aimassist"));
        check("aimassist: 25 perfect hits but only 2 blocks away -> nothing", !has(hits(25, 400, 2, 0, null), "aimassist"));
        check("aimassist: 15 perfect hits (below 20) -> nothing", !has(hits(15, 400, 5, 0, null), "aimassist"));
        check("aimassist: perfect hits 4 s apart (only 15 inside 60 s) -> nothing", !has(hits(25, 4000, 5, 0, null), "aimassist"));
        check("aimassist: mostly perfect but mean 3 deg -> nothing", !has(hits(25, 400, 5, 0, i -> i % 3 == 0 ? 0 : 4.5), "aimassist"));
        check("aimassist: aimAngle of the exact line is 0 and of a 10 deg turn is 10", Math.abs(AcCombat.aimAngle(0, 64, 0, 0, Math.toDegrees(Math.atan2(0.72, 5)), 0, 64.9, 5)) < 0.01
                && Math.abs(AcCombat.aimAngle(0, 64, 5, 0, 0, 0, 65.62, 10) - 0) < 0.01 && Math.abs(AcCombat.aimAngle(0, 64, 0, 10, 0, 0, 65.62, 5) - 10) < 0.01);
    }

    // ---------- Unusual Attack Patterns ----------
    static void pattern() {
        AcCtx c = AcTests5.ctx();
        check("attackpattern: config default and registry status", AcCfg.integer("tune.attackpattern.minEvents") == 3 && AcCheck.get("attackpattern").impl == AcCheck.Impl.LIMITED);
        AcCombat.State s = new AcCombat.State();
        boolean a = AcCombat.pattern(s, 1000, AcMove.YES, AcMove.NO, c).isEmpty() && AcCombat.pattern(s, 2000, AcMove.YES, AcMove.NO, c).isEmpty();
        check("attackpattern: two hits while using an item -> nothing yet", a);
        check("attackpattern: the third inside 10 s -> attackpattern", has(AcCombat.pattern(s, 3000, AcMove.YES, AcMove.NO, c), "attackpattern"));
        s = new AcCombat.State();
        AcCombat.pattern(s, 1000, AcMove.NO, AcMove.YES, c);
        AcCombat.pattern(s, 2000, AcMove.YES, AcMove.NO, c);
        check("attackpattern: mixed (item in use + container open) counts together", has(AcCombat.pattern(s, 3000, AcMove.NO, AcMove.YES, c), "attackpattern"));
        s = new AcCombat.State();
        boolean any = false;
        for (int i = 0; i < 10; i++) any |= has(AcCombat.pattern(s, 1000 + i * 6000L, AcMove.YES, AcMove.NO, c), "attackpattern");
        check("attackpattern: one case every 6 s (at most 2 inside 10 s) -> nothing", !any);
        s = new AcCombat.State();
        any = false;
        for (int i = 0; i < 10; i++) any |= has(AcCombat.pattern(s, 1000 + i * 300L, AcMove.NO, AcMove.NO, c), "attackpattern");
        check("attackpattern: normal hits -> nothing", !any);
        s = new AcCombat.State();
        any = false;
        for (int i = 0; i < 10; i++) any |= has(AcCombat.pattern(s, 1000 + i * 300L, AcMove.UNKNOWN, AcMove.UNKNOWN, c), "attackpattern");
        check("attackpattern: unknown states -> nothing", !any);
        AcCtx g = AcTests5.ctx();
        g.grace = true;
        s = new AcCombat.State();
        any = false;
        for (int i = 0; i < 10; i++) any |= has(AcCombat.pattern(s, 1000 + i * 300L, AcMove.YES, AcMove.NO, g), "attackpattern");
        check("attackpattern: during grace -> nothing", !any);
    }

    // ---------- AutoMine ----------
    static List<AcFinding> mine(int n, double dist, java.util.function.IntToDoubleFunction err, java.util.function.IntToDoubleFunction yaw) {
        AcWorld.State st = new AcWorld.State();
        AcCtx c = AcTests5.ctx();
        List<AcFinding> all = new ArrayList<>();
        for (int i = 0; i < n; i++) all.addAll(AcWorld.onAim(st, 1000 + i * 500L, dist, err.applyAsDouble(i), yaw.applyAsDouble(i), 10, c));
        return all;
    }

    static void autoMine() {
        check("automine: config defaults and registry status", AcCfg.integer("tune.automine.minBreaks") == 12 && AcCfg.dbl("tune.automine.maxAimDeg") == 0.6
                && AcCheck.get("automine").impl == AcCheck.Impl.LIMITED);
        check("automine: 14 exact breaks while the look jumps 25 deg each time -> automine", has(mine(14, 3, i -> 0.2, i -> (i % 2) * 25), "automine"));
        check("automine: 14 exact breaks along a straight tunnel (look does not move) -> nothing", !has(mine(14, 3, i -> 0.1, i -> 0), "automine"));
        check("automine: 14 breaks with 2.5 deg error and turning look (vein mining) -> nothing", !has(mine(14, 3, i -> 2.5, i -> (i % 2) * 25), "automine"));
        check("automine: exact and turning but the blocks are 1 block away -> nothing", !has(mine(14, 1.0, i -> 0.2, i -> (i % 2) * 25), "automine"));
        check("automine: only 10 breaks -> nothing", !has(mine(10, 3, i -> 0.2, i -> (i % 2) * 25), "automine"));
        check("automine: breaks 4 s apart (only 8 inside 30 s) -> nothing", !has(mineSlow(), "automine"));
    }

    static List<AcFinding> mineSlow() {
        AcWorld.State st = new AcWorld.State();
        AcCtx c = AcTests5.ctx();
        List<AcFinding> all = new ArrayList<>();
        for (int i = 0; i < 14; i++) all.addAll(AcWorld.onAim(st, 1000 + i * 4000L, 3, 0.2, (i % 2) * 25, 10, c));
        return all;
    }

    public static void main(String[] args) {
        bhop();
        aim();
        pattern();
        autoMine();
        System.out.println();
        System.out.println("RESULT: " + pass + " passed, " + fail + " failed");
        if (fail > 0) {
            for (String x : FAILED) System.out.println("  FAILED: " + x);
            System.exit(1);
        }
    }
}
