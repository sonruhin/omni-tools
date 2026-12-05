package com.omnitools.ported;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Sorted player statistics for boards and leaderboard NPCs. No limit: sorted() returns every player. */
final class Stats {
    static final String[] TYPES = { "coins", "shards", "elo", "money" };

    static final class Row {
        final UUID id;
        final String name;
        final long value;

        Row(UUID id, String name, long value) {
            this.id = id;
            this.name = name == null || name.isEmpty() ? "?" : name;
            this.value = value;
        }
    }

    private Stats() {}

    static boolean valid(String stat) {
        for (String t : TYPES) if (t.equals(stat)) return true;
        return false;
    }

    static String label(String stat, String mode) {
        switch (stat) {
            case "coins": return Premium.coinName;
            case "shards": return "Shards";
            case "money": return "Money";
            default: return "ELO " + (mode.isEmpty() ? "duel" : mode);
        }
    }

    static String format(String stat, long v) {
        switch (stat) {
            case "coins": return Coins.text(v);
            case "shards": return Shards.text(v);
            case "money": return Settings.money(v);
            default: return NumFmt.fmt(v) + " ELO";
        }
    }

    /** Every player with a value above 0 (elo: every player who played that mode), best first. */
    static List<Row> sorted(String stat, String mode) {
        List<Row> l = new ArrayList<>();
        switch (stat) {
            case "coins":
                for (Map.Entry<UUID, Coins.Acc> e : Coins.ACC.entrySet()) if (e.getValue().bal > 0) l.add(new Row(e.getKey(), e.getValue().name, e.getValue().bal));
                break;
            case "shards":
                for (Map.Entry<UUID, Shards.Acc> e : Shards.ACC.entrySet()) if (e.getValue().bal > 0) l.add(new Row(e.getKey(), e.getValue().name, e.getValue().bal));
                break;
            case "money":
                for (Map.Entry<UUID, Eco.Account> e : Eco.accounts.entrySet()) if (e.getValue().bal > 0) l.add(new Row(e.getKey(), e.getValue().name, e.getValue().bal));
                break;
            default: {
                String m = mode.isEmpty() ? "duel" : mode;
                for (Map.Entry<UUID, Map<String, PvpStats.S>> e : PvpStats.STAT.entrySet()) {
                    PvpStats.S s = e.getValue().getValue(m);
                    if (s != null && s.wins + s.losses + s.draws > 0) l.add(new Row(e.getKey(), PvpStats.NAMES.getOrDefault(e.getKey(), ""), s.elo));
                }
            }
        }
        l.sort((a, b) -> {
            int c = Long.compare(b.value, a.value);
            return c != 0 ? c : a.name.compareToIgnoreCase(b.name); // equal values: stable order, no flicker
        });
        return l;
    }
}
