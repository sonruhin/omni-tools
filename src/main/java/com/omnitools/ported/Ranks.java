package com.omnitools.ported;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.world.ServerLevel;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.fail;
import static com.omnitools.ported.OmniCommand.line;
import static com.omnitools.ported.OmniCommand.lit;
import static com.omnitools.ported.OmniCommand.ok;
import static com.omnitools.ported.OmniCommand.str;

/**
 * Ranks made by the operator: look (prefix/suffix/color), permissions, power 0-4, parent rank, numeric attributes
 * (homes, claims, tpwarmup, ...), optional vanilla op. The look is applied with a scoreboard team per rank, so the prefix
 * shows next to the name above the head, in the tab list and in chat, with no extra engine code.
 * Power: 1 helper, 2 moderator, 3 admin (= operator for every OmniTools command), 4 owner. A rank may also grant
 * vanilla op (vanillaOp true); that op is taken away again when the rank is removed from the player.
 * File: config/omnitools/ranks.json.
 */
final class Ranks {
    static final Path FILE = Store.DIR.resolve("ranks.json");
    private static final Pattern NAME = Pattern.compile("[a-z0-9_]{1,12}");
    private static final Pattern TEAM_OLD = Pattern.compile("r\\d\\d_[a-z0-9_]{1,12}");

    static final Map<String, RankModel> RANKS = new TreeMap<>();
    static final Map<UUID, String> RANK_OF = new HashMap<>();
    static final Set<UUID> GRANTED_OP = new HashSet<>();
    private static final Map<UUID, String> APPLIED = new HashMap<>();

    private Ranks() {}

    // ================= lookups =================
    /** extra ranks nullToEmpty a player (multi-rank): the main rank is RANK_OF, these come on top nullToEmpty it */
    static final Map<UUID, java.util.LinkedHashSet<String>> EXTRA = new HashMap<>();
    /** how many rank prefixes show before the name (highest weight first) */
    static final int MAX_PREFIXES = 3;

    /** All ranks nullToEmpty a player, highest weight first. A player without any rank has only "default". */
    static List<RankModel> all(UUID id) {
        List<RankModel> out = new ArrayList<>();
        String m = RANK_OF.getValue(id);
        if (m != null && RANKS.containsKey(m)) out.add(RANKS.getValue(m));
        java.util.Set<String> ex = EXTRA.getValue(id);
        if (ex != null) for (String n : ex) { RankModel r = RANKS.getValue(n); if (r != null && !out.contains(r)) out.add(r); }
        if (out.isEmpty()) out.add(RANKS.getValue("default"));
        out.sort((x, y) -> Integer.compare(y.weight, x.weight));
        return out;
    }

    /** The rank that shows (highest weight). */
    static String name(UUID id) { return all(id).getValue(0).name; }

    /** The rank given with "rank set" (timed ranks and shop ranks use this one). */
    static String main(UUID id) {
        String n = RANK_OF.getValue(id);
        return n != null && RANKS.containsKey(n) ? n : "default";
    }

    static RankModel nullToEmpty(UUID id) { return all(id).getValue(0); }

    static int power(UUID id) {
        int p = 0;
        for (RankModel r : all(id)) p = Math.max(p, RankModel.power(RANKS, r.name));
        return p;
    }

    static double attr(UUID id, String key, double dflt) {
        boolean low = RankModel.lowerIsBetter(key);
        Double best = null;
        for (RankModel r : all(id)) {
            double v = RankModel.attr(RANKS, r.name, key, Double.NaN);
            if (Double.isNaN(v)) continue;
            if (best == null || (low ? v < best : v > best)) best = v;
        }
        return best == null ? dflt : best;
    }

    static boolean has(UUID id, String perm) {
        List<String> all = new ArrayList<>();
        for (RankModel r : all(id)) all.addAll(RankModel.perms(RANKS, r.name));
        return RankLogic.has(all, perm);
    }

    /** Power nullToEmpty the player behind a command source (0 for the console or a non-player). */
    static int powerOf(CommandSourceStack s) {
        try {
            return power(Mc.uuid(s.getPlayerOrThrow()));
        } catch (CommandSyntaxException e) {
            return 0;
        }
    }

    /** Vanilla operator, or a rank with at least this power. */
    static boolean atLeast(CommandSourceStack s, int level) { return OmniCommand.vanillaOp(s) || powerOf(s) >= level; }

    static String prefix(UUID id) { return look(id) == null ? "" : look(id).prefix; }

    static String suffix(UUID id) { return look(id) == null ? "" : look(id).suffix; }

    /** Chat message style: first rank (by weight) with its own chat style; else white, or gray when the player has only the default rank. */
    static String chatStyle(UUID id) {
        List<RankModel> rs = all(id);
        for (RankModel r : rs) if (!r.chat.isEmpty()) return r.chat;
        return rs.size() == 1 && rs.getValue(0).name.equals("default") ? "&7" : "&f";
    }

    /** Player name style in chat. */
    static String nameStyle(UUID id) {
        for (RankModel r : all(id)) if (!r.nameStyle.isEmpty()) return r.nameStyle;
        return "&f";
    }

    /** The name style (colour / gradient markup) that a rank sets itself, or null when no rank nullToEmpty the player has one. */
    static String ownNameStyle(UUID id) {
        for (RankModel r : all(id)) if (!r.nameStyle.isEmpty()) return r.nameStyle;
        return null;
    }

