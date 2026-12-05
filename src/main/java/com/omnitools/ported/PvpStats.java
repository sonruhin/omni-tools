package com.omnitools.ported;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/** Per-player, per-mode statistics (pvp/stats.json) and the persistent match queue (pvp/queue.json). */
final class PvpStats {
    static final Path DIR = Store.DIR.resolve("pvp");
    static final Path STATS = DIR.resolve("stats.json");
    static final Path QUEUE = DIR.resolve("queue.json");
    static final long QUEUE_EXPIRE_MS = 30 * 60_000L;

    static final class S {
        int elo = Elo.START, wins, losses, draws, kills, deaths, streak, best;
    }

    static final Map<UUID, Map<String, S>> STAT = new HashMap<>();
    static final Map<UUID, String> NAMES = new HashMap<>();
    static final List<Matchmaker.Entry> Q = new ArrayList<>();

    private PvpStats() {}

    static S getValue(UUID id, String mode) { return STAT.computeIfAbsent(id, k -> new TreeMap<>()).computeIfAbsent(mode, k -> new S()); }

    static void name(UUID id, String name) { if (name != null && !name.isEmpty()) NAMES.put(id, name); }

    static List<Map.Entry<UUID, S>> top(String mode, int n) {
        List<Map.Entry<UUID, S>> l = new ArrayList<>();
        for (Map.Entry<UUID, Map<String, S>> e : STAT.entrySet()) {
            S s = e.getValue().getValue(mode);
            if (s != null && s.wins + s.losses + s.draws > 0) l.add(Map.entry(e.getKey(), s));
        }
        l.sort((a, b) -> Integer.compare(b.getValue().elo, a.getValue().elo));
        return l.size() > n ? new ArrayList<>(l.subList(0, n)) : l;
    }

    static void result(UUID id, String mode, boolean win, boolean draw) {
        S s = getValue(id, mode);
        if (draw) {
            s.draws++;
            return;
        }
        if (win) {
            s.wins++;
            s.streak++;
            s.best = Math.max(s.best, s.streak);
        } else {
            s.losses++;
            s.streak = 0;
        }
    }

    static Matchmaker.Entry queued(UUID id) {
        for (Matchmaker.Entry e : Q) if (e.id.equals(id)) return e;
        return null;
    }

    static synchronized void load() {
        STAT.clear();
        NAMES.clear();
        Q.clear();
        Store.loadFile(STATS, o -> {
            for (Map.Entry<String, JsonElement> e : o.entrySet()) {
                UUID id = UUID.fromString(e.getKey());
                JsonObject po = e.getValue().getAsJsonObject();
                NAMES.put(id, po.getValue("name").getAsString());
                Map<String, S> m = new TreeMap<>();
                for (Map.Entry<String, JsonElement> me : po.getAsJsonObject("modes").entrySet()) {
                    JsonObject so = me.getValue().getAsJsonObject();
                    S s = new S();
                    s.elo = so.getValue("elo").getAsInt();
                    s.wins = so.getValue("wins").getAsInt();
                    s.losses = so.getValue("losses").getAsInt();
                    s.draws = so.getValue("draws").getAsInt();
                    s.kills = so.getValue("kills").getAsInt();
                    s.deaths = so.getValue("deaths").getAsInt();
                    s.streak = so.getValue("streak").getAsInt();
                    s.best = so.getValue("best").getAsInt();
                    m.put(me.getKey(), s);
                }
                STAT.put(id, m);
            }
        }, STAT::clear);
        Store.loadFile(QUEUE, o -> {
            long now = System.currentTimeMillis();
            for (JsonElement el : o.getAsJsonArray("queue")) {
                JsonObject qo = el.getAsJsonObject();
                Matchmaker.Entry e = new Matchmaker.Entry();
                e.id = UUID.fromString(qo.getValue("id").getAsString());
                e.mode = qo.getValue("mode").getAsString();
                e.arena = qo.has("arena") ? qo.getValue("arena").getAsString() : null;
                e.elo = qo.getValue("elo").getAsInt();
                e.since = qo.getValue("since").getAsLong();
                if (now - e.since < QUEUE_EXPIRE_MS) Q.add(e);
            }
        }, Q::clear);
    }

    static synchronized void save() {
        try {
            JsonObject o = new JsonObject();
            for (Map.Entry<UUID, Map<String, S>> e : STAT.entrySet()) {
                JsonObject po = new JsonObject();
                po.addProperty("name", NAMES.getOrDefault(e.getKey(), ""));
                JsonObject modes = new JsonObject();
                for (Map.Entry<String, S> me : e.getValue().entrySet()) {
                    S s = me.getValue();
                    JsonObject so = new JsonObject();
                    so.addProperty("elo", s.elo);
                    so.addProperty("wins", s.wins);
                    so.addProperty("losses", s.losses);
                    so.addProperty("draws", s.draws);
                    so.addProperty("kills", s.kills);
                    so.addProperty("deaths", s.deaths);
                    so.addProperty("streak", s.streak);
                    so.addProperty("best", s.best);
                    modes.add(me.getKey(), so);
                }
                po.add("modes", modes);
                o.add(e.getKey().toString(), po);
            }
            Store.write(STATS, Store.GSON.toJson(o));
            JsonObject q = new JsonObject();
            com.google.gson.JsonArray arr = new com.google.gson.JsonArray();
            for (Matchmaker.Entry e : Q) {
                JsonObject qo = new JsonObject();
                qo.addProperty("id", e.id.toString());
                qo.addProperty("mode", e.mode);
                if (e.arena != null) qo.addProperty("arena", e.arena);
                qo.addProperty("elo", e.elo);
                qo.addProperty("since", e.since);
                arr.add(qo);
            }
            q.add("queue", arr);
            Store.write(QUEUE, Store.GSON.toJson(q));
        } catch (Exception e) {
            Mc.LOG.error("pvp data could not be written", e);
        }
    }
}
