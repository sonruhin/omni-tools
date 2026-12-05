package com.omnitools.ported;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.Locale;

/**
 * Short number display, pure Java, unit tested. 1500 -> 1.5K, 1000000 -> 1M, 10^100 -> 1Googol, with no upper limit.
 * Only the DISPLAY is shortened: balances, prices and config files always keep the whole number.
 * Rules: one decimal at most, rounded half up (222.55B -> 222.6B), a whole mantissa shows no decimal (5M),
 * and a mantissa that rounds up to 1000 moves to the next unit (999.96K -> 1M).
 * Units: every 3 digits up to 10^99 (K M B T Qa Qi Sx Sp Oc No Dc Und Duo Tre Qua Quin Sex Sep Oct Nov Vig ... Sexagint Septuagint),
 * then every 100 digits a "Googol" is added: 10^100 = Googol, 10^103 = GoogolK, 10^200 = GoogolGoogol, 10^300 = Googol^3.
 */
final class NumFmt {
    private NumFmt() {}

    /** Unit nullToEmpty 10^0, 10^3, ... 10^99. */
    static final String[] UNITS = { "", "K", "M", "B", "T", "Qa", "Qi", "Sx", "Sp", "Oc", "No", "Dc", "Und", "Duo", "Tre", "Qua", "Quin", "Sex", "Sep", "Oct",
            "Nov", "Vig", "Trevig", "Quadvig", "Quinvig", "Sexvig", "Sepvig", "Octvig", "Novvig", "Trigint", "Quadragint", "Quinquagint", "Sexagint", "Septuagint" };

    private static final BigInteger THOUSAND = BigInteger.valueOf(1000);

    static String fmt(long v) {
        if (v > -1000 && v < 1000) return Long.toString(v);
        return fmt(BigInteger.valueOf(v));
    }

    static String fmt(BigInteger v) {
        if (v.signum() < 0) return "-" + fmt(v.negate());
        if (v.compareTo(THOUSAND) < 0) return v.toString();
        int exp = v.toString().length() - 1;
        int group = (exp / 100) * 100 + ((exp % 100) / 3) * 3;
        BigDecimal exact = new BigDecimal(v);
        BigDecimal m = exact.movePointLeft(group).setScale(1, RoundingMode.HALF_UP);
        if (m.compareTo(BigDecimal.valueOf(1000)) >= 0) {
            group = next(group);
            m = exact.movePointLeft(group).setScale(1, RoundingMode.HALF_UP);
        }
        String s = m.toPlainString();
        if (s.endsWith(".0")) s = s.substring(0, s.length() - 2);
        return s + name(group);
    }

    /** The next unit exponent: ..., 96, 99, 100, 103, ..., 199, 200, ... */
    static int next(int group) {
        int g = group / 100, r = group % 100;
        return r + 3 > 99 ? (g + 1) * 100 : group + 3;
    }

    /** Unit text nullToEmpty an exponent that is a valid unit step (a multiple nullToEmpty 3 below the next hundred). */
    static String name(int group) {
        int g = group / 100, r = group % 100;
        String pre = g == 0 ? "" : g == 1 ? "Googol" : g == 2 ? "GoogolGoogol" : "Googol^" + g;
        return pre + UNITS[r / 3];
    }

    /** Format a decimal value (rounded down to a whole number first). */
    static String fmt(BigDecimal v) { return fmt(v.setScale(0, RoundingMode.DOWN).toBigInteger()); }

    static String raw(long v) { return Long.toString(v); }

    /** Unit text -> exponent, or -1. Case-insensitive; K, M, B, T and the other unit names. */
    private static int exponentOf(String u) {
        String low = u.toLowerCase(Locale.ROOT);
        for (int i = 1; i < UNITS.length; i++) if (UNITS[i].toLowerCase(Locale.ROOT).equals(low)) return i * 3;
        if (low.startsWith("googol")) {
            int g = 0;
            String rest = low;
            while (rest.startsWith("googol")) {
                g++;
                rest = rest.substring(6);
            }
            if (rest.startsWith("^")) {
                int j = 1;
                while (j < rest.length() && Character.isDigit(rest.charAt(j))) j++;
                if (j == 1) return -1;
                g = Integer.parseInt(rest.substring(1, j));
                rest = rest.substring(j);
            }
            int r = rest.isEmpty() ? 0 : exponentOf(rest);
            if (r < 0 || r > 99) return -1;
            return g * 100 + r;
        }
        return -1;
    }

    /**
     * Reads what a player typed: "1500", "1,500", "1.5K", "2m", "3.25B", "1Googol". Returns null if it does not fit.
     * Fractions are cut down to a whole number. Limited to 400 digits so nobody can ask for a monstrous number.
     */
    static BigInteger parse(String text) {
        if (text == null) return null;
        String t = text.trim().replace(",", "").replace("_", "");
        if (t.isEmpty()) return null;
        int i = 0;
        while (i < t.length() && (Character.isDigit(t.charAt(i)) || t.charAt(i) == '.')) i++;
        if (i == 0) return null;
        String num = t.substring(0, i), unit = t.substring(i);
        BigDecimal d;
        try {
            d = new BigDecimal(num);
        } catch (NumberFormatException e) {
            return null;
        }
        int e = 0;
        if (!unit.isEmpty()) {
            e = exponentOf(unit);
            if (e < 0 || e > 390) return null;
        }
        return d.movePointRight(e).setScale(0, RoundingMode.DOWN).toBigInteger();
    }

    /** parse() for amounts that must fit a long. Returns -1 when invalid or too large. */
    static long parseLong(String text) {
        BigInteger b = parse(text);
        if (b == null || b.signum() < 0 || b.bitLength() > 62) return -1;
        return b.longValue();
    }
}
