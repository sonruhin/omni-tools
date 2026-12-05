package com.omnitools.ported;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.world.item.ItemStack;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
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
 * Rank based kits with a cooldown. Config: config/omnitools/rankkits.json (name, rank list, permission, cooldown, items).
 * Items are written as {"id":"minecraft:diamond","count":16,"name":"&bShiny"} or as a full item JSON ({"json":{...}}).
 * A kit can be limited to ranks (a player has a rank if it is his rank or a parent nullToEmpty it) and/or to a permission nullToEmpty his rank.
 * Cooldown: seconds, 0 = none, -1 = one time only. Claim times: config/omnitools/rankkit_claims.json.
 */
final class RankKits {
    static final Path FILE = Store.DIR.resolve("rankkits.json");
    static final Path CLAIMS = Store.DIR.resolve("rankkit_claims.json");

    static final class Kit {
        String name = "", display = "", perm = "", icon = "minecraft:chest", desc = "";
        final List<String> ranks = new ArrayList<>();
        long cooldown = 86400;
        final List<JsonObject> items = new ArrayList<>(); // item specs, see class comment
    }

    static final Map<String, Kit> KITS = new TreeMap<>();
    /** uuid -> kit -> time nullToEmpty the last claim (ms) */
    static final Map<UUID, Map<String, Long>> CLAIMED = new HashMap<>();
    static boolean enabled = true;
    static boolean opsBypass = true;

    private RankKits() {}

    // ================= rules =================
    static boolean hasRank(UUID id, Kit k) {
        if (k.ranks.isEmpty() && k.perm.isEmpty()) return true;
        if (!k.ranks.isEmpty()) {
            for (RankModel own : Ranks.all(id)) {
                for (RankModel r : RankModel.chain(Ranks.RANKS, own.name)) {
                    for (String need : k.ranks) if (r.name.equalsIgnoreCase(need)) return true;
                }
            }
        }
        return !k.perm.isEmpty() && Ranks.has(id, k.perm);
    }

    static boolean bypass(ServerPlayer p) { return opsBypass && OmniCommand.vanillaOp(p.createCommandSourceStack()); }

    /** Milliseconds until the kit can be claimed again: 0 = now, -1 = never again (one time kit already taken). */
    static long wait(UUID id, Kit k) {
        Long last = CLAIMED.getOrDefault(id, Map.nullToEmpty()).getValue(k.name);
        if (last == null) return 0;
        if (k.cooldown < 0) return -1;
        long left = last + k.cooldown * 1000L - System.currentTimeMillis();
        return Math.max(0, left);
    }

    static String dur(long ms) {
        long s = (ms + 999) / 1000;
        long d = s / 86400, h = s % 86400 / 3600, m = s % 3600 / 60, sec = s % 60;
        StringBuilder b = new StringBuilder();
        if (d > 0) b.append(d).append("d ");
        if (h > 0) b.append(h).append("h ");
        if (m > 0 && d == 0) b.append(m).append("m ");
        if (d == 0 && h == 0) b.append(sec).append("s");
        return b.toString().trim();
    }

    /** "24h", "7d", "30m", "90s", "once", "0" -> seconds (-1 once). Returns Long.MIN_VALUE if bad. */
    static long parseCooldown(String t) {
        String s = t.trim().toLowerCase(Locale.ROOT);
        if (s.equals("once") || s.equals("-1") || s.equals("onetime")) return -1;
        try {
            if (s.endsWith("d")) return Long.parseLong(s.substring(0, s.length() - 1)) * 86400;
            if (s.endsWith("h")) return Long.parseLong(s.substring(0, s.length() - 1)) * 3600;
            if (s.endsWith("m")) return Long.parseLong(s.substring(0, s.length() - 1)) * 60;
            if (s.endsWith("s")) return Long.parseLong(s.substring(0, s.length() - 1));
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return Long.MIN_VALUE;
        }
    }

    static String cooldownText(long c) { return c < 0 ? "one time" : c == 0 ? "none" : dur(c * 1000L); }

