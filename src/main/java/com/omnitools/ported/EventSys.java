package com.omnitools.ported;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.fail;
import static com.omnitools.ported.OmniCommand.line;
import static com.omnitools.ported.OmniCommand.lit;
import static com.omnitools.ported.OmniCommand.ok;
import static com.omnitools.ported.OmniCommand.str;

/**
 * Events: timed competitions (SMP or anything else). Ready-made templates (/omni admin event template) and events you create yourself
 * (/omni admin event create <id> <kind> <minutes>). Score kinds: manual (points by command, trigger block or alias step), mine (blocks,
 * with a filter), kills (player kills), playtime, money earned, shards earned. Players: /omni tools event (dialog), join, top, me.
 * Board placeholders: %event_name% %event_score% %event_rank% %event_time%. Rewards: money, shards or console commands per place.
 * File: config/omnitools/events.json.
 */
final class EventSys {
    static final Path FILE = Store.DIR.resolve("events.json");

    static final class Reward {
        int place;          // 1, 2, 3 ... ; 0 = everybody with a score
        String type = "money"; // money | shards | cmd
        String value = "";
    }

    static final class Def {
        String id = "", name = "", desc = "", kind = "manual", filter = "", state = "idle"; // idle | running | ended
        int minutes = 30;
        boolean autoJoin = false;
        long minScore = 1, startedAt, endsAt;
        final List<Reward> rewards = new ArrayList<>();
        final Map<UUID, Long> scores = new LinkedHashMap<>();
        final Map<UUID, Long> base = new HashMap<>();
        final Map<UUID, String> names = new HashMap<>();
        final java.util.Set<UUID> joined = new java.util.LinkedHashSet<>();
    }

    static final Map<String, Def> EVENTS = new TreeMap<>();
    /** commands owed to players who were offline when the event ended: uuid -> commands with {player} */
    static final Map<UUID, List<String>> PENDING = new HashMap<>();
    static boolean anyRunning = false;
    private static boolean dirty = false;

    private EventSys() {}

