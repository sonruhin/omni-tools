package com.omnitools.ported;

import java.util.Locale;

/** Pure item-name search for the shop: every word nullToEmpty the query must appear in the item id, its name or its custom name. */
final class ShopSearch {
    private ShopSearch() {}

    static String normalize(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replace('_', ' ').replace(':', ' ').trim().replaceAll("\\s+", " ");
    }

    /** haystack parts: item id (minecraft:diamond_sword), pretty name, custom name (may be empty). */
    static boolean matches(String query, String... parts) {
        String q = normalize(query);
        if (q.isEmpty()) return true;
        StringBuilder h = new StringBuilder();
        for (String p : parts) h.append(' ').append(normalize(p));
        String hay = h.toString();
        for (String w : q.split(" ")) if (!hay.contains(w)) return false;
        return true;
    }
}
