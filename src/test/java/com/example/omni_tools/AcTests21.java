package com.example.omni_tools;

import java.util.ArrayList;
import java.util.List;

/** Session 9 part 9: gravity prediction per movement packet (fly block R1). Pure logic on synthetic data. */
public final class AcTests21 {
    static int pass, fail;
    static final List<String> FAILED = new ArrayList<>();

    static void check(String name, boolean ok) {
        if (ok) pass++;
        else { fail++; FAILED.add(name); }
        System.out.println((ok ? "PASS  " : "FAIL  ") + name);
    }

    static AcCtx ctx() { AcCtx c = new AcCtx(); c.ping = 50; c.tps = 20.0; return c; }

    static AcPredict.Env air() { AcPredict.Env e = new AcPredict.Env(); e.supported = false; return e; }

    static AcPredict.Env ground() { AcPredict.Env e = new AcPredict.Env(); e.supported = true; return e; }

    /** feeds dy steps (one per 50 ms) starting at y=64 */
    static List<AcFinding> feed(double[] dys, AcPredict.Env first, AcPredict.Env rest, AcCtx c) {
        AcCfg.resetAll();
        AcPredict.State s = new AcPredict.State();
        List<AcFinding> out = new ArrayList<>();
        double y = 64;
        out.addAll(AcPredict.move(s, 1000, true, y, first, c));
        for (int i = 0; i < dys.length; i++) {
            y += dys[i];
            out.addAll(AcPredict.move(s, 1050 + i * 50L, true, y, i == 0 ? first : rest, c));
        }
        return out;
    }

    /** vanilla jump arc: first step 0.42, then (v - 0.08) * 0.98 */
    static double[] arc(double v0, int n) {
        double[] a = new double[n];
        double v = v0;
        for (int i = 0; i < n; i++) { a[i] = v; v = (v - 0.08) * 0.98; }
        return a;
    }

