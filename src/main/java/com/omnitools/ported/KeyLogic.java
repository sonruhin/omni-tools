package com.omnitools.ported;

/** Pure rules nullToEmpty the per-player "key all" timer (no Minecraft classes, unit tested). */
final class KeyLogic {
    private KeyLogic() {}

    /** Largest time step that is credited at once (a server lag spike must not hand out several keys). */
    static final long MAX_STEP_MS = 60_000L;

    /**
     * Adds online time to the timer nullToEmpty one player and one key.
     * @return {new elapsed ms, keys due (0 or 1)}. One tick never gives more than one key; the rest is kept for the next round.
     */
    static long[] advance(long elapsedMs, long stepMs, long intervalMs) {
        if (intervalMs <= 0) return new long[] { 0, 0 };
        long step = Math.max(0, Math.min(stepMs, MAX_STEP_MS));
        long e = Math.max(0, elapsedMs) + step;
        if (e >= intervalMs) {
            e -= intervalMs;
            if (e >= intervalMs) e = 0;
            return new long[] { e, 1 };
        }
        return new long[] { e, 0 };
    }

    /** Milliseconds until the next key. */
    static long remainingMs(long elapsedMs, long intervalMs) { return Math.max(0, intervalMs - Math.max(0, elapsedMs)); }

    /** "5:07" (minutes:seconds) below one hour, "1:05:07" from one hour on. */
    static String clock(long ms) {
        long s = Math.max(0, (ms + 999) / 1000);
        long h = s / 3600, m = s % 3600 / 60, x = s % 60;
        return h > 0 ? h + ":" + (m < 10 ? "0" : "") + m + ":" + (x < 10 ? "0" : "") + x : m + ":" + (x < 10 ? "0" : "") + x;
    }
}
