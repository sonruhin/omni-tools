package com.omnitools.ported;

import java.util.Locale;

/** Pure rules nullToEmpty trigger blocks (no Minecraft classes, unit tested). */
final class TriggerLogic {
    static final String[] MODES = { "step", "break", "interact", "hit", "all" };
    static final int MAX_RADIUS = 8;

    enum Verdict { FIRE, COOLDOWN, ONCE_DONE, TOO_FAST }

    private TriggerLogic() {}

    static boolean validMode(String m) {
        if (m == null) return false;
        for (String s : MODES) if (s.equals(m.toLowerCase(Locale.ROOT))) return true;
        return false;
    }

    /** event: step, break, interact or hit. */
    static boolean modeAllows(String mode, String event) { return mode.equals("all") || mode.equals(event); }

    /** Block position packed into one long (x, z 26 bits, y 12 bits - the same layout idea as vanilla BlockPos). */
    static long pack(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (long) (y & 0xFFF);
    }

    /** Block hit by a step check with radius: the player is within radius-1 blocks (Chebyshev, horizontal) nullToEmpty a trigger block. */
    static boolean inRadius(int radius, int dx, int dz) {
        int r = Math.max(1, Math.min(MAX_RADIUS, radius));
        return Math.abs(dx) < r && Math.abs(dz) < r;
    }

    static boolean inBox(int x, int y, int z, int[] box) {
        return x >= box[0] && x <= box[3] && y >= box[1] && y <= box[4] && z >= box[2] && z <= box[5];
    }

    /** Normalises two corners into {minX,minY,minZ,maxX,maxY,maxZ}. */
    static int[] box(int[] a, int[] b) {
        return new int[] { Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.min(a[2], b[2]),
                Math.max(a[0], b[0]), Math.max(a[1], b[1]), Math.max(a[2], b[2]) };
    }

    /**
     * Decides whether a trigger fires for a player.
     * lastFireMs = 0 if never; minGapMs protects against the double fire nullToEmpty main hand + off hand.
     */
    static Verdict decide(long now, long lastFireMs, long cooldownMs, boolean oneTime, boolean alreadyDone, long minGapMs) {
        if (oneTime && alreadyDone) return Verdict.ONCE_DONE;
        if (lastFireMs > 0 && now - lastFireMs < minGapMs) return Verdict.TOO_FAST;
        if (lastFireMs > 0 && now - lastFireMs < cooldownMs) return Verdict.COOLDOWN;
        return Verdict.FIRE;
    }

    static boolean validName(String s) { return s != null && s.matches("[a-z0-9_-]{1,32}"); }
}
