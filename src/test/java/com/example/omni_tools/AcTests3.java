package com.example.omni_tools;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.class_1291;
import net.minecraft.class_1293;
import net.minecraft.class_1320;
import net.minecraft.class_3222;
import net.minecraft.class_5134;
import net.minecraft.class_6880;

/**
 * Session 3 tests: potion effects (Speed, Jump Boost, Levitation, Slow Falling) and the reach attributes.
 * Pure logic (AcMove / AcCombat / AcWorld / AcCtx) on synthetic numbers + the AcMc glue against STUB classes written from the dump signatures.
 * Trajectories are produced by a small model of vanilla physics (jump speed 0.42 + 0.1 per Jump Boost level, gravity 0.08, drag 0.98, slow-fall gravity 0.01,
 * Levitation 0.05 blocks/tick per level). That model is NOT the real game: these tests prove the decision logic, not the behaviour on a real server.
 */
public final class AcTests3 {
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

    static boolean has(List<AcFinding> l, String check) {
        for (AcFinding f : l) if (f.check.equals(check)) return true;
        return false;
    }

    static AcCtx ctx() { return new AcCtx(); }

    static AcMove.Sample sample(long t, double x, double y, double z) { return AcTests.sample(t, x, y, z); }

    public static void main(String[] args) {
        speed();
        jumpBoost();
        levitation();
        slowFalling();
        reach();
        glue();
        System.out.println();
        System.out.println("RESULT: " + pass + " passed, " + fail + " failed");
        if (fail > 0) {
            for (String s : FAILED) System.out.println("  FAILED: " + s);
            System.exit(1);
        }
    }

    // ---------------- speed ----------------
    static void speed() {
        AcCfg.resetAll();
        check("effects: speedFactor none = 1, Speed I = 1.2, Speed II = 1.4", AcMove.speedFactor(-1) == 1.0 && Math.abs(AcMove.speedFactor(0) - 1.2) < 1e-9 && Math.abs(AcMove.speedFactor(1) - 1.4) < 1e-9);
        check("effects: speedFactor with absurd amplifier stays finite", Double.isFinite(AcMove.speedFactor(Integer.MAX_VALUE)) && AcMove.speedFactor(Integer.MAX_VALUE) < 100);
        AcMove.State st = new AcMove.State();
        check("speed: 20 blocks/s without an effect (limit 12) -> speed", has(AcTests.run(st, 20.0, 3, null), "speed"));
        st = new AcMove.State();
        check("speed: 16 blocks/s with Speed II (limit 16.8) -> nothing", !has(AcTests.run(st, 16.0, 3, s -> s.speedAmp = 1), "speed"));
        st = new AcMove.State();
        check("speed: 20 blocks/s with only Speed I (limit 14.4) -> speed", has(AcTests.run(st, 20.0, 3, s -> s.speedAmp = 0), "speed"));
        st = new AcMove.State();
        check("speed: 40 blocks/s is still flagged with Speed II", has(AcTests.run(st, 40.0, 3, s -> s.speedAmp = 1), "speed"));
        // the highest level inside the window counts (the effect may be refreshed or run out)
        st = new AcMove.State();
        int[] n = { 0 };
        check("speed: Speed II present only in part of the window still counts", !has(AcTests.run(st, 16.0, 3, s -> s.speedAmp = (n[0]++ % 2 == 0) ? 1 : -1), "speed"));
        // unreadable effects keep the old, softer confidence
        st = new AcMove.State();
        List<AcFinding> unk = AcTests.run(st, 20.0, 3, s -> s.effectsKnown = false);
        boolean lowConf = false;
        for (AcFinding f : unk) if (f.check.equals("speed") && f.confidence <= 0.5) lowConf = true;
        check("speed: unreadable effects -> finding with lower confidence", lowConf);
        // Bedrock leniency still multiplies
        AcCtx bed = ctx();
        bed.leniency = 1.5;
        st = new AcMove.State();
        boolean f = false;
        double x = 0;
        for (int i = 0; i < 30; i++) {
            x += 2.4; // 24 blocks/s
            AcMove.Sample s = sample(1100 + i * 100L, x, 64, 0);
            s.speedAmp = 1;
            f |= has(AcMove.onSample(st, s, bed), "speed");
        }
        check("speed: Bedrock leniency x Speed II both apply (24 blocks/s vs limit 25.2)", !f);
    }

