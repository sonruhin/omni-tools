package com.example.omni_tools;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import net.minecraft.class_2338;
import net.minecraft.class_243;
import net.minecraft.class_2664;
import net.minecraft.class_2680;
import net.minecraft.class_2708;
import net.minecraft.class_2743;
import net.minecraft.class_2777;
import net.minecraft.class_3218;
import net.minecraft.class_3222;
import net.minecraft.class_3244;

/**
 * Session 3, step b): forced movement (server packets, riptide, piston). Pure logic + the AcMc glue against stubs written from the dump signatures.
 * Packets and blocks here are FAKES: nothing proves the real game sends exactly these packets in these situations.
 */
public final class AcTests4 {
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

    static boolean has(List<AcFinding> l, String check) { return AcTests3.has(l, check); }

    static final UUID ID = new UUID(1, 2); // what the Mc stub returns for every player

    static class FakePlayer extends class_3222 {
        boolean riptide;
        String blockAt = "Block{minecraft:air}";
        double x, y = 64, z;

        @Override public UUID method_5667() { return ID; }
        @Override public boolean method_6123() { return riptide; }
        @Override public double method_23317() { return x; }
        @Override public double method_23318() { return y; }
        @Override public double method_23321() { return z; }
        @Override public class_3218 method_51469() {
            return new class_3218() {
                @Override public class_2680 method_8320(class_2338 p) {
                    return new class_2680() { @Override public String toString() { return blockAt; } };
                }
            };
        }
    }

    static FakePlayer player(int entityId) {
        FakePlayer p = new FakePlayer();
        p.field_id = entityId;
        return p;
    }

    static class_3244 handler(class_3222 p) {
        class_3244 h = new class_3244();
        h.field_14140 = p;
        return h;
    }

    static boolean forcedNow() { return AcMc.sinceForced(ID, System.currentTimeMillis()) < 1000; }

    static void clear() { AcMc.forget(ID); }

    public static void main(String[] args) {
        packets();
        sampling();
        scenarios();
        System.out.println();
        System.out.println("RESULT: " + pass + " passed, " + fail + " failed");
        if (fail > 0) {
            for (String s : FAILED) System.out.println("  FAILED: " + s);
            System.exit(1);
        }
    }

    static void packets() {
        FakePlayer p = player(77);
        class_3244 h = handler(p);
        clear();
        AcMc.outbound(h, new class_2743(77));
        check("packet: velocity update of the player itself -> forced", forcedNow());
        clear();
        AcMc.outbound(h, new class_2743(78));
        check("packet: velocity update of ANOTHER entity -> not forced", !forcedNow());
        clear();
        AcMc.outbound(h, new class_2664(Optional.of(new class_243())));
        check("packet: explosion with knockback for this player (TNT, wind charge) -> forced", forcedNow());
        clear();
        AcMc.outbound(h, new class_2664(Optional.empty()));
        check("packet: explosion without knockback for this player -> not forced", !forcedNow());
        clear();
        AcMc.outbound(h, new class_2708());
        check("packet: position correction / teleport -> forced", forcedNow());
        clear();
        AcMc.outbound(h, new class_2777(77));
        check("packet: entity position of the player itself -> forced", forcedNow());
        clear();
        AcMc.outbound(h, new class_2777(5));
        check("packet: entity position of another entity -> not forced", !forcedNow());
        clear();
        AcMc.outbound(h, "not a packet");
        AcMc.outbound(h, null);
        AcMc.outbound(null, new class_2708());
        AcMc.outbound(new Object(), new class_2708());
        AcMc.outbound(handler(null), new class_2708());
        check("packet: unrelated objects, null handler/packet, handler without player -> nothing, no exception", !forcedNow());
        clear();
        check("packet: sinceForced is MAX when nothing happened", AcMc.sinceForced(ID, System.currentTimeMillis()) == Long.MAX_VALUE);
        AcMc.outbound(h, new class_2708());
        AcMc.forget(ID);
        check("packet: forget (player left) removes the mark", !forcedNow());
    }

