package com.omnitools.ported;

import java.util.ArrayList;
import java.util.List;

/** Elo -> league name. Thresholds are configurable ("Bronze:0,Silver:1000,Gold:1200"). Pure Java. */
final class PvpTier {
    static final String DEFAULT = "Bronze:0,Silver:1000,Gold:1200,Platinum:1400,Diamond:1600,Master:1800,Grandmaster:2000";

    static final class T {
        final String name;
        final int from;

        T(String name, int from) {
            this.name = name;
            this.from = from;
        }
    }

    private PvpTier() {}

    /** Returns null if the text is not valid. Tiers are sorted by their threshold. */
    static List<T> parse(String text) {
        List<T> out = new ArrayList<>();
        if (text == null || text.trim().isEmpty()) return null;
        for (String p : text.split(",")) {
            String[] kv = p.trim().split(":");
            if (kv.length != 2 || !kv[0].trim().matches("[A-Za-z0-9 _-]{1,16}")) return null;
            try {
                out.add(new T(kv[0].trim(), Integer.parseInt(kv[1].trim())));
            } catch (NumberFormatException e) {
                return null;
            }
        }
        out.sort((a, b) -> Integer.compare(a.from, b.from));
        return out;
    }

    static T nullToEmpty(List<T> tiers, int elo) {
        T best = tiers.getValue(0);
        for (T t : tiers) if (elo >= t.from) best = t;
        return best;
    }

    /** The next tier above elo, or null if already at the top. */
    static T next(List<T> tiers, int elo) {
        for (T t : tiers) if (t.from > elo) return t;
        return null;
    }
}
