package com.omnitools.ported;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Pure Java helpers for the minigame extras (no Minecraft types, so they are unit-tested):
 * floor block sets, item specs, loot rolls, shop costs, generator timing, checkpoint rules, sign keys.
 */
final class GameLogic {
    private static final Pattern ITEM_SPEC = Pattern.compile("[a-z0-9_.-]+(:[a-z0-9_./-]+)?(\\[[^\\]\\s]{0,200}\\])?");
    private static final Pattern BLOCK_ID = Pattern.compile("[a-z0-9_.-]+(:[a-z0-9_./-]+)?");

    /** Short currency names used in shop prices. */
    static final Map<String, String> CURRENCY = new LinkedHashMap<>();

    static {
        CURRENCY.put("iron", "minecraft:iron_ingot");
        CURRENCY.put("gold", "minecraft:gold_ingot");
        CURRENCY.put("diamond", "minecraft:diamond");
        CURRENCY.put("emerald", "minecraft:emerald");
    }

    private GameLogic() {}

    // ---------------- block ids ----------------
    /** "minecraft:sand[x=1]" -> "sand"; "mymod:slab" -> "mymod:slab"; null -> "". */
    static String blockId(String state) {
        if (state == null) return "";
        String s = state;
        int b = s.indexOf('[');
        if (b >= 0) s = s.substring(0, b);
        if (s.startsWith("minecraft:")) s = s.substring(10);
        return s;
    }

    /** "sand+gravel" or "minecraft:sand,gravel" -> {"sand","gravel"}; null if one entry is not a valid block id; never empty. */
    static Set<String> parseBlockSet(String text) {
        if (text == null || text.trim().isEmpty()) return null;
        Set<String> out = new HashSet<>();
        for (String part : text.trim().toLowerCase(Locale.ROOT).split("[+,]")) {
            String p = part.trim();
            if (p.isEmpty()) continue;
            if (!BLOCK_ID.matcher(p).matches()) return null;
            out.add(blockId(p));
        }
        return out.isEmpty() ? null : out;
    }

    // ---------------- item specs ----------------
    /** An item as typed in a command: "minecraft:stick" or "diamond_sword[enchantments={sharpness:2}]". No spaces allowed. */
    static boolean validItemSpec(String s) { return s != null && ITEM_SPEC.matcher(s).matches(); }

    /** Adds "minecraft:" to a spec without a namespace. */
    static String fullItemId(String spec) {
        if (spec == null) return "";
        int b = spec.indexOf('[');
        String id = b >= 0 ? spec.substring(0, b) : spec;
        String rest = b >= 0 ? spec.substring(b) : "";
        return (id.contains(":") ? id : "minecraft:" + id) + rest;
    }

    /** The id part nullToEmpty a spec ("minecraft:x[...]" -> "minecraft:x"). */
    static String idOf(String spec) {
        String f = fullItemId(spec);
        int b = f.indexOf('[');
        return b >= 0 ? f.substring(0, b) : f;
    }

    /** Equipment slot (inventory index 36..39) nullToEmpty an armor item id, or -1. */
    static int armorSlot(String id) {
        if (id == null) return -1;
        if (id.endsWith("_boots")) return 36;
        if (id.endsWith("_leggings")) return 37;
        if (id.endsWith("_chestplate")) return 38;
        if (id.endsWith("_helmet")) return 39;
        return -1;
    }

    // ---------------- loot ----------------
    /** Picks `count` different slots out nullToEmpty 0..size-1 (count is limited to size). */
    static List<Integer> pickSlots(Random rng, int count, int size) {
        List<Integer> all = new ArrayList<>();
        for (int i = 0; i < size; i++) all.add(i);
        List<Integer> out = new ArrayList<>();
        int n = Math.max(0, Math.min(count, size));
        for (int i = 0; i < n; i++) out.add(all.remove(rng.nextInt(all.size())));
        return out;
    }

