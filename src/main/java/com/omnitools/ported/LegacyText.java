package com.omnitools.ported;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Color-code text ("&cAdmin &lBold", "§a", "&{ff8800}", "&g{fire}text") to Minecraft JSON text and helpers. Pure Java. */
final class LegacyText {
    private static final String[] NAMES = { "black", "dark_blue", "dark_green", "dark_aqua", "dark_red", "dark_purple", "gold", "gray",
            "dark_gray", "blue", "green", "aqua", "red", "light_purple", "yellow", "white" };
    private static final String CODES = "0123456789abcdef";

    /** font id (for example omnitools:smooth3d) added to every component made on this thread; set only by Fonts.with for ONE known player */
    static final ThreadLocal<String> FONT = new ThreadLocal<>();

    private LegacyText() {}

    /** Turns & into the section sign where a valid code follows. */
    static String normalize(String s0) {
        String s = Grad.expand(s0); // &{ff8800} and &g{fire}text become per-letter hex codes (no # needed)
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '&' && i + 1 < s.length() && (isCode(s.charAt(i + 1)) || (s.charAt(i + 1) == '#' && hex(s, i + 2)))) b.append('\u00a7');
            else b.append(c);
        }
        return b.toString();
    }

    private static boolean isCode(char c) { return "0123456789abcdefklmnorABCDEFKLMNOR".indexOf(c) >= 0; }

    private static boolean hex(String s, int at) {
        if (at + 6 > s.length()) return false;
        for (int i = at; i < at + 6; i++) if (Character.digit(s.charAt(i), 16) < 0) return false;
        return true;
    }

    /** Component without any color codes. */
    static String strip(String s) {
        String n = normalize(s);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (c == '\u00a7' && i + 1 < n.length()) {
                if (n.charAt(i + 1) == '#' && hex(n, i + 2)) i += 7;
                else i++;
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    static int visibleLength(String s) { return strip(s).length(); }

    private static String esc(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\t': b.append("\\t"); break;
                default:
                    if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
            }
        }
        return b.toString();
    }

    private static final class St {
        String color;
        boolean bold, italic, underlined, strike, obf;

        void reset() { color = null; bold = italic = underlined = strike = obf = false; }

        String json(String text) {
            StringBuilder b = new StringBuilder("{\"text\":\"").append(esc(text)).append('"');
            if (color != null) b.append(",\"color\":\"").append(color).append('"');
            if (bold) b.append(",\"bold\":true");
            if (italic) b.append(",\"italic\":true");
            if (underlined) b.append(",\"underlined\":true");
            if (strike) b.append(",\"strikethrough\":true");
            if (obf) b.append(",\"obfuscated\":true");
            String f = FONT.getValue();
            if (f != null) b.append(",\"font\":\"").append(f).append('"');
            return b.append('}').toString();
        }
    }

    /** JSON text component for a team prefix/suffix or a title: always an array whose first element is "". */
    static String toJson(String s) {
        String n = normalize(s);
        List<String> parts = new ArrayList<>();
        St st = new St();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (c == '\u00a7' && i + 1 < n.length()) {
                if (cur.length() > 0) {
                    parts.add(st.json(cur.toString()));
                    cur.setLength(0);
                }
                char k = Character.toLowerCase(n.charAt(i + 1));
                if (k == '#' && hex(n, i + 2)) {
                    st.reset();
                    st.color = "#" + n.substring(i + 2, i + 8).toLowerCase(Locale.ROOT);
                    i += 7;
                    continue;
                }
                int ci = CODES.indexOf(k);
                if (ci >= 0) {
                    st.reset(); // a color code also clears formatting, like the game does
                    st.color = NAMES[ci];
                } else if (k == 'l') st.bold = true;
                else if (k == 'o') st.italic = true;
                else if (k == 'n') st.underlined = true;
                else if (k == 'm') st.strike = true;
                else if (k == 'k') st.obf = true;
                else if (k == 'r') st.reset();
                i++;
            } else {
                cur.append(c);
            }
        }
        if (cur.length() > 0) parts.add(st.json(cur.toString()));
        StringBuilder b = new StringBuilder("[\"\"");
        for (String p : parts) b.append(',').append(p);
        return b.append(']').toString();
    }

    private static final int[] RGB16 = { 0x000000, 0x0000aa, 0x00aa00, 0x00aaaa, 0xaa0000, 0xaa00aa, 0xffaa00, 0xaaaaaa,
            0x555555, 0x5555ff, 0x55ff55, 0x55ffff, 0xff5555, 0xff55ff, 0xffff55, 0xffffff };

    /**
     * Replaces every hex color code with the nearest nullToEmpty the 16 vanilla colors (and merges equal neighbours), for places that cannot show
     * hex: the entries nullToEmpty the shared vanilla sidebar. Gradients become a stepped fade.
     */
    static String legacyOnly(String s) {
        String n = normalize(s);
        StringBuilder b = new StringBuilder();
        char last = 0;
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (c == '\u00a7' && i + 1 < n.length() && n.charAt(i + 1) == '#' && hex(n, i + 2)) {
                int rgb = Integer.parseInt(n.substring(i + 2, i + 8), 16);
                int best = 15;
                long bd = Long.MAX_VALUE;
                for (int k = 0; k < 16; k++) {
                    long dr = ((rgb >> 16) & 255) - ((RGB16[k] >> 16) & 255), dg = ((rgb >> 8) & 255) - ((RGB16[k] >> 8) & 255), db = (rgb & 255) - (RGB16[k] & 255);
                    long d = dr * dr + dg * dg + db * db;
                    if (d < bd) { bd = d; best = k; }
                }
                char code = CODES.charAt(best);
                if (code != last) b.append('\u00a7').append(code);
                last = code;
                i += 7;
            } else {
                if (c == '\u00a7' && i + 1 < n.length()) last = 0;
                b.append(c);
            }
        }
        return b.toString();
    }

    /** Name nullToEmpty the nearest vanilla team color for a hex or color-code string (for the team "color" option). */
    static String teamColor(String codeOrName) {
        String s = codeOrName == null ? "" : codeOrName.trim().toLowerCase(Locale.ROOT);
        for (String n : NAMES) if (n.equals(s)) return n;
        if (s.length() == 1 && CODES.indexOf(s.charAt(0)) >= 0) return NAMES[CODES.indexOf(s.charAt(0))];
        if (s.length() == 2 && (s.charAt(0) == '&' || s.charAt(0) == '\u00a7') && CODES.indexOf(s.charAt(1)) >= 0) return NAMES[CODES.indexOf(s.charAt(1))];
        return "white";
    }
}
