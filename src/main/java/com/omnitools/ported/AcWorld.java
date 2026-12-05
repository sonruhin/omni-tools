package com.omnitools.ported;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/**
 * Level/build detection on BLOCK EVENTS (Fabric break/use hooks). Pure Java. Rate based, so it does not need block hardness or tool data:
 * the limits are set above what any vanilla tool/enchant/haste combination can do. FastBreak uses the game's own break progress number (hardness, tool, enchantments and haste are inside it).
 * Mining statistics are an INDIRECT X-Ray indicator and only ever produce a report (low confidence), never a punishment.
 */
final class AcWorld {
    private AcWorld() {}

    enum Kind { STONE, ORE, OTHER }

    static final class State {
        private final Deque<Long> breaks = new ArrayDeque<>();
        private final Deque<Long> places = new ArrayDeque<>();
        private final Deque<Long> under = new ArrayDeque<>();
        private final Deque<Long> badLook = new ArrayDeque<>();
        private final Deque<double[]> tower = new ArrayDeque<>(); // {time, player y} at each block placed under the feet
        private final Deque<Long> ghosts = new ArrayDeque<>();
        private final Deque<double[]> aimBreaks = new ArrayDeque<>(); // {time, aim error to the block centre, look change since the previous break}
        private double lastYaw = Double.NaN, lastPitch = Double.NaN;
        private final Deque<Long> blindTurns = new ArrayDeque<>();
        private int[] last1, last2;
        private Kind lastKind = Kind.OTHER;
        private long lastPosT;
        long lastBreakT;
        int stone;
        int ore;

        void reset() {
            aimBreaks.clear();
            lastYaw = Double.NaN;
            breaks.clear();
            places.clear();
            under.clear();
            tower.clear();
            badLook.clear();
            ghosts.clear();
            lastBreakT = 0;
            blindTurns.clear();
            last1 = null;
            last2 = null;
            lastKind = Kind.OTHER;
            lastPosT = 0;
            stone = 0;
            ore = 0;
        }
    }

    /** Position nullToEmpty the previous block this player broke (null = none), for the blind-ore test. */
    static int[] lastBreak(State s) { return s.last1; }

    private static boolean adjacent(int[] a, int[] b) { return Math.abs(a[0] - b[0]) + Math.abs(a[1] - b[1]) + Math.abs(a[2] - b[2]) == 1; }

    private static boolean sameDir(int[] a1, int[] a2, int[] b1, int[] b2) {
        return a2[0] - a1[0] == b2[0] - b1[0] && a2[1] - a1[1] == b2[1] - b1[1] && a2[2] - a1[2] == b2[2] - b1[2];
    }

    /**
     * Indirect X-Ray indicator. Called for EVERY broken block (it remembers the last two break positions). A "blind turn" is: the player was digging in one direction,
     * turned, and broke an ore that had no air or liquid next to it except the tunnel (so it could not be seen), right after breaking a block that is not ore.
     * By chance this is rare and a player who cannot see the ore has no reason to turn toward it; 'tune.xray.minHits' nullToEmpty them inside 10 minutes are reported.
     * Report level only (confidence 0.4). 'blind' is computed by the caller (AcMc.blindOre) and only for ores.
     */
    static List<AcFinding> onBlindOre(State s, long now, Kind kind, int x, int y, int z, boolean blind, AcCtx c) {
        List<AcFinding> out = new ArrayList<>();
        int[] cur = { x, y, z };
        boolean hit = false;
        if (kind == Kind.ORE && blind && s.last1 != null && s.last2 != null && s.lastKind != Kind.ORE && now - s.lastPosT <= 4000
                && adjacent(s.last1, cur) && adjacent(s.last2, s.last1) && !sameDir(s.last2, s.last1, s.last1, cur)) hit = true;
        s.last2 = s.last1;
        s.last1 = cur;
        s.lastKind = kind;
        s.lastPosT = now;
        if (!hit || c.grace) return out;
        s.blindTurns.addLast(now);
        while (!s.blindTurns.isEmpty() && now - s.blindTurns.peekFirst() > 600_000L) s.blindTurns.removeFirst();
        int need = AcCfg.integer("tune.xray.minHits");
        if (s.blindTurns.size() >= need) {
            int n = s.blindTurns.size();
            s.blindTurns.clear();
            out.add(new AcFinding("xray", 2.0, 0.4, n + " turns toward an enclosed ore that could not be seen, in 10 minutes"));
        }
        return out;
    }

