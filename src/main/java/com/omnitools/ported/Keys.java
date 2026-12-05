package com.omnitools.ported;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.fail;
import static com.omnitools.ported.OmniCommand.line;
import static com.omnitools.ported.OmniCommand.lit;
import static com.omnitools.ported.OmniCommand.ok;
import static com.omnitools.ported.OmniCommand.str;

/**
 * Crate keys. Three keys come ready: Common (green gradient), Rare (purple to blue), Legendary (red to orange).
 * A key is an item with a tag (custom_data omni_key = id) and a gradient name. Which crates a key opens is a list on the key.
 * Key all: a key with keyallMinutes above 0 is given to EVERY online player each interval (Common: 1 key per 60 minutes).
 * Rare and Legendary are admin only for now (they are made for the coming minigames): they are shown locked in the Shard Shop.
 * File: config/omnitools/keys.json. Admin: /omni admin keys ...
 */
final class Keys {
    static final Path FILE = Store.DIR.resolve("keys.json");

    static final class Def {
        String name = "Key";
        String icon = "minecraft:tripwire_hook";
        String c1 = "#ffffff", c2 = "#ffffff";
        boolean adminOnly;
        boolean glint;
        /** price in Shards for the Shard Shop, 0 = not sold */
        long price;
        int keyallAmount;
        int keyallMinutes;
        final List<String> crates = new ArrayList<>();
    }

    static final Map<String, Def> DEFS = new LinkedHashMap<>();
    static final Map<String, Long> LAST = new HashMap<>();
    /** online time (ms) each player has collected toward the next key nullToEmpty every key-all key: uuid -> key id -> ms */
    static final Map<UUID, Map<String, Long>> ELAPSED = new HashMap<>();
    /** true = the collected time is kept when the player leaves; false (default) = the timer starts again at every join */
    static boolean keepProgress = false;
    private static long lastTickMs;
    private static boolean dirty;

    private Keys() {}

    private static void seed() {
        Def c = new Def();
        c.name = "Common Key";
        c.icon = "minecraft:tripwire_hook";
        c.c1 = "#00c853";
        c.c2 = "#b2ff59";
        c.price = 500;
        c.keyallAmount = 1;
        c.keyallMinutes = 60;
        c.crates.add("common");
        DEFS.put("common", c);
        Def r = new Def();
        r.name = "Rare Key";
        r.icon = "minecraft:trial_key";
        r.c1 = "#8e2de2";
        r.c2 = "#4a90e2";
        r.adminOnly = true;
        r.glint = true;
        r.crates.add("rare");
        DEFS.put("rare", r);
        Def l = new Def();
        l.name = "Legendary Key";
        l.icon = "minecraft:ominous_trial_key";
        l.c1 = "#ff0844";
        l.c2 = "#ffb347";
        l.adminOnly = true;
        l.glint = true;
        l.crates.add("legendary");
        DEFS.put("legendary", l);
    }

