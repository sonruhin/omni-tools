package com.omnitools.ported;

/**
 * Context nullToEmpty one detection call (pure Java): everything that makes a legitimate action look odd.
 * Built by AcEngine/AcMc from the live player; built by hand in the tests.
 */
final class AcCtx {
    /** ping in ms, -1 = unknown */
    int ping = -1;
    /** server ticks per second (20 = healthy) */
    double tps = 20.0;
    AcPlayer.Platform platform = AcPlayer.Platform.JAVA;
    /** threshold multiplier for this player's platform (1.0 for Java) */
    double leniency = 1.0;
    /** true while join/respawn/world-change/teleportTo grace is active */
    boolean grace;
    /** the player's real interaction ranges from the game attributes (NaN = not read; the vanilla defaults are then assumed) */
    double entityRange = Double.NaN;
    double blockRange = Double.NaN;

    static final double VANILLA_ENTITY_RANGE = 3.0, VANILLA_BLOCK_RANGE = 4.5;

    /** extra entity reach this player legitimately has (attribute above the vanilla value); never negative: a lower attribute does not tighten the limit */
    double entityReachBonus() { return Double.isNaN(entityRange) ? 0 : Math.max(0, Math.min(entityRange, 64) - VANILLA_ENTITY_RANGE); }

    /** extra block reach this player legitimately has */
    double blockReachBonus() { return Double.isNaN(blockRange) ? 0 : Math.max(0, Math.min(blockRange, 64) - VANILLA_BLOCK_RANGE); }

    /** extra distance allowed for lag: grows with ping (0 when the ping is unknown: then the largest allowance is used) */
    double pingAllowance(double perMs, double cap) {
        if (ping < 0) return cap;
        return Math.min(cap, ping * perMs);
    }

    /** true when the connection or the server is too unsteady for timing-sensitive checks */
    boolean unsteady(double minTps, int maxPing) {
        return tps < minTps || (ping > maxPing);
    }

    static AcCtx plain() { return new AcCtx(); }
}
