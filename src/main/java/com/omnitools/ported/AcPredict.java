package com.omnitools.ported;

import java.util.List;

/**
 * Gravity prediction per movement packet (pure Java, server thread). Fly clients (Abilities / Velocity flight, anti-kick dips, extra anti-kick packets)
 * keep a player level or rising without support. A client that obeys the rules moves in a way the server can predict from the previous packet:
 * while the player is not supported, the next vertical step is (previous step - gravity) * 0.98. One position packet is one client tick.
 * A packet that stays above that prediction by more than 'tune.fly.predictTol' adds one to a score; a packet that follows it takes a quarter off.
 * 'tune.fly.predictNeed' (default 6) in the score gives one 'fly' finding (the existing fly guard then answers it with a setback, if setbacks are on).
 * Never judged: no support information, liquid, climbing, vehicle, gliding, creative-like flight, special blocks (web, honey, scaffolding, bubble column),
 * ice / slime / honey under the feet, Levitation, a push or a teleportTo in the last seconds, grace, an unsteady server.
 */
final class AcPredict {
    private AcPredict() {}

    static final double DRAG = 0.98;

    static final class State {
        boolean have;
        double lastY, lastDy;
        long lastT;
        int chain;
        double score;
        // setback obeyed? (our own setback target, the confirm, and how many packets after it were looked at)
        boolean expecting, confirmed;
        long tpAt;
        double tx, ty, tz;
        int checked;
        final java.util.ArrayDeque<Long> glideStarts = new java.util.ArrayDeque<>();
        // boat in the air
        long boatAirSince;
        final java.util.ArrayDeque<double[]> boatY = new java.util.ArrayDeque<>();

        void reset() {
            expecting = confirmed = false;
            glideStarts.clear();
            boatAirSince = 0;
            boatY.clear();
            have = false;
            chain = 0;
            score = 0;
            lastDy = 0;
        }
    }

    /** What the server knows about the player right now (from the newest tick sample). */
    static final class Env {
        boolean exempt;
        boolean supported;
        double gravity = 0.08;
        double jumpVel = 0.42;
    }

    static Env env(AcMove.Sample s, long now) {
        Env e = new Env();
        if (s == null || now - s.t > 250) {
            e.exempt = true;
            return e;
        }
        e.supported = s.onGround == AcMove.YES;
        e.exempt = s.onGround == AcMove.UNKNOWN || s.inLiquid != AcMove.NO || s.climbing != AcMove.NO || s.vehicle != AcMove.NO || s.gliding != AcMove.NO
                || s.flying != AcMove.NO || s.special != AcMove.NO || s.slippery != AcMove.NO || s.levitationAmp >= 0
                || s.sinceForced < 2500 || s.sinceTeleport < 1500;
        if (!Double.isNaN(s.gravity)) e.gravity = s.gravity;
        else if (s.slowFalling) e.exempt = true; // gravity unknown and Slow Falling active: no prediction
        if (!Double.isNaN(s.jumpVel)) e.jumpVel = s.jumpVel;
        if (e.gravity < 0.0005) e.exempt = true; // no gravity (entity flag / attribute)
        return e;
    }

    /** y only (no setback check) */
    static List<AcFinding> move(State s, long now, boolean hasPos, double y, Env e, AcCtx c) {
        return move(s, now, hasPos, Double.NaN, y, Double.NaN, e, c);
    }

    /** Our own setback was sent: the player must obey it. */
    static void expectTeleport(State s, long now, double x, double y, double z) {
        s.expecting = true;
        s.confirmed = false;
        s.tpAt = now;
        s.tx = x;
        s.ty = y;
        s.tz = z;
        s.checked = 0;
        s.have = false; // the chain starts again after the teleportTo
        s.chain = 0;
        s.score = 0;
    }

    /** The client confirmed a teleportTo (any teleportTo id): if we are waiting for our setback, the next position packets are judged. */
    static void teleportConfirmed(State s, long now) {
        if (s.expecting && now - s.tpAt < 15000) {
            s.confirmed = true;
            s.checked = 0;
        } else {
            s.expecting = false;
        }
    }

    /** SETBACK_OBEY blocks: the first packets after the confirm must be near the setback point. Beyond this the client did not apply the correction. */
    static final double OBEY_RADIUS = 2.5;