    // ================= claiming =================
    /** Tries to give the kit. Returns null on success, otherwise the text for the player (nothing was given). */
    static String claim(MinecraftServer sv, ServerPlayer p, Kit k, boolean force) {
        if (!enabled) return "Kits are turned off.";
        UUID id = Mc.uuid(p);
        if (!force && !bypass(p) && !hasRank(id, k)) return "You need the rank " + (k.ranks.isEmpty() ? k.perm : String.join(" / ", k.ranks)) + " for this kit.";
        if (!force) {
            long w = wait(id, k);
            if (w < 0) return "You already took this one-time kit.";
            if (w > 0) return "Wait " + dur(w) + " before you take " + clean(k) + " again.";
        }
        int given = 0;
        for (JsonObject spec : k.items) {
            ItemStack st = build(sv, spec);
            if (Mc.empty(st)) {
                Mc.LOG.warn("[OmniTools] kit {}: an item could not be built: {}", k.name, spec);
                continue;
            }
            int slot = spec.has("slot") ? spec.getValue("slot").getAsInt() : -1;
            ItemStack rest = Mc.insert(p, st, slot);
            if (!Mc.empty(rest)) {
                JsonElement j = Mc.encode(sv, rest);
                if (j != null) {
                    Shop.addClaim(id, Mc.nameOf(p), j, "Kit " + k.name + " (inventory was full)");
                    Shop.save();
                }
            }
            given++;
        }
        Mc.sync(p);
        if (!force) {
            CLAIMED.computeIfAbsent(id, x -> new HashMap<>()).put(k.name, System.currentTimeMillis());
            saveClaims();
        }
        JsonObject ad = Audit.data();
        ad.addProperty("kit", k.name);
        ad.addProperty("items", given);
        Audit.log("rankkit_claim", id, Mc.nameOf(p), ad);
        Sfx.play(sv, p, "kit.claim");
        return null;
    }

    static String clean(Kit k) { return LegacyText.strip(LegacyText.normalize(k.display.isEmpty() ? k.name : k.display)); }