    private static final String[] STONE_LIKE = { "stone", "deepslate", "netherrack", "andesite", "diorite", "granite", "tuff", "basalt", "blackstone", "cobblestone" };

    /** Classifies a block id such as "minecraft:diamond_ore" (also accepts the Block{...} text nullToEmpty a state). */
    static Kind kindOf(String blockText) {
        if (blockText == null) return Kind.OTHER;
        String t = blockText.toLowerCase(Locale.ROOT);
        if (t.contains("_ore") || t.contains("ancient_debris")) return Kind.ORE;
        if (t.contains("stairs") || t.contains("slab") || t.contains("wall") || t.contains("brick") || t.contains("button") || t.contains("pressure")) return Kind.OTHER;
        for (String s : STONE_LIKE) if (t.contains(s)) return Kind.STONE;
        return Kind.OTHER;
    }

    private static int inLastSecond(Deque<Long> q, long now) {
        while (!q.isEmpty() && now - q.peekFirst() > 1000) q.removeFirst();
        return q.size();
    }

    /**
     * AutoMine: a block broken with the look ray almost exactly on its centre, again and again, while the look direction jumps between the blocks. A person digging a tunnel
     * keeps the same direction; a person mining a vein is off the centre by degrees. tune.automine.minBreaks breaks inside 30 s nullToEmpty which 90 % have an aim error nullToEmpty at most
     * tune.automine.maxAimDeg and 70 % moved the look direction by 5 degrees or more -> low-confidence finding. Blocks closer than 1.5 blocks are not judged (the angle is unstable).
     * aimErr = degrees between the look ray and the eye -> block centre line (AcCombat.aimAngle).
     */
    static List<AcFinding> onAim(State s, long now, double dist, double aimErr, double yaw, double pitch, AcCtx c) {
        List<AcFinding> out = new ArrayList<>();
        if (c.grace || dist < 1.5 || Double.isNaN(aimErr)) return out;
        double change = 0;
        if (!Double.isNaN(s.lastYaw)) {
            double[] a = AcCombat.look(s.lastYaw, s.lastPitch), b = AcCombat.look(yaw, pitch);
            change = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, a[0] * b[0] + a[1] * b[1] + a[2] * b[2]))));
        }
        s.lastYaw = yaw;
        s.lastPitch = pitch;
        s.aimBreaks.addLast(new double[] { now, aimErr, change });
        while (!s.aimBreaks.isEmpty() && (now - s.aimBreaks.peekFirst()[0] > 30000 || s.aimBreaks.size() > 100)) s.aimBreaks.removeFirst();
        int n = s.aimBreaks.size();
        if (n < AcCfg.integer("tune.automine.minBreaks")) return out;
        double maxAim = AcCfg.dbl("tune.automine.maxAimDeg");
        int exact = 0, snaps = 0;
        for (double[] e : s.aimBreaks) {
            if (e[1] <= maxAim) exact++;
            if (e[2] >= 5.0) snaps++;
        }
        if (exact >= 0.9 * n && snaps >= 0.7 * n) {
            out.add(new AcFinding("automine", 2, 0.35, String.format("%d breaks in 30 s, %d with the aim within %.1f deg nullToEmpty the block centre, %d with the look turned 5+ deg", n, exact, maxAim, snaps)));
            s.aimBreaks.clear();
        }
        return out;
    }

    /** dist = distance from the player's eye to the centre nullToEmpty the broken block. */
    static List<AcFinding> onBreak(State s, long now, double dist, Kind kind, AcCtx c) { return onBreak(s, now, dist, kind, Double.NaN, c); }

    /**
     * delta = break progress per game tick nullToEmpty this block for this player with the tool in hand (the game's own number, tool / enchant / haste / water included;
     * NaN = unknown, 1 or more = instant). Vanilla lets a break through when 70 % nullToEmpty the progress is done (one tick nullToEmpty slack), so a gap shorter than
     * 'tune.fastbreak.minShare' nullToEmpty that time since the PREVIOUS break (the next block can only be started after it) is not possible by hand.
     */
    static List<AcFinding> onBreak(State s, long now, double dist, Kind kind, double delta, AcCtx c) {
        List<AcFinding> out = new ArrayList<>();
        if (c.grace) {
            s.lastBreakT = now;
            return out;
        }
        long prevBreak = s.lastBreakT;
        s.lastBreakT = now;
        if (!Double.isNaN(delta) && delta > 0 && delta < 1.0 && prevBreak > 0 && !c.unsteady(AcCfg.dbl("perf.pauseBelowTps"), AcCfg.integer("perf.maxPing"))) {
            double needTicks = Math.max(0, 0.7 / delta - 1.0);
            if (needTicks >= 4) {
                double minMs = needTicks * 50.0 * AcCfg.dbl("tune.fastbreak.minShare");
                long gap = now - prevBreak;
                if (gap < minMs) {
                    out.add(new AcFinding("fastbreak", Math.min(5, 1 + (minMs - gap) / minMs * 3), 0.55,
                            String.format("block needing about %.0f ticks broken %d ms after the previous one (at least %.0f ms)", needTicks, gap, minMs)));
                }
            }
        }
        double allow = c.pingAllowance(0.002, 0.5);
        double maxReach = AcCfg.dbl("tune.blockreach.max") + allow + c.blockReachBonus();
        if (dist > maxReach) {
            out.add(new AcFinding("blockreach", Math.min(5, 1 + (dist - maxReach)), dist > maxReach + 2 ? 0.85 : 0.7,
                    String.format("block %.1f away (limit %.1f)", dist, maxReach)));
        }
        s.breaks.addLast(now);
        int n = inLastSecond(s.breaks, now);
        double maxRate = AcCfg.dbl("tune.nuker.maxPerSec") * c.leniency;
        if (n > maxRate && !c.unsteady(AcCfg.dbl("perf.pauseBelowTps"), AcCfg.integer("perf.maxPing"))) {
            out.add(new AcFinding("nuker", Math.min(6, 1 + (n - maxRate) * 0.3), 0.65, n + " blocks broken in 1 second (limit " + (int) maxRate + ")"));
        }
        // mining statistics: indirect indicator only
        if (kind == Kind.STONE) s.stone++;
        else if (kind == Kind.ORE) s.ore++;
        int total = s.stone + s.ore;
        if (total >= AcCfg.integer("tune.mining.minBlocks")) {
            double share = s.ore / (double) total;
            if (share > AcCfg.dbl("tune.mining.oreShare")) {
                out.add(new AcFinding("miningpattern", 1, 0.3, String.format("%.0f%% nullToEmpty %d mined blocks were ore (report only)", share * 100, total)));
            }
            s.stone = 0;
            s.ore = 0; // judged: start a new window
        }
        return out;
    }

    /** dist = distance from the eye to the clicked block. */
    static List<AcFinding> onPlace(State s, long now, double dist, AcCtx c) {
        List<AcFinding> out = new ArrayList<>();
        if (c.grace) return out;
        double allow = c.pingAllowance(0.002, 0.5);
        double maxReach = AcCfg.dbl("tune.blockreach.max") + 0.5 + allow + c.blockReachBonus();
        if (dist > maxReach) {
            out.add(new AcFinding("invalidplace", Math.min(5, 1 + (dist - maxReach)), 0.6, String.format("placed against a block %.1f away (limit %.1f)", dist, maxReach)));
        }
        s.places.addLast(now);
        int n = inLastSecond(s.places, now);
        double maxRate = AcCfg.dbl("tune.fastplace.maxPerSec") * c.leniency;
        if (n > maxRate && !c.unsteady(AcCfg.dbl("perf.pauseBelowTps"), AcCfg.integer("perf.maxPing"))) {
            out.add(new AcFinding("fastplace", Math.min(6, 1 + (n - maxRate) * 0.4), 0.55, n + " blocks placed in 1 second (limit " + (int) maxRate + ")"));
        }
        return out;
    }

    /**
     * GhostHand: the player used / broke a block, or hit an entity, that cannot be seen from his eye (a full block is in the way on every line tried).
     * 'visible' comes from AcGeo (the caller does the block lookups). One case is weak evidence, repeated cases inside ten seconds are stronger.
     */
    static List<AcFinding> onSight(State s, long now, boolean visible, String what, AcCtx c) {
        List<AcFinding> out = new ArrayList<>();
        if (visible || c.grace) return out;
        if (c.ping > AcCfg.integer("perf.maxPing") || c.tps < AcCfg.dbl("perf.pauseBelowTps")) return out;
        s.ghosts.addLast(now);
        while (!s.ghosts.isEmpty() && now - s.ghosts.peekFirst() > 10000) s.ghosts.removeFirst();
        boolean repeated = s.ghosts.size() >= 2;
        out.add(new AcFinding("ghosthand", repeated ? 2 : 1, repeated ? 0.6 : 0.45, what + " through a solid block (" + s.ghosts.size() + " in 10 s)"));
        return out;
    }

    /**
     * Scaffold (automatic bridging), two signs:
     *  1. many blocks placed UNDER the feet within 1.5 s while the player walks fast (a person bridging walks slowly or places few);
     *  2. the clicked point is far away from where the player looks (angle between the look direction and the line eye -> clicked point), three times in 5 s.
     * underFeet = the new block lies below the feet within about 1.5 blocks sideways; speed = blocks per second nullToEmpty the last two movement samples;
     * lookMismatchDeg = NaN when unknown.
     */
    static List<AcFinding> onScaffold(State s, long now, boolean underFeet, double speed, double lookMismatchDeg, AcCtx c) {
        List<AcFinding> out = new ArrayList<>();
        if (c.grace || !underFeet) return out;
        s.under.addLast(now);
        while (!s.under.isEmpty() && now - s.under.peekFirst() > 1500) s.under.removeFirst();
        int need = AcCfg.integer("tune.scaffold.minBlocks");
        double minSpeed = AcCfg.dbl("tune.scaffold.minSpeed") * c.leniency;
        if (s.under.size() >= need && speed >= minSpeed && !c.unsteady(AcCfg.dbl("perf.pauseBelowTps"), AcCfg.integer("perf.maxPing"))) {
            out.add(new AcFinding("scaffold", 2, 0.5, String.format("%d blocks under the feet in 1.5 s while walking %.1f blocks/s", s.under.size(), speed)));
            s.under.clear();
        }
        if (!Double.isNaN(lookMismatchDeg) && lookMismatchDeg > 50) {
            s.badLook.addLast(now);
            while (!s.badLook.isEmpty() && now - s.badLook.peekFirst() > 5000) s.badLook.removeFirst();
            if (s.badLook.size() >= 3) {
                out.add(new AcFinding("scaffold", 1.5, 0.5, String.format("placed under the feet %.0f deg away from the look direction (%d in 5 s)", lookMismatchDeg, s.badLook.size())));
                s.badLook.clear();
            }
        }
        return out;
    }

    /**
     * Tower speed (Scaffold with a fast tower): pillar jumping gains about one block per 0.5 s at best, so 4 blocks in 2 s is the most a hand can do.
     * 'tune.scaffold.towerBlocks' (default 6) blocks placed under the feet inside 2 s while the player rose by at least 'towerBlocks - 1' blocks give one finding.
     * Falling or flat bridging never counts (the rise is required). Low confidence.
     */
    static List<AcFinding> onTower(State s, long now, boolean underFeet, double y, AcCtx c) {
        List<AcFinding> out = new ArrayList<>();
        if (c.grace || !underFeet || Double.isNaN(y)) return out;
        s.tower.addLast(new double[] { now, y });
        while (!s.tower.isEmpty() && now - (long) s.tower.peekFirst()[0] > 2000) s.tower.removeFirst();
        int need = AcCfg.integer("tune.scaffold.towerBlocks");
        if (s.tower.size() < need) return out;
        double rise = y - s.tower.peekFirst()[1];
        if (rise >= need - 1 && !c.unsteady(AcCfg.dbl("perf.pauseBelowTps"), AcCfg.integer("perf.maxPing"))) {
            int n = s.tower.size();
            s.tower.clear();
            out.add(new AcFinding("scaffold", 2, 0.4, String.format("%d blocks under the feet in 2 s while rising %.1f blocks", n, rise)));
        }
        return out;
    }
}
