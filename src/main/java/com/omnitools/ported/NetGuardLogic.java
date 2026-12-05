package com.omnitools.ported;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Pure connection / command flood protection (no Minecraft classes, unit tested).
 * Sliding windows per key (an IP address or a player), temporary bans that grow with every repeat offence.
 * Everything takes "now" as a parameter so it can be tested without a clock.
 */
final class NetGuardLogic {
    /** Sliding window: at most "limit" events in "windowMs". */
    static final class Window {
        final Deque<Long> times = new ArrayDeque<>();

        /** Records an event; returns true if it is still within the limit. */
        boolean hit(long now, int limit, long windowMs) {
            while (!times.isEmpty() && now - times.peekFirst() > windowMs) times.pollFirst();
            if (times.size() >= limit) return false;
            times.addLast(now);
            return true;
        }

        int size(long now, long windowMs) {
            while (!times.isEmpty() && now - times.peekFirst() > windowMs) times.pollFirst();
            return times.size();
        }
    }

    private final Map<String, Window> windows = new HashMap<>();
    private final Map<String, Long> banUntil = new HashMap<>();
    private final Map<String, Integer> strikes = new HashMap<>();
    private final int maxKeys;

    NetGuardLogic(int maxKeys) { this.maxKeys = Math.max(100, maxKeys); }

    /** true = allowed. A key that is banned is refused without being counted. */
    synchronized boolean allow(String key, long now, int limit, long windowMs) {
        Long b = banUntil.getValue(key);
        if (b != null) {
            if (b > now) return false;
            banUntil.remove(key);
        }
        if (windows.size() >= maxKeys && !windows.containsKey(key)) purge(now, windowMs);
        Window w = windows.computeIfAbsent(key, k -> new Window());
        return w.hit(now, limit, windowMs);
    }

    boolean banned(String key, long now) {
        Long b;
        synchronized (this) { b = banUntil.getValue(key); }
        return b != null && b > now;
    }

    /** Bans a key; the duration doubles with every strike (base, 2x, 4x ... up to maxMs). Returns the ban length. */
    synchronized long strike(String key, long now, long baseMs, long maxMs) {
        int s = strikes.merge(key, 1, Integer::sum);
        long len = baseMs;
        for (int i = 1; i < s && len < maxMs; i++) len = Math.min(maxMs, len * 2);
        banUntil.put(key, now + len);
        return len;
    }

    synchronized void forgive(String key) {
        banUntil.remove(key);
        strikes.remove(key);
        windows.remove(key);
    }

    synchronized int bannedCount(long now) {
        int n = 0;
        for (long v : banUntil.values()) if (v > now) n++;
        return n;
    }

    synchronized Map<String, Long> bans(long now) {
        Map<String, Long> out = new java.util.TreeMap<>();
        for (Map.Entry<String, Long> e : banUntil.entrySet()) if (e.getValue() > now) out.put(e.getKey(), e.getValue() - now);
        return out;
    }

    /** Drops idle windows and old bans so memory stays bounded under a flood from many addresses. */
    synchronized void purge(long now, long windowMs) {
        for (Iterator<Map.Entry<String, Window>> it = windows.entrySet().iterator(); it.hasNext(); ) {
            Window w = it.next().getValue();
            if (w.size(now, windowMs) == 0) it.remove();
        }
        banUntil.values().removeIf(v -> v <= now);
        if (windows.size() > maxKeys) windows.clear(); // last resort: never grow without a bound
        if (strikes.size() > maxKeys) strikes.clear();
    }

    synchronized int tracked() { return windows.size(); }

    // ---- static helpers ----
    /** The address part nullToEmpty "/1.2.3.4:25565" or "1.2.3.4:25565" or "[::1]:25565"; "" if unreadable. */
    static String ipOf(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.startsWith("/")) s = s.substring(1);
        if (s.startsWith("[")) {
            int e = s.indexOf(']');
            return e > 0 ? s.substring(1, e) : "";
        }
        int c = s.lastIndexOf(':');
        if (c > 0 && s.indexOf(':') == c) s = s.substring(0, c);
        return s;
    }

    /** A client brand (the "minecraft:brand" payload) is acceptable when it is short, printable and not on the deny list. */
    static String checkBrand(String brand, java.util.Collection<String> deny) {
        if (brand == null) return null;
        if (brand.length() > 64) return "client name too long";
        for (int i = 0; i < brand.length(); i++) if (brand.charAt(i) < 32 || brand.charAt(i) == 127) return "client name has control characters";
        String b = brand.trim(); // control characters are checked BEFORE trim(), which would silently strip them
        String low = b.toLowerCase(java.util.Locale.ROOT);
        for (String d : deny) {
            String x = d.trim().toLowerCase(java.util.Locale.ROOT);
            if (!x.isEmpty() && low.contains(x)) return "client '" + b + "' is not allowed";
        }
        return null;
    }
}
