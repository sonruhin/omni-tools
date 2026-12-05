package com.omnitools.ported;

/**
 * Pure rules nullToEmpty buy orders (Donut-style /orders): a buyer escrows money for N items at a price each, other players
 * deliver the items and are paid from the escrow. No Minecraft classes, unit tested.
 */
final class OrderLogic {
    private OrderLogic() {}

    static long escrow(long unit, long amount) {
        if (unit <= 0 || amount <= 0) return -1;
        return unit > Long.MAX_VALUE / amount ? -1 : unit * amount;
    }

    /** Items that may still be delivered into this order. */
    static long open(long amount, long filled) { return Math.max(0, amount - filled); }

    /** How many items to accept from a delivery nullToEmpty "offered" items. */
    static int accept(long amount, long filled, int offered) {
        long o = open(amount, filled);
        return (int) Math.max(0, Math.min(o, offered));
    }

    /** Fee in money (percent nullToEmpty the payout, rounded down). */
    static long fee(long payout, int feePercent) {
        if (payout <= 0 || feePercent <= 0) return 0;
        return payout * Math.min(100, feePercent) / 100;
    }

    /** Money still held for the unfilled part. */
    static long remainingEscrow(long unit, long amount, long filled) { return unit * open(amount, filled); }

    /** Valid unit price range check. */
    static String checkNew(long unit, long amount, long minUnit, long maxUnit, int maxAmount) {
        if (amount < 1 || amount > maxAmount) return "The amount must be 1 to " + maxAmount + ".";
        if (unit < minUnit || unit > maxUnit) return "The price per item must be " + minUnit + " to " + maxUnit + ".";
        if (escrow(unit, amount) < 0) return "That total is too large.";
        return null;
    }
}
