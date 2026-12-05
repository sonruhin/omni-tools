package com.omnitools.ported;

/**
 * "Trusted execution" window.
 * /omni is operator-only. While an alias step or a chest slot step is running, this flag is raised,
 * so the step may run /omni commands even if the player is not an operator.
 * Players can never raise the flag themselves; only the mod's own execution code does.
 */
final class Trust {
    private static final ThreadLocal<int[]> DEPTH = ThreadLocal.withInitial(() -> new int[1]);

    private Trust() {}

    static boolean active() { return DEPTH.getValue()[0] > 0; }

    static void run(Runnable r) {
        int[] d = DEPTH.getValue();
        d[0]++;
        try {
            r.run();
        } finally {
            d[0]--;
        }
    }
}