    // ---------------- jump boost ----------------
    /** A physical jump (100 ms samples = 2 ticks). Samples carry the given jump amplifier for the first 'effectSamples' samples (-1 = all). */
    static List<AcFinding> jump(int physicsAmp, int reportedAmp, int effectSamples) {
        AcMove.State st = new AcMove.State();
        List<AcFinding> all = new ArrayList<>();
        double v = 0.42 + (physicsAmp < 0 ? 0 : 0.1 * (physicsAmp + 1)), y = 64;
        List<Double> ys = new ArrayList<>();
        ys.add(y);
        for (int tick = 0; tick < 400; tick++) {
            y += v;
            v = (v - 0.08) * 0.98;
            if (y <= 64 && v < 0) {
                y = 64;
                if (tick % 2 == 1) { ys.add(y); break; }
            }
            if (tick % 2 == 1) ys.add(y);
        }
        for (int i = 0; i < ys.size(); i++) {
            AcMove.Sample s = sample(1100 + i * 100L, 0, ys.get(i), 0);
            boolean air = i > 0 && i < ys.size() - 1 && ys.get(i) > 64;
            s.onGround = air ? AcMove.NO : AcMove.YES;
            s.jumpAmp = (effectSamples < 0 || i < effectSamples) ? reportedAmp : -1;
            all.addAll(AcMove.onSample(st, s, ctx()));
        }
        return all;
    }

