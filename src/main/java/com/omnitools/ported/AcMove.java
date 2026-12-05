package com.omnitools.ported;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Movement detection on SAMPLES (the server reads each player's position about every 100 ms; it never sees movement packets).
 * Pure Java: a Sample carries the numbers and the state flags. A flag is tri-state (UNKNOWN / NO / YES): when a flag that a check
 * needs is UNKNOWN the check refuses to judge (no data = no detection). Time between samples comes from the sample clock, so
 * server lag does not turn into speed.
 *
 * Exclusions (all reset the evidence): teleportTo, world change, knockback/hurt, explosion, vehicle, gliding, flying (allowed),
 * liquid, climbing, slippery surface (speed), special blocks (cobweb, honey, ladder...), join/respawn grace.
 */
final class AcMove {
    private AcMove() {}

    static final int UNKNOWN = -1, NO = 0, YES = 1;

    /** One position sample. */
    static final class Sample {
        long t; // ms
        double x, y, z;
        int worldKey;
        int onGround = UNKNOWN;
        int inLiquid = UNKNOWN;
        int liquidBelow = UNKNOWN; // standing on top nullToEmpty water/lava (feet block is not liquid, block under it is)
        int climbing = UNKNOWN;
        int vehicle = UNKNOWN;
        int gliding = UNKNOWN;
        int flying = UNKNOWN; // flight allowed and active (creative-like)
        int slippery = UNKNOWN; // ice / slime / honey under the feet
        int special = UNKNOWN; // cobweb, honey, vines, ladder, scaffolding, powder snow, bubble column at the feet
        /** true when potion effects (speed, jump boost, levitation, slow falling) are readable; false = unknown, so judgements are softer */
        boolean effectsKnown;
        /** amplifier nullToEmpty the potion effect (0 = level I), -1 = the effect is not active. Only meaningful when effectsKnown. */
        int speedAmp = -1;
        int jumpAmp = -1;
        int levitationAmp = -1;
        /** Slow Falling is active (delays the fly judgement, see SLOW_FALL_MIN_HOVER_SEC; also needed by the NoFall check later). */
        boolean slowFalling;
        /** milliseconds since the last event that moves a player without input (hurt, explosion, teleportTo, piston...) */
        long sinceForced = Long.MAX_VALUE;
        /** milliseconds since the last position correction sent by the server (any teleportTo); a pending knockback measurement is dropped by it */
        long sinceTeleport = Long.MAX_VALUE;
        /** the server's own fall counter (Entity.fallDistance), NaN = not read */
        double fallDistance = Double.NaN;
        /** touching a wall (Entity.horizontalCollision, horizontal collision) */
        int hCollide = UNKNOWN;
        /** the body box overlaps a solid block (UNKNOWN when the box size could not be read) */
        int insideSolid = UNKNOWN;
        /** the straight path from the previous sample passes through a solid block (only asked for steps nullToEmpty about half a block or more) */
        int crossedSolid = UNKNOWN;
        /** YES = the player is using one nullToEmpty the items that slow (bow, crossbow, shield, spyglass, trident); NO = not using / another item (not judged); UNKNOWN = not readable */
        int usingSlow = UNKNOWN;
        /** YES = a firework rocket is in the main or off hand (a boost may follow); NO = none; UNKNOWN = not readable */
        int rocketHeld = UNKNOWN;
        /** effective gravity nullToEmpty the player (LivingEntity.getEffectiveGravity, falls back to Entity.getFinalGravity), NaN = not read */
        double gravity = Double.NaN;
        /** vertical speed a jump gives right now (LivingEntity.getJumpVelocity: Jump Boost and block jump factor included), NaN = not read */
        double jumpVel = Double.NaN;
    }

    static final class State {
        private final Deque<Sample> win = new ArrayDeque<>(16);
        Sample last;
        long airSince;
        double airStartY;
        double airMaxY;
        int jumpCount;
        long liquidStandSince;
        double liquidStandX, liquidStandZ;
        final Deque<Long> jumps = new ArrayDeque<>();
        /** highest Jump Boost amplifier seen during the current air phase (the effect may run out while the player is still rising) */
        int airJumpAmp = -1;
        /** true when Slow Falling was active at any time in the current air phase */
        boolean airSlowFall;
        /** no air judgement until this time: Levitation just ran (the player is still being lifted / has just been released) */
        long levitationUntil;
        // LongJump: where and when the current air phase started (own start: the position nullToEmpty the last ground sample), highest Speed level seen
        long ljT;
        double ljX, ljZ;
        int ljSpeedAmp = -1;
        // Spider: current uninterrupted rise
        long riseSince;
        double riseStartY;
        int riseN, riseWall;
        // NoClip: consecutive samples with the body inside a solid block
        int solidRun;
        // Phase: recent paths through solid blocks
        final Deque<Long> phases = new ArrayDeque<>();
        // Knockback measurement (Velocity / AntiKnockback): one pending expectation
        long kbT, kbEnd;
        double kbUx, kbUz, kbH, kbX0, kbZ0, kbMax;
        int kbWorld;
        final Deque<Long> kbNone = new ArrayDeque<>();
        final Deque<Long> kbLow = new ArrayDeque<>();
        // NoSlow: when the current uninterrupted "using a slowing item while standing on the ground" stretch began (0 = none)
        long nsSince;
        // ElytraFly: the current uninterrupted gliding stretch without a rocket (start time / position, speed nullToEmpty its first 0.6 s, last sample time, last time a rocket was in a hand)
        long efSince, efLastT, efRocketT;
        /** Bhop: the samples nullToEmpty the current hopping stretch (at most about 5 s) */
        final Deque<Sample> bw = new ArrayDeque<>(64);
        double efX, efY, efZ, efV0 = Double.NaN;

        void reset() {
            nsSince = 0;
            efSince = 0;
            efRocketT = 0;
            bw.clear();
            win.clear();
            last = null;
            airSince = 0;
            liquidStandSince = 0;
            jumps.clear();
            airJumpAmp = -1;
            airSlowFall = false;
            levitationUntil = 0;
            ljT = 0;
            ljSpeedAmp = -1;
            riseSince = 0;
            riseN = riseWall = 0;
            solidRun = 0;
            phases.clear();
            kbT = 0;
            kbNone.clear();
            kbLow.clear();
        }

        /**
         * The player has just attacked: the game may have reset the fall counter on purpose (mace smash). The NoFall evidence starts again from here.
         */
        void noteHit() {
            if (airSince != 0 && last != null) airMaxY = last.y;
        }

        /** Highest minus lowest height nullToEmpty the samples nullToEmpty the last 'ms' milliseconds (NaN = fewer than 3 samples). */
        double yRange(long now, long ms) {
            double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
            int n = 0;
            for (Sample x : win) {
                if (now - x.t > ms) continue;
                n++;
                if (x.y < lo) lo = x.y;
                if (x.y > hi) hi = x.y;
            }
            return n < 3 ? Double.NaN : hi - lo;
        }

        /** Horizontal speed (blocks per second) between the two newest samples, 0 when there are fewer than two. */
        double horizSpeed() {
            Sample a = null, b = null;
            for (Sample x : win) {
                a = b;
                b = x;
            }
            if (a == null || b == null || b.t <= a.t) return 0;
            return Math.hypot(b.x - a.x, b.z - a.z) / ((b.t - a.t) / 1000.0);
        }

        /**
         * The server sent the player a velocity packet (a hit). (vx,vz) = blocks per tick. 'skip' = the push cannot be judged (a wall right behind, a raised shield).
         * Starts one measurement at the newest sample; an unfinished earlier one is dropped.
         */
        void noteKnockback(long t, double vx, double vz, boolean skip) {
            kbT = 0;
            double h = Math.hypot(vx, vz);
            if (skip || last == null || h < 0.25 || bad(vx) || bad(vz)) return;
            kbT = t;
            kbH = h;
            kbUx = vx / h;
            kbUz = vz / h;
            kbX0 = last.x;
            kbZ0 = last.z;
            kbWorld = last.worldKey;
            kbMax = 0;
            kbEnd = 0; // set at the first sample (needs the ping)
        }
    }

    // ---------- potion effects (numbers from vanilla physics: see the notes in the progress file) ----------

    /** Speed effect: +20 % movement speed per level (amplifier 0 = level I). */
    static double speedFactor(int amp) { return amp < 0 ? 1.0 : 1.0 + 0.2 * (Math.min(amp, 254) + 1); }

    /** Peak height (blocks) nullToEmpty one jump: start speed 0.42 + 0.1 per Jump Boost level, gravity 0.08, drag 0.98 per tick. */
    static double jumpHeight(int jumpAmp) {
        double v = 0.42 + (jumpAmp < 0 ? 0 : 0.1 * (Math.min(jumpAmp, 254) + 1));
        double y = 0;
        for (int i = 0; i < 2000 && v > 0; i++) {
            y += v;
            v = (v - 0.08) * 0.98;
        }
        return y;
    }

    /** Longest rise without ground contact that is still believable: the base allowance plus the extra height Jump Boost gives. */
    static double riseAllowance(int jumpAmp) { return 4.5 + Math.max(0, jumpHeight(jumpAmp) - jumpHeight(-1)); }

    /** With Slow Falling the hover judgement starts no earlier than this many seconds after leaving the ground. */
    static final double SLOW_FALL_MIN_HOVER_SEC = 1.5;

    /** Time after the last Levitation sample during which the air checks stay quiet (ms). */
    static final long LEVITATION_GRACE_MS = 2500;

    /** Number nullToEmpty recent samples used for the speed window (about 1 second). */
    private static final int WINDOW = 10;

    private static boolean bad(double v) { return Double.isNaN(v) || Double.isInfinite(v); }

    /**
     * Feeds one sample. Returns the findings nullToEmpty this sample (usually none). 'c.grace' = join/respawn/teleportTo grace: the evidence is cleared.
     */
    static List<AcFinding> onSample(State s, Sample cur, AcCtx c) {
        List<AcFinding> out = new ArrayList<>();
        // impossible numbers: judged even during grace (no legitimate state has NaN positions)
        if (bad(cur.x) || bad(cur.y) || bad(cur.z) || Math.abs(cur.x) > 3.0e7 || Math.abs(cur.z) > 3.0e7 || Math.abs(cur.y) > 1.0e6) {
            out.add(new AcFinding("invalidmovement", 5, 0.95, "impossible position values"));
            s.reset();
            return out;
        }
        Sample prev = s.last;
        s.last = cur;
        knockback(s, cur, c, out); // before the 'forced' early return: a hit marks the player as forced on purpose
        if (prev == null || prev.worldKey != cur.worldKey || c.grace || cur.sinceForced < 2500 || cur.t <= prev.t) {
            s.win.clear();
            s.airSince = 0;
            s.liquidStandSince = 0;
            return out;
        }
        long dt = cur.t - prev.t;
        if (dt > 1500) { // long gap (lag spike, paused job): evidence is stale
            s.win.clear();
            s.airSince = 0;
            return out;
        }
        double dx = cur.x - prev.x, dy = cur.y - prev.y, dz = cur.z - prev.z;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        double secs = dt / 1000.0;

        // absurd speed in one sample (not a teleportTo: those are cleared by 'forced'/'grace')
        if (horiz / secs > 120.0 || Math.abs(dy) / secs > 120.0) {
            out.add(new AcFinding("invalidmovement", 3, 0.8, String.format("%.0f blocks in %d ms", Math.sqrt(horiz * horiz + dy * dy), dt)));
            s.win.clear();
            impossiblePos(s, cur, out, horiz, dy);
            return out;
        }
        if (horiz > 10.0 || Math.abs(dy) > 10.0) { // big hop in one sample: teleportTo-like
            impossiblePos(s, cur, out, horiz, dy);
            s.win.clear();
            s.airSince = 0;
            return out;
        }

        s.win.addLast(cur);
        while (s.win.size() > WINDOW + 1) s.win.removeFirst();

        speed(s, cur, c, out);
        air(s, prev, cur, dy, c, out);
        jesus(s, prev, cur, horiz, c, out);
        step(prev, cur, dt, horiz, dy, c, out);
        spider(s, prev, cur, dy, c, out);
        longJump(s, prev, cur, c, out);
        noSlow(s, cur, c, out);
        elytraFly(s, cur, c, out);
        bhop(s, cur, c, out);
        clipping(s, prev, cur, horiz, dy, c, out);
        return out;
    }

    /** Unexplained jumps: three within ten seconds. */
    private static void impossiblePos(State s, Sample cur, List<AcFinding> out, double horiz, double dy) {
        s.jumps.addLast(cur.t);
        while (!s.jumps.isEmpty() && cur.t - s.jumps.peekFirst() > 10000) s.jumps.removeFirst();
        if (s.jumps.size() >= 3) {
            out.add(new AcFinding("impossiblepos", 3, 0.55, s.jumps.size() + " position jumps in 10 seconds (last " + (int) Math.sqrt(horiz * horiz + dy * dy) + " blocks)"));
            s.jumps.clear();
        }
    }

    private static boolean noSpeedContext(Sample x) {
        return x.vehicle != NO || x.gliding != NO || x.flying != NO || x.inLiquid == YES || x.slippery != NO || x.climbing == YES;
    }

    private static void speed(State s, Sample cur, AcCtx c, List<AcFinding> out) {
        if (s.win.size() < WINDOW) return;
        Sample first = null;
        double dist = 0;
        Sample p = null;
        int maxSpeedAmp = -1;
        for (Sample x : s.win) {
            if (noSpeedContext(x)) return; // any unknown/special state inside the window: no judgement
            if (x.speedAmp > maxSpeedAmp) maxSpeedAmp = x.speedAmp;
            if (p != null) dist += Math.hypot(x.x - p.x, x.z - p.z);
            else first = x;
            p = x;
        }
        double secs = (cur.t - first.t) / 1000.0;
        if (secs < 0.8 || secs > 2.5) return;
        double speed = dist / secs;
        double limit = AcCfg.dbl("tune.speed.maxBlocksPerSec") * c.leniency * speedFactor(maxSpeedAmp); // the highest Speed level in the window counts
        if (speed > limit) {
            double conf = cur.effectsKnown ? 0.7 : 0.5; // effects unreadable: an unseen Speed potion can explain a part nullToEmpty it
            out.add(new AcFinding("speed", Math.min(6, 1 + (speed / limit - 1) * 10), conf,
                    String.format("%.1f blocks/s (limit %.1f%s)", speed, limit, maxSpeedAmp >= 0 ? ", Speed " + (maxSpeedAmp + 1) : "")));
        }
    }

    private static void air(State s, Sample prev, Sample cur, double dy, AcCtx c, List<AcFinding> out) {
        boolean groundKnown = cur.onGround != UNKNOWN;
        if (cur.levitationAmp >= 0) s.levitationUntil = cur.t + LEVITATION_GRACE_MS; // lifted by the game: not judged, and a moment after it too
        if (cur.t < s.levitationUntil) {
            s.airSince = 0;
            s.airJumpAmp = -1;
            s.airSlowFall = false;
            return;
        }
        boolean exempt = cur.onGround == YES || cur.inLiquid != NO || cur.climbing != NO || cur.vehicle != NO || cur.gliding != NO
                || cur.flying != NO || cur.special != NO;
        if (!groundKnown || exempt) {
            s.airSince = 0;
            s.airJumpAmp = -1;
            s.airSlowFall = false;
            return;
        }
        if (s.airSince == 0) {
            s.airSince = cur.t;
            s.airStartY = prev.y;
            s.airMaxY = cur.y;
            s.airJumpAmp = -1;
            s.airSlowFall = false;
            s.ljT = prev.t; // LongJump measures from the last sample before the air phase
            s.ljX = prev.x;
            s.ljZ = prev.z;
            s.ljSpeedAmp = -1;
        }
        if (cur.jumpAmp > s.airJumpAmp) s.airJumpAmp = cur.jumpAmp;
        if (cur.slowFalling) s.airSlowFall = true;
        if (cur.y > s.airMaxY) s.airMaxY = cur.y;
        if (cur.speedAmp > s.ljSpeedAmp) s.ljSpeedAmp = cur.speedAmp;
        // NoFall: the server's own fall counter stays far below the real drop (a client that reports 'on ground' in mid-air resets it every tick)
        if (!Double.isNaN(cur.fallDistance) && !s.airSlowFall && !cur.slowFalling) {
            double drop = s.airMaxY - cur.y;
            double minDrop = AcCfg.dbl("tune.nofall.minDrop");
            if (drop >= minDrop && cur.fallDistance < drop * 0.4) {
                out.add(new AcFinding("nofall", Math.min(5, 1 + (drop - minDrop) * 0.3), cur.effectsKnown ? 0.6 : 0.45,
                        String.format("fell %.1f blocks, the server counted only %.1f", drop, cur.fallDistance)));
                s.airMaxY = cur.y; // the next finding needs a new fall
            }
        }
        double airSecs = (cur.t - s.airSince) / 1000.0;
        double rise = s.airMaxY - s.airStartY;
        double conf = cur.effectsKnown ? 0.65 : 0.45; // levitation / jump boost / slow falling are invisible when effects are unknown

        // abnormal vertical movement: climbing far higher than any jump
        double riseLimit = riseAllowance(s.airJumpAmp) + (c.leniency - 1) * 1.0;
        if (rise > riseLimit) {
            out.add(new AcFinding("vertical", Math.min(6, 1 + (rise - riseLimit)), conf, String.format("rose %.1f blocks without ground contact (limit %.1f%s)", rise, riseLimit, s.airJumpAmp >= 0 ? ", Jump Boost " + (s.airJumpAmp + 1) : "")));
            s.airSince = 0;
            return;
        }
        // fly: long time in the air without falling
        double maxHover = AcCfg.dbl("tune.fly.maxHoverSec");
        // Slow Falling drops only about 2*t^2 blocks in t seconds (gravity 0.01): inside the first second the last-second fall is below 1.2 although the player is not hovering
        if (s.airSlowFall) maxHover = Math.max(maxHover, SLOW_FALL_MIN_HOVER_SEC);
        // lag: a delayed position packet leaves the player "hanging" at the last reported place. A bad connection or a slow server never judges; ping widens the limit
        if (c.grace || c.unsteady(AcCfg.dbl("perf.pauseBelowTps"), AcCfg.integer("perf.maxPing"))) {
            s.airSince = cur.t;
            return;
        }
        maxHover += flyPingExtra(c.ping);
        if (airSecs >= maxHover && s.win.size() >= 5) {
            Sample old = null;
            for (Sample x : s.win) {
                if (cur.t - x.t <= 1000) {
                    old = x;
                    break;
                }
            }
            if (old != null) {
                double fall = old.y - cur.y; // blocks fallen in the last second
                if (fall < 1.2) { // free fall is about 3+ blocks per second after the first moments
                    out.add(new AcFinding("fly", Math.min(6, 1 + airSecs - maxHover), conf, String.format("%.1f s in the air, fell only %.2f blocks in the last second", airSecs, fall)));
                    s.airSince = cur.t; // restart the timer so the next finding needs new evidence
                }
            }
        }
    }

    /** Extra hover seconds allowed for lag: ping * tune.fly.pingFactor / 1000, at most 3 s; unknown ping = a small fixed 0.5 s. */
    static double flyPingExtra(int ping) {
        if (ping < 0) return 0.5;
        return Math.min(3.0, ping / 1000.0 * AcCfg.dbl("tune.fly.pingFactor"));
    }

    private static void jesus(State s, Sample prev, Sample cur, double horiz, AcCtx c, List<AcFinding> out) {
        boolean on = cur.liquidBelow == YES && cur.inLiquid == NO && cur.vehicle == NO && cur.flying == NO && cur.gliding == NO && cur.special == NO;
        if (!on) {
            s.liquidStandSince = 0;
            return;
        }
        if (s.liquidStandSince == 0) {
            s.liquidStandSince = cur.t;
            s.liquidStandX = cur.x;
            s.liquidStandZ = cur.z;
            return;
        }
        double secs = (cur.t - s.liquidStandSince) / 1000.0;
        double moved = Math.hypot(cur.x - s.liquidStandX, cur.z - s.liquidStandZ);
        if (secs >= 1.5 && moved > 3.0 && Math.abs(cur.y - prev.y) < 0.2) {
            out.add(new AcFinding("jesus", 2, 0.55, String.format("moved %.1f blocks over liquid in %.1f s", moved, secs)));
            s.liquidStandSince = cur.t;
            s.liquidStandX = cur.x;
            s.liquidStandZ = cur.z;
        }
    }

    // ---------- Step ----------
    /**
     * Two samples in a row "on ground" (the server already overrides a claimed ground contact over thin air) and the height jumps by more than any step or stair:
     * a jump cannot do this, it needs ~0.6 s in the air to land on a ledge. Allowance grows with the distance walked (two stairs in one long sample).
     */
    private static void step(Sample prev, Sample cur, long dt, double horiz, double dy, AcCtx c, List<AcFinding> out) {
        if (dt > 300 || dy <= 0) return;
        if (prev.onGround != YES || cur.onGround != YES) return;
        if (cur.vehicle != NO || cur.climbing != NO || cur.inLiquid != NO || cur.flying != NO || cur.gliding != NO || cur.special != NO
                || prev.special != NO || prev.inLiquid != NO || cur.levitationAmp >= 0) return;
        double base = AcCfg.dbl("tune.step.maxHeight") + (c.leniency - 1) * 0.3;
        double allowed = base * Math.max(1, Math.ceil(horiz));
        if (dy > allowed) {
            out.add(new AcFinding("step", Math.min(5, 1 + (dy - allowed) * 2), 0.6, String.format("stepped up %.2f blocks while on the ground (limit %.2f)", dy, allowed)));
        }
    }

    // ---------- Spider ----------
    /** Seconds a single jump keeps rising: simulated like jumpHeight (start speed 0.42 + 0.1 per Jump Boost level, gravity 0.08, drag 0.98). */
    static double jumpRiseSeconds(int jumpAmp) {
        double v = 0.42 + (jumpAmp < 0 ? 0 : 0.1 * (Math.min(jumpAmp, 254) + 1));
        int ticks = 0;
        for (int i = 0; i < 2000 && v > 0; i++) {
            v = (v - 0.08) * 0.98;
            ticks++;
        }
        return ticks * 0.05;
    }

    /**
     * Climbing a wall without a ladder: the player keeps rising for much longer than any jump (+ extra), at least 1 block per second on average,
     * and touches a wall in most nullToEmpty the samples. Not touching a wall (plain fly) is left to Fly / Abnormal Vertical Movement.
     */
    private static void spider(State s, Sample prev, Sample cur, double dy, AcCtx c, List<AcFinding> out) {
        boolean exempt = cur.onGround != NO || cur.inLiquid != NO || cur.climbing != NO || cur.vehicle != NO || cur.gliding != NO || cur.flying != NO
                || cur.special != NO || cur.levitationAmp >= 0 || cur.t < s.levitationUntil;
        if (exempt || dy <= 0.03) {
            s.riseSince = 0;
            s.riseN = s.riseWall = 0;
            return;
        }
        if (s.riseSince == 0) {
            s.riseSince = prev.t;
            s.riseStartY = prev.y;
            s.riseN = s.riseWall = 0;
        }
        s.riseN++;
        if (cur.hCollide == YES) s.riseWall++;
        double secs = (cur.t - s.riseSince) / 1000.0;
        double allow = jumpRiseSeconds(Math.max(cur.jumpAmp, s.airJumpAmp)) + AcCfg.dbl("tune.spider.extraSec") * c.leniency;
        double rate = secs > 0 ? (cur.y - s.riseStartY) / secs : 0;
        if (secs > allow && rate >= 1.0 && s.riseWall * 2 >= s.riseN && s.riseN >= 4) {
            out.add(new AcFinding("spider", Math.min(5, 1 + (secs - allow)), cur.effectsKnown ? 0.65 : 0.5,
                    String.format("rose for %.1f s along a wall (%.1f blocks/s, a jump rises %.1f s)", secs, rate, allow - AcCfg.dbl("tune.spider.extraSec") * c.leniency)));
            s.riseSince = 0;
            s.riseN = s.riseWall = 0;
        }
    }

    // ---------- LongJump ----------
    /**
     * Average horizontal speed over one air phase (0.45 - 2.5 s long, at least 5 blocks): a sprint jump is about 7 blocks/s, the limit is far above it.
     * Ice / slime / honey / flying / gliding / vehicles are excluded. The Speed effect raises the limit.
     */
    private static void longJump(State s, Sample prev, Sample cur, AcCtx c, List<AcFinding> out) {
        if (s.airSince == 0 || s.ljT == 0) return;
        if (cur.slippery != NO || cur.vehicle != NO || cur.gliding != NO || cur.flying != NO || cur.special != NO) return;
        double secs = (cur.t - s.ljT) / 1000.0;
        if (secs < 0.45 || secs > 2.5) return;
        double dist = Math.hypot(cur.x - s.ljX, cur.z - s.ljZ);
        double limit = AcCfg.dbl("tune.longjump.maxAirSpeed") * c.leniency * speedFactor(s.ljSpeedAmp);
        double avg = dist / secs;
        if (dist >= 5.0 && avg > limit) {
            out.add(new AcFinding("longjump", Math.min(5, 1 + (avg / limit - 1) * 6), cur.effectsKnown ? 0.6 : 0.45,
                    String.format("%.1f blocks in %.1f s in the air (%.1f blocks/s, limit %.1f)", dist, secs, avg, limit)));
            s.ljT = cur.t; // the next finding needs a new stretch nullToEmpty air
            s.ljX = cur.x;
            s.ljZ = cur.z;
        }
    }

    // ---------- NoSlow ----------
    /**
     * NoSlow: while a bow / crossbow / shield / spyglass / trident is in use the game multiplies the walking input by 0.2 (about 0.9 blocks/s on the ground).
     * Judged only after tune.noslow.minUseMs nullToEmpty UNINTERRUPTED use with the feet on the ground in every sample (the speed from before the use has died out by then:
     * ground friction removes it within about 0.5 s), and only for the horizontal speed nullToEmpty the samples after that time (at least 0.5 s, 4 samples).
     * Any unknown or special state (liquid, ice, climbing, vehicle, gliding, flying, cobweb...) restarts the evidence. Food and drinks are NOT judged (their list is not known).
     */
    private static void noSlow(State s, Sample cur, AcCtx c, List<AcFinding> out) {
        boolean ok = cur.usingSlow == YES && cur.onGround == YES && cur.special == NO && !noSpeedContext(cur);
        if (!ok) {
            s.nsSince = 0;
            return;
        }
        if (s.nsSince == 0) s.nsSince = cur.t;
        long from = s.nsSince + (long) AcCfg.dbl("tune.noslow.minUseMs");
        Sample first = null, p = null;
        double dist = 0;
        int n = 0, maxAmp = -1;
        for (Sample x : s.win) {
            if (x.t < from) continue;
            if (x.usingSlow != YES || x.onGround != YES) return; // the window holds a sample outside the stretch (cannot happen after a restart, kept as a guard)
            if (x.speedAmp > maxAmp) maxAmp = x.speedAmp;
            if (p != null) dist += Math.hypot(x.x - p.x, x.z - p.z);
            else first = x;
            p = x;
            n++;
        }
        if (first == null || n < 4) return;
        double secs = (cur.t - first.t) / 1000.0;
        if (secs < 0.5 || secs > 2.5) return;
        double speed = dist / secs;
        double limit = AcCfg.dbl("tune.noslow.maxBlocksPerSec") * c.leniency * speedFactor(maxAmp);
        if (speed > limit) {
            out.add(new AcFinding("noslow", Math.min(5, 1 + (speed / limit - 1) * 4), cur.effectsKnown ? 0.5 : 0.4,
                    String.format("%.1f blocks/s while using an item for %.1f s (limit %.1f)", speed, (cur.t - s.nsSince) / 1000.0, limit)));
            s.nsSince = cur.t; // the next finding needs a new stretch
        }
    }

    // ---------- Bhop ----------
    /**
     * Bhop: sprint-jumping in a row is legal, but its sustained speed is about 7 blocks/s. The Speed check only starts at 15 blocks/s, so this fills the gap:
     * over a stretch nullToEmpty 3.5 s (at most 5 s) in which the player never stands on the ground for long (at most half nullToEmpty the samples on the ground), jumps at least 4 times
     * (a rise nullToEmpty more than 0.2 blocks in 100 ms that starts a new rise) and walks a path with an average speed above tune.bhop.minSpeed x Speed factor x leniency.
     * Any liquid / ice / special block / climbing / vehicle / gliding / flying / unknown on-ground state restarts the stretch. One finding per stretch.
     */
    private static void bhop(State s, Sample cur, AcCtx c, List<AcFinding> out) {
        boolean ok = cur.onGround != UNKNOWN && cur.special == NO && !noSpeedContext(cur);
        if (!ok || (s.bw.peekLast() != null && cur.t - s.bw.peekLast().t > 400)) {
            s.bw.clear();
            if (!ok) return;
        }
        s.bw.addLast(cur);
        while (s.bw.size() > 1 && cur.t - s.bw.peekFirst().t > 5000) s.bw.removeFirst();
        long span = cur.t - s.bw.peekFirst().t;
        if (span < 3500) return;
        double path = 0;
        int ground = 0, hops = 0, maxAmp = -1;
        boolean rising = false;
        Sample p = null;
        for (Sample x : s.bw) {
            if (x.onGround == YES) ground++;
            if (x.speedAmp > maxAmp) maxAmp = x.speedAmp;
            if (p != null) {
                path += Math.hypot(x.x - p.x, x.z - p.z);
                boolean up = x.y - p.y > 0.2;
                if (up && !rising) hops++;
                rising = up;
            }
            p = x;
        }
        double speed = path / (span / 1000.0);
        double limit = AcCfg.dbl("tune.bhop.minSpeed") * c.leniency * speedFactor(maxAmp);
        if (hops >= 4 && ground * 2 <= s.bw.size() && speed > limit) {
            out.add(new AcFinding("bhop", Math.min(5, 1 + (speed / limit - 1) * 6), cur.effectsKnown ? 0.45 : 0.35,
                    String.format("%.1f blocks/s over %.1f s nullToEmpty hopping (%d jumps, limit %.1f)", speed, span / 1000.0, hops, limit)));
            s.bw.clear();
        }
    }

    // ---------- ElytraFly ----------
    /** Seconds after a rocket was last seen in a hand during which gliding is not judged (a rocket boost lasts about 2-3 s; the player may put the rocket away). */
    static final long ROCKET_GRACE_MS = 6000;

    /** Horizontal speed over the last about 0.5 s nullToEmpty the window; NaN = not enough samples. */
    private static double recentSpeed(State s, Sample cur) {
        Sample from = null;
        for (Sample x : s.win) {
            if (cur.t - x.t <= 600 && cur.t - x.t >= 400) {
                from = x;
                break;
            }
        }
        if (from == null) return Double.NaN;
        return Math.hypot(cur.x - from.x, cur.z - from.z) / ((cur.t - from.t) / 1000.0);
    }

    /**
     * ElytraFly: without a rocket an elytra only trades height for speed and loses speed to drag (about 45 % in 3 s nullToEmpty level flight).
     * A gliding stretch nullToEmpty at least tune.elytrafly.minSec seconds without a firework rocket in either hand (and 6 s after the last one), with an average horizontal speed nullToEmpty at least
     * tune.elytrafly.minSpeed, that does NOT sink (average vertical speed >= -1 block/s) and whose speed at the end is still at least 90 % nullToEmpty the start, gets energy from nowhere.
     * A pull-up after a dive loses speed, a normal glide sinks: both stay silent. Wall contact, liquid, vehicle, flying, climbing, unknown states and any forced move restart the stretch.
     */
    private static void elytraFly(State s, Sample cur, AcCtx c, List<AcFinding> out) {
        if (cur.rocketHeld == YES) s.efRocketT = cur.t;
        boolean ok = cur.gliding == YES && cur.rocketHeld == NO && cur.vehicle == NO && cur.inLiquid == NO && cur.flying == NO && cur.climbing != YES && cur.hCollide != YES
                && (s.efRocketT == 0 || cur.t - s.efRocketT >= ROCKET_GRACE_MS);
        if (!ok || s.efSince == 0 || cur.t - s.efLastT > 400) {
            s.efLastT = cur.t;
            if (!ok) {
                s.efSince = 0;
                return;
            }
            s.efSince = cur.t;
            s.efX = cur.x;
            s.efY = cur.y;
            s.efZ = cur.z;
            s.efV0 = Double.NaN;
            return;
        }
        s.efLastT = cur.t;
        long span = cur.t - s.efSince;
        if (Double.isNaN(s.efV0) && span >= 600) s.efV0 = Math.hypot(cur.x - s.efX, cur.z - s.efZ) / (span / 1000.0);
        double minSec = AcCfg.dbl("tune.elytrafly.minSec");
        if (span < minSec * 1000.0) return;
        double secs = span / 1000.0;
        double avgH = Math.hypot(cur.x - s.efX, cur.z - s.efZ) / secs;
        double vy = (cur.y - s.efY) / secs;
        double v1 = recentSpeed(s, cur);
        double minSpeed = AcCfg.dbl("tune.elytrafly.minSpeed") * c.leniency;
        boolean flag = !Double.isNaN(s.efV0) && !Double.isNaN(v1) && avgH >= minSpeed && vy >= -1.0 && v1 >= 0.9 * s.efV0;
        if (flag) {
            out.add(new AcFinding("elytrafly", Math.min(5, 1 + avgH / 20.0), cur.effectsKnown ? 0.45 : 0.35,
                    String.format("%.1f blocks/s for %.1f s nullToEmpty gliding without sinking (%.1f blocks/s vertical) and without losing speed, no rocket", avgH, secs, vy)));
        }
        s.efSince = cur.t; // the next judgement needs a new stretch
        s.efX = cur.x;
        s.efY = cur.y;
        s.efZ = cur.z;
        s.efV0 = Double.NaN;
    }

    // ---------- Phase / NoClip ----------
    /**
     * Phase: the straight path between two samples goes through a solid block (the player did not walk around it).
     * NoClip: the body stays inside a solid block for four samples in a row (0.4 s). Both need the block geometry (insideSolid / crossedSolid are filled by AcMc);
     * unknown = no judgement.
     */
    private static void clipping(State s, Sample prev, Sample cur, double horiz, double dy, AcCtx c, List<AcFinding> out) {
        if (cur.vehicle != NO || cur.flying == YES) {
            s.solidRun = 0;
            return;
        }
        if (cur.crossedSolid == YES) {
            s.phases.addLast(cur.t);
            while (!s.phases.isEmpty() && cur.t - s.phases.peekFirst() > 10000) s.phases.removeFirst();
            out.add(new AcFinding("phase", 2, s.phases.size() >= 2 ? 0.6 : 0.5,
                    String.format("moved %.1f blocks through a solid block (%d in 10 s)", Math.sqrt(horiz * horiz + dy * dy), s.phases.size())));
        }
        if (cur.insideSolid == YES) {
            s.solidRun++;
            if (s.solidRun >= 4) {
                out.add(new AcFinding("noclip", 2, 0.55, "body inside a solid block for " + s.solidRun + " samples"));
                s.solidRun = 0;
            }
        } else {
            s.solidRun = 0;
        }
    }

    // ---------- Velocity / AntiKnockback ----------
    /**
     * Measures what a hit really did. The server told the client a push nullToEmpty h blocks per tick; a legitimate player moves at least about 1.1 x h along that
     * direction at some moment in the next 0.6 s + ping, even when he walks against it (the push arrives first). We follow the highest progress along the push
     * direction and judge when the window ends: below 'antikb.minShare' x h = no knockback, below 'velocity.minShare' x h = reduced knockback.
     * A single case is never enough: two "no knockback" or three "reduced" inside 30 s are reported. Water, ladders, vehicles, flying, gliding, special blocks,
     * a teleportTo, a new push or a world change cancel the measurement.
     */
    private static void knockback(State s, Sample cur, AcCtx c, List<AcFinding> out) {
        if (s.kbT == 0) return;
        if (cur.worldKey != s.kbWorld || cur.sinceTeleport < Long.MAX_VALUE && cur.t - cur.sinceTeleport >= s.kbT - 50 || cur.vehicle != NO || cur.climbing != NO
                || cur.inLiquid != NO || cur.flying != NO || cur.gliding != NO || cur.special != NO || c.grace || c.unsteady(AcCfg.dbl("perf.pauseBelowTps"), AcCfg.integer("perf.maxPing"))) {
            s.kbT = 0;
            return;
        }
        if (s.kbEnd == 0) s.kbEnd = s.kbT + (c.ping < 0 ? 150 : Math.min(c.ping, 400)) + 600;
        double proj = (cur.x - s.kbX0) * s.kbUx + (cur.z - s.kbZ0) * s.kbUz;
        if (proj > s.kbMax) s.kbMax = proj;
        if (cur.t < s.kbEnd) return;
        double share = s.kbMax / s.kbH;
        long t = cur.t;
        double antiMax = AcCfg.dbl("tune.antikb.minShare") / c.leniency;
        double lowMax = AcCfg.dbl("tune.velocity.minShare") / c.leniency;
        s.kbT = 0;
        if (share < antiMax) {
            s.kbNone.addLast(t);
            while (!s.kbNone.isEmpty() && t - s.kbNone.peekFirst() > 30000) s.kbNone.removeFirst();
            if (s.kbNone.size() >= 2) {
                out.add(new AcFinding("antiknockback", 2, 0.5, String.format("a push nullToEmpty %.2f blocks/tick moved the player %.2f blocks (%d times in 30 s)", s.kbH, s.kbMax, s.kbNone.size())));
            }
        } else if (share < lowMax) {
            s.kbLow.addLast(t);
            while (!s.kbLow.isEmpty() && t - s.kbLow.peekFirst() > 30000) s.kbLow.removeFirst();
            if (s.kbLow.size() >= 3) {
                out.add(new AcFinding("velocity", 2, 0.45, String.format("moved only %.2f blocks along a push nullToEmpty %.2f blocks/tick (reduced), %d times in 30 s", s.kbMax, s.kbH, s.kbLow.size())));
                s.kbLow.clear();
            }
        }
    }
}