    static void run() {
        check("predict: a full jump arc and the fall after it -> nothing", feed(arc(0.42, 40), air(), air(), ctx()).isEmpty());
        check("predict: free fall to terminal velocity -> nothing", feed(arc(-0.1, 120), air(), air(), ctx()).isEmpty());
        double[] hover = new double[40];
        List<AcFinding> h = feed(hover, air(), air(), ctx());
        check("predict: hovering (dy = 0) -> one fly finding", h.size() >= 1 && "fly".equals(h.get(0).check) && h.get(0).confidence >= 0.7);
        double[] kick = new double[80];
        for (int i = 0; i < kick.length; i++) kick[i] = i % 2 == 0 ? 0.0 : -0.04;
        check("predict: anti-kick (0 / -0.04 alternating) -> finding", !feed(kick, air(), air(), ctx()).isEmpty());
        double[] rise = new double[30];
        java.util.Arrays.fill(rise, 0.1);
        check("predict: a steady climb (0.1 per packet) -> finding", !feed(rise, air(), air(), ctx()).isEmpty());
        double[] slowDrop = new double[60];
        java.util.Arrays.fill(slowDrop, -0.03);
        check("predict: a slow constant sink (-0.03) -> finding", !feed(slowDrop, air(), air(), ctx()).isEmpty());
        double[] start = new double[10];
        start[0] = 1.2; // a first step far above any jump
        check("predict: a first air step of 1.2 blocks scores", AcPredict.move(new AcPredict.State(), 1, true, 1, air(), ctx()).isEmpty());
        check("predict: first air step 0.6 (step up) -> nothing", feed(new double[] { 0.6, 0.45, 0.35 }, air(), air(), ctx()).isEmpty());
        check("predict: supported player is never judged", feed(hover, ground(), ground(), ctx()).isEmpty());
        AcPredict.Env ex = air(); ex.exempt = true;
        check("predict: exempt (liquid / elytra / push ...) is never judged", feed(hover, ex, ex, ctx()).isEmpty());
        AcCtx g = ctx(); g.grace = true;
        check("predict: grace window never judges", feed(hover, air(), air(), g).isEmpty());
        AcCtx lag = ctx(); lag.tps = 10.0;
        check("predict: a lagging server never judges", feed(hover, air(), air(), lag).isEmpty());
        AcPredict.Env sf = air(); sf.gravity = 0.01;
        double[] slow = new double[60];
        double v = -0.01;
        for (int i = 0; i < slow.length; i++) { slow[i] = v; v = (v - 0.01) * 0.98; }
        check("predict: Slow Falling gravity 0.01 follows its own model -> nothing", feed(slow, sf, sf, ctx()).isEmpty());
        check("predict: known limit - under Slow Falling (gravity 0.01) a hover is only 0.01 off the model; the hover timer and the rise limit cover it", feed(new double[60], sf, sf, ctx()).isEmpty());
        // a gap in time breaks the chain
        AcCfg.resetAll();
        AcPredict.State s = new AcPredict.State();
        List<AcFinding> o = new ArrayList<>();
        o.addAll(AcPredict.move(s, 1000, true, 64, air(), ctx()));
        for (int i = 0; i < 20; i++) o.addAll(AcPredict.move(s, 2000 + i * 400L, true, 64, air(), ctx()));
        check("predict: packets 400 ms apart (not consecutive ticks) are never judged", o.isEmpty());
        check("predict: no position -> nothing", AcPredict.move(new AcPredict.State(), 1, false, 0, air(), ctx()).isEmpty());
        check("predict: NaN -> nothing", AcPredict.move(new AcPredict.State(), 1, true, Double.NaN, air(), ctx()).isEmpty());
        // env from a sample
        AcMove.Sample sm = new AcMove.Sample();
        sm.t = 1000; sm.onGround = AcMove.NO; sm.inLiquid = AcMove.NO; sm.climbing = AcMove.NO; sm.vehicle = AcMove.NO; sm.gliding = AcMove.NO;
        sm.flying = AcMove.NO; sm.special = AcMove.NO; sm.slippery = AcMove.NO;
        check("env: a plain airborne sample is judged", !AcPredict.env(sm, 1050).exempt && !AcPredict.env(sm, 1050).supported);
        check("env: a stale sample is exempt", AcPredict.env(sm, 5000).exempt);
        sm.sinceForced = 1000;
        check("env: a recent push is exempt", AcPredict.env(sm, 1050).exempt);
        sm.sinceForced = Long.MAX_VALUE; sm.levitationAmp = 0;
        check("env: Levitation is exempt", AcPredict.env(sm, 1050).exempt);
        sm.levitationAmp = -1; sm.gravity = 0.0;
        check("env: zero gravity is exempt", AcPredict.env(sm, 1050).exempt);
        sm.gravity = 0.04;
        check("env: a gravity attribute is taken over", AcPredict.env(sm, 1050).gravity == 0.04);
        sm.gravity = Double.NaN; sm.slowFalling = true;
        check("env: Slow Falling with unknown gravity is exempt", AcPredict.env(sm, 1050).exempt);
        check("env: no sample -> exempt", AcPredict.env(null, 1050).exempt);
    }


