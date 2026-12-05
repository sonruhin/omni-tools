package com.omnitools.ported;

/** %key% and %key:arg% replacement for scoreboards, tab lists and messages. Pure Java. */
final class Placeholders {
    interface Resolver {
        /** Value for the key, or null if this key is unknown. */
        String getValue(String key, String arg);
    }

    private Placeholders() {}

    /** Unknown placeholders stay as they are, so a typo is visible. %% gives a single %. */
    static String apply(String t, Resolver r) {
        if (t == null || t.indexOf('%') < 0) return t == null ? "" : t;
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < t.length()) {
            char c = t.charAt(i);
            if (c != '%') {
                out.append(c);
                i++;
                continue;
            }
            if (i + 1 < t.length() && t.charAt(i + 1) == '%') {
                out.append('%');
                i += 2;
                continue;
            }
            int end = i + 1;
            while (end < t.length() && (Character.isLetterOrDigit(t.charAt(end)) || t.charAt(end) == '_' || t.charAt(end) == ':'
                    || t.charAt(end) == '.' || t.charAt(end) == '-')) end++;
            if (end < t.length() && t.charAt(end) == '%' && end > i + 1) {
                String body = t.substring(i + 1, end);
                String key = body, arg = "";
                int colon = body.indexOf(':');
                if (colon >= 0) {
                    key = body.substring(0, colon);
                    arg = body.substring(colon + 1);
                }
                String v = r.getValue(key.toLowerCase(java.util.Locale.ROOT), arg);
                if (v != null) {
                    out.append(v);
                    i = end + 1;
                    continue;
                }
            }
            out.append('%');
            i++;
        }
        return out.toString();
    }

    /** "3:05" for 185 seconds. */
    static String clock(long seconds) {
        long s = Math.max(0, seconds);
        return (s / 60) + ":" + (s % 60 < 10 ? "0" : "") + (s % 60);
    }

    /** 1234567 -> "1.2M" (display only; see NumFmt). */
    static String number(long n) { return NumFmt.fmt(n); }
}
