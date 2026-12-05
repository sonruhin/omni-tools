package com.example.omni_tools;

/**
 * Pure inflation rules (no Minecraft classes, unit tested).
 * The index is a percent (100 = normal prices). Money printed by selling to the server pushes it up, money burned by buying from the
 * server shop pulls it down, and it slowly drifts back to 100. The index moves the SHOP prices up/down; the sell payout moves the
 * other way (a devalued currency buys less), both inside a hard range so prices never run away.
 */
final class InflationLogic {
    private InflationLogic() {}

    static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }

    /**
     * @param printed     money created since the last call (sales to the server)
     * @param burned      money destroyed since the last call (purchases from the server shop)
     * @param scale       how much net money moves the index by "sensitivity" percent (for example 5,000,000)
     * @param sensitivity percent points per scale
     */
    static double move(double index, long printed, long burned, double scale, double sensitivity, double min, double max) {
        if (scale <= 0) return clamp(index, min, max);
        double delta = ((double) printed - (double) burned) / scale * sensitivity;
        return clamp(index + delta, min, max);
    }

    /** Drift towards 100: every hour the distance to 100 shrinks by decayPercent. */
    static double decay(double index, double hours, double decayPercent) {
        if (hours <= 0 || decayPercent <= 0) return index;
        double keep = Math.pow(1.0 - Math.min(100.0, decayPercent) / 100.0, hours);
        return 100.0 + (index - 100.0) * keep;
    }

    /** Shop price with inflation, rounded up, at least 1 for a positive base. */
    static long shopPrice(long base, double index) {
        if (base <= 0) return base;
        long p = (long) Math.ceil(base * index / 100.0 - 1e-9);
        return Math.max(1, p);
    }

    /** Sell payout factor in percent: 100 = unchanged. With the effect on, a high index lowers payouts (100/index). */
    static int sellFactorPercent(double index, boolean effect) {
        if (!effect || index <= 0) return 100;
        return (int) Math.max(10, Math.min(1000, Math.round(10000.0 / index)));
    }
}