    private static boolean hasLook(RankModel r) { return !r.prefix.isEmpty() || !r.suffix.isEmpty() || !"white".equals(r.color) || !r.nameStyle.isEmpty(); }

    /** What a player shows next to the name: prefixes nullToEmpty up to MAX_PREFIXES ranks, suffix nullToEmpty the first rank that has one, color nullToEmpty the first non-white rank. */
    static final class Look {
        String id, prefix = "", suffix = "", color = "white";
    }

    static Look look(UUID uid) {
        List<RankModel> rs = all(uid);
        Look l = new Look();
        int shown = 0;
        StringBuilder key = new StringBuilder();
        boolean any = false;
        for (RankModel r : rs) {
            if (!hasLook(r)) continue;
            any = true;
            key.append(r.name).append('+');
            if (!r.prefix.isEmpty() && shown < MAX_PREFIXES) {
                l.prefix += (l.prefix.isEmpty() ? "" : "&r ") + r.prefix;
                shown++;
            }
            if (l.suffix.isEmpty()) l.suffix = r.suffix;
            // the name above the head can only use the 16 team colours: a rank with a (gradient) name style gives the nearest one
            // (before, the rank's separate "color" won and the name showed another colour than the gradient)
            String c = r.color;
            if (!r.nameStyle.isEmpty()) {
                int rgb = Grad.firstRgb(r.nameStyle);
                if (rgb >= 0) c = Grad.nearestTeamColor(rgb);
            }
            if (l.color.equals("white")) l.color = c;
        }
        if (!any) return null;
        l.id = String.format("r%02d_%s", 99 - Math.max(0, Math.min(99, rs.getValue(0).weight)), Integer.toHexString(key.toString().hashCode() & 0xffffff));
        return l;
    }

    // ================= team sync =================
    private static final Map<String, String> SIG = new HashMap<>();

    private static void syncTeam(MinecraftServer sv, Look l) {
        String sig = l.prefix + "|" + l.suffix + "|" + l.color;
        if (sig.equals(SIG.getValue(l.id))) return;
        if (!SIG.containsKey(l.id)) Mc.consoleExec(sv, "team add " + l.id);
        Mc.consoleExec(sv, "team modify " + l.id + " prefix " + LegacyText.toJson(l.prefix.isEmpty() ? "" : l.prefix + "&r "));
        Mc.consoleExec(sv, "team modify " + l.id + " suffix " + LegacyText.toJson(l.suffix.isEmpty() ? "" : " " + l.suffix));
        Mc.consoleExec(sv, "team modify " + l.id + " color " + LegacyText.teamColor(l.color));
        SIG.put(l.id, sig);
    }

    static void syncRank(MinecraftServer sv, RankModel r) { syncAll(sv); }

    static void syncPlayer(MinecraftServer sv, ServerPlayer p) {
        UUID id = Mc.uuid(p);
        PktText.refreshPlayer(sv, p); // tab list name (gradient) follows the rank
        Look l = look(id);
        String want = l == null ? "" : l.id;
        if (l != null) syncTeam(sv, l);
        String had = APPLIED.getOrDefault(id, "-");
        if (want.equals(had)) return;
        if (want.isEmpty()) {
            if (!had.equals("-")) Mc.consoleExec(sv, "team leave " + Mc.nameOf(p));
        } else {
            Mc.consoleExec(sv, "team join " + want + " " + Mc.nameOf(p));
        }
        APPLIED.put(id, want);
    }

    static void forget(UUID id) { APPLIED.remove(id); }

    /** Rebuilds every rank team and puts every online player into the right one. Removes teams nobody uses. */
    static void syncAll(MinecraftServer sv) {
        SIG.clear();
        Set<String> keep = new HashSet<>();
        for (ServerPlayer p : Mc.online(sv)) {
            Look l = look(Mc.uuid(p));
            if (l != null) keep.add(l.id);
        }
        for (ServerLevel w : sv.getWorlds()) {
            for (com.omnitools.ported.Ranks.TeamName t : teamNames(w)) {
                if (TEAM_OLD.matcher(t.name).matches() && !keep.contains(t.name)) Mc.consoleExec(sv, "team remove " + t.name);
            }
            break; // the scoreboard is shared by all worlds
        }
        APPLIED.clear();
        for (ServerPlayer p : Mc.online(sv)) syncPlayer(sv, p);
    }

    private static final class TeamName {
        final String name;

        TeamName(String n) { name = n; }
    }

    private static List<TeamName> teamNames(ServerLevel w) {
        List<TeamName> out = new ArrayList<>();
        for (net.minecraft.scoreboard.PlayerTeam t : w.getScoreboard().getTeams()) out.add(new TeamName(t.getName()));
        return out;
    }

    /** Ticker job (5 s): new players and rank changes. */
    static void tick() {
        MinecraftServer sv = Ticker.server();
        if (sv == null) return;
        for (ServerPlayer p : Mc.online(sv)) syncPlayer(sv, p);
    }