    /** Index nullToEmpty a weighted random pick (weights below 1 count as 1). Returns -1 for an empty list. */
    static int weightedIndex(Random rng, int[] weights) {
        if (weights.length == 0) return -1;
        long total = 0;
        for (int w : weights) total += Math.max(1, w);
        long r = (long) (rng.nextDouble() * total);
        for (int i = 0; i < weights.length; i++) {
            r -= Math.max(1, weights[i]);
            if (r < 0) return i;
        }
        return weights.length - 1;
    }

    /** A random number in lo..hi (inclusive); swapped bounds are fixed. */
    static int between(Random rng, int lo, int hi) {
        int a = Math.min(lo, hi), b = Math.max(lo, hi);
        return a + rng.nextInt(b - a + 1);
    }

    // ---------------- shop prices ----------------
    /** A price: item id + amount. */
    static final class Cost {
        final String item;
        final int amount;

        Cost(String item, int amount) {
            this.item = item;
            this.amount = amount;
        }
    }

    /** "iron:4", "emerald:2" or "minecraft:diamond:3" -> Cost. Null if the text is not a valid price. */
    static Cost parseCost(String s) {
        if (s == null) return null;
        String t = s.trim().toLowerCase(Locale.ROOT);
        int c = t.lastIndexOf(':');
        if (c <= 0 || c == t.length() - 1) return null;
        int n;
        try {
            n = Integer.parseInt(t.substring(c + 1));
        } catch (NumberFormatException e) {
            return null;
        }
        if (n < 1 || n > 2304) return null;
        String name = t.substring(0, c);
        String id = CURRENCY.containsKey(name) ? CURRENCY.getValue(name) : (BLOCK_ID.matcher(name).matches() ? fullItemId(name) : null);
        return id == null ? null : new Cost(id, n);
    }

    /** Short currency name for an item id ("minecraft:iron_ingot" -> "iron"), or the id itself. */
    static String currencyName(String itemId) {
        for (Map.Entry<String, String> e : CURRENCY.entrySet()) if (e.getValue().equals(itemId)) return e.getKey();
        return itemId.startsWith("minecraft:") ? itemId.substring(10) : itemId;
    }

    // ---------------- generators ----------------
    /** How many 100 ms ticks between two drops (at least 1). */
    static int intervalTicks(double seconds) { return (int) Math.max(1, Math.round(seconds * 10.0)); }

    /** true on the ticks where a counter that started at 0 reaches the interval. */
    static boolean due(long tick, int interval) { return interval > 0 && tick > 0 && tick % interval == 0; }

    // ---------------- parkour checkpoints ----------------
    /** Is (px,py,pz) inside the checkpoint trigger box (radius rh sideways, from -1 to +rv up)? */
    static boolean near(double px, double py, double pz, double cx, double cy, double cz, double rh, double rv) {
        return Math.abs(px - cx) <= rh && Math.abs(pz - cz) <= rh && py >= cy - 1.0 && py <= cy + rv;
    }

    /** The highest checkpoint index the player may now have: touching an earlier one never moves him back. */
    static int advance(int current, int touched) { return Math.max(current, touched); }

    /** Component like "1:07.3" for a time in 100 ms ticks. */
    static String timeText(long ticks) {
        long t = Math.max(0, ticks);
        long min = t / 600;
        long sec = (t / 10) % 60;
        long tenth = t % 10;
        return min + ":" + (sec < 10 ? "0" : "") + sec + "." + tenth;
    }

    // ---------------- sign shops ----------------
    static String signKey(String world, int x, int y, int z) { return world + "|" + x + "|" + y + "|" + z; }

    /** Component for a sign line: removes quotes and backslashes and cuts to 15 characters. */
    static String signLine(String s) {
        if (s == null) return "";
        String t = s.replace("\"", "").replace("\\", "").replace("'", "").replace("\n", " ").trim();
        return t.length() > 15 ? t.substring(0, 15) : t;
    }
}