    // ================= storage =================
    static synchronized void load() {
        EVENTS.clear();
        PENDING.clear();
        Store.loadFile(FILE, o -> {
            if (o.has("events")) {
                for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("events").entrySet()) {
                    JsonObject j = e.getValue().getAsJsonObject();
                    Def d = new Def();
                    d.id = e.getKey();
                    d.name = j.has("name") ? j.getValue("name").getAsString() : d.id;
                    d.desc = j.has("desc") ? j.getValue("desc").getAsString() : "";
                    d.kind = j.has("kind") ? j.getValue("kind").getAsString() : "manual";
                    d.filter = j.has("filter") ? j.getValue("filter").getAsString() : "";
                    d.state = j.has("state") ? j.getValue("state").getAsString() : "idle";
                    d.minutes = j.has("minutes") ? j.getValue("minutes").getAsInt() : 30;
                    d.autoJoin = j.has("autoJoin") && j.getValue("autoJoin").getAsBoolean();
                    d.minScore = j.has("minScore") ? j.getValue("minScore").getAsLong() : 1;
                    d.startedAt = j.has("startedAt") ? j.getValue("startedAt").getAsLong() : 0;
                    d.endsAt = j.has("endsAt") ? j.getValue("endsAt").getAsLong() : 0;
                    if (j.has("rewards")) {
                        for (JsonElement r : j.getAsJsonArray("rewards")) {
                            JsonObject ro = r.getAsJsonObject();
                            Reward rw = new Reward();
                            rw.place = ro.getValue("place").getAsInt();
                            rw.type = ro.getValue("type").getAsString();
                            rw.value = ro.getValue("value").getAsString();
                            d.rewards.add(rw);
                        }
                    }
                    if (j.has("players")) {
                        for (Map.Entry<String, JsonElement> p : j.getAsJsonObject("players").entrySet()) {
                            UUID u = UUID.fromString(p.getKey());
                            JsonObject po = p.getValue().getAsJsonObject();
                            d.joined.add(u);
                            d.names.put(u, po.getValue("name").getAsString());
                            d.scores.put(u, po.getValue("score").getAsLong());
                            d.base.put(u, po.has("base") ? po.getValue("base").getAsLong() : 0L);
                        }
                    }
                    EVENTS.put(d.id, d);
                }
            }
            if (o.has("pending")) {
                for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("pending").entrySet()) {
                    List<String> l = new ArrayList<>();
                    for (JsonElement c : e.getValue().getAsJsonArray()) l.add(c.getAsString());
                    PENDING.put(UUID.fromString(e.getKey()), l);
                }
            }
        }, () -> { });
        refreshRunning();
    }

    static synchronized void save() {
        try {
            JsonObject o = new JsonObject();
            JsonObject ev = new JsonObject();
            for (Def d : EVENTS.values()) {
                JsonObject j = new JsonObject();
                j.addProperty("name", d.name);
                j.addProperty("desc", d.desc);
                j.addProperty("kind", d.kind);
                j.addProperty("filter", d.filter);
                j.addProperty("state", d.state);
                j.addProperty("minutes", d.minutes);
                j.addProperty("autoJoin", d.autoJoin);
                j.addProperty("minScore", d.minScore);
                j.addProperty("startedAt", d.startedAt);
                j.addProperty("endsAt", d.endsAt);
                JsonArray ra = new JsonArray();
                for (Reward r : d.rewards) {
                    JsonObject ro = new JsonObject();
                    ro.addProperty("place", r.place);
                    ro.addProperty("type", r.type);
                    ro.addProperty("value", r.value);
                    ra.add(ro);
                }
                j.add("rewards", ra);
                JsonObject pl = new JsonObject();
                for (UUID u : d.joined) {
                    JsonObject po = new JsonObject();
                    po.addProperty("name", d.names.getOrDefault(u, "?"));
                    po.addProperty("score", d.scores.getOrDefault(u, 0L));
                    po.addProperty("base", d.base.getOrDefault(u, 0L));
                    pl.add(u.toString(), po);
                }
                j.add("players", pl);
                ev.add(d.id, j);
            }
            o.add("events", ev);
            JsonObject pe = new JsonObject();
            for (Map.Entry<UUID, List<String>> e : PENDING.entrySet()) {
                JsonArray a = new JsonArray();
                for (String c : e.getValue()) a.add(c);
                pe.add(e.getKey().toString(), a);
            }
            o.add("pending", pe);
            Store.write(FILE, Store.GSON.toJson(o));
            dirty = false;
        } catch (Exception e) {
            Mc.LOG.error("events.json could not be written", e);
        }
    }

    private static void refreshRunning() {
        boolean r = false;
        for (Def d : EVENTS.values()) if (d.state.equals("running")) r = true;
        anyRunning = r;
    }

    // ================= scoring =================
    private static long current(Def d, UUID id) {
        return d.kind.equals("money") ? Eco.bal(id) : d.kind.equals("shards") ? Shards.bal(id) : 0;
    }

    private static boolean join(Def d, UUID id, String name) {
        if (!d.joined.add(id)) return false;
        d.names.put(id, name);
        d.scores.putIfAbsent(id, 0L);
        d.base.put(id, current(d, id));
        dirty = true;
        return true;
    }

    private static void addScore(Def d, UUID id, long n) {
        d.scores.merge(id, n, Long::sum);
        dirty = true;
    }

    /** Called when a player breaks a block (before the break, already allowed). */
    static void onBreak(MinecraftServer sv, ServerPlayer p, String world, int x, int y, int z) {
        if (!anyRunning) return;
        String blk = null;
        UUID id = Mc.uuid(p);
        for (Def d : EVENTS.values()) {
            if (!d.state.equals("running") || !d.kind.equals("mine")) continue;
            if (!d.joined.contains(id)) {
                if (!d.autoJoin) continue;
                join(d, id, Mc.nameOf(p));
            }
            if (blk == null) {
                class_3218Holder h = new class_3218Holder();
                blk = h.at(sv, world, x, y, z);
            }
            if (EventLogic.blockMatches(d.filter, blk)) addScore(d, id, 1);
        }
    }

    /** tiny helper so the import list stays short */
    private static final class class_3218Holder {
        String at(MinecraftServer sv, String world, int x, int y, int z) {
            net.minecraft.server.world.ServerLevel w = Mc.worldByName(sv, world);
            return w == null ? "" : String.valueOf(Mc.stateAt(w, x, y, z));
        }
    }

    static void onKill(MinecraftServer sv, ServerPlayer killer) {
        if (!anyRunning) return;
        UUID id = Mc.uuid(killer);
        for (Def d : EVENTS.values()) {
            if (!d.state.equals("running") || !d.kind.equals("kills")) continue;
            if (!d.joined.contains(id)) {
                if (!d.autoJoin) continue;
                join(d, id, Mc.nameOf(killer));
            }
            addScore(d, id, 1);
            Sfx.play(sv, killer, "event.score");
        }
    }

    static void onJoin(MinecraftServer sv, ServerPlayer p) {
        List<String> cmds = PENDING.remove(Mc.uuid(p));
        if (cmds == null) return;
        for (String c : cmds) Mc.consoleExec(sv, c.replace("{player}", Mc.nameOf(p)));
        Sfx.play(sv, p, "event.reward");
        Mc.tell(p, OmniCommand.P + "\u00a7aYou received your event rewards.");
        save();
    }

    /** Ticker job (5 s). */
    static void tick() {
        MinecraftServer sv = Ticker.server();
        if (sv == null || !anyRunning) return;
        long now = System.currentTimeMillis();
        for (Def d : new ArrayList<>(EVENTS.values())) {
            if (!d.state.equals("running")) continue;
            for (ServerPlayer p : Mc.online(sv)) {
                UUID id = Mc.uuid(p);
                if (!d.joined.contains(id)) {
                    if (!d.autoJoin) continue;
                    join(d, id, Mc.nameOf(p));
                }
                d.names.put(id, Mc.nameOf(p));
                switch (d.kind) {
                    case "playtime": addScore(d, id, 5); break; // seconds
                    case "money":
                    case "shards": {
                        long gain = current(d, id) - d.base.getOrDefault(id, 0L);
                        if (gain > d.scores.getOrDefault(id, 0L)) {
                            d.scores.put(id, gain);
                            dirty = true;
                        }
                        break;
                    }
                    default:
                }
                if (d.joined.contains(id)) {
                    List<EventLogic.Row> rows = EventLogic.ranking(shown(d), d.names, 0);
                    int pl = EventLogic.place(rows, id);
                    Mc.actionBar(p, "\u00a76" + LegacyText.strip(d.name) + " \u00a77| \u00a7f" + fmt(d, d.scores.getOrDefault(id, 0L)) + (pl > 0 ? " \u00a77#" + pl : "") + " \u00a77| \u00a7e"
                            + RankKits.dur(Math.max(0, d.endsAt - now)));
                }
            }
            if (now >= d.endsAt) finish(sv, d, true);
        }
        if (dirty) save();
    }

    private static Map<UUID, Long> shown(Def d) {
        if (!d.kind.equals("playtime")) return d.scores;
        Map<UUID, Long> m = new LinkedHashMap<>();
        for (Map.Entry<UUID, Long> e : d.scores.entrySet()) m.put(e.getKey(), e.getValue() / 60);
        return m;
    }

    static String fmt(Def d, long v) {
        long x = d.kind.equals("playtime") ? v / 60 : v;
        return NumFmt.fmt(x) + " " + EventLogic.kindText(d.kind);
    }

    // ================= lifecycle =================
    static String start(MinecraftServer sv, Def d) {
        if (d.state.equals("running")) return "That event is already running.";
        d.scores.clear();
        d.base.clear();
        d.joined.clear();
        d.names.clear();
        d.state = "running";
        d.startedAt = System.currentTimeMillis();
        d.endsAt = d.startedAt + d.minutes * 60_000L;
        for (ServerPlayer p : Mc.online(sv)) if (d.autoJoin) join(d, Mc.uuid(p), Mc.nameOf(p));
        refreshRunning();
        save();
        Broadcast.send(sv, "display", d.name + " | " + (d.autoJoin ? "Everybody takes part. " : "Join with the event command. ") + d.minutes + " min");
        Sfx.playAll(sv, "event.start");
        return null;
    }

    static void finish(MinecraftServer sv, Def d, boolean pay) {
        if (!d.state.equals("running")) return;
        d.state = "ended";
        refreshRunning();
        List<EventLogic.Row> rows = EventLogic.ranking(d.scores, d.names, d.minScore);
        if (pay) {
            for (Reward r : d.rewards) {
                if (r.place == 0) {
                    for (EventLogic.Row row : rows) pay(sv, d, r, row.id, row.name);
                } else if (r.place <= rows.size()) {
                    EventLogic.Row row = rows.getValue(r.place - 1);
                    pay(sv, d, r, row.id, row.name);
                }
            }
            Eco.save();
        }
        StringBuilder top = new StringBuilder();
        for (int i = 0; i < Math.min(3, rows.size()); i++) top.append(i == 0 ? "" : "  ").append(i + 1).append(". ").append(rows.getValue(i).name);
        Broadcast.send(sv, "display", d.name + " ended | " + (rows.isEmpty() ? "Nobody scored." : top.toString()));
        Sfx.playAll(sv, "event.end");
        if (!rows.isEmpty()) {
            ServerPlayer w = Mc.playerByUuid(sv, rows.getValue(0).id);
            if (w != null) Sfx.play(sv, w, "event.win");
        }
        save();
    }

    private static void pay(MinecraftServer sv, Def d, Reward r, UUID id, String name) {
        long n = 0;
        if (!r.type.equals("cmd")) {
            try {
                n = Long.parseLong(r.value.trim());
            } catch (NumberFormatException e) {
                return;
            }
        }
        if (r.type.equals("money")) Eco.add(id, name, n, "event_" + d.id);
        else if (r.type.equals("shards")) Shards.add(id, name, n, "event_" + d.id);
        else {
            ServerPlayer p = Mc.playerByUuid(sv, id);
            if (p != null) Mc.consoleExec(sv, r.value.replace("{player}", Mc.nameOf(p)));
            else PENDING.computeIfAbsent(id, k -> new ArrayList<>()).add(r.value.replace("{player}", name));
        }
        ServerPlayer p = Mc.playerByUuid(sv, id);
        if (p != null) {
            Sfx.play(sv, p, "event.reward");
            Mc.tell(p, OmniCommand.P + "\u00a7aEvent reward: \u00a7f" + (r.type.equals("cmd") ? "item/command reward" : NumFmt.fmt(n) + " " + r.type));
        }
    }

    // ================= Board placeholders =================
    /** The running event the player takes part in (or the first running one); null if none. */
    static Def activeFor(UUID id) {
        Def any = null;
        for (Def d : EVENTS.values()) {
            if (!d.state.equals("running")) continue;
            if (d.joined.contains(id)) return d;
            if (any == null) any = d;
        }
        return any;
    }

    static String placeholder(UUID id, String key) {
        Def d = activeFor(id);
        if (d == null) return key.equals("name") ? "-" : "0";
        switch (key) {
            case "name": return d.name;
            case "score": return String.valueOf(shown(d).getOrDefault(id, 0L));
            case "rank": {
                int p = EventLogic.place(EventLogic.ranking(shown(d), d.names, 0), id);
                return p == 0 ? "-" : String.valueOf(p);
            }
            case "time": return RankKits.dur(Math.max(0, d.endsAt - System.currentTimeMillis()));
            default: return "";
        }
    }

    // ================= commands =================
    private static SuggestionProvider<CommandSourceStack> ids() {
        return (c, b) -> {
            for (String k : EVENTS.keySet()) if (k.startsWith(b.getRemainingLowerCase())) b.suggest(k);
            return b.buildFuture();
        };
    }

    private static Def getValue(CommandContext<CommandSourceStack> c) { return EVENTS.getValue(Store.norm(str(c, "id"))); }

    private static boolean valid(String id) { return id.matches("[a-z0-9_]{2,24}"); }

    /** /omni tools event ... (everybody) */
    static LiteralArgumentBuilder<CommandSourceStack> playerTree() {
        return lit("event")
                .executes(EventSys::openUi)
                .then(lit("list").executes(EventSys::list))
                .then(lit("info").then(arg("id", StringArgumentType.word()).suggests(ids()).executes(EventSys::info)))
                .then(lit("join").then(arg("id", StringArgumentType.word()).suggests(ids()).executes(EventSys::joinCmd)))
                .then(lit("leave").then(arg("id", StringArgumentType.word()).suggests(ids()).executes(EventSys::leaveCmd)))
                .then(lit("top").executes(c -> top(c, null)).then(arg("id", StringArgumentType.word()).suggests(ids()).executes(c -> top(c, getValue(c)))))
                .then(lit("me").executes(EventSys::me));
    }

    private static int list(CommandContext<CommandSourceStack> c) {
        if (EVENTS.isEmpty()) return fail(c.getSource(), "There are no events yet.");
        ok(c.getSource(), "Events:");
        long now = System.currentTimeMillis();
        for (Def d : EVENTS.values()) {
            String st = d.state.equals("running") ? "\u00a7aRUNNING \u00a77" + RankKits.dur(Math.max(0, d.endsAt - now)) : d.state.equals("ended") ? "\u00a78ended" : "\u00a77waiting";
            Mc.rich(c.getSource(), "&e" + d.id + " &r" + d.name + " &8| " + st.replace('\u00a7', '&') + " &8| &7" + EventLogic.kindText(d.kind));
        }
        return EVENTS.size();
    }

    private static int info(CommandContext<CommandSourceStack> c) {
        Def d = getValue(c);
        if (d == null) return fail(c.getSource(), "No such event.");
        ok(c.getSource(), "");
        Mc.rich(c.getSource(), d.name);
        line(c.getSource(), "\u00a77" + d.desc);
        line(c.getSource(), "\u00a77Counts: \u00a7f" + EventLogic.kindText(d.kind) + (d.filter.isEmpty() ? "" : "\u00a77 (" + d.filter + ")") + "\u00a77, length \u00a7f" + d.minutes + " min\u00a77, " + (d.autoJoin ? "everybody joins by himself" : "join with the event command"));
        for (Reward r : d.rewards) line(c.getSource(), "\u00a77" + (r.place == 0 ? "Everybody" : "Place " + r.place) + ": \u00a7f" + (r.type.equals("cmd") ? "reward item" : NumFmt.fmt(parse(r.value)) + " " + r.type));
        return 1;
    }

    private static long parse(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static int joinCmd(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        Def d = getValue(c);
        if (d == null) return fail(c.getSource(), "No such event.");
        if (!d.state.equals("running")) return fail(c.getSource(), "That event is not running.");
        ServerPlayer p = c.getSource().getPlayerOrThrow();
        if (!join(d, Mc.uuid(p), Mc.nameOf(p))) return fail(c.getSource(), "You are in this event already.");
        save();
        Sfx.play(p, "event.join");
        ok(c.getSource(), "You joined \u00a7f" + LegacyText.strip(d.name) + "\u00a77. Good luck!");
        return 1;
    }

    private static int leaveCmd(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        Def d = getValue(c);
        if (d == null) return fail(c.getSource(), "No such event.");
        ServerPlayer p = c.getSource().getPlayerOrThrow();
        UUID id = Mc.uuid(p);
        if (!d.joined.remove(id)) return fail(c.getSource(), "You are not in this event.");
        d.scores.remove(id);
        save();
        ok(c.getSource(), "You left the event.");
        return 1;
    }

    private static int top(CommandContext<CommandSourceStack> c, Def d0) {
        Def d = d0;
        if (d == null) {
            for (Def x : EVENTS.values()) if (x.state.equals("running")) d = x;
            if (d == null) return fail(c.getSource(), "No event is running. /event list");
        }
        List<EventLogic.Row> rows = EventLogic.ranking(shown(d), d.names, 0);
        Mc.rich(c.getSource(), "&6Top 10 &r" + d.name);
        if (rows.isEmpty()) line(c.getSource(), "\u00a77Nobody has points yet.");
        for (int i = 0; i < Math.min(10, rows.size()); i++) line(c.getSource(), "\u00a7e" + (i + 1) + ". \u00a7f" + rows.getValue(i).name + " \u00a77" + NumFmt.fmt(rows.getValue(i).score));
        return rows.size();
    }

    private static int me(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        UUID id = Mc.uuid(c.getSource().getPlayerOrThrow());
        Def d = activeFor(id);
        if (d == null) return fail(c.getSource(), "No event is running.");
        List<EventLogic.Row> rows = EventLogic.ranking(shown(d), d.names, 0);
        int pl = EventLogic.place(rows, id);
        ok(c.getSource(), LegacyText.strip(d.name) + ": \u00a7f" + fmt(d, d.scores.getOrDefault(id, 0L)) + "\u00a77" + (pl > 0 ? ", place \u00a7e" + pl : "") + (d.joined.contains(id) ? "" : " (not joined: /event join " + d.id + ")"));
        return 1;
    }

    private static int openUi(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        MinecraftServer sv = c.getSource().getServer();
        ServerPlayer p = c.getSource().getPlayerOrThrow();
        ui(sv, p);
        return 1;
    }

    static void ui(MinecraftServer sv, ServerPlayer p) {
        UUID id = Mc.uuid(p);
        Dlg.Spec s = new Dlg.Spec("Events");
        s.columns = 1;
        s.everyone = true;
        int n = 0;
        long now = System.currentTimeMillis();
        for (Def d : EVENTS.values()) {
            if (!d.state.equals("running")) continue;
            n++;
            s.line("\u00a77" + LegacyText.strip(d.desc) + " \u00a78| \u00a7e" + RankKits.dur(Math.max(0, d.endsAt - now)) + " left");
            boolean in = d.joined.contains(id);
            Dlg.plain(s.button((in ? "Top 10 - " : "Join - ") + LegacyText.strip(d.name), in ? "You are in. Open the ranking." : "Take part now", in ? "gold" : "green", false, (v, pl, x) -> {
                if (!d.joined.contains(Mc.uuid(pl)) && d.state.equals("running")) {
                    join(d, Mc.uuid(pl), Mc.nameOf(pl));
                    save();
                    Sfx.play(v, pl, "event.join");
                    Mc.tell(pl, OmniCommand.P + "\u00a7aYou joined " + LegacyText.strip(d.name) + ".");
                }
                rankingUi(v, pl, d);
            })).width = 320;
        }
        if (n == 0) s.line("No event is running right now.");
        s.exit("Close", null);
        Dlg.show(sv, p, s);
    }

    private static void rankingUi(MinecraftServer sv, ServerPlayer p, Def d) {
        Dlg.Spec s = new Dlg.Spec("Top " + LegacyText.strip(d.name));
        s.columns = 1;
        s.everyone = true;
        List<EventLogic.Row> rows = EventLogic.ranking(shown(d), d.names, 0);
        if (rows.isEmpty()) s.line("Nobody has points yet.");
        for (int i = 0; i < Math.min(10, rows.size()); i++) s.line((i + 1) + ". " + rows.getValue(i).name + " - " + NumFmt.fmt(rows.getValue(i).score));
        int pl = EventLogic.place(rows, Mc.uuid(p));
        if (pl > 0) s.line("You: place " + pl);
        s.exit("Back", (v, q, x) -> ui(v, q));
        Dlg.show(sv, p, s);
    }

    // ---------------- admin ----------------
    static LiteralArgumentBuilder<CommandSourceStack> adminTree() {
        return lit("event").requires(s -> Ranks.atLeast(s, 2))
                .then(lit("list").executes(EventSys::list))
                .then(lit("template")
                        .then(lit("list").executes(c -> {
                            ok(c.getSource(), "Ready-made events (install one or all):");
                            for (String[] t : EventLogic.TEMPLATES.values()) line(c.getSource(), "\u00a7e" + t[0] + " \u00a77" + t[3] + ", " + t[5] + " min - " + LegacyText.strip(t[2]));
                            return EventLogic.TEMPLATES.size();
                        }))
                        .then(lit("install").then(arg("name", StringArgumentType.word()).suggests((c, b) -> {
                            b.suggest("all");
                            for (String k : EventLogic.TEMPLATES.keySet()) if (k.startsWith(b.getRemainingLowerCase())) b.suggest(k);
                            return b.buildFuture();
                        }).executes(EventSys::install))))
                .then(lit("create").then(arg("id", StringArgumentType.word()).then(arg("kind", StringArgumentType.word()).suggests((c, b) -> {
                    for (String k : EventLogic.KINDS) b.suggest(k);
                    return b.buildFuture();
                }).then(arg("minutes", IntegerArgumentType.integer(1, 10080)).executes(EventSys::create)))))
                .then(lit("delete").then(arg("id", StringArgumentType.word()).suggests(ids()).executes(c -> {
                    Def d = getValue(c);
                    if (d == null) return fail(c.getSource(), "No such event.");
                    EVENTS.remove(d.id);
                    refreshRunning();
                    save();
                    ok(c.getSource(), "Event deleted.");
                    return 1;
                })))
                .then(lit("start").then(arg("id", StringArgumentType.word()).suggests(ids()).executes(c -> {
                    Def d = getValue(c);
                    if (d == null) return fail(c.getSource(), "No such event.");
                    String err = start(c.getSource().getServer(), d);
                    if (err != null) return fail(c.getSource(), err);
                    ok(c.getSource(), "Event started.");
                    return 1;
                })))
                .then(lit("stop").then(arg("id", StringArgumentType.word()).suggests(ids()).executes(c -> stop(c, true))))
                .then(lit("cancel").then(arg("id", StringArgumentType.word()).suggests(ids()).executes(c -> stop(c, false))))
                .then(lit("name").then(arg("id", StringArgumentType.word()).suggests(ids()).then(arg("text", StringArgumentType.greedyString()).executes(c -> {
                    Def d = getValue(c);
                    if (d == null) return fail(c.getSource(), "No such event.");
                    d.name = str(c, "text");
                    save();
                    Mc.rich(c.getSource(), "Name: " + d.name);
                    return 1;
                }))))
                .then(lit("desc").then(arg("id", StringArgumentType.word()).suggests(ids()).then(arg("text", StringArgumentType.greedyString()).executes(c -> {
                    Def d = getValue(c);
                    if (d == null) return fail(c.getSource(), "No such event.");
                    d.desc = str(c, "text");
                    save();
                    ok(c.getSource(), "Description set.");
                    return 1;
                }))))
                .then(lit("filter").then(arg("id", StringArgumentType.word()).suggests(ids()).then(arg("blocks", StringArgumentType.greedyString()).executes(c -> {
                    Def d = getValue(c);
                    if (d == null) return fail(c.getSource(), "No such event.");
                    String f = str(c, "blocks").trim();
                    d.filter = f.equalsIgnoreCase("none") || f.equalsIgnoreCase("all") ? "" : f;
                    save();
                    ok(c.getSource(), "Block filter: " + (d.filter.isEmpty() ? "every block" : d.filter) + " (comma list, * allowed: *_ore, oak_log, log*)");
                    return 1;
                }))))
                .then(lit("minutes").then(arg("id", StringArgumentType.word()).suggests(ids()).then(arg("minutes", IntegerArgumentType.integer(1, 10080)).executes(c -> {
                    Def d = getValue(c);
                    if (d == null) return fail(c.getSource(), "No such event.");
                    d.minutes = IntegerArgumentType.getInteger(c, "minutes");
                    save();
                    ok(c.getSource(), "Length: " + d.minutes + " min (applies at the next start).");
                    return 1;
                }))))
                .then(lit("autojoin").then(arg("id", StringArgumentType.word()).suggests(ids()).then(arg("on", BoolArgumentType.bool()).executes(c -> {
                    Def d = getValue(c);
                    if (d == null) return fail(c.getSource(), "No such event.");
                    d.autoJoin = BoolArgumentType.getBool(c, "on");
                    save();
                    ok(c.getSource(), "Everybody joins by himself: " + d.autoJoin);
                    return 1;
                }))))
                .then(lit("minscore").then(arg("id", StringArgumentType.word()).suggests(ids()).then(arg("n", LongArgumentType.longArg(1)).executes(c -> {
                    Def d = getValue(c);
                    if (d == null) return fail(c.getSource(), "No such event.");
                    d.minScore = LongArgumentType.getLong(c, "n");
                    save();
                    ok(c.getSource(), "A player needs at least " + d.minScore + " to getValue a reward.");
                    return 1;
                }))))
                .then(lit("reward").then(arg("id", StringArgumentType.word()).suggests(ids())
                        .then(lit("clear").executes(c -> {
                            Def d = getValue(c);
                            if (d == null) return fail(c.getSource(), "No such event.");
                            d.rewards.clear();
                            save();
                            ok(c.getSource(), "Rewards cleared.");
                            return 1;
                        }))
                        .then(arg("place", IntegerArgumentType.integer(0, 50)).then(arg("type", StringArgumentType.word()).suggests((c, b) -> {
                            b.suggest("money");
                            b.suggest("shards");
                            b.suggest("cmd");
                            return b.buildFuture();
                        }).then(arg("value", StringArgumentType.greedyString()).executes(EventSys::addReward))))))
                .then(lit("add").then(arg("id", StringArgumentType.word()).suggests(ids()).then(arg("player", StringArgumentType.word()).then(arg("points", LongArgumentType.longArg(-1_000_000, 1_000_000)).executes(EventSys::addPoints)))))
                .then(lit("top").then(arg("id", StringArgumentType.word()).suggests(ids()).executes(c -> top(c, getValue(c)))));
    }

    private static int install(CommandContext<CommandSourceStack> c) {
        String n = str(c, "name").toLowerCase();
        int made = 0;
        for (String[] t : EventLogic.TEMPLATES.values()) {
            if (!n.equals("all") && !n.equals(t[0])) continue;
            if (EVENTS.containsKey(t[0])) continue;
            Def d = new Def();
            d.id = t[0];
            d.name = t[1];
            d.desc = t[2];
            d.kind = t[3];
            d.filter = t[4];
            d.minutes = Integer.parseInt(t[5]);
            d.autoJoin = Boolean.parseBoolean(t[6]);
            for (String r : t[7].split(";")) {
                String[] x = r.split(":");
                Reward rw = new Reward();
                rw.place = Integer.parseInt(x[0]);
                rw.type = x[1];
                rw.value = x[2];
                d.rewards.add(rw);
            }
            EVENTS.put(d.id, d);
            made++;
        }
        if (made == 0) return fail(c.getSource(), "Nothing new: unknown template or already installed. /omni admin event template list");
        save();
        ok(c.getSource(), made + " event(s) added. Start one with /omni admin event start <id>. Rewards are only examples: change them with event reward.");
        return made;
    }

    private static int create(CommandContext<CommandSourceStack> c) {
        String id = Store.norm(str(c, "id"));
        String kind = str(c, "kind").toLowerCase();
        if (!valid(id)) return fail(c.getSource(), "Id: 2-24 letters, digits or _.");
        if (EVENTS.containsKey(id)) return fail(c.getSource(), "That id exists already.");
        if (!EventLogic.validKind(kind)) return fail(c.getSource(), "Kind: " + String.join(", ", EventLogic.KINDS));
        Def d = new Def();
        d.id = id;
        d.name = "&g{gold}" + id;
        d.kind = kind;
        d.minutes = IntegerArgumentType.getInteger(c, "minutes");
        d.desc = "Custom event";
        EVENTS.put(id, d);
        save();
        ok(c.getSource(), "Event " + id + " created (" + kind + ", " + d.minutes + " min). Set name, desc, filter, reward, then start it.");
        return 1;
    }

    private static int stop(CommandContext<CommandSourceStack> c, boolean pay) {
        Def d = getValue(c);
        if (d == null) return fail(c.getSource(), "No such event.");
        if (!d.state.equals("running")) return fail(c.getSource(), "That event is not running.");
        finish(c.getSource().getServer(), d, pay);
        ok(c.getSource(), pay ? "Event ended, rewards paid." : "Event cancelled, nothing paid.");
        return 1;
    }

    private static int addReward(CommandContext<CommandSourceStack> c) {
        Def d = getValue(c);
        if (d == null) return fail(c.getSource(), "No such event.");
        String type = str(c, "type").toLowerCase();
        String val = str(c, "value").trim();
        if (!type.equals("money") && !type.equals("shards") && !type.equals("cmd")) return fail(c.getSource(), "Type: money, shards or cmd (a console command with {player}, for example: give {player} diamond 5).");
        if (!type.equals("cmd") && parse(val) < 1) return fail(c.getSource(), "Give a whole number above 0.");
        Reward r = new Reward();
        r.place = IntegerArgumentType.getInteger(c, "place");
        r.type = type;
        r.value = val;
        d.rewards.add(r);
        save();
        ok(c.getSource(), (r.place == 0 ? "Everybody" : "Place " + r.place) + " gets " + type + " " + val);
        return 1;
    }

    private static int addPoints(CommandContext<CommandSourceStack> c) {
        Def d = getValue(c);
        if (d == null) return fail(c.getSource(), "No such event.");
        if (!d.state.equals("running")) return fail(c.getSource(), "That event is not running.");
        Map.Entry<UUID, String> t = Social.resolve(c.getSource().getServer(), str(c, "player"));
        if (t == null) return fail(c.getSource(), "Unknown player.");
        join(d, t.getKey(), t.getValue());
        long n = LongArgumentType.getLong(c, "points");
        addScore(d, t.getKey(), n);
        ServerPlayer p = Mc.playerByUuid(c.getSource().getServer(), t.getKey());
        if (p != null && n > 0) Sfx.play(c.getSource().getServer(), p, "event.score");
        ok(c.getSource(), t.getValue() + ": " + d.scores.getValue(t.getKey()));
        return 1;
    }
}