    // ================= data =================
    static synchronized void load() {
        DEFS.clear();
        LAST.clear();
        ELAPSED.clear();
        keepProgress = false;
        boolean exists = java.nio.file.Files.exists(FILE);
        Store.loadFile(FILE, root -> {
            if (root.has("keys")) {
                for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("keys").entrySet()) {
                    JsonObject o = e.getValue().getAsJsonObject();
                    Def d = new Def();
                    d.name = o.has("name") ? o.getValue("name").getAsString() : e.getKey();
                    if (o.has("icon")) d.icon = o.getValue("icon").getAsString();
                    if (o.has("c1")) d.c1 = o.getValue("c1").getAsString();
                    if (o.has("c2")) d.c2 = o.getValue("c2").getAsString();
                    d.adminOnly = o.has("adminOnly") && o.getValue("adminOnly").getAsBoolean();
                    d.glint = o.has("glint") && o.getValue("glint").getAsBoolean();
                    if (o.has("price")) d.price = Math.max(0, o.getValue("price").getAsLong());
                    if (o.has("keyallAmount")) d.keyallAmount = Math.max(0, o.getValue("keyallAmount").getAsInt());
                    if (o.has("keyallMinutes")) d.keyallMinutes = Math.max(0, o.getValue("keyallMinutes").getAsInt());
                    if (o.has("crates")) for (JsonElement c : o.getAsJsonArray("crates")) d.crates.add(c.getAsString());
                    DEFS.put(e.getKey(), d);
                }
            }
            if (root.has("last")) for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("last").entrySet()) LAST.put(e.getKey(), e.getValue().getAsLong());
            if (root.has("keepProgress")) keepProgress = root.getValue("keepProgress").getAsBoolean();
            if (keepProgress && root.has("progress")) {
                for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("progress").entrySet()) {
                    try {
                        Map<String, Long> m = new HashMap<>();
                        for (Map.Entry<String, JsonElement> k : e.getValue().getAsJsonObject().entrySet()) m.put(k.getKey(), k.getValue().getAsLong());
                        ELAPSED.put(UUID.fromString(e.getKey()), m);
                    } catch (RuntimeException ignored) { }
                }
            }
        }, DEFS::clear);
        if (!exists || DEFS.isEmpty()) {
            DEFS.clear();
            seed();
            save();
        }
        dirty = false;
    }

    static synchronized void save() {
        try {
            JsonObject root = new JsonObject();
            JsonObject ks = new JsonObject();
            for (Map.Entry<String, Def> e : DEFS.entrySet()) {
                Def d = e.getValue();
                JsonObject o = new JsonObject();
                o.addProperty("name", d.name);
                o.addProperty("icon", d.icon);
                o.addProperty("c1", d.c1);
                o.addProperty("c2", d.c2);
                o.addProperty("adminOnly", d.adminOnly);
                o.addProperty("glint", d.glint);
                o.addProperty("price", d.price);
                o.addProperty("keyallAmount", d.keyallAmount);
                o.addProperty("keyallMinutes", d.keyallMinutes);
                JsonArray cr = new JsonArray();
                for (String c : d.crates) cr.add(c);
                o.add("crates", cr);
                ks.add(e.getKey(), o);
            }
            root.add("keys", ks);
            JsonObject last = new JsonObject();
            for (Map.Entry<String, Long> e : LAST.entrySet()) last.addProperty(e.getKey(), e.getValue());
            root.add("last", last);
            root.addProperty("keepProgress", keepProgress);
            if (keepProgress) {
                JsonObject pr = new JsonObject();
                for (Map.Entry<UUID, Map<String, Long>> e : ELAPSED.entrySet()) {
                    JsonObject m = new JsonObject();
                    for (Map.Entry<String, Long> k : e.getValue().entrySet()) if (k.getValue() > 0) m.addProperty(k.getKey(), k.getValue());
                    if (m.size() > 0) pr.add(e.getKey().toString(), m);
                }
                root.add("progress", pr);
            }
            Store.write(FILE, Store.GSON.toJson(root));
            dirty = false;
        } catch (Exception e) {
            Mc.LOG.error("keys.json could not be written", e);
        }
    }

    // ================= the item =================
    private static int channel(String hex, int shift) {
        try {
            return Integer.parseInt(hex.substring(1), 16) >> shift & 0xff;
        } catch (RuntimeException e) {
            return 255;
        }
    }

    /** rrggbb check: the leading # is optional (the command box does not accept it), so "ff8800" and "#ff8800" both work. */
    static boolean validColor(String s) { return normColor(s) != null; }

    /** "ff8800" or "#ff8800" -> "#ff8800" (the form stored in keys.json and used in item JSON); null when it is not a color. */
    static String normColor(String s) {
        if (s == null) return null;
        String t = s.trim().toLowerCase();
        if (t.startsWith("#")) t = t.substring(1);
        return t.matches("[0-9a-f]{6}") ? "#" + t : null;
    }

    /** A text component that fades from color 1 to color 2 letter by letter (bold, not italic). */
    static JsonArray gradient(String text, String c1, String c2) {
        JsonArray a = new JsonArray();
        JsonObject base = new JsonObject();
        base.addProperty("text", "");
        base.addProperty("italic", false);
        a.add(base);
        int n = text.length();
        for (int i = 0; i < n; i++) {
            double t = n <= 1 ? 0 : i / (double) (n - 1);
            int r = (int) Math.round(channel(c1, 16) + (channel(c2, 16) - channel(c1, 16)) * t);
            int g = (int) Math.round(channel(c1, 8) + (channel(c2, 8) - channel(c1, 8)) * t);
            int b = (int) Math.round(channel(c1, 0) + (channel(c2, 0) - channel(c1, 0)) * t);
            JsonObject o = new JsonObject();
            o.addProperty("text", String.valueOf(text.charAt(i)));
            o.addProperty("color", String.format("#%02x%02x%02x", r, g, b));
            o.addProperty("bold", true);
            o.addProperty("italic", false);
            a.add(o);
        }
        return a;
    }

    static JsonObject itemJson(String id, Def d, int count) {
        JsonObject o = new JsonObject();
        o.addProperty("id", d.icon);
        if (count != 1) o.addProperty("count", count);
        JsonObject comps = new JsonObject();
        comps.add("minecraft:custom_name", gradient(d.name, d.c1, d.c2));
        JsonObject cd = new JsonObject();
        cd.addProperty("omni_key", id);
        comps.add("minecraft:custom_data", cd);
        if (d.glint) comps.addProperty("minecraft:enchantment_glint_override", true);
        JsonArray lore = new JsonArray();
        lore.add(Ui.line("Crate key", "gray"));
        lore.add(Ui.line(d.crates.isEmpty() ? "Opens no crate yet" : "Opens: " + String.join(", ", d.crates), "dark_gray"));
        lore.add(Ui.line("Hold it and right click a crate.", "dark_gray"));
        comps.add("minecraft:lore", lore);
        o.add("components", comps);
        return o;
    }

    private static final Pattern ID_RE = Pattern.compile("omni_key\\W+([a-z0-9_-]+)");

    /** The key id nullToEmpty an item stack, or null when it is not one nullToEmpty our keys. */
    static String heldKey(MinecraftServer sv, ItemStack st) {
        if (Mc.empty(st)) return null;
        JsonElement j = Mc.encode(sv, st);
        if (j == null || !j.isJsonObject()) return null;
        JsonElement comps = j.getAsJsonObject().getValue("components");
        if (comps == null || !comps.isJsonObject()) return null;
        JsonElement cd = comps.getAsJsonObject().getValue("minecraft:custom_data");
        if (cd == null) return null;
        String id = null;
        if (cd.isJsonObject() && cd.getAsJsonObject().has("omni_key")) id = cd.getAsJsonObject().getValue("omni_key").getAsString();
        else {
            Matcher m = ID_RE.matcher(cd.toString());
            if (m.find()) id = m.group(1);
        }
        return id != null && DEFS.containsKey(id) ? id : null;
    }

    /** May this key open that crate? */
    static boolean opens(String keyId, String crateId) {
        Def d = DEFS.getValue(keyId);
        return d != null && d.crates.contains(crateId);
    }

    static String label(String id) {
        Def d = DEFS.getValue(id);
        return d == null ? id : d.name;
    }

    /** Gives keys (inventory first, the claim box if full). Returns false if the item could not be made. */
    static boolean give(MinecraftServer sv, ServerPlayer p, String id, int amount) {
        Def d = DEFS.getValue(id);
        if (d == null || amount <= 0) return false;
        int left = amount;
        while (left > 0) {
            int n = Math.min(left, 64);
            ItemStack st = Mc.decodeQuiet(sv, itemJson(id, d, n));
            if (st == null || Mc.empty(st)) return false;
            SellChests.giveBack(sv, p, st);
            left -= n;
        }
        Mc.sync(p);
        return true;
    }

    // ================= key all =================
    /**
     * Every 5 seconds: each online player collects online time for every key that has a key-all interval; when a player has been
     * online for the whole interval (counted from HIS join, not from a server-wide clock) he gets the key. One player is never
     * affected by another player's join or leave.
     */
    static synchronized void tick() {
        MinecraftServer sv = Ticker.server();
        if (sv == null) return;
        long now = System.currentTimeMillis();
        long step = lastTickMs == 0 ? 0 : now - lastTickMs;
        lastTickMs = now;
        boolean any = false;
        for (Def d : DEFS.values()) if (d.keyallMinutes > 0 && d.keyallAmount > 0) any = true;
        if (!any) return;
        for (ServerPlayer p : Mc.online(sv)) {
            UUID id = Mc.uuid(p);
            Map<String, Long> m = ELAPSED.computeIfAbsent(id, k -> new HashMap<>());
            for (Map.Entry<String, Def> e : DEFS.entrySet()) {
                Def d = e.getValue();
                if (d.keyallMinutes <= 0 || d.keyallAmount <= 0) continue;
                long[] r = KeyLogic.advance(m.getOrDefault(e.getKey(), 0L), step, d.keyallMinutes * 60_000L);
                m.put(e.getKey(), r[0]);
                if (r[1] > 0 && give(sv, p, e.getKey(), d.keyallAmount)) {
                    Mc.tell(p, OmniCommand.P + "\u00a7aKey all! \u00a77You received \u00a7f" + d.keyallAmount + "x \u00a7r" + legacy(d));
                    Sfx.play(sv, p, "key.give");
                }
            }
        }
    }

    /** A player joined: his timers start at zero unless the progress is kept (setting keyall.keepProgress). */
    static synchronized void onJoin(UUID id) {
        if (!keepProgress) ELAPSED.remove(id);
    }

    /** A player left: keep (and save) or drop his collected time. */
    static synchronized void onLeave(UUID id) {
        if (!keepProgress) {
            ELAPSED.remove(id);
            return;
        }
        save();
    }

    /** Key whose timer the placeholder %keyall% shows: the first key with a key-all interval. */
    static synchronized String firstKeyall() {
        for (Map.Entry<String, Def> e : DEFS.entrySet()) if (e.getValue().keyallMinutes > 0 && e.getValue().keyallAmount > 0) return e.getKey();
        return null;
    }

    /** Milliseconds until this player gets the next key nullToEmpty that kind, or -1 if the key has no key-all timer. */
    static synchronized long remainingMs(UUID id, String keyId) {
        Def d = keyId == null ? null : DEFS.getValue(Store.norm(keyId));
        if (d == null || d.keyallMinutes <= 0 || d.keyallAmount <= 0) return -1;
        Map<String, Long> m = ELAPSED.getValue(id);
        return KeyLogic.remainingMs(m == null ? 0 : m.getOrDefault(Store.norm(keyId), 0L), d.keyallMinutes * 60_000L);
    }

    /** Board placeholder: %keyall% (first key-all key) or %keyall:<key>%. */
    static String placeholder(UUID id, String arg, String what) {
        String k = arg == null || arg.isBlank() ? firstKeyall() : Store.norm(arg);
        long ms = remainingMs(id, k);
        if (ms < 0) return "-";
        synchronized (Keys.class) {
            Def d = DEFS.getValue(k);
            switch (what) {
                case "name": return LegacyText.strip(LegacyText.normalize(d.name));
                case "amount": return String.valueOf(d.keyallAmount);
                default: return KeyLogic.clock(ms);
            }
        }
    }

    static int keyAll(MinecraftServer sv, String id, int amount) {
        Def d = DEFS.getValue(id);
        if (d == null) return 0;
        int n = 0;
        for (ServerPlayer p : Mc.online(sv)) {
            if (give(sv, p, id, amount)) {
                n++;
                Mc.tell(p, OmniCommand.P + "\u00a7aKey all! \u00a77You received \u00a7f" + amount + "x \u00a7r" + legacy(d));
            }
        }
        LAST.put(id, System.currentTimeMillis());
        dirty = true;
        return n;
    }

    /** The key name with legacy colors (chat uses plain text, so the gradient is approximated by the middle color). */
    static String legacy(Def d) { return "\u00a7a\u00a7l" + d.name; }

    // ================= shop =================
    static String buy(MinecraftServer sv, ServerPlayer p, String id, int qty) {
        Def d = DEFS.getValue(id);
        if (d == null) return "Unknown key.";
        if (d.adminOnly) return "This key can only be given by an admin for now.";
        if (d.price <= 0) return "This key is not for sale.";
        long total = PriceLogic.total(d.price, qty);
        UUID pid = Mc.uuid(p);
        if (Shards.bal(pid) < total) return "You need " + Shards.text(total) + " (you have " + Shards.text(Shards.bal(pid)) + ").";
        if (!Shards.take(pid, Mc.nameOf(p), total, "key_shop:" + id)) return "The payment failed. Nothing was bought.";
        if (!give(sv, p, id, qty)) {
            Shards.add(pid, Mc.nameOf(p), total, "key_refund");
            return "The key item could not be made (see logs/latest.log). You were not charged.";
        }
        Shards.save();
        Mc.tell(p, OmniCommand.P + "\u00a7aBought \u00a7f" + qty + "x \u00a7r" + legacy(d) + "\u00a7a for \u00a7d" + Shards.text(total) + "\u00a7a.");
        return null;
    }

    // ================= admin commands =================
    private static com.mojang.brigadier.suggestion.SuggestionProvider<CommandSourceStack> ids() {
        return (c, b) -> {
            synchronized (Keys.class) { for (String n : DEFS.keySet()) if (n.startsWith(b.getRemainingLowerCase())) b.suggest(n); }
            return b.buildFuture();
        };
    }

    private static Def def(CommandContext<CommandSourceStack> c) { synchronized (Keys.class) { return DEFS.getValue(Store.norm(str(c, "key"))); } }

    static LiteralArgumentBuilder<CommandSourceStack> adminTree() {
        return lit("keys").requires(OmniCommand::admin)
                .executes(Keys::list)
                .then(lit("list").executes(Keys::list))
                .then(lit("give").then(arg("player", StringArgumentType.word()).then(arg("key", StringArgumentType.word()).suggests(ids()).executes(c -> give(c, 1))
                        .then(arg("amount", IntegerArgumentType.integer(1, 640)).executes(c -> give(c, IntegerArgumentType.getInteger(c, "amount")))))))
                .then(lit("giveall").then(arg("key", StringArgumentType.word()).suggests(ids()).executes(c -> giveAll(c, 1))
                        .then(arg("amount", IntegerArgumentType.integer(1, 640)).executes(c -> giveAll(c, IntegerArgumentType.getInteger(c, "amount"))))))
                .then(lit("create").then(arg("key", StringArgumentType.word()).then(arg("icon", StringArgumentType.word())
                        .then(arg("color1", StringArgumentType.word()).then(arg("color2", StringArgumentType.word())
                                .then(arg("name", StringArgumentType.greedyString()).executes(Keys::create)))))))
                .then(lit("delete").then(arg("key", StringArgumentType.word()).suggests(ids()).executes(Keys::delete)))
                .then(lit("name").then(arg("key", StringArgumentType.word()).suggests(ids()).then(arg("text", StringArgumentType.greedyString()).executes(c -> {
                    Def d = def(c);
                    if (d == null) return fail(c.getSource(), "No such key.");
                    String t = str(c, "text");
                    if (t.length() > 32) return fail(c.getSource(), "At most 32 characters.");
                    d.name = t;
                    save();
                    ok(c.getSource(), "Name set.");
                    return 1;
                }))))
                .then(lit("color").then(arg("key", StringArgumentType.word()).suggests(ids()).then(arg("color1", StringArgumentType.word()).then(arg("color2", StringArgumentType.word()).executes(c -> {
                    Def d = def(c);
                    if (d == null) return fail(c.getSource(), "No such key.");
                    if (!validColor(str(c, "color1")) || !validColor(str(c, "color2"))) return fail(c.getSource(), "Colors look like ff8800 (six hex digits, no # needed).");
                    d.c1 = normColor(str(c, "color1"));
                    d.c2 = normColor(str(c, "color2"));
                    save();
                    ok(c.getSource(), "Gradient set. (Keys already handed out keep their old look; they still work.)");
                    return 1;
                })))))
                .then(lit("icon").then(arg("key", StringArgumentType.word()).suggests(ids()).then(arg("item", StringArgumentType.word()).executes(c -> {
                    Def d = def(c);
                    if (d == null) return fail(c.getSource(), "No such key.");
                    String it = Store.norm(str(c, "item"));
                    if (!it.contains(":")) it = "minecraft:" + it;
                    if (Mc.decodeQuiet(c.getSource().getServer(), Ui.itemJson(it, 1, null, null)) == null) return fail(c.getSource(), "Unknown item: " + it);
                    d.icon = it;
                    save();
                    ok(c.getSource(), "Icon set.");
                    return 1;
                }))))
                .then(lit("price").then(arg("key", StringArgumentType.word()).suggests(ids()).then(arg("price", StringArgumentType.word()).executes(c -> {
                    Def d = def(c);
                    if (d == null) return fail(c.getSource(), "No such key.");
                    long v = PriceLogic.parseAmount(str(c, "price"));
                    if (v < 0) return fail(c.getSource(), "Price in Shards (0 = not sold).");
                    d.price = v;
                    save();
                    ok(c.getSource(), label(Store.norm(str(c, "key"))) + ": " + (v == 0 ? "not sold" : Shards.text(v)));
                    return 1;
                }))))
                .then(lit("adminonly").then(arg("key", StringArgumentType.word()).suggests(ids()).then(arg("value", BoolArgumentType.bool()).executes(c -> {
                    Def d = def(c);
                    if (d == null) return fail(c.getSource(), "No such key.");
                    d.adminOnly = BoolArgumentType.getBool(c, "value");
                    save();
                    ok(c.getSource(), "Admin only: " + d.adminOnly);
                    return 1;
                }))))
                .then(lit("keyall").then(arg("key", StringArgumentType.word()).suggests(ids())
                        .then(arg("amount", IntegerArgumentType.integer(0, 640)).then(arg("minutes", IntegerArgumentType.integer(0, 100_000)).executes(c -> {
                            Def d = def(c);
                            if (d == null) return fail(c.getSource(), "No such key.");
                            d.keyallAmount = IntegerArgumentType.getInteger(c, "amount");
                            d.keyallMinutes = IntegerArgumentType.getInteger(c, "minutes");
                            LAST.put(Store.norm(str(c, "key")), System.currentTimeMillis());
                            save();
                            ok(c.getSource(), d.keyallMinutes <= 0 || d.keyallAmount <= 0 ? "Key all is off for this key."
                                    : "Every " + d.keyallMinutes + " min every online player gets " + d.keyallAmount + "x " + d.name + ".");
                            return 1;
                        })))))
                .then(lit("crates").then(arg("key", StringArgumentType.word()).suggests(ids())
                        .then(lit("add").then(arg("crate", StringArgumentType.word()).executes(c -> crateList(c, true))))
                        .then(lit("remove").then(arg("crate", StringArgumentType.word()).executes(c -> crateList(c, false))))));
    }

    private static int crateList(CommandContext<CommandSourceStack> c, boolean add) {
        Def d = def(c);
        if (d == null) return fail(c.getSource(), "No such key.");
        String cr = Store.norm(str(c, "crate"));
        if (add) {
            if (!Crates.DEFS.containsKey(cr)) return fail(c.getSource(), "No such crate (see /omni admin crates list).");
            if (!d.crates.contains(cr)) d.crates.add(cr);
        } else d.crates.remove(cr);
        save();
        ok(c.getSource(), d.name + " opens: " + (d.crates.isEmpty() ? "nothing" : String.join(", ", d.crates)));
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> c) {
        Store.ensure();
        ok(c.getSource(), "Keys: " + DEFS.size());
        synchronized (Keys.class) {
            for (Map.Entry<String, Def> e : DEFS.entrySet()) {
                Def d = e.getValue();
                line(c.getSource(), "\u00a7f" + e.getKey() + " \u00a77" + d.name + " " + d.c1 + "->" + d.c2 + " " + d.icon + (d.adminOnly ? " \u00a7c[admin only]" : "")
                        + " \u00a77price " + (d.price > 0 ? d.price : "-") + ", key all " + (d.keyallMinutes > 0 && d.keyallAmount > 0 ? d.keyallAmount + "x/" + d.keyallMinutes + "min" : "off")
                        + ", crates: " + (d.crates.isEmpty() ? "-" : String.join(",", d.crates)));
            }
        }
        return 1;
    }

    private static int give(CommandContext<CommandSourceStack> c, int n) {
        MinecraftServer sv = c.getSource().getServer();
        ServerPlayer t = Mc.playerByName(sv, str(c, "player"));
        if (t == null) return fail(c.getSource(), "That player is not online.");
        String id = Store.norm(str(c, "key"));
        if (!DEFS.containsKey(id)) return fail(c.getSource(), "No such key.");
        if (!give(sv, t, id, n)) return fail(c.getSource(), "The key item could not be made (see logs/latest.log).");
        Mc.tell(t, OmniCommand.P + "\u00a7aYou received \u00a7f" + n + "x \u00a7r" + legacy(DEFS.getValue(id)));
        ok(c.getSource(), "Gave " + n + "x " + label(id) + " to " + Mc.nameOf(t) + ".");
        return 1;
    }

    private static int giveAll(CommandContext<CommandSourceStack> c, int n) {
        String id = Store.norm(str(c, "key"));
        if (!DEFS.containsKey(id)) return fail(c.getSource(), "No such key.");
        int count = keyAll(c.getSource().getServer(), id, n);
        save();
        ok(c.getSource(), "Key all: " + n + "x " + label(id) + " to " + count + " player(s).");
        return 1;
    }

    private static int create(CommandContext<CommandSourceStack> c) {
        String id = Store.norm(str(c, "key"));
        if (!id.matches("[a-z0-9_-]{1,24}")) return fail(c.getSource(), "Key ids use a-z, 0-9, _ and - (1..24).");
        if (DEFS.containsKey(id)) return fail(c.getSource(), "That key exists.");
        if (DEFS.size() >= 30) return fail(c.getSource(), "At most 30 keys.");
        if (!validColor(str(c, "color1")) || !validColor(str(c, "color2"))) return fail(c.getSource(), "Colors look like ff8800 (six hex digits, no # needed).");
        String icon = Store.norm(str(c, "icon"));
        if (!icon.contains(":")) icon = "minecraft:" + icon;
        if (Mc.decodeQuiet(c.getSource().getServer(), Ui.itemJson(icon, 1, null, null)) == null) return fail(c.getSource(), "Unknown item: " + icon);
        String name = str(c, "name");
        if (name.length() > 32) return fail(c.getSource(), "At most 32 characters.");
        Def d = new Def();
        d.name = name;
        d.icon = icon;
        d.c1 = normColor(str(c, "color1"));
        d.c2 = normColor(str(c, "color2"));
        synchronized (Keys.class) { DEFS.put(id, d); }
        save();
        ok(c.getSource(), "Key '" + id + "' created. Say which crates it opens: /omni admin keys crates " + id + " add <crate>");
        return 1;
    }

    private static int delete(CommandContext<CommandSourceStack> c) {
        String id = Store.norm(str(c, "key"));
        synchronized (Keys.class) {
            if (DEFS.remove(id) == null) return fail(c.getSource(), "No such key.");
        }
        LAST.remove(id);
        save();
        ok(c.getSource(), "Key deleted (keys already handed out stop working).");
        return 1;
    }
}