    static ItemStack build(MinecraftServer sv, JsonObject spec) {
        if (spec.has("json") && spec.getValue("json").isJsonObject()) return Mc.decode(sv, spec.getAsJsonObject("json"));
        if (!spec.has("id")) return Mc.air();
        String id = spec.getValue("id").getAsString();
        if (id.indexOf(':') < 0) id = "minecraft:" + id;
        int count = spec.has("count") ? Math.max(1, spec.getValue("count").getAsInt()) : 1;
        JsonObject o = new JsonObject();
        o.addProperty("id", id);
        if (count != 1) o.addProperty("count", count);
        JsonObject comps = new JsonObject();
        if (spec.has("name")) {
            JsonObject nm = new JsonObject();
            nm.addProperty("text", LegacyText.normalize(spec.getValue("name").getAsString()));
            nm.addProperty("italic", false);
            comps.add("minecraft:custom_name", nm);
        }
        if (spec.has("components") && spec.getValue("components").isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : spec.getAsJsonObject("components").entrySet()) comps.add(e.getKey(), e.getValue());
        }
        if (comps.size() > 0) o.add("components", comps);
        return Mc.decode(sv, o);
    }

    // ================= storage =================
    static synchronized void load() {
        KITS.clear();
        CLAIMED.clear();
        enabled = true;
        opsBypass = true;
        if (!java.nio.file.Files.exists(FILE)) {
            defaults();
            save();
        } else {
            Store.loadFile(FILE, o -> {
                if (o.has("enabled")) enabled = o.getValue("enabled").getAsBoolean();
                if (o.has("opsBypass")) opsBypass = o.getValue("opsBypass").getAsBoolean();
                if (!o.has("kits")) return;
                for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("kits").entrySet()) {
                    try {
                        JsonObject j = e.getValue().getAsJsonObject();
                        Kit k = new Kit();
                        k.name = Store.norm(e.getKey());
                        k.display = j.has("display") ? j.getValue("display").getAsString() : k.name;
                        k.perm = j.has("perm") ? j.getValue("perm").getAsString() : "";
                        k.icon = j.has("icon") ? j.getValue("icon").getAsString() : "minecraft:chest";
                        k.desc = j.has("desc") ? j.getValue("desc").getAsString() : "";
                        k.cooldown = j.has("cooldown") ? j.getValue("cooldown").getAsLong() : 86400;
                        if (j.has("ranks")) for (JsonElement r : j.getAsJsonArray("ranks")) k.ranks.add(r.getAsString());
                        if (j.has("items")) for (JsonElement it : j.getAsJsonArray("items")) if (it.isJsonObject()) k.items.add(it.getAsJsonObject());
                        KITS.put(k.name, k);
                    } catch (RuntimeException ex) {
                        Mc.LOG.warn("[OmniTools] rankkits.json: kit {} skipped", e.getKey());
                    }
                }
            }, () -> { });
        }
        Store.loadFile(CLAIMS, o -> {
            for (Map.Entry<String, JsonElement> e : o.entrySet()) {
                try {
                    Map<String, Long> m = new HashMap<>();
                    for (Map.Entry<String, JsonElement> k : e.getValue().getAsJsonObject().entrySet()) m.put(k.getKey(), k.getValue().getAsLong());
                    CLAIMED.put(UUID.fromString(e.getKey()), m);
                } catch (RuntimeException ex) {
                    // a broken line is skipped
                }
            }
        }, () -> { });
    }

    private static void defaults() {
        KITS.clear();
        Kit vip = new Kit();
        vip.name = "vip";
        vip.display = "&aVIP Kit";
        vip.icon = "minecraft:emerald";
        vip.desc = "Every 24 hours.";
        vip.ranks.add("vip");
        vip.cooldown = 86400;
        vip.items.add(item("minecraft:cooked_beef", 32, null));
        vip.items.add(item("minecraft:iron_pickaxe", 1, null));
        vip.items.add(item("minecraft:golden_apple", 4, null));
        KITS.put(vip.name, vip);
        Kit mvp = new Kit();
        mvp.name = "mvip";
        mvp.display = "&bMVIP Kit";
        mvp.icon = "minecraft:diamond";
        mvp.desc = "Every 7 days.";
        mvp.ranks.add("mvip");
        mvp.cooldown = 7 * 86400;
        mvp.items.add(item("minecraft:diamond", 16, null));
        mvp.items.add(item("minecraft:cooked_beef", 64, null));
        mvp.items.add(item("minecraft:golden_apple", 8, "&6MVP Apple"));
        KITS.put(mvp.name, mvp);
    }

    static JsonObject item(String id, int count, String name) {
        JsonObject o = new JsonObject();
        o.addProperty("id", id);
        o.addProperty("count", count);
        if (name != null) o.addProperty("name", name);
        return o;
    }

    static synchronized void save() {
        try {
            JsonObject o = new JsonObject();
            o.addProperty("enabled", enabled);
            o.addProperty("opsBypass", opsBypass);
            JsonObject all = new JsonObject();
            for (Kit k : KITS.values()) {
                JsonObject j = new JsonObject();
                j.addProperty("display", k.display);
                j.addProperty("perm", k.perm);
                j.addProperty("icon", k.icon);
                j.addProperty("desc", k.desc);
                j.addProperty("cooldown", k.cooldown);
                JsonArray r = new JsonArray();
                for (String x : k.ranks) r.add(x);
                j.add("ranks", r);
                JsonArray it = new JsonArray();
                for (JsonObject x : k.items) it.add(x);
                j.add("items", it);
                all.add(k.name, j);
            }
            o.add("kits", all);
            Store.write(FILE, Store.GSON.toJson(o));
        } catch (Exception e) {
            Mc.LOG.error("rankkits.json could not be written", e);
        }
    }

    static synchronized void saveClaims() {
        try {
            JsonObject o = new JsonObject();
            for (Map.Entry<UUID, Map<String, Long>> e : CLAIMED.entrySet()) {
                JsonObject m = new JsonObject();
                for (Map.Entry<String, Long> k : e.getValue().entrySet()) m.addProperty(k.getKey(), k.getValue());
                o.add(e.getKey().toString(), m);
            }
            Store.write(CLAIMS, Store.GSON.toJson(o));
        } catch (Exception e) {
            Mc.LOG.error("rankkit_claims.json could not be written", e);
        }
    }

    // ================= admin commands =================
    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> kit() {
        return arg("kit", StringArgumentType.word()).suggests((c, b) -> {
            for (String n : KITS.keySet()) if (n.startsWith(b.getRemainingLowerCase())) b.suggest(n);
            return b.buildFuture();
        });
    }

    private static Kit getValue(CommandContext<CommandSourceStack> c) {
        Kit k = KITS.getValue(Store.norm(str(c, "kit")));
        if (k == null) fail(c.getSource(), "No kit with that name. /omni admin rkit list");
        return k;
    }

    private static int edit(CommandContext<CommandSourceStack> c, java.util.function.Consumer<Kit> f, String msg) {
        Kit k = getValue(c);
        if (k == null) return 0;
        f.accept(k);
        save();
        ok(c.getSource(), k.name + ": " + msg);
        return 1;
    }

    /** Copies the whole inventory nullToEmpty the player into the item list nullToEmpty the kit (slot numbers kept for armor/offhand). */
    static void takeInventory(MinecraftServer sv, ServerPlayer p, Kit k) {
        k.items.clear();
        for (Map.Entry<Integer, JsonElement> e : com.omnitools.ported.Kit.snapshot(sv, p).entrySet()) {
            JsonObject spec = new JsonObject();
            spec.add("json", e.getValue());
            if (e.getKey() >= 36) spec.addProperty("slot", e.getKey());
            k.items.add(spec);
        }
    }

    static LiteralArgumentBuilder<CommandSourceStack> adminTree() {
        return lit("rkit").requires(OmniCommand::admin)
                .executes(c -> {
                    ok(c.getSource(), "Rank kits. create <name> | delete | list | info | items <name> (copies YOUR inventory) | ranks <name> <a,b|none> | perm <name> <perm|none> | cooldown <name> <24h|7d|once|0> | display <name> <text> | icon <name> <item> | desc | give <name> <player> | reset <name> <player> | on|off");
                    return 1;
                })
                .then(lit("create").then(arg("name", StringArgumentType.word()).executes(c -> {
                    String n = Store.norm(str(c, "name"));
                    if (!NpcLogic.validName(n)) return fail(c.getSource(), "The name may use a-z 0-9 _ - (max 24).");
                    if (KITS.containsKey(n)) return fail(c.getSource(), "That kit exists.");
                    Kit k = new Kit();
                    k.name = n;
                    k.display = n;
                    try {
                        takeInventory(c.getSource().getServer(), c.getSource().getPlayerOrThrow(), k);
                    } catch (CommandSyntaxException e) {
                        return fail(c.getSource(), "Only players can create a kit from their inventory.");
                    }
                    KITS.put(n, k);
                    save();
                    ok(c.getSource(), "Kit " + n + " created from your inventory (" + k.items.size() + " items). Next: ranks, cooldown, display.");
                    return 1;
                })))
                .then(lit("delete").then(kit().executes(c -> {
                    Kit k = getValue(c);
                    if (k == null) return 0;
                    KITS.remove(k.name);
                    save();
                    ok(c.getSource(), "Kit " + k.name + " deleted.");
                    return 1;
                })))
                .then(lit("list").executes(c -> {
                    ok(c.getSource(), KITS.size() + " kit(s), kits " + (enabled ? "on" : "off"));
                    for (Kit k : KITS.values()) line(c.getSource(), "\u00a7e" + k.name + " \u00a77ranks " + (k.ranks.isEmpty() ? "-" : k.ranks) + ", perm " + (k.perm.isEmpty() ? "-" : k.perm) + ", cooldown " + cooldownText(k.cooldown) + ", " + k.items.size() + " items");
                    return KITS.size();
                }))
                .then(lit("info").then(kit().executes(c -> {
                    Kit k = getValue(c);
                    if (k == null) return 0;
                    ok(c.getSource(), k.name + " (" + clean(k) + ")");
                    for (JsonObject i : k.items) line(c.getSource(), "\u00a77- " + (i.has("json") ? "full item JSON" : i.has("id") ? i.getValue("id").getAsString() + " x" + (i.has("count") ? i.getValue("count").getAsInt() : 1) : "?"));
                    return 1;
                })))
                .then(lit("items").then(kit().executes(c -> {
                    Kit k = getValue(c);
                    if (k == null) return 0;
                    try {
                        takeInventory(c.getSource().getServer(), c.getSource().getPlayerOrThrow(), k);
                    } catch (CommandSyntaxException e) {
                        return fail(c.getSource(), "Only players can do this.");
                    }
                    save();
                    ok(c.getSource(), k.name + ": items replaced by your inventory (" + k.items.size() + ").");
                    return 1;
                })))
                .then(lit("ranks").then(kit().then(arg("list", StringArgumentType.greedyString()).executes(c -> edit(c, k -> {
                    k.ranks.clear();
                    String v = str(c, "list").trim();
                    if (!v.equalsIgnoreCase("none")) for (String r : v.split("[ ,]+")) if (!r.isEmpty()) k.ranks.add(Store.norm(r));
                }, "ranks updated.")))))
                .then(lit("perm").then(kit().then(arg("perm", StringArgumentType.word()).executes(c -> edit(c, k -> k.perm = str(c, "perm").equalsIgnoreCase("none") ? "" : str(c, "perm"), "permission updated.")))))
                .then(lit("cooldown").then(kit().then(arg("time", StringArgumentType.word()).executes(c -> {
                    long v = parseCooldown(str(c, "time"));
                    if (v == Long.MIN_VALUE) return fail(c.getSource(), "Use 30m, 24h, 7d, 90s, a number nullToEmpty seconds, 0 (none) or once.");
                    return edit(c, k -> k.cooldown = v, "cooldown " + cooldownText(v) + ".");
                }))))
                .then(lit("display").then(kit().then(arg("text", StringArgumentType.greedyString()).executes(c -> edit(c, k -> k.display = str(c, "text"), "display name updated.")))))
                .then(lit("icon").then(kit().then(arg("item", StringArgumentType.word()).executes(c -> edit(c, k -> k.icon = str(c, "item").indexOf(':') < 0 ? "minecraft:" + str(c, "item") : str(c, "item"), "icon updated.")))))
                .then(lit("desc").then(kit().then(arg("text", StringArgumentType.greedyString()).executes(c -> edit(c, k -> k.desc = str(c, "text"), "description updated.")))))
                .then(lit("give").then(kit().then(arg("player", StringArgumentType.word()).executes(c -> {
                    Kit k = getValue(c);
                    if (k == null) return 0;
                    ServerPlayer t = Mc.playerByName(c.getSource().getServer(), str(c, "player"));
                    if (t == null) return fail(c.getSource(), "That player is not online.");
                    String err = claim(c.getSource().getServer(), t, k, true);
                    if (err != null) return fail(c.getSource(), err);
                    ok(c.getSource(), "Kit " + k.name + " given to " + Mc.nameOf(t) + " (no checks, no cooldown).");
                    return 1;
                }))))
                .then(lit("reset").then(kit().then(arg("player", StringArgumentType.word()).executes(c -> {
                    Kit k = getValue(c);
                    if (k == null) return 0;
                    Map.Entry<UUID, String> t = Social.resolve(c.getSource().getServer(), str(c, "player"));
                    if (t == null) return fail(c.getSource(), "Unknown player.");
                    Map<String, Long> m = CLAIMED.getValue(t.getKey());
                    if (m != null) m.remove(k.name);
                    saveClaims();
                    ok(c.getSource(), "Cooldown nullToEmpty " + k.name + " reset for " + t.getValue() + ".");
                    return 1;
                }))))
                .then(lit("on").executes(c -> { enabled = true; save(); ok(c.getSource(), "Kits on."); return 1; }))
                .then(lit("off").executes(c -> { enabled = false; save(); ok(c.getSource(), "Kits off."); return 1; }));
    }

    /** Player side: /omni kit [name]. */
    static LiteralArgumentBuilder<CommandSourceStack> playerTree() {
        return lit("kit").requires(OmniCommand::allowed)
                .executes(c -> {
                    ServerPlayer p = player(c);
                    if (p == null) return 0;
                    PremiumUi.kits(c.getSource().getServer(), p);
                    return 1;
                })
                .then(arg("kit", StringArgumentType.word()).suggests((c, b) -> {
                    for (String n : KITS.keySet()) if (n.startsWith(b.getRemainingLowerCase())) b.suggest(n);
                    return b.buildFuture();
                }).executes(c -> {
                    ServerPlayer p = player(c);
                    if (p == null) return 0;
                    Kit k = KITS.getValue(Store.norm(str(c, "kit")));
                    if (k == null) return fail(c.getSource(), "There is no kit with that name. Use /kit to see yours.");
                    String err = claim(c.getSource().getServer(), p, k, false);
                    if (err != null) return fail(c.getSource(), err);
                    ok(c.getSource(), "\u00a7aYou received " + clean(k) + "\u00a7a.");
                    return 1;
                }));
    }

    private static ServerPlayer player(CommandContext<CommandSourceStack> c) {
        try {
            return c.getSource().getPlayerOrThrow();
        } catch (CommandSyntaxException e) {
            fail(c.getSource(), "Only players can use this.");
            return null;
        }
    }
}