    static void sampling() {
        FakePlayer p = player(1);
        clear();
        AcMove.Sample s = AcMc.sample(p, System.currentTimeMillis(), null);
        check("sample: standing player, no riptide -> not forced", s.sinceForced == Long.MAX_VALUE);
        p.riptide = true;
        s = AcMc.sample(p, System.currentTimeMillis(), null);
        check("sample: riptide dash -> forced", s.sinceForced < 1000);
        clear();

        check("piston: moving_piston text is recognised", AcMc.movingPiston("Block{minecraft:moving_piston}[facing=up,type=normal]"));
        check("piston: a plain piston / piston head is NOT forced movement", !AcMc.movingPiston("Block{minecraft:piston}[extended=true]") && !AcMc.movingPiston("Block{minecraft:piston_head}") && !AcMc.movingPiston(null));

        p = player(1);
        p.blockAt = "Block{minecraft:moving_piston}";
        AcMove.Sample prevFar = new AcMove.Sample();
        prevFar.x = -0.9; // moved 0.9 block since the last sample
        prevFar.y = 64;
        s = AcMc.sample(p, System.currentTimeMillis(), prevFar);
        check("piston: moving piston next to a player who moved -> forced", s.sinceForced < 1000);
        clear();
        AcMove.Sample prevNear = new AcMove.Sample();
        prevNear.x = -0.1;
        prevNear.y = 64;
        s = AcMc.sample(p, System.currentTimeMillis(), prevNear);
        check("piston: a player who barely moved is not scanned (no extra cost)", s.sinceForced == Long.MAX_VALUE);
        clear();
        p.blockAt = "Block{minecraft:stone}";
        s = AcMc.sample(p, System.currentTimeMillis(), prevFar);
        check("piston: ordinary blocks -> not forced", s.sinceForced == Long.MAX_VALUE);
        clear();
    }

    /** Logic: a forced launch must not look like Fly / Vertical / Speed; the same path WITHOUT the mark must. */
    static void scenarios() {
        AcCfg.resetAll();
        // wind charge style launch: 14 blocks up in 3 s, no ground contact
        for (boolean forced : new boolean[] { true, false }) {
            AcMove.State st = new AcMove.State();
            List<AcFinding> all = new ArrayList<>();
            for (int i = 0; i < 40; i++) {
                AcMove.Sample s = AcTests.sample(1100 + i * 100L, 0, 64 + Math.min(i, 30) * 0.47, 0);
                s.onGround = AcMove.NO;
                s.sinceForced = forced ? (i * 100L) : Long.MAX_VALUE; // the explosion packet arrived at sample 0
                all.addAll(AcMove.onSample(st, s, AcTests.ctx()));
            }
            check("scenario: launch of 14 blocks " + (forced ? "after a forced-movement mark -> nothing" : "WITHOUT the mark -> vertical"), forced ? all.isEmpty() : has(all, "vertical"));
        }
        // riptide dash 12 blocks/s horizontal... above nothing, but 30 blocks/s is not walking: with the mark it is not judged
        for (boolean forced : new boolean[] { true, false }) {
            AcMove.State st = new AcMove.State();
            List<AcFinding> all = AcTests.run(st, 30.0, 2, s -> s.sinceForced = forced ? 100 : Long.MAX_VALUE);
            check("scenario: 30 blocks/s " + (forced ? "right after a riptide/knockback mark -> nothing" : "without the mark -> speed"), forced ? !has(all, "speed") : has(all, "speed"));
        }
        // a cheater cannot keep the mark alive by himself: the mark only lasts 2.5 s after the last forced event
        AcMove.State st = new AcMove.State();
        List<AcFinding> late = AcTests.run(st, 30.0, 3, s -> s.sinceForced = 2600);
        check("scenario: 2.6 s after the last forced event the speed is judged again", has(late, "speed"));
    }
}