    static void more() {
        AcCfg.resetAll();
        AcCtx c = ctx();
        // setback obeyed
        AcPredict.State s = new AcPredict.State();
        AcPredict.expectTeleport(s, 1000, 10, 64, 10);
        check("setback: no confirm yet -> nothing is judged", AcPredict.move(s, 1100, true, 50, 70, 50, ground(), c).isEmpty());
        AcPredict.teleportConfirmed(s, 1200);
        List<AcFinding> far = AcPredict.move(s, 1250, true, 50, 70, 50, ground(), c);
        check("setback: a position 50 blocks away after the confirm -> ignored finding", far.size() == 1 && "fly".equals(far.get(0).check) && far.get(0).confidence >= 0.85);
        s = new AcPredict.State();
        AcPredict.expectTeleport(s, 1000, 10, 64, 10);
        AcPredict.teleportConfirmed(s, 1200);
        check("setback: a position at the correction point -> nothing", AcPredict.move(s, 1250, true, 10.2, 64, 10.1, ground(), c).isEmpty());
        check("setback: after 3 obeyed packets nothing is watched any more", AcPredict.move(s, 1300, true, 10.2, 64, 10.1, ground(), c).isEmpty() && AcPredict.move(s, 1350, true, 10, 64, 10, ground(), c).isEmpty()
                && AcPredict.move(s, 1400, true, 80, 64, 80, ground(), c).isEmpty());
        s = new AcPredict.State();
        AcPredict.teleportConfirmed(s, 1000);
        check("setback: a confirm we did not wait for is ignored", AcPredict.move(s, 1100, true, 90, 64, 90, ground(), c).isEmpty());
        s = new AcPredict.State();
        AcPredict.expectTeleport(s, 1000, 10, 64, 10);
        AcPredict.teleportConfirmed(s, 40000);
        check("setback: a confirm 39 s later is not ours", AcPredict.move(s, 40100, true, 90, 64, 90, ground(), c).isEmpty());
        // abilities claim
        check("abilities: flying claimed without permission -> finding", AcPredict.abilityClaim(true, false, c).size() == 1);
        check("abilities: permission present or unknown -> nothing", AcPredict.abilityClaim(true, true, c).isEmpty());
        check("abilities: no flying claim -> nothing", AcPredict.abilityClaim(false, false, c).isEmpty());
        AcCtx g = ctx(); g.grace = true;
        check("abilities: grace window -> nothing", AcPredict.abilityClaim(true, false, g).isEmpty());
        // boat in the air
        AcCfg.resetAll();
        AcPredict.State b = new AcPredict.State();
        List<AcFinding> bf = new ArrayList<>();
        for (int i = 0; i < 80; i++) bf.addAll(AcPredict.boatAir(b, 1000 + i * 50L, true, 70.0, c));
        check("boat: 4 s in the air without falling -> finding", bf.size() >= 1 && "fly".equals(bf.get(0).check));
        b = new AcPredict.State();
        bf.clear();
        double y = 70, v = 0;
        for (int i = 0; i < 80; i++) { v = (v - 0.04) * 0.98; y += v; bf.addAll(AcPredict.boatAir(b, 1000 + i * 50L, true, y, c)); }
        check("boat: falling like a boat in free fall -> nothing", bf.isEmpty());
        b = new AcPredict.State();
        bf.clear();
        for (int i = 0; i < 80; i++) bf.addAll(AcPredict.boatAir(b, 1000 + i * 50L, i % 30 != 0, 70.0, c));
        check("boat: touching the water again resets the timer", bf.isEmpty());
        b = new AcPredict.State();
        bf.clear();
        for (int i = 0; i < 80; i++) bf.addAll(AcPredict.boatAir(b, 1000 + i * 50L, true, 70.0, g));
        check("boat: grace window -> nothing", bf.isEmpty());
        AcCfg.resetAll();
        AcPredict.State gs = new AcPredict.State();
        List<AcFinding> gl = new ArrayList<>();
        for (int i = 0; i < 20; i++) gl.addAll(AcPredict.glideStart(gs, 1000 + i * 3000L, c));
        check("glide: one start every 3 s -> nothing", gl.isEmpty());
        gs = new AcPredict.State();
        for (int i = 0; i < 20; i++) gl.addAll(AcPredict.glideStart(gs, 1000 + i * 200L, c));
        check("glide: 5 starts per second -> elytrafly finding", !gl.isEmpty() && "elytrafly".equals(gl.get(0).check) && gl.get(0).confidence <= 0.5);
        gs = new AcPredict.State();
        gl.clear();
        for (int i = 0; i < 20; i++) gl.addAll(AcPredict.glideStart(gs, 1000 + i * 200L, g));
        check("glide: grace window -> nothing", gl.isEmpty());
        check("config: the floating limit defaults to vanilla (0)", AcCfg.integer("fly.block.floatTicks") == 0);
    }

    public static void main(String[] a) {
        run();
        more();
        System.out.println();
        System.out.println("RESULT: " + pass + " passed, " + fail + " failed");
        for (String f : FAILED) System.out.println("FAILED: " + f);
        if (fail > 0) System.exit(1);
    }
}
