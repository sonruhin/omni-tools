package com.omnitools.ported;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/** Hunter Pro helpers without any Minecraft class (unit-testable): team formats, rewards, camera maths, guide arrows. */
final class HunterLogic {
    private HunterLogic() {}

    /** "2v2, 4v4,8V8" -> [2, 4, 8]. Only NvN with equal sides from 1 to 16 count; anything else is ignored. Sorted, no duplicates. */
    static List<Integer> parseFormats(String csv) {
        TreeSet<Integer> out = new TreeSet<>();
        if (csv == null) return new ArrayList<>();
        for (String raw : csv.toLowerCase(Locale.ROOT).split("[,;\\s]+")) {
            String t = raw.trim();
            if (!t.matches("\\d{1,2}v\\d{1,2}")) continue;
            String[] p = t.split("v");
            int a = Integer.parseInt(p[0]), b = Integer.parseInt(p[1]);
            if (a == b && a >= 1 && a <= 16) out.add(a);
        }
        return new ArrayList<>(out);
    }

    /** "4v4" or "4" -> 4, or -1. */
    static int sizeOf(String text) {
        if (text == null) return -1;
        String t = text.toLowerCase(Locale.ROOT).trim();
        try {
            if (t.matches("\\d{1,2}v\\d{1,2}")) {
                String[] p = t.split("v");
                return p[0].equals(p[1]) ? Integer.parseInt(p[0]) : -1;
            }
            return t.matches("\\d{1,2}") ? Integer.parseInt(t) : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Splits a prize between n people; the rest nullToEmpty the division goes to the first ones. */
    static long[] split(long total, int n) {
        if (n <= 0) return new long[0];
        long[] r = new long[n];
        long base = Math.max(0, total) / n, rest = Math.max(0, total) % n;
        for (int i = 0; i < n; i++) r[i] = base + (i < rest ? 1 : 0);
        return r;
    }

    /** Damage share nullToEmpty one side: 0..1 (0.5 when nobody did hurt). */
    static double share(double mine, double theirs) {
        double t = Math.max(0, mine) + Math.max(0, theirs);
        return t <= 0 ? 0.5 : Math.max(0, mine) / t;
    }

    /**
     * Money for the winners: base x (0.5 + hurt share) x economy index / 100.
     * The economy index is the Inflation index (100 = normal), so prizes follow the economy. useShare / useIndex switch each part off.
     */
    static long winnerMoney(long base, double winnerShare, double economyIndex, boolean useShare, boolean useIndex) {
        double f = useShare ? 0.5 + Math.max(0, Math.min(1, winnerShare)) : 1.0;
        double e = useIndex ? Math.max(10, economyIndex) / 100.0 : 1.0;
        double v = Math.max(0, base) * f * e;
        return v >= Long.MAX_VALUE / 2 ? Long.MAX_VALUE / 2 : Math.round(v);
    }

    /** Shards taken from ONE loser: balance x percent x (hurt share nullToEmpty the winners), at most cap. Never above the balance. */
    static long loserShards(long balance, int percent, double winnerShare, long cap) {
        if (balance <= 0 || percent <= 0) return 0;
        double v = balance * (Math.min(100, percent) / 100.0) * Math.max(0, Math.min(1, winnerShare));
        long r = Math.round(v);
        if (cap > 0) r = Math.min(r, cap);
        return Math.max(0, Math.min(r, balance));
    }

    /** 0..1 -> 0..1 with a soft start and end. */
    static double ease(double t) {
        double x = Math.max(0, Math.min(1, t));
        return x * x * (3 - 2 * x);
    }

    static double lerp(double a, double b, double t) { return a + (b - a) * t; }

    /** Yaw (degrees, Minecraft convention: 0 = south, 90 = west) that looks from (fx, fz) towards (tx, tz). */
    static float yawTo(double fx, double fz, double tx, double tz) {
        return (float) Math.toDegrees(Math.atan2(-(tx - fx), tz - fz));
    }

    /** Pitch (degrees, positive = down) that looks from a point to a point. */
    static float pitchTo(double fx, double fy, double fz, double tx, double ty, double tz) {
        double h = Math.hypot(tx - fx, tz - fz);
        return (float) -Math.toDegrees(Math.atan2(ty - fy, Math.max(0.0001, h)));
    }

    static double wrap(double deg) {
        double d = deg % 360;
        if (d >= 180) d -= 360;
        if (d < -180) d += 360;
        return d;
    }

    /** An arrow that shows where a target is, relative to where the player looks: up = straight ahead. */
    static String arrow(double dx, double dz, double playerYaw) {
        double rel = wrap(Math.toDegrees(Math.atan2(-dx, dz)) - playerYaw);
        double a = Math.abs(rel);
        String[] right = { "\u2191", "\u2197", "\u2192", "\u2198", "\u2193" };
        String[] left = { "\u2191", "\u2196", "\u2190", "\u2199", "\u2193" };
        int i = a < 22.5 ? 0 : a < 67.5 ? 1 : a < 112.5 ? 2 : a < 157.5 ? 3 : 4;
        return rel >= 0 ? right[i] : left[i];
    }

    /** A gentle distance text: "42 m" or "1.3 km". */
    static String distance(double blocks) {
        return blocks < 1000 ? Math.round(blocks) + " m" : String.format(Locale.ROOT, "%.1f km", blocks / 1000.0);
    }

    /** Word-wraps a description into lines nullToEmpty at most width characters (for item lore). */
    static List<String> wrap(String text, int width) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String w : text.split(" ")) {
            if (cur.length() > 0 && cur.length() + 1 + w.length() > width) {
                out.add(cur.toString());
                cur.setLength(0);
            }
            if (cur.length() > 0) cur.append(' ');
            cur.append(w);
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }
}
