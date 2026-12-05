package com.omnitools.core;

import java.util.Locale;

/** Compact number formatting used everywhere: 999, 1.5K, 23.4K, 2.3M, 1.2B. */
public final class Num {
    private Num() {}

    public static String fmt(double v) {
        boolean neg = v < 0;
        double a = Math.abs(v);
        String s;
        if (a < 1000) {
            s = String.format(Locale.ROOT, a == Math.floor(a) ? "%.0f" : "%.1f", a);
        } else if (a < 1_000_000) {
            s = trim(a / 1000.0) + "K";
        } else if (a < 1_000_000_000) {
            s = trim(a / 1_000_000.0) + "M";
        } else {
            s = trim(a / 1_000_000_000.0) + "B";
        }
        return (neg ? "-" : "") + s;
    }

    public static String fmt(long v) { return fmt((double) v); }

    private static String trim(double v) {
        if (v >= 100) return String.format(Locale.ROOT, "%.0f", v);
        if (v >= 10) {
            String s = String.format(Locale.ROOT, "%.1f", v);
            return s.endsWith(".0") ? s.substring(0, s.length() - 2) : s;
        }
        String s = String.format(Locale.ROOT, "%.2f", v);
        while (s.endsWith("0")) s = s.substring(0, s.length() - 1);
        if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        return s;
    }

    /** "1.5K" / "2m" / "1234" -> long, -1 when invalid. */
    public static long parse(String in) {
        try {
            String s = in.trim().toLowerCase(Locale.ROOT);
            double mul = 1;
            if (s.endsWith("k")) { mul = 1_000; s = s.substring(0, s.length() - 1); }
            else if (s.endsWith("m")) { mul = 1_000_000; s = s.substring(0, s.length() - 1); }
            else if (s.endsWith("b")) { mul = 1_000_000_000; s = s.substring(0, s.length() - 1); }
            return Math.round(Double.parseDouble(s) * mul);
        } catch (Exception e) {
            return -1;
        }
    }

    public static String duration(long seconds) {
        long d = seconds / 86400;
        long h = (seconds % 86400) / 3600;
        long m = (seconds % 3600) / 60;
        long s = seconds % 60;
        StringBuilder sb = new StringBuilder();
        if (d > 0) sb.append(d).append("d ");
        if (h > 0) sb.append(h).append("h ");
        if (m > 0) sb.append(m).append("m ");
        sb.append(s).append("s");
        return sb.toString();
    }
}
