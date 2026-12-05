package com.example.omni_tools;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/** Session 5: ElytraFly. Synthetic gliding trajectories (100 ms samples): decision logic only, not proof of what the real game reports. */
public final class AcTests8 {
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

    static boolean has(List<AcFinding> l) { return AcTests3.has(l, "elytrafly"); }

    /** n samples; speed(i) = horizontal blocks/second at sample i, vy(i) = vertical blocks/second. */
    static List<AcFinding> glide(int n, java.util.function.IntToDoubleFunction speed, java.util.function.IntToDoubleFunction vy, BiConsumer<Integer, AcMove.Sample> f) {
        AcMove.State st = new AcMove.State();
        AcCtx c = AcTests5.ctx();
        List<AcFinding> all = new ArrayList<>();
        double x = 0, y = 200;
        for (int i = 0; i < n; i++) {
            AcMove.Sample a = AcTests.sample(1000 + i * 100L, x, y, 0);
            a.onGround = AcMove.NO;
            a.gliding = AcMove.YES;
            a.rocketHeld = AcMove.NO;
            a.hCollide = AcMove.NO;
            if (f != null) f.accept(i, a);
            all.addAll(AcMove.onSample(st, a, c));
            x += speed.applyAsDouble(i) * 0.1;
            y += vy.applyAsDouble(i) * 0.1;
        }
        return all;
    }

    public static void main(String[] args) {
        check("elytrafly: config defaults and registry status", AcCfg.dbl("tune.elytrafly.minSec") == 3.0 && AcCfg.dbl("tune.elytrafly.minSpeed") == 8.0
                && AcCheck.get("elytrafly").impl == AcCheck.Impl.LIMITED);
        check("elytrafly: 20 blocks/s level for 4.5 s, no rocket -> elytrafly", has(glide(45, i -> 20, i -> 0, null)));
        check("elytrafly: 20 blocks/s rising 3 blocks/s with constant speed -> elytrafly", has(glide(45, i -> 20, i -> 3, null)));
        check("elytrafly: rocket in hand -> nothing", !has(glide(45, i -> 20, i -> 0, (i, a) -> a.rocketHeld = AcMove.YES)));
        check("elytrafly: rocket in hand for the first second, then put away (6 s grace) -> nothing", !has(glide(65, i -> 20, i -> 0, (i, a) -> a.rocketHeld = i < 10 ? AcMove.YES : AcMove.NO)));
        check("elytrafly: rocket state unknown -> nothing", !has(glide(45, i -> 20, i -> 0, (i, a) -> a.rocketHeld = AcMove.UNKNOWN)));
        check("elytrafly: normal glide (sinking 4 blocks/s, speed 20 -> 26) -> nothing", !has(glide(45, i -> 20 + i * 0.13, i -> -4, null)));
        check("elytrafly: level flight losing speed like real drag (22 -> 12) -> nothing", !has(glide(45, i -> 22 - i * 0.22, i -> 0, null)));
        check("elytrafly: pull-up after a dive (speed 40 -> 22, rising 8 blocks/s) -> nothing", !has(glide(45, i -> 40 - i * 0.4, i -> 8, null)));
        check("elytrafly: slow (5 blocks/s) level gliding is not judged -> nothing", !has(glide(45, i -> 5, i -> 0, null)));
        check("elytrafly: not gliding -> nothing", !has(glide(45, i -> 20, i -> 0, (i, a) -> a.gliding = AcMove.NO)));
        check("elytrafly: gliding state unknown -> nothing", !has(glide(45, i -> 20, i -> 0, (i, a) -> a.gliding = AcMove.UNKNOWN)));
        check("elytrafly: creative flight -> nothing", !has(glide(45, i -> 20, i -> 0, (i, a) -> a.flying = AcMove.YES)));
        check("elytrafly: in a vehicle -> nothing", !has(glide(45, i -> 20, i -> 0, (i, a) -> a.vehicle = AcMove.YES)));
        check("elytrafly: wall contact every 2 s restarts the stretch -> nothing", !has(glide(60, i -> 20, i -> 0, (i, a) -> a.hCollide = i % 20 == 19 ? AcMove.YES : AcMove.NO)));
        check("elytrafly: 2 s only (below the 3 s stretch) -> nothing", !has(glide(22, i -> 20, i -> 0, null)));
        check("elytrafly: leniency 3.0 raises the minimum speed to 24 -> nothing", !has(lenient(3.0)));
        List<AcFinding> f = glide(100, i -> 20, i -> 0, null);
        long n = f.stream().filter(a -> a.check.equals("elytrafly")).count();
        check("elytrafly: 10 s of hacking gives one finding per stretch, not per sample", n >= 2 && n <= 4);
        System.out.println();
        System.out.println("RESULT: " + pass + " passed, " + fail + " failed");
        if (fail > 0) {
            for (String s : FAILED) System.out.println("  FAILED: " + s);
            System.exit(1);
        }
    }

    static List<AcFinding> lenient(double len) {
        AcMove.State st = new AcMove.State();
        AcCtx c = AcTests5.ctx();
        c.leniency = len;
        List<AcFinding> all = new ArrayList<>();
        double x = 0;
        for (int i = 0; i < 45; i++) {
            AcMove.Sample a = AcTests.sample(1000 + i * 100L, x, 200, 0);
            a.onGround = AcMove.NO;
            a.gliding = AcMove.YES;
            a.rocketHeld = AcMove.NO;
            a.hCollide = AcMove.NO;
            all.addAll(AcMove.onSample(st, a, c));
            x += 2.0;
        }
        return all;
    }
}