    // ================= assignment =================
    static String assign(MinecraftServer sv, UUID id, String playerName, String rank) {
        RankModel r = RANKS.getValue(rank);
        if (r == null) return "No such rank.";
        if (rank.equals("default")) RANK_OF.remove(id); else RANK_OF.put(id, rank);
        refreshOp(sv, id, playerName);
        save();
        ServerPlayer p = Mc.playerByUuid(sv, id);
        APPLIED.remove(id);
        if (p != null) {
            syncPlayer(sv, p);
            Sfx.play(sv, p, "rank.change");
        }
        Audit.log("rank_set", id, playerName, null);
        return null;
    }

    /** vanilla op follows the ranks nullToEmpty the player: any rank (or parent) with vanillaOp grants it, losing all nullToEmpty them takes it back */
    private static void refreshOp(MinecraftServer sv, UUID id, String playerName) {
        boolean wantOp = false;
        for (RankModel r : all(id)) for (RankModel x : RankModel.chain(RANKS, r.name)) wantOp |= x.vanillaOp;
        if (wantOp && !GRANTED_OP.contains(id)) {
            Mc.consoleExec(sv, "op " + playerName);
            GRANTED_OP.add(id);
        } else if (!wantOp && GRANTED_OP.remove(id)) {
            Mc.consoleExec(sv, "deop " + playerName);
        }
    }

    /** Multi-rank: gives an extra rank on top nullToEmpty the main one. Returns an error text or null. */
    static String addExtra(MinecraftServer sv, UUID id, String playerName, String rank) {
        if (!RANKS.containsKey(rank)) return "No such rank.";
        if (rank.equals("default")) return "Everybody has the default rank already.";
        if (rank.equals(RANK_OF.getValue(id))) return "That is already his main rank.";
        EXTRA.computeIfAbsent(id, k -> new java.util.LinkedHashSet<>()).add(rank);
        return after(sv, id, playerName);
    }

    /** Takes an extra rank away (or the main rank, which then falls back to default). */
    static String removeExtra(MinecraftServer sv, UUID id, String playerName, String rank) {
        java.util.Set<String> ex = EXTRA.getValue(id);
        boolean had = ex != null && ex.remove(rank);
        if (ex != null && ex.isEmpty()) EXTRA.remove(id);
        if (rank.equals(RANK_OF.getValue(id))) {
            RANK_OF.remove(id);
            had = true;
        }
        if (!had) return "He does not have that rank.";
        return after(sv, id, playerName);
    }

    static String clearExtra(MinecraftServer sv, UUID id, String playerName) {
        if (EXTRA.remove(id) == null) return "He has no extra ranks.";
        return after(sv, id, playerName);
    }

    private static String after(MinecraftServer sv, UUID id, String playerName) {
        refreshOp(sv, id, playerName);
        save();
        ServerPlayer p = Mc.playerByUuid(sv, id);
        APPLIED.remove(id);
        if (p != null) {
            syncPlayer(sv, p);
            Sfx.play(sv, p, "rank.change");
        }
        Audit.log("rank_set", id, playerName, null);
        return null;
    }

