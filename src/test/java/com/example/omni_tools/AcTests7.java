package com.example.omni_tools;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Session 5: NoSlow. Synthetic trajectories (100 ms samples): they prove the decision logic only, not that the real game reports
 * the item-use state the way the glue assumes.
 */
public final class AcTests7 {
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

    /** n samples at 100 ms, moving along x at 'bps' blocks/second; f edits each sample (index, sample). */
    static List<AcMove.Sample> run(int n, double bps, java.util.function.BiConsumer<Integer, AcMove.Sample> f) {
        List<AcMove.Sample> l = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            AcMove.Sample a = AcTests.sample(1000 + i * 100L, i * bps * 0.1, 64, 0);
            a.usingSlow = AcMove.YES;
            if (f != null) f.accept(i, a);
            l.add(a);
        }
        return l;
    }

    static Consumer<AcMove.Sample> none() { return x -> { }; }

    static List<AcFinding> feed(List<AcMove.Sample> l) { return AcTests5.feed(new AcMove.State(), l); }

    public static void main(String[] args) {
        check("noslow: config defaults (2.5 blocks/s, 800 ms) and registry status", AcCfg.dbl("tune.noslow.maxBlocksPerSec") == 2.5
                && AcCfg.dbl("tune.noslow.minUseMs") == 800 && AcCheck.get("noslow").impl == AcCheck.Impl.LIMITED);
        check("noslow: 5 blocks/s on the ground while using a bow for 3 s -> noslow", has(feed(run(30, 5.0, null)), "noslow"));
        check("noslow: 0.9 blocks/s (vanilla slowed walk) -> nothing", !has(feed(run(40, 0.9, null)), "noslow"));
        check("noslow: 5 blocks/s without using an item -> nothing", !has(feed(run(30, 5.0, (i, a) -> a.usingSlow = AcMove.NO)), "noslow"));
        check("noslow: item use state unknown -> nothing", !has(feed(run(30, 5.0, (i, a) -> a.usingSlow = AcMove.UNKNOWN)), "noslow"));
        check("noslow: only 0.7 s of use (below 800 ms) -> nothing", !has(feed(run(8, 5.0, null)), "noslow"));
        check("noslow: on ice -> nothing", !has(feed(run(30, 5.0, (i, a) -> a.slippery = AcMove.YES)), "noslow"));
        check("noslow: in the air while using -> nothing", !has(feed(run(30, 5.0, (i, a) -> a.onGround = AcMove.NO)), "noslow"));
        check("noslow: on-ground unknown -> nothing", !has(feed(run(30, 5.0, (i, a) -> a.onGround = AcMove.UNKNOWN)), "noslow"));
        check("noslow: in a cobweb / special block -> nothing", !has(feed(run(30, 5.0, (i, a) -> a.special = AcMove.YES)), "noslow"));
        check("noslow: in a boat -> nothing", !has(feed(run(30, 5.0, (i, a) -> a.vehicle = AcMove.YES)), "noslow"));
        check("noslow: use interrupted every 0.6 s (restarts the evidence) -> nothing", !has(feed(run(40, 5.0, (i, a) -> a.usingSlow = i % 6 == 5 ? AcMove.NO : AcMove.YES)), "noslow"));
        check("noslow: 3.0 blocks/s with Speed II (limit 3.5) -> nothing", !has(feed(run(30, 3.0, (i, a) -> {
            a.effectsKnown = true;
            a.speedAmp = 1;
        })), "noslow"));
        check("noslow: 3.0 blocks/s without Speed (limit 2.5) -> noslow", has(feed(run(30, 3.0, null)), "noslow"));
        // a sprinter starts using the item: the old speed dies out with ground friction (0.546 per tick = 0.298 per 100 ms), then slowed walking
        List<AcMove.Sample> mom = new ArrayList<>();
        double x = 0, v = 0.56; // 5.6 blocks/s
        for (int i = 0; i < 40; i++) {
            AcMove.Sample a = AcTests.sample(1000 + i * 100L, x, 64, 0);
            a.usingSlow = AcMove.YES;
            mom.add(a);
            v = i < 8 ? v * 0.298 : 0.09;
            x += v;
        }
        check("noslow: sprint speed decaying after the use starts, then 0.9 blocks/s -> nothing", !has(feed(mom), "noslow"));
        List<AcFinding> f = feed(run(60, 6.0, null));
        long n = f.stream().filter(a -> a.check.equals("noslow")).count();
        check("noslow: a long violation repeats only after new evidence (not on every sample)", n >= 2 && n <= 12);
        check("noslow: leniency widens the limit", !has(feedLenient(run(30, 3.0, null), 1.5), "noslow"));
        System.out.println();
        System.out.println("RESULT: " + pass + " passed, " + fail + " failed");
        if (fail > 0) {
            for (String s : FAILED) System.out.println("  FAILED: " + s);
            System.exit(1);
        }
    }

    static List<AcFinding> feedLenient(List<AcMove.Sample> l, double len) {
        List<AcFinding> all = new ArrayList<>();
        AcCtx c = AcTests5.ctx();
        c.leniency = len;
        AcMove.State st = new AcMove.State();
        for (AcMove.Sample x : l) all.addAll(AcMove.onSample(st, x, c));
        return all;
    }
}