    static void jumpBoost() {
        AcCfg.resetAll();
        check("jump boost: model peaks are 1.25 / 1.84 / 2.52 / 5.10 blocks", Math.abs(AcMove.jumpHeight(-1) - 1.252) < 0.01 && Math.abs(AcMove.jumpHeight(0) - 1.836) < 0.01
                && Math.abs(AcMove.jumpHeight(1) - 2.517) < 0.01 && Math.abs(AcMove.jumpHeight(4) - 5.103) < 0.01);
        check("jump boost: allowance without the effect is the old 4.5", Math.abs(AcMove.riseAllowance(-1) - 4.5) < 1e-9);
        check("jump boost: allowance grows with the level and stays finite", AcMove.riseAllowance(4) > AcMove.riseAllowance(1) && Double.isFinite(AcMove.riseAllowance(Integer.MAX_VALUE)));
        check("jump boost: a normal jump -> nothing", jump(-1, -1, -1).isEmpty());
        check("jump boost: Jump Boost V jump with the effect read -> nothing", jump(4, 4, -1).isEmpty());
        check("jump boost: effect runs out in the middle of the jump -> still nothing", jump(4, 4, 3).isEmpty());
        // a hacked rise of 12 blocks is still caught with Jump Boost V (allowance is about 8.4)
        AcMove.State st = new AcMove.State();
        List<AcFinding> rise = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            AcMove.Sample s = sample(1100 + i * 100L, 0, 64 + i * 0.4, 0);
            s.onGround = AcMove.NO;
            s.jumpAmp = 4;
            rise.addAll(AcMove.onSample(st, s, ctx()));
        }
        check("jump boost: rising 12 blocks is still 'vertical' with Jump Boost V", has(rise, "vertical"));
        // applyEffect max rule
        AcMove.Sample s = new AcMove.Sample();
        AcMc.applyEffect(s, "minecraft:jump_boost", 1);
        AcMc.applyEffect(s, "minecraft:jump_boost", 3);
        AcMc.applyEffect(s, "minecraft:jump_boost", 2);
        check("jump boost: highest amplifier is kept", s.jumpAmp == 3);
    }

    // ---------------- levitation ----------------
    static void levitation() {
        AcCfg.resetAll();
        // Levitation II (amp 1) lifts about 2 blocks/s: 5 seconds = 10 blocks, no ground contact
        AcMove.State st = new AcMove.State();
        List<AcFinding> up = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            AcMove.Sample s = sample(1100 + i * 100L, 0, 64 + i * 0.2, 0);
            s.onGround = AcMove.NO;
            s.levitationAmp = 1;
            up.addAll(AcMove.onSample(st, s, ctx()));
        }
        check("levitation: 10 blocks of lift while the effect is active -> nothing", up.isEmpty());
        st = new AcMove.State();
        up.clear();
        for (int i = 0; i < 50; i++) {
            AcMove.Sample s = sample(1100 + i * 100L, 0, 64 + i * 0.2, 0);
            s.onGround = AcMove.NO;
            up.addAll(AcMove.onSample(st, s, ctx()));
        }
        check("levitation: the same lift WITHOUT the effect -> vertical", has(up, "vertical"));
        // after the effect ends the air checks stay quiet for the grace time, then hovering is judged again
        st = new AcMove.State();
        List<AcFinding> inGrace = new ArrayList<>(), later = new ArrayList<>();
        long endT = 0;
        for (int i = 0; i < 30; i++) { // 3 s of Levitation, then 9 s of hovering with no effect
            AcMove.Sample s = sample(1100 + i * 100L, 0, 64 + i * 0.1, 0);
            s.onGround = AcMove.NO;
            s.levitationAmp = 0;
            AcMove.onSample(st, s, ctx());
            endT = s.t;
        }
        double hoverY = 64 + 3.0;
        for (int i = 1; i <= 90; i++) {
            AcMove.Sample s = sample(endT + i * 100L, 0, hoverY, 0);
            s.onGround = AcMove.NO;
            List<AcFinding> r = AcMove.onSample(st, s, ctx());
            if (i * 100L < AcMove.LEVITATION_GRACE_MS) inGrace.addAll(r);
            else later.addAll(r);
        }
        check("levitation: nothing is judged inside the grace time after it ends", inGrace.isEmpty());
        check("levitation: hovering after the grace time is judged again -> fly", has(later, "fly"));
        // a player can not pretend: the effect comes from the server, a missing effect is simply -1
        AcMove.Sample e = new AcMove.Sample();
        AcMc.applyEffect(e, "minecraft:levitation", 2);
        check("levitation: applyEffect stores the amplifier", e.levitationAmp == 2);
    }

    // ---------------- slow falling ----------------
    static void slowFalling() {
        AcCfg.resetAll();
        // fall from a ledge with gravity 0.01 (drag 0.98) for 6 s, no ground contact
        for (String hover : new String[] { "2.0", "0.5" }) {
            AcCfg.set("tune.fly.maxHoverSec", hover);
            AcMove.State st = new AcMove.State();
            List<AcFinding> all = new ArrayList<>();
            double v = 0, y = 200;
            for (int i = 0; i < 60; i++) {
                for (int k = 0; k < 2; k++) {
                    y += v;
                    v = (v - 0.01) * 0.98;
                }
                AcMove.Sample s = sample(1100 + i * 100L, 0, y, 0);
                s.onGround = AcMove.NO;
                s.slowFalling = true;
                all.addAll(AcMove.onSample(st, s, ctx()));
            }
            check("slow falling: a real slow fall is not 'fly' (maxHoverSec " + hover + ")", !has(all, "fly") && !has(all, "vertical"));
        }
        AcCfg.reset("tune.fly.maxHoverSec");
        AcMove.State st = new AcMove.State();
        List<AcFinding> hov = AcTests.run(st, 0.0, 5, s -> {
            s.onGround = AcMove.NO;
            s.slowFalling = true;
        });
        check("slow falling: hovering in place is STILL 'fly' with the effect", has(hov, "fly"));
        AcMove.Sample s = new AcMove.Sample();
        AcMc.applyEffect(s, "minecraft:slow_falling", 0);
        check("slow falling: applyEffect sets the flag", s.slowFalling);
    }

    // ---------------- reach attributes ----------------
    static AcCombat.State fresh() { return new AcCombat.State(); }

    static List<AcFinding> hitRange(double dist, double entityRange) {
        AcCtx c = ctx();
        c.ping = 50;
        c.entityRange = entityRange;
        return AcTests.hit(fresh(), 1000, 1, dist, 0f, c);
    }

    static void reach() {
        AcCfg.resetAll();
        check("ctx: bonus is 0 when the attribute is unknown (NaN)", ctx().entityReachBonus() == 0 && ctx().blockReachBonus() == 0);
        AcCtx c = ctx();
        c.entityRange = 6.0;
        c.blockRange = 9.5;
        check("ctx: bonus = attribute - vanilla value (3.0 / 4.5)", Math.abs(c.entityReachBonus() - 3.0) < 1e-9 && Math.abs(c.blockReachBonus() - 5.0) < 1e-9);
        c.entityRange = 1.0;
        c.blockRange = 2.0;
        check("ctx: a LOWER attribute never tightens the limit", c.entityReachBonus() == 0 && c.blockReachBonus() == 0);
        c.entityRange = 1000;
        check("ctx: absurd attribute value is capped at the game's own maximum (64)", Math.abs(c.entityReachBonus() - 61.0) < 1e-9);
        c.entityRange = Double.POSITIVE_INFINITY;
        check("ctx: infinite attribute is capped too", Math.abs(c.entityReachBonus() - 61.0) < 1e-9);

        check("reach: 4.5 blocks with the vanilla range -> reach", has(hitRange(4.5, 3.0), "reach"));
        check("reach: 4.5 blocks with an unreadable attribute (NaN) -> reach (same as before)", has(hitRange(4.5, Double.NaN), "reach"));
        check("reach: 4.5 blocks with range 6 (a reach modifier on the player) -> nothing", !has(hitRange(4.5, 6.0), "reach"));
        check("reach: 8 blocks with range 6 -> still reach", has(hitRange(8.0, 6.0), "reach"));
        check("reach: lower attribute (range 1) does not change the 4.5 verdict", has(hitRange(4.5, 1.0), "reach"));
        check("reach: 3.0 blocks with range 1 -> nothing (no tightening)", !has(hitRange(3.0, 1.0), "reach"));

        AcWorld.State w = new AcWorld.State();
        AcCtx b = ctx();
        check("block reach: 9 blocks, vanilla -> blockreach", has(AcWorld.onBreak(w, 1000, 9.0, AcWorld.Kind.OTHER, b), "blockreach"));
        b.blockRange = 10.0;
        check("block reach: 9 blocks with block range 10 -> nothing", !has(AcWorld.onBreak(new AcWorld.State(), 1000, 9.0, AcWorld.Kind.OTHER, b), "blockreach"));
        check("block reach: 16 blocks with block range 10 -> still blockreach", has(AcWorld.onBreak(new AcWorld.State(), 1000, 16.0, AcWorld.Kind.OTHER, b), "blockreach"));
        check("invalid place: 9 blocks with block range 10 -> nothing", !has(AcWorld.onPlace(new AcWorld.State(), 1000, 9.0, b), "invalidplace"));
        check("invalid place: 9 blocks, vanilla -> invalidplace", has(AcWorld.onPlace(new AcWorld.State(), 1000, 9.0, ctx()), "invalidplace"));
    }

    // ---------------- glue against stubs written from the dump signatures ----------------
    /** Stub player: effects and attributes come from fields. */
    static final class FakePlayer extends class_3222 {
        Map<class_6880<class_1291>, class_1293> effects = new HashMap<>();
        double entity = 3.0, block = 4.5;
        boolean throwOnAttr;

        @Override public Map<class_6880<class_1291>, class_1293> method_6088() { return effects; }

        @Override public double method_45325(class_6880<class_1320> a) {
            if (throwOnAttr) throw new IllegalStateException("simulated failure");
            return a == class_5134.field_47759 ? entity : a == class_5134.field_47758 ? block : 0;
        }
    }

    static class_1293 effect(String id, int amp) {
        class_6880<class_1291> type = new class_6880<>() {
            @Override public String method_55840() { return id; }
        };
        return new class_1293() {
            @Override public class_6880<class_1291> method_5579() { return type; }

            @Override public int method_5578() { return amp; }
        };
    }

    static void put(FakePlayer p, String id, int amp) {
        class_1293 e = effect(id, amp);
        p.effects.put(e.method_5579(), e);
    }

    static void glue() {
        AcMove.Sample s = new AcMove.Sample();
        AcMc.applyEffect(s, null, 3);
        AcMc.applyEffect(s, "minecraft:regeneration", 3);
        AcMc.applyEffect(s, "minecraft:slowness", 3);
        check("glue: other effects and null are ignored", s.speedAmp == -1 && s.jumpAmp == -1 && s.levitationAmp == -1 && !s.slowFalling);

        FakePlayer p = new FakePlayer();
        put(p, "minecraft:speed", 1);
        put(p, "minecraft:jump_boost", 4);
        put(p, "minecraft:levitation", 0);
        put(p, "minecraft:slow_falling", 0);
        put(p, "minecraft:night_vision", 0);
        s = new AcMove.Sample();
        AcMc.readEffects(p, s);
        check("glue: all four effects are read through the stub player", s.effectsKnown && s.speedAmp == 1 && s.jumpAmp == 4 && s.levitationAmp == 0 && s.slowFalling);
        check("glue: another effect does not mark the sample 'special' any more", s.special == AcMove.UNKNOWN);

        s = new AcMove.Sample();
        AcMc.readEffects(new FakePlayer(), s);
        check("glue: no effects -> known, all levels -1", s.effectsKnown && s.speedAmp == -1 && s.jumpAmp == -1 && s.levitationAmp == -1 && !s.slowFalling);

        AcCtx c = ctx();
        FakePlayer r = new FakePlayer();
        r.entity = 6.0;
        r.block = 9.0;
        AcMc.readRanges(r, c);
        check("glue: both ranges are read from the attributes", c.entityRange == 6.0 && c.blockRange == 9.0);
        c = ctx();
        r.throwOnAttr = true;
        AcMc.readRanges(r, c);
        check("glue: a failing attribute read leaves NaN (vanilla limits apply)", Double.isNaN(c.entityRange) && Double.isNaN(c.blockRange) && c.entityReachBonus() == 0);
        boolean report = false;
        for (String l : AcMc.signalReport(null)) if (l.startsWith("interaction range attributes: ")) report = true;
        check("glue: the Signals report has an attribute line", report);
    }
}
