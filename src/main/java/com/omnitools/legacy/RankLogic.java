package com.example.omni_tools;

import java.util.Collection;
import java.util.regex.Pattern;

/** Permission matching for ranks. "omni.*" matches everything below omni, "*" matches all, "-x" removes x. Pure Java. */
final class RankLogic {
    private RankLogic() {}

    private static boolean matches(String pattern, String perm) {
        if (pattern.equals("*") || pattern.equalsIgnoreCase(perm)) return true;
        if (pattern.endsWith(".*")) return perm.toLowerCase().startsWith(pattern.substring(0, pattern.length() - 1).toLowerCase());
        return false;
    }

    /** A negated entry always wins over a positive one. */
    static boolean has(Collection<String> granted, String perm) {
        boolean yes = false;
        for (String g : granted) {
            if (g.startsWith("-")) {
                if (matches(g.substring(1), perm)) return false;
            } else if (matches(g, perm)) {
                yes = true;
            }
        }
        return yes;
    }

    private static final Pattern COLOR = Pattern.compile("&([0-9a-fk-or])");

    /** "&a" -> section-sign color codes. */
    static String colors(String s) { return COLOR.matcher(s).replaceAll("\u00a7$1"); }

    /** Plain section-code line "[prefix] name message" (no < >). The rich version with gradients is chatJson. */
    static String chatLine(String prefix, String suffix, String name, String msg) {
        StringBuilder b = new StringBuilder();
        if (prefix != null && !prefix.isEmpty()) b.append(colors(prefix)).append("\u00a7r ");
        b.append("\u00a7f").append(name);
        if (suffix != null && !suffix.isEmpty()) b.append(' ').append(colors(suffix)).append("\u00a7r");
        b.append("\u00a7f ").append(msg);
        return b.toString();
    }

    /**
     * The chat line as a JSON text component ("Ruhin hello", never "<Ruhin> hello"). header = channel tag + rank prefixes (markup),
     * nameStyle/chatStyle = markup (colors, hex without #, gradients). The message is plain text unless colors is true.
     */
    static String chatJson(String header, String suffix, String nameStyle, String name, String chatStyle, String msg, boolean colors) {
        StringBuilder h = new StringBuilder();
        if (header != null && !header.isEmpty()) h.append(header).append("&r ");
        h.append(nameStyle == null || nameStyle.isEmpty() ? "&f" : nameStyle).append(name.replace("&", "")).append("&r");
        if (suffix != null && !suffix.isEmpty()) h.append(' ').append(suffix).append("&r");
        h.append(' ');
        String head = LegacyText.toJson(h.toString()); // ["", {...}, ...]
        String body = colors ? LegacyText.toJson((chatStyle == null ? "" : chatStyle) + msg) : "[\"\"," + Grad.plainComponents(chatStyle, msg) + "]";
        return head.substring(0, head.length() - 1) + "," + body.substring(1);
    }

    static boolean inRange(double dx, double dy, double dz, double range) { return dx * dx + dy * dy + dz * dz <= range * range; }
}
