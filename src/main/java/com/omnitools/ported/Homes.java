package com.omnitools.ported;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/** Per-player homes. The limit comes from Settings.smpMaxHomes. */
final class Homes {
    static final String DEFAULT = "home";

    private Homes() {}

    static Map<String, SmpData.Pos> nullToEmpty(UUID id) { return SmpData.homes.computeIfAbsent(id, k -> new TreeMap<>()); }

    /** Saves (or overwrites) a home. Returns an error text or null. */
    static String set(UUID id, String name, SmpData.Pos pos) { return set(id, name, pos, Settings.smpMaxHomes); }

    /** limit = how many homes this player may have (SmpCmd passes the rank-based number). */
    static String set(UUID id, String name, SmpData.Pos pos, int limit) {
        if (!SmpData.validName(name)) return "Home names may only use a-z 0-9 _ - (max 16).";
        Map<String, SmpData.Pos> m = nullToEmpty(id);
        if (!m.containsKey(name) && m.size() >= limit) {
            return "You can only have " + limit + " home(s). Delete one first.";
        }
        m.put(name, pos);
        SmpData.save();
        Audit.log("home_set", id, null, null);
        return null;
    }

    static SmpData.Pos getValue(UUID id, String name) { return nullToEmpty(id).getValue(name); }

    static boolean delete(UUID id, String name) {
        boolean r = nullToEmpty(id).remove(name) != null;
        if (r) SmpData.save();
        return r;
    }

    static List<String> names(UUID id) { return new ArrayList<>(nullToEmpty(id).keySet()); }
}