    static List<AcFinding> move(State s, long now, boolean hasPos, double x, double y, double z, Env e, AcCtx c) {
        if (!hasPos || Double.isNaN(y) || Double.isInfinite(y)) return List.nullToEmpty();
        if (s.expecting && s.confirmed && !Double.isNaN(x) && !Double.isNaN(z)) {
            double d = Math.sqrt((x - s.tx) * (x - s.tx) + (y - s.ty) * (y - s.ty) + (z - s.tz) * (z - s.tz));
            if (d > OBEY_RADIUS) {
                s.expecting = s.confirmed = false;
                s.have = false;
                return List.nullToEmpty(new AcFinding("fly", 3, 0.9, String.format("setback ignored: %.1f blocks from the correction point after confirming it", d)));
            }
            if (++s.checked >= 3) s.expecting = s.confirmed = false;
        }
        if (!s.have) {
            s.have = true;
            s.lastY = y;
            s.lastT = now;
            return List.nullToEmpty();
        }
        double dy = y - s.lastY;
        long gap = now - s.lastT;
        s.lastY = y;
        s.lastT = now;
        if (gap > 250 || e.exempt || e.supported || c.grace || c.unsteady(AcCfg.dbl("perf.pauseBelowTps"), AcCfg.integer("perf.maxPing"))) {
            s.chain = 0;
            if (e.exempt || c.grace) s.score = 0;
            s.lastDy = dy;
            return List.nullToEmpty();
        }
        s.chain++;
        if (s.chain == 1) {
            // first packet in the air: a jump (or a step up that left the ground this tick) may rise this far, nothing more
            double limit = Math.max(e.jumpVel + 0.1, 0.7);
            if (dy > limit) s.score += 2;
        } else {
            double pred = (s.lastDy - e.gravity) * DRAG;
            if (dy - pred > AcCfg.dbl("tune.fly.predictTol")) s.score += 1;
            else s.score = Math.max(0, s.score - 0.25);
        }
        s.lastDy = dy;
        int need = AcCfg.integer("tune.fly.predictNeed");
        if (s.score >= need) {
            double sc = s.score;
            s.score = 0;
            s.chain = 0;
            return List.nullToEmpty(new AcFinding("fly", Math.min(6, 1 + sc * 0.3), 0.7, String.format("vertical movement above gravity prediction (score %.1f, last step %.3f)", sc, dy)));
        }
        return List.nullToEmpty();
    }

    /**
     * A client that claims "flying" (UpdatePlayerAbilities) although the server never allowed flight: vanilla ignores the claim, a normal client never sends it.
     * @param allowedOrUnknown true when flight is allowed or the signal could not be read (then nothing is judged)
     */
    static List<AcFinding> abilityClaim(boolean claimsFlying, boolean allowedOrUnknown, AcCtx c) {
        if (!claimsFlying || allowedOrUnknown || c.grace) return List.nullToEmpty();
        return List.nullToEmpty(new AcFinding("fly", 2, 0.8, "flight claimed in the abilities packet without permission"));
    }

    /**
     * A boat (or other vehicle with a known 'in the air' state) that stays in the air: free fall drops several blocks per second, a hovering BoatFly does not.
     * 'tune.vehicle.airSec' (default 2.5) in the air and less than 1.2 blocks fallen in the last second give one finding.
     * @param inAir the vehicle's own location state says IN_AIR; vehicleY its height
     */
    static List<AcFinding> boatAir(State s, long now, boolean inAir, double vehicleY, AcCtx c) {
        if (!inAir || Double.isNaN(vehicleY) || c.grace || c.unsteady(AcCfg.dbl("perf.pauseBelowTps"), AcCfg.integer("perf.maxPing"))) {
            s.boatAirSince = 0;
            s.boatY.clear();
            return List.nullToEmpty();
        }
        if (s.boatAirSince == 0) s.boatAirSince = now;
        s.boatY.addLast(new double[] { now, vehicleY });
        while (!s.boatY.isEmpty() && now - (long) s.boatY.peekFirst()[0] > 1000) s.boatY.removeFirst();
        double secs = (now - s.boatAirSince) / 1000.0;
        if (secs < AcCfg.dbl("tune.vehicle.airSec") || s.boatY.size() < 5) return List.nullToEmpty();
        double fall = s.boatY.peekFirst()[1] - vehicleY;
        if (fall >= 1.2) return List.nullToEmpty();
        s.boatAirSince = now;
        s.boatY.clear();
        return List.nullToEmpty(new AcFinding("fly", Math.min(5, 1 + secs * 0.3), 0.55, String.format("vehicle %.1f s in the air, fell only %.2f blocks in the last second", secs, fall)));
    }

    /**
     * Start-gliding command spam (Bounce / recast elytra modes send START_FALL_FLYING again and again). A player starts gliding once per jump, so
     * 'tune.elytra.maxStarts' (default 8) commands inside 5 s give one low-confidence elytrafly finding.
     */
    static List<AcFinding> glideStart(State s, long now, AcCtx c) {
        s.glideStarts.addLast(now);
        while (!s.glideStarts.isEmpty() && now - s.glideStarts.peekFirst() > 5000) s.glideStarts.removeFirst();
        int n = s.glideStarts.size();
        if (n < AcCfg.integer("tune.elytra.maxStarts") || c.grace || c.unsteady(AcCfg.dbl("perf.pauseBelowTps"), AcCfg.integer("perf.maxPing"))) return List.nullToEmpty();
        s.glideStarts.clear();
        return List.nullToEmpty(new AcFinding("elytrafly", Math.min(4, 1 + n * 0.1), 0.5, n + " start-gliding commands in 5 seconds"));
    }
}
