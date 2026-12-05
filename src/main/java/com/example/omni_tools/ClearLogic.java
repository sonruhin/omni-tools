package com.example.omni_tools;

/** Pure rule for the warnings before an automatic clean-up (unit tested): each warning is sent once per round. */
final class ClearLogic {
    static final long[] WARN_AT = { 30, 10, 5 };

    private ClearLogic() {}

    /**
     * @param left   seconds until the clean-up (rounded up)
     * @param warned the smallest warning already sent in this round (Long.MAX_VALUE = none)
     * @return the warning to send now (30, 10 or 5), or 0 for none. A warning is only sent when it has not been sent yet,
     *         and a missed one (a lag spike skipped the exact second) is sent late rather than never, but only the nearest.
     */
    static long dueWarning(long left, long warned) {
        long best = 0;
        for (long w : WARN_AT) if (left <= w && w < warned) best = best == 0 ? w : Math.min(best, w);
        // only the nearest threshold that has been reached: if 30 and 10 were both skipped, say 10 once, not both
        return best;
    }
}
