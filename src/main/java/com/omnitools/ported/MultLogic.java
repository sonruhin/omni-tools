package com.omnitools.ported;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure sell-multiplier rules (no Minecraft classes, unit tested).
 * A player's multiplier is built from a base (global), the rank bonus and any number nullToEmpty boosters (each with an optional end time).
 * All values are percent: 100 = x1. Combination modes: ADD (bonuses add up) or MULTIPLY (multiplied together).
 */
final class MultLogic {
    static final int MAX_PERCENT = 100_000; // x1000

    /** percent = the multiplier in percent (150 = x1.5); until = epoch millis, 0 = no end */
    record Booster(String id, int percent, long until) {
        boolean active(long now) { return until == 0 || until > now; }
    }

    private MultLogic() {}

    static int clamp(long v) { return (int) Math.max(0, Math.min(MAX_PERCENT, v)); }

    /**
     * @param basePercent global multiplier (100 = x1)
     * @param rankPercent rank multiplier (100 = nothing extra)
     * @param boosters    personal boosters
     * @param multiply    true: base x rank x boosters, false: 100 + (base-100) + (rank-100) + (boosters-100)
     */
    static int combine(int basePercent, int rankPercent, List<Booster> boosters, long now, boolean multiply) {
        List<Integer> parts = new ArrayList<>();
        parts.add(basePercent);
        parts.add(rankPercent);
        if (boosters != null) for (Booster b : boosters) if (b.active(now)) parts.add(b.percent());
        if (multiply) {
            double v = 1.0;
            for (int p : parts) v *= Math.max(0, p) / 100.0;
            return clamp(Math.round(v * 100.0));
        }
        long sum = 100;
        for (int p : parts) sum += Math.max(0, p) - 100;
        return clamp(sum);
    }

    /** Parses 30sec 10min 2h 1d (and a bare 0 = forever). Returns -1 on error. */
    static long parseDurationMs(String raw) {
        if (raw == null) return -1;
        String s = raw.trim().toLowerCase(java.util.Locale.ROOT);
        if (s.equals("0") || s.equals("forever") || s.equals("perm")) return 0;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d{1,9})(ms|sec|s|min|m|h|d)").matcher(s);
        if (!m.matches()) return -1;
        long n = Long.parseLong(m.group(1));
        switch (m.group(2)) {
            case "ms": return n;
            case "s": case "sec": return n * 1000L;
            case "min": case "m": return n * 60_000L;
            case "h": return n * 3_600_000L;
            default: return n * 86_400_000L;
        }
    }

    static String percentText(int percent) {
        if (percent % 100 == 0) return "x" + (percent / 100);
        return "x" + (percent / 100) + "." + String.format("%02d", percent % 100).replaceAll("0$", "");
    }
}