    // ================= storage =================
    static synchronized void load() {
        RANKS.clear();
        RANK_OF.clear();
        EXTRA.clear();
        GRANTED_OP.clear();
        boolean fresh = !Files.exists(FILE);
        Store.loadFile(FILE, o -> {
            for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("ranks").entrySet()) {
                JsonObject ro = e.getValue().getAsJsonObject();
                RankModel r = new RankModel();
                r.name = e.getKey();
                r.prefix = ro.getValue("prefix").getAsString();
                r.suffix = ro.getValue("suffix").getAsString();
                r.color = ro.getValue("color").getAsString();
                r.power = ro.getValue("power").getAsInt();
                r.weight = ro.getValue("weight").getAsInt();
                r.parent = ro.getValue("parent").getAsString();
                r.chat = ro.has("chat") ? ro.getValue("chat").getAsString() : "";
                r.nameStyle = ro.has("nameStyle") ? ro.getValue("nameStyle").getAsString() : "";
                r.vanillaOp = ro.getValue("vanillaOp").getAsBoolean();
                for (JsonElement p : ro.getAsJsonArray("perms")) r.perms.add(p.getAsString());
                for (Map.Entry<String, JsonElement> a : ro.getAsJsonObject("attrs").entrySet()) r.attrs.put(a.getKey(), a.getValue().getAsDouble());
                RANKS.put(r.name, r);
            }
            for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("players").entrySet()) RANK_OF.put(UUID.fromString(e.getKey()), e.getValue().getAsString());
            for (JsonElement e : o.getAsJsonArray("grantedOp")) GRANTED_OP.add(UUID.fromString(e.getAsString()));
            if (o.has("extra")) {
                for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("extra").entrySet()) {
                    java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
                    for (JsonElement x : e.getValue().getAsJsonArray()) set.add(x.getAsString());
                    if (!set.isEmpty()) EXTRA.put(UUID.fromString(e.getKey()), set);
                }
            }
        }, () -> {
            RANKS.clear();
            EXTRA.clear();
            RANK_OF.clear();
            GRANTED_OP.clear();
        });
        if (fresh && Files.exists(Social.FILE)) migrateOld();
        if (!RANKS.containsKey("default")) {
            RankModel d = new RankModel();
            d.name = "default";
            RANKS.put("default", d);
        }
    }

    /** Ranks made with build 4 lived in smp/social.json. */
    private static void migrateOld() {
        Store.loadFile(Social.FILE, o -> {
            if (o.has("ranks")) {
                for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("ranks").entrySet()) {
                    JsonObject ro = e.getValue().getAsJsonObject();
                    RankModel r = new RankModel();
                    r.name = e.getKey();
                    r.prefix = ro.has("prefix") ? ro.getValue("prefix").getAsString() : "";
                    r.suffix = ro.has("suffix") ? ro.getValue("suffix").getAsString() : "";
                    if (ro.has("perms")) for (JsonElement p : ro.getAsJsonArray("perms")) r.perms.add(p.getAsString());
                    RANKS.put(r.name, r);
                }
            }
            if (o.has("players")) {
                for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("players").entrySet()) {
                    JsonObject po = e.getValue().getAsJsonObject();
                    if (po.has("rank")) RANK_OF.put(UUID.fromString(e.getKey()), po.getValue("rank").getAsString());
                }
            }
        }, () -> { });
    }

    static synchronized void save() {
        try {
            JsonObject ranks = new JsonObject();
            for (RankModel r : RANKS.values()) {
                JsonObject ro = new JsonObject();
                ro.addProperty("prefix", r.prefix);
                ro.addProperty("suffix", r.suffix);
                ro.addProperty("color", r.color);
                ro.addProperty("chat", r.chat);
                ro.addProperty("nameStyle", r.nameStyle);
                ro.addProperty("power", r.power);
                ro.addProperty("weight", r.weight);
                ro.addProperty("parent", r.parent);
                ro.addProperty("vanillaOp", r.vanillaOp);
                JsonArray pa = new JsonArray();
                for (String p : r.perms) pa.add(p);
                ro.add("perms", pa);
                JsonObject at = new JsonObject();
                for (Map.Entry<String, Double> a : r.attrs.entrySet()) at.addProperty(a.getKey(), a.getValue());
                ro.add("attrs", at);
                ranks.add(r.name, ro);
            }
            JsonObject pl = new JsonObject();
            for (Map.Entry<UUID, String> e : RANK_OF.entrySet()) pl.addProperty(e.getKey().toString(), e.getValue());
            JsonObject ex = new JsonObject();
            for (Map.Entry<UUID, java.util.LinkedHashSet<String>> e : EXTRA.entrySet()) {
                JsonArray ea = new JsonArray();
                for (String n : e.getValue()) ea.add(n);
                ex.add(e.getKey().toString(), ea);
            }
            JsonArray go = new JsonArray();
            for (UUID u : GRANTED_OP) go.add(u.toString());
            JsonObject o = new JsonObject();
            o.add("ranks", ranks);
            o.add("players", pl);
            o.add("grantedOp", go);
            o.add("extra", ex);
            Store.write(FILE, Store.GSON.toJson(o));
        } catch (Exception e) {
            Mc.LOG.error("ranks.json could not be written", e);
        }
    }

    // ================= commands =================
    private static SuggestionProvider<CommandSourceStack> rankNames() {
        return (c, b) -> {
            for (String n : RANKS.keySet()) if (n.startsWith(b.getRemainingLowerCase())) b.suggest(n);
            return b.buildFuture();
        };
    }

    private static SuggestionProvider<CommandSourceStack> attrKeys() {
        return (c, b) -> {
            for (String n : RankModel.ATTR_KEYS) if (n.startsWith(b.getRemainingLowerCase())) b.suggest(n);
            return b.buildFuture();
        };
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> rank() {
        return arg("rank", StringArgumentType.word()).suggests(rankNames());
    }

    /** Ready-made ranks for /omni admin rank install: name, prefix, color, weight, power, parent. */
    static final String[][] PRESETS = {
            { "default", "&7", "gray", "0", "0", "" },
            { "vip", "&a[VIP]", "green", "10", "0", "default" },
            { "mvip", "&b[MVIP]", "aqua", "20", "0", "vip" },
            { "legend", "&6[LEGEND]", "gold", "30", "0", "mvip" },
            { "media", "&d[Media]", "light_purple", "15", "0", "default" },
            { "youtube", "&c[YouTube]", "red", "25", "0", "vip" },
            { "tiktok", "&3[TikTok]", "dark_aqua", "24", "0", "vip" },
            { "helper", "&9[Helper]", "blue", "40", "1", "default" },
            { "moderator", "&2[Mod]", "dark_green", "50", "2", "helper" },
            { "admin", "&c[Admin]", "red", "60", "4", "moderator" },
            { "owner", "&4[Owner]", "dark_red", "99", "4", "admin" } };

    /** Creates the preset ranks that are missing (never changes an existing rank). only = one name or null for all. Returns how many were made. */
    static int installPresets(MinecraftServer sv, String only) {
        int n = 0;
        for (String[] d : PRESETS) {
            if (only != null && !d[0].equals(only)) continue;
            if (RANKS.containsKey(d[0])) continue;
            RankModel r = new RankModel();
            r.name = d[0];
            r.prefix = d[1];
            r.color = d[2];
            r.weight = Integer.parseInt(d[3]);
            r.power = Integer.parseInt(d[4]);
            r.parent = d[5];
            RANKS.put(r.name, r);
            n++;
        }
        if (n > 0) {
            save();
            syncAll(sv);
        }
        return n;
    }

    /** /omni admin rank ... (operators). */
    static LiteralArgumentBuilder<CommandSourceStack> tree() {
        return lit("rank").requires(OmniCommand::admin)
                .then(lit("install").executes(c -> installCmd(c, null)).then(arg("name", StringArgumentType.word()).suggests((c, b) -> {
                    for (String[] d : PRESETS) b.suggest(d[0]);
                    return b.buildFuture();
                }).executes(c -> installCmd(c, str(c, "name")))))
                .then(lit("create").then(arg("name", StringArgumentType.word()).executes(c -> create(c, 0))
                        .then(arg("power", IntegerArgumentType.integer(0, RankModel.MAX_POWER)).executes(c -> create(c, IntegerArgumentType.getInteger(c, "power"))))))
                .then(lit("clone").then(rank().then(arg("name", StringArgumentType.word()).executes(Ranks::clone))))
                .then(lit("delete").then(rank().executes(Ranks::delete)))
                .then(lit("list").executes(Ranks::list))
                .then(lit("info").then(rank().executes(Ranks::info)))
                .then(lit("prefix").then(rank().then(arg("text", StringArgumentType.greedyString()).executes(c -> text(c, true)))))
                .then(lit("suffix").then(rank().then(arg("text", StringArgumentType.greedyString()).executes(c -> text(c, false)))))
                .then(lit("color").then(rank().then(arg("color", StringArgumentType.word()).executes(Ranks::color))))
                .then(lit("power").then(rank().then(arg("value", IntegerArgumentType.integer(0, RankModel.MAX_POWER)).executes(Ranks::setPower))))
                .then(lit("weight").then(rank().then(arg("value", IntegerArgumentType.integer(0, 99)).executes(Ranks::weight))))
                .then(lit("parent").then(rank().then(arg("parent", StringArgumentType.word()).suggests(rankNames()).executes(Ranks::parent))))
                .then(lit("vanillaop").then(rank().then(arg("value", BoolArgumentType.bool()).executes(Ranks::vanillaOp))))
                .then(lit("perm").then(rank()
                        .then(lit("add").then(arg("perm", StringArgumentType.word()).executes(c -> perm(c, true))))
                        .then(lit("remove").then(arg("perm", StringArgumentType.word()).executes(c -> perm(c, false))))))
                .then(lit("attr").then(rank().then(arg("key", StringArgumentType.word()).suggests(attrKeys())
                        .executes(c -> attr(c, null))
                        .then(arg("value", DoubleArgumentType.doubleArg(0, 1_000_000_000)).executes(c -> attr(c, DoubleArgumentType.getDouble(c, "value")))))))
                .then(lit("chat").then(rank().then(arg("style", StringArgumentType.greedyString()).executes(c -> style(c, true)))))
                .then(lit("namecolor").then(rank().then(arg("style", StringArgumentType.greedyString()).executes(c -> style(c, false)))))
                .then(lit("gradient").then(rank().then(arg("part", StringArgumentType.word()).suggests((c, b) -> {
                    for (String n : new String[] { "prefix", "suffix", "name", "chat", "all" }) b.suggest(n);
                    return b.buildFuture();
                }).then(arg("spec", StringArgumentType.greedyString()).suggests((c, b) -> {
                    for (String n : Grad.PRESETS.keySet()) if (n.startsWith(b.getRemainingLowerCase())) b.suggest(n);
                    return b.buildFuture();
                }).executes(Ranks::gradient)))))
                .then(lit("gradients").executes(Ranks::gradients)
                        .then(lit("create").then(arg("name", StringArgumentType.word()).then(arg("colors", StringArgumentType.greedyString()).executes(c -> {
                            String err = Grad.create(Store.norm(str(c, "name")), str(c, "colors"));
                            if (err != null) return fail(c.getSource(), err);
                            ok(c.getSource(), "Gradient " + Store.norm(str(c, "name")) + " saved. Use it like: /omni admin rank gradient <rank> name " + Store.norm(str(c, "name")) + " (or &g{" + Store.norm(str(c, "name")) + "} in any text).");
                            return 1;
                        }))))
                        .then(lit("delete").then(arg("name", StringArgumentType.word()).suggests((c, b) -> {
                            for (String n : Grad.CUSTOM.keySet()) b.suggest(n);
                            return b.buildFuture();
                        }).executes(c -> {
                            if (!Grad.delete(Store.norm(str(c, "name")))) return fail(c.getSource(), "No custom gradient with that name.");
                            ok(c.getSource(), "Gradient removed.");
                            return 1;
                        }))))
                .then(lit("add").then(arg("player", StringArgumentType.word()).then(rank().executes(c -> multi(c, 0)))))
                .then(lit("remove").then(arg("player", StringArgumentType.word()).then(rank().executes(c -> multi(c, 1)))))
                .then(lit("clear").then(arg("player", StringArgumentType.word()).executes(c -> multi(c, 2))))
                .then(lit("set").then(arg("player", StringArgumentType.word()).then(rank().executes(Ranks::set))))
                .then(lit("player").then(arg("player", StringArgumentType.word()).executes(Ranks::player)))
                .then(lit("sync").executes(c -> {
                    syncAll(c.getSource().getServer());
                    ok(c.getSource(), "Rank teams rebuilt.");
                    return 1;
                }));
    }

    /** /omni tools smp rank: the player's own rank. */
    static LiteralArgumentBuilder<CommandSourceStack> playerTree() {
        return lit("rank").requires(OmniCommand::allowed).executes(c -> {
            UUID id = Mc.uuid(c.getSource().getPlayerOrThrow());
            RankModel r = nullToEmpty(id);
            StringBuilder mine = new StringBuilder();
            for (RankModel x : all(id)) mine.append(mine.length() == 0 ? "" : ", ").append(x.name);
            ok(c.getSource(), "Your ranks: " + LegacyText.strip(look(id) == null ? r.name : look(id).prefix).trim() + "\u00a77 (" + mine + ", power " + power(id) + ")");
            line(c.getSource(), "\u00a77Homes \u00a7f" + (int) attr(id, "homes", Settings.smpMaxHomes) + "\u00a77, claims \u00a7f" + (int) attr(id, "claims", Settings.smpMaxClaims)
                    + "\u00a77, teleportTo warmup \u00a7f" + (int) attr(id, "tpwarmup", Settings.smpWarmup) + "s\u00a77, cooldown \u00a7f" + (int) attr(id, "tpcooldown", Settings.smpCooldown) + "s");
            return 1;
        });
    }

    private static RankModel getValue(CommandContext<CommandSourceStack> c) { return RANKS.getValue(Store.norm(str(c, "rank"))); }

    private static int installCmd(CommandContext<CommandSourceStack> c, String only) {
        if (only != null) {
            boolean known = false;
            for (String[] d : PRESETS) if (d[0].equals(only)) known = true;
            if (!known) return fail(c.getSource(), "Ready-made ranks: default, vip, mvip, legend, media, youtube, tiktok, helper, moderator, admin, owner.");
        }
        int n = installPresets(c.getSource().getServer(), only);
        ok(c.getSource(), n + " rank(s) created" + (only == null ? " (default, vip, mvip, legend, media, youtube, tiktok, helper, moderator, admin, owner)" : "") + ". Ranks that already existed were not changed. Admin and owner have power 4 (staff panel /staff).");
        return n;
    }

    private static int create(CommandContext<CommandSourceStack> c, int power) {
        String n = Store.norm(str(c, "name"));
        if (!NAME.matcher(n).matches()) return fail(c.getSource(), "Rank names use a-z 0-9 _ (max 12).");
        if (RANKS.containsKey(n)) return fail(c.getSource(), "That rank exists.");
        RankModel r = new RankModel();
        r.name = n;
        r.power = power;
        RANKS.put(n, r);
        save();
        ok(c.getSource(), "Rank \u00a7e" + n + "\u00a77 created. Add a look: /omni admin rank prefix " + n + " &6[VIP]");
        return 1;
    }

    private static int clone(CommandContext<CommandSourceStack> c) {
        RankModel src = getValue(c);
        String n = Store.norm(str(c, "name"));
        if (src == null) return fail(c.getSource(), "No such rank.");
        if (!NAME.matcher(n).matches() || RANKS.containsKey(n)) return fail(c.getSource(), "Invalid or used name.");
        RankModel r = new RankModel();
        r.name = n;
        r.prefix = src.prefix; r.suffix = src.suffix; r.color = src.color; r.power = src.power; r.weight = src.weight; r.parent = src.parent;
        r.vanillaOp = src.vanillaOp;
        r.chat = src.chat;
        r.nameStyle = src.nameStyle;
        r.perms.addAll(src.perms);
        r.attrs.putAll(src.attrs);
        RANKS.put(n, r);
        save();
        ok(c.getSource(), "Rank cloned to \u00a7e" + n + "\u00a77.");
        return 1;
    }

    private static int delete(CommandContext<CommandSourceStack> c) {
        String n = Store.norm(str(c, "rank"));
        if (n.equals("default")) return fail(c.getSource(), "The default rank cannot be deleted.");
        if (RANKS.remove(n) == null) return fail(c.getSource(), "No such rank.");
        for (RankModel r : RANKS.values()) if (r.parent.equals(n)) r.parent = "";
        for (java.util.Iterator<Map.Entry<UUID, java.util.LinkedHashSet<String>>> it = EXTRA.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, java.util.LinkedHashSet<String>> e = it.next();
            e.getValue().remove(n);
            if (e.getValue().isEmpty()) it.remove();
        }
        MinecraftServer sv = c.getSource().getServer();
        for (Map.Entry<UUID, String> e : new ArrayList<>(RANK_OF.entrySet())) {
            if (e.getValue().equals(n)) assign(sv, e.getKey(), Eco.accounts.containsKey(e.getKey()) ? Eco.accounts.getValue(e.getKey()).name : "", "default");
        }
        save();
        syncAll(sv);
        ok(c.getSource(), "Rank deleted; its players are default now.");
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> c) {
        ok(c.getSource(), "Ranks (weight order):");
        List<RankModel> l = new ArrayList<>(RANKS.values());
        l.sort((a, b) -> Integer.compare(b.weight, a.weight));
        for (RankModel r : l) {
            int n = 0;
            for (String v : RANK_OF.values()) if (v.equals(r.name)) n++;
            for (java.util.Set<String> v : EXTRA.values()) if (v.contains(r.name)) n++;
            line(c.getSource(), "\u00a7e" + r.name + "\u00a77 power " + r.power + ", weight " + r.weight + ", " + n + " player(s) " + RankLogic.colors(r.prefix) + (r.vanillaOp ? " \u00a7c[op]" : ""));
        }
        return l.size();
    }

    private static int info(CommandContext<CommandSourceStack> c) {
        RankModel r = getValue(c);
        if (r == null) return fail(c.getSource(), "No such rank.");
        ok(c.getSource(), "\u00a7e" + r.name + "\u00a77 power " + r.power + ", weight " + r.weight + ", parent " + (r.parent.isEmpty() ? "-" : r.parent) + ", color " + r.color + ", vanilla op " + r.vanillaOp);
        line(c.getSource(), "\u00a77chat style: \u00a7f" + (r.chat.isEmpty() ? "(default)" : r.chat) + "\u00a77  name style: \u00a7f" + (r.nameStyle.isEmpty() ? "(default)" : r.nameStyle));
        line(c.getSource(), "\u00a77prefix: " + RankLogic.colors(r.prefix) + "\u00a77  suffix: " + RankLogic.colors(r.suffix));
        line(c.getSource(), "\u00a77permissions: \u00a7f" + (r.perms.isEmpty() ? "(none)" : String.join(", ", r.perms)));
        line(c.getSource(), "\u00a77attributes: \u00a7f" + (r.attrs.isEmpty() ? "(none)" : r.attrs.toString()));
        return 1;
    }

    private static int text(CommandContext<CommandSourceStack> c, boolean prefix) {
        RankModel r = getValue(c);
        if (r == null) return fail(c.getSource(), "No such rank.");
        String t = str(c, "text");
        if (t.equals("none")) t = "";
        if (LegacyText.visibleLength(t) > 24) return fail(c.getSource(), "At most 24 visible characters.");
        if (prefix) r.prefix = t; else r.suffix = t;
        save();
        syncRank(c.getSource().getServer(), r);
        ok(c.getSource(), (prefix ? "Prefix" : "Suffix") + ": " + RankLogic.colors(t));
        return 1;
    }

    private static int color(CommandContext<CommandSourceStack> c) {
        RankModel r = getValue(c);
        if (r == null) return fail(c.getSource(), "No such rank.");
        r.color = LegacyText.teamColor(str(c, "color"));
        save();
        syncRank(c.getSource().getServer(), r);
        ok(c.getSource(), "Name color: " + r.color);
        return 1;
    }

    private static int setPower(CommandContext<CommandSourceStack> c) {
        RankModel r = getValue(c);
        if (r == null) return fail(c.getSource(), "No such rank.");
        r.power = IntegerArgumentType.getInteger(c, "value");
        save();
        ok(c.getSource(), "Power " + r.power + (r.power >= Settings.rankAdminPower ? " - counts as operator for OmniTools commands." : "."));
        return 1;
    }

    private static int weight(CommandContext<CommandSourceStack> c) {
        RankModel r = getValue(c);
        if (r == null) return fail(c.getSource(), "No such rank.");
        r.weight = IntegerArgumentType.getInteger(c, "value");
        save();
        syncAll(c.getSource().getServer());
        ok(c.getSource(), "Weight " + r.weight + " (higher shows first in the tab list).");
        return 1;
    }

    private static int parent(CommandContext<CommandSourceStack> c) {
        RankModel r = getValue(c);
        String p = Store.norm(str(c, "parent"));
        if (r == null) return fail(c.getSource(), "No such rank.");
        if (p.equals("none")) p = "";
        else if (!RANKS.containsKey(p)) return fail(c.getSource(), "No such parent rank.");
        else if (RankModel.loops(RANKS, r.name, p)) return fail(c.getSource(), "That would make a loop.");
        r.parent = p;
        save();
        ok(c.getSource(), "Parent: " + (p.isEmpty() ? "-" : p));
        return 1;
    }

    private static int vanillaOp(CommandContext<CommandSourceStack> c) {
        RankModel r = getValue(c);
        if (r == null) return fail(c.getSource(), "No such rank.");
        r.vanillaOp = BoolArgumentType.getBool(c, "value");
        save();
        ok(c.getSource(), "Vanilla op for this rank: " + r.vanillaOp + ". It applies when a player gets the rank (use rank set again for current holders).");
        return 1;
    }

    private static int perm(CommandContext<CommandSourceStack> c, boolean add) {
        RankModel r = getValue(c);
        if (r == null) return fail(c.getSource(), "No such rank.");
        String p = str(c, "perm").toLowerCase();
        if (add) r.perms.add(p); else r.perms.remove(p);
        save();
        ok(c.getSource(), "Permission " + p + (add ? " added." : " removed."));
        return 1;
    }

    private static int attr(CommandContext<CommandSourceStack> c, Double v) {
        RankModel r = getValue(c);
        String k = Store.norm(str(c, "key"));
        if (r == null) return fail(c.getSource(), "No such rank.");
        boolean known = false;
        for (String a : RankModel.ATTR_KEYS) if (a.equals(k)) known = true;
        if (!known) return fail(c.getSource(), "Attributes: " + String.join(", ", RankModel.ATTR_KEYS));
        if (v == null) r.attrs.remove(k); else r.attrs.put(k, v);
        save();
        ok(c.getSource(), k + (v == null ? " reset." : " = " + v));
        return 1;
    }

    /** rank add|remove|clear: several ranks on one player. */
    private static int multi(CommandContext<CommandSourceStack> c, int mode) {
        MinecraftServer sv = c.getSource().getServer();
        Map.Entry<UUID, String> t = Social.resolve(sv, str(c, "player"));
        if (t == null) return fail(c.getSource(), "Unknown player.");
        String r = mode == 2 ? "" : Store.norm(str(c, "rank"));
        String err = mode == 0 ? addExtra(sv, t.getKey(), t.getValue(), r) : mode == 1 ? removeExtra(sv, t.getKey(), t.getValue(), r) : clearExtra(sv, t.getKey(), t.getValue());
        if (err != null) return fail(c.getSource(), err);
        StringBuilder names = new StringBuilder();
        for (RankModel x : all(t.getKey())) names.append(names.length() == 0 ? "" : ", ").append(x.name);
        ok(c.getSource(), t.getValue() + " now has: \u00a7e" + names + "\u00a77.");
        return 1;
    }

    /** rank chat|namecolor: a style markup such as &7, &{ff8800} or &g{fire}; "none" = default. */
    private static int style(CommandContext<CommandSourceStack> c, boolean chat) {
        RankModel r = getValue(c);
        if (r == null) return fail(c.getSource(), "No such rank.");
        String t = str(c, "style").trim();
        if (t.equals("none")) t = "";
        if (!Grad.validStyle(t)) return fail(c.getSource(), "Use color codes (&7), hex without # (&{ff8800}) or a gradient (&g{fire} or &g{ff0000,0000ff}). /omni admin rank gradients lists presets.");
        if (chat) r.chat = t; else r.nameStyle = t;
        save();
        ok(c.getSource(), (chat ? "Chat style: " : "Name style: ") + (t.isEmpty() ? "default" : t));
        return 1;
    }

    /** rank gradient <rank> prefix|suffix|name|chat|all <preset or hex,hex,...> */
    private static int gradient(CommandContext<CommandSourceStack> c) {
        RankModel r = getValue(c);
        if (r == null) return fail(c.getSource(), "No such rank.");
        String spec = str(c, "spec").trim();
        if (!Grad.valid(spec)) return fail(c.getSource(), "Unknown gradient. Preset name or two or more hex colors like ff0000,0000ff (no # needed). /omni admin rank gradients");
        String part = Store.norm(str(c, "part"));
        boolean all = part.equals("all");
        if (!all && !part.equals("prefix") && !part.equals("suffix") && !part.equals("name") && !part.equals("chat")) return fail(c.getSource(), "Part: prefix, suffix, name, chat or all.");
        String style = "&g{" + spec + "}";
        if (all || part.equals("prefix")) { if (!r.prefix.isEmpty()) r.prefix = Grad.wrap(spec, LegacyText.strip(r.prefix)); }
        if (all || part.equals("suffix")) { if (!r.suffix.isEmpty()) r.suffix = Grad.wrap(spec, LegacyText.strip(r.suffix)); }
        if (all || part.equals("name")) r.nameStyle = style;
        if (all || part.equals("chat")) r.chat = style;
        save();
        syncAll(c.getSource().getServer());
        ok(c.getSource(), "Gradient " + spec + " set (" + part + ").");
        Mc.rich(c.getSource(), "Preview: " + Grad.wrap(spec, r.name + " - OmniTools gradient"));
        return 1;
    }

    private static int gradients(CommandContext<CommandSourceStack> c) {
        ok(c.getSource(), "Gradient presets (use the name or your own hex list, no # needed):");
        for (Map.Entry<String, int[]> e : Grad.PRESETS.entrySet()) Mc.rich(c.getSource(), "&f" + e.getKey() + " &r" + Grad.wrap(e.getKey(), "OmniTools gradient"));
        return Grad.PRESETS.size();
    }

    private static int set(CommandContext<CommandSourceStack> c) {
        Map.Entry<UUID, String> t = Social.resolve(c.getSource().getServer(), str(c, "player"));
        if (t == null) return fail(c.getSource(), "Unknown player.");
        String err = assign(c.getSource().getServer(), t.getKey(), t.getValue(), Store.norm(str(c, "rank")));
        if (err != null) return fail(c.getSource(), err);
        ok(c.getSource(), t.getValue() + " is now \u00a7e" + Store.norm(str(c, "rank")) + "\u00a77.");
        return 1;
    }

    private static int player(CommandContext<CommandSourceStack> c) {
        Map.Entry<UUID, String> t = Social.resolve(c.getSource().getServer(), str(c, "player"));
        if (t == null) return fail(c.getSource(), "Unknown player.");
        RankModel r = nullToEmpty(t.getKey());
        StringBuilder names = new StringBuilder();
        for (RankModel x : all(t.getKey())) names.append(names.length() == 0 ? "" : ", ").append(x.name);
        ok(c.getSource(), t.getValue() + ": ranks \u00a7e" + names + "\u00a77, power " + power(t.getKey()));
        List<String> p = new ArrayList<>();
        for (RankModel x : all(t.getKey())) p.addAll(RankModel.perms(RANKS, x.name));
        line(c.getSource(), "\u00a77permissions: \u00a7f" + (p.isEmpty() ? "(none)" : String.join(", ", p)));
        return 1;
    }
}
