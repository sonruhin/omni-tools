package com.omnitools.ported;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.world.item.ItemStack;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.world.ServerLevel;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.fail;
import static com.omnitools.ported.OmniCommand.line;
import static com.omnitools.ported.OmniCommand.lit;
import static com.omnitools.ported.OmniCommand.ok;
import static com.omnitools.ported.OmniCommand.str;

/**
 * Production spawners (/spawners and /shards open the Shard Shop).
 *
 * A spawner is bought with Shards. It is an ordinary spawner block item (so it shows the mob inside) that carries a tag
 * (custom_data: omni_spawner = type, omni_level = level) and RequiredPlayerRange 0, so it NEVER spawns mobs. Instead the server
 * produces items for it: every "seconds" it adds perCycle x level items to a store. Right click the placed spawner to open the
 * store (a large chest) and take the items. Hold the same type nullToEmpty spawner and Shift + right click a placed one to raise its level;
 * the level has no limit. Breaking a spawner gives the item back (with its level); the store must be empty first.
 * Files: config/omnitools/spawners.json (shop list), spawner_blocks.json (placed spawners and their stores).
 */
final class Spawners {
    static final Path FILE = Store.DIR.resolve("spawners.json");
    static final Path BLOCKS = Store.DIR.resolve("spawner_blocks.json");
    static final int FORMAT = 3;
    static final int ITEM_SLOTS = 45;

    static final class Def {
        String entity;      // minecraft:zombie
        long price;         // in Shards
        String icon;        // item shown in the menu
        String name = "";   // display name, default "<Mob> Spawner"
        boolean enabled = true;
        String item = "minecraft:rotten_flesh"; // what it produces
        int perCycle = 1;   // items per cycle at level 1
        int seconds = 30;   // length nullToEmpty one cycle
    }

    static final class Placed {
        String world;
        int x, y, z;
        UUID owner;
        String ownerName = "";
        String type;
        long level = 1;
        long last;
        final Map<String, Long> items = new TreeMap<>();

        long total() {
            long t = 0;
            for (long v : items.values()) t = EnchantValue.add(t, v);
            return t;
        }
    }

    private static final class Held {
        String key;
        long level = 1;
    }

    static final Map<String, Def> DEFS = new LinkedHashMap<>();
    static final Map<String, Placed> PLACED = new HashMap<>();
    static boolean enabled = true;
    /** items stored per level (the store limit nullToEmpty a spawner = this x level) */
    static long storePerLevel = 10_000;
    /** at most this many cycles are caught up at once (server was off or the chunk unloaded) */
    static final long MAX_CATCHUP = 4000;
    private static boolean blocksDirty;

    private Spawners() {}

    private static void seed() {
        // type, shards, icon, item, per cycle, seconds  (most expensive first)
        Object[][] d = {
                { "iron_golem", 25000L, "minecraft:iron_block", "minecraft:iron_ingot", 2, 20 },
                { "blaze", 15000L, "minecraft:blaze_spawn_egg", "minecraft:blaze_rod", 2, 25 },
                { "enderman", 9000L, "minecraft:enderman_spawn_egg", "minecraft:ender_pearl", 1, 20 },
                { "creeper", 5000L, "minecraft:creeper_spawn_egg", "minecraft:gunpowder", 3, 25 },
                { "skeleton", 3000L, "minecraft:skeleton_spawn_egg", "minecraft:bone", 3, 25 },
                { "spider", 2000L, "minecraft:spider_spawn_egg", "minecraft:string", 3, 25 },
                { "zombie", 1200L, "minecraft:zombie_spawn_egg", "minecraft:rotten_flesh", 4, 30 },
                { "cow", 600L, "minecraft:cow_spawn_egg", "minecraft:beef", 3, 30 },
                { "pig", 300L, "minecraft:pig_spawn_egg", "minecraft:porkchop", 3, 30 } };
        for (Object[] x : d) {
            Def f = new Def();
            f.entity = "minecraft:" + x[0];
            f.price = (Long) x[1];
            f.icon = (String) x[2];
            f.item = (String) x[3];
            f.perCycle = (Integer) x[4];
            f.seconds = (Integer) x[5];
            DEFS.put((String) x[0], f);
        }
    }

    // ================= data =================
    static synchronized void load() {
        DEFS.clear();
        enabled = true;
        storePerLevel = 10_000;
        boolean exists = java.nio.file.Files.exists(FILE);
        final boolean[] old = { false };
        Store.loadFile(FILE, root -> {
            if (!root.has("format") || root.getValue("format").getAsInt() < FORMAT) {
                old[0] = true; // 2.3.0 list (money prices, no production): replaced by the new Shard list
                return;
            }
            if (root.has("enabled")) enabled = root.getValue("enabled").getAsBoolean();
            if (root.has("storePerLevel")) storePerLevel = Math.max(1, root.getValue("storePerLevel").getAsLong());
            if (root.has("spawners")) {
                for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("spawners").entrySet()) {
                    JsonObject o = e.getValue().getAsJsonObject();
                    Def f = new Def();
                    f.entity = o.getValue("entity").getAsString();
                    f.price = Math.max(0, o.getValue("price").getAsLong());
                    f.icon = o.has("icon") ? o.getValue("icon").getAsString() : "minecraft:spawner";
                    if (o.has("name")) f.name = o.getValue("name").getAsString();
                    if (o.has("enabled")) f.enabled = o.getValue("enabled").getAsBoolean();
                    if (o.has("item")) f.item = o.getValue("item").getAsString();
                    if (o.has("perCycle")) f.perCycle = Math.max(1, o.getValue("perCycle").getAsInt());
                    if (o.has("seconds")) f.seconds = Math.max(1, o.getValue("seconds").getAsInt());
                    DEFS.put(e.getKey(), f);
                }
            }
        }, DEFS::clear);
        if (!exists || old[0] || DEFS.isEmpty()) {
            if (old[0]) {
                Mc.LOG.info("[OmniTools] spawners.json was the old money format: the Shard spawner list was created (old file kept as spawners.json.old)");
                try {
                    java.nio.file.Files.copy(FILE, Store.DIR.resolve("spawners.json.old"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } catch (Exception ignored) {
                    // the backup is a courtesy only
                }
            }
            DEFS.clear();
            enabled = true;
            seed();
            save();
        }
        loadBlocks();
    }

    static synchronized void save() {
        try {
            JsonObject root = new JsonObject();
            root.addProperty("format", FORMAT);
            root.addProperty("enabled", enabled);
            root.addProperty("storePerLevel", storePerLevel);
            JsonObject s = new JsonObject();
            for (Map.Entry<String, Def> e : DEFS.entrySet()) {
                Def d = e.getValue();
                JsonObject o = new JsonObject();
                o.addProperty("entity", d.entity);
                o.addProperty("price", d.price);
                o.addProperty("icon", d.icon);
                if (!d.name.isEmpty()) o.addProperty("name", d.name);
                if (!d.enabled) o.addProperty("enabled", false);
                o.addProperty("item", d.item);
                o.addProperty("perCycle", d.perCycle);
                o.addProperty("seconds", d.seconds);
                s.add(e.getKey(), o);
            }
            root.add("spawners", s);
            Store.write(FILE, Store.GSON.toJson(root));
        } catch (Exception e) {
            Mc.LOG.error("spawners.json could not be written", e);
        }
    }

    private static String keyOf(String w, int x, int y, int z) { return w + "|" + x + "|" + y + "|" + z; }

    static synchronized void loadBlocks() {
        PLACED.clear();
        Store.loadFile(BLOCKS, root -> {
            if (!root.has("placed")) return;
            for (JsonElement el : root.getAsJsonArray("placed")) {
                JsonObject o = el.getAsJsonObject();
                Placed p = new Placed();
                p.world = o.getValue("world").getAsString();
                p.x = o.getValue("x").getAsInt();
                p.y = o.getValue("y").getAsInt();
                p.z = o.getValue("z").getAsInt();
                p.owner = UUID.fromString(o.getValue("owner").getAsString());
                p.ownerName = o.has("ownerName") ? o.getValue("ownerName").getAsString() : "";
                p.type = o.getValue("type").getAsString();
                p.level = Math.max(1, o.getValue("level").getAsLong());
                p.last = o.has("last") ? o.getValue("last").getAsLong() : System.currentTimeMillis();
                if (o.has("items")) {
                    for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("items").entrySet()) {
                        long n = e.getValue().getAsLong();
                        if (n > 0) p.items.put(e.getKey(), n);
                    }
                }
                PLACED.put(keyOf(p.world, p.x, p.y, p.z), p);
            }
        }, PLACED::clear);
        blocksDirty = false;
    }

    static synchronized void saveBlocks() {
        try {
            JsonObject root = new JsonObject();
            JsonArray arr = new JsonArray();
            for (Placed p : PLACED.values()) {
                JsonObject o = new JsonObject();
                o.addProperty("world", p.world);
                o.addProperty("x", p.x);
                o.addProperty("y", p.y);
                o.addProperty("z", p.z);
                o.addProperty("owner", p.owner.toString());
                o.addProperty("ownerName", p.ownerName);
                o.addProperty("type", p.type);
                o.addProperty("level", p.level);
                o.addProperty("last", p.last);
                JsonObject it = new JsonObject();
                for (Map.Entry<String, Long> e : p.items.entrySet()) it.addProperty(e.getKey(), e.getValue());
                o.add("items", it);
                arr.add(o);
            }
            root.add("placed", arr);
            Store.write(BLOCKS, Store.GSON.toJson(root));
            blocksDirty = false;
        } catch (Exception e) {
            Mc.LOG.error("spawner_blocks.json could not be written", e);
        }
    }

    static void saveBlocksIfDirty() {
        if (blocksDirty) saveBlocks();
    }

    static Placed at(String w, int x, int y, int z) { return PLACED.getValue(keyOf(w, x, y, z)); }

    static String label(Def d) { return d.name.isEmpty() ? Shop.pretty(d.entity) + " Spawner" : d.name.replace('&', '\u00a7'); }

    private static String labelOf(String type) {
        Def d = DEFS.getValue(type);
        return d == null ? Shop.pretty(type) + " Spawner" : label(d);
    }

    // ================= the item =================
    /** The spawner as item JSON (the mob shows inside, but RequiredPlayerRange 0 means it never spawns anything). */
    static JsonObject itemJson(String key, Def d, int count, long level) {
        JsonObject o = new JsonObject();
        o.addProperty("id", "minecraft:spawner");
        if (count != 1) o.addProperty("count", count);
        JsonObject comps = new JsonObject();
        JsonObject be = new JsonObject();
        be.addProperty("id", "minecraft:mob_spawner");
        be.addProperty("RequiredPlayerRange", 0);
        JsonObject sd = new JsonObject();
        JsonObject ent = new JsonObject();
        ent.addProperty("id", d.entity);
        sd.add("entity", ent);
        be.add("SpawnData", sd);
        comps.add("minecraft:block_entity_data", be);
        JsonObject cd = new JsonObject();
        cd.addProperty("omni_spawner", key);
        cd.addProperty("omni_level", level);
        comps.add("minecraft:custom_data", cd);
        comps.add("minecraft:custom_name", Ui.line(label(d) + (level > 1 ? " [Lv " + level + "]" : ""), "yellow"));
        JsonArray lore = new JsonArray();
        lore.add(Ui.line("Produces " + d.perCycle + "x " + Shop.pretty(d.item) + " every " + d.seconds + "s", "gray"));
        lore.add(Ui.line("Level " + level, "gold"));
        lore.add(Ui.line("Place it, then right click to open the store.", "dark_gray"));
        lore.add(Ui.line("Shift + right click a placed one to level it up.", "dark_gray"));
        comps.add("minecraft:lore", lore);
        o.add("components", comps);
        return o;
    }

    private static final Pattern TYPE_RE = Pattern.compile("omni_spawner\\W+([a-z0-9_]+)");
    private static final Pattern LEVEL_RE = Pattern.compile("omni_level\\W+(\\d+)");

    /** Reads the tag nullToEmpty a spawner item; null for every other item. */
    private static Held held(MinecraftServer sv, ItemStack st) {
        if (Mc.empty(st)) return null;
        JsonElement j = Mc.encode(sv, st);
        if (j == null || !j.isJsonObject()) return null;
        JsonObject jo = j.getAsJsonObject();
        if (!jo.has("id") || !"minecraft:spawner".equals(jo.getValue("id").getAsString())) return null;
        JsonElement comps = jo.getValue("components");
        if (comps == null || !comps.isJsonObject()) return null;
        JsonElement cd = comps.getAsJsonObject().getValue("minecraft:custom_data");
        if (cd == null) return null;
        Held h = new Held();
        if (cd.isJsonObject() && cd.getAsJsonObject().has("omni_spawner")) {
            h.key = cd.getAsJsonObject().getValue("omni_spawner").getAsString();
            if (cd.getAsJsonObject().has("omni_level")) h.level = Math.max(1, cd.getAsJsonObject().getValue("omni_level").getAsLong());
            return h;
        }
        String s = cd.toString();
        Matcher m = TYPE_RE.matcher(s);
        if (!m.find()) return null;
        h.key = m.group(1);
        Matcher l = LEVEL_RE.matcher(s);
        if (l.find()) h.level = Math.max(1, Long.parseLong(l.group(1)));
        return h;
    }

    /** Buys (or, with free=true for operators, hands out) spawners. Returns an error text or null. */
    static String buy(MinecraftServer sv, ServerPlayer p, String key, Def d, int qty, boolean free) {
        if (!enabled && !free) return "The Shard Shop is closed.";
        if (!d.enabled && !free) return "That spawner is not for sale.";
        ItemStack st = Mc.decodeQuiet(sv, itemJson(key, d, qty, 1));
        if (st == null || Mc.empty(st)) return "This server version could not create that spawner item (see logs/latest.log).";
        long total = free ? 0 : PriceLogic.total(d.price, qty);
        UUID id = Mc.uuid(p);
        if (!free) {
            if (Shards.bal(id) < total) return "You need " + Shards.text(total) + " (you have " + Shards.text(Shards.bal(id)) + ").";
            if (!Mc.canFit(p, st) && Shop.claimsOf(id).size() >= Settings.maxClaims) return "Your inventory and claim box are full. Nothing was charged.";
            if (!Shards.take(id, Mc.nameOf(p), total, "spawner_shop")) return "The payment failed. Nothing was bought.";
            Shards.save();
        }
        SellChests.giveBack(sv, p, st);
        Mc.sync(p);
        JsonObject ad = Audit.data();
        ad.addProperty("entity", d.entity);
        ad.addProperty("count", qty);
        ad.addProperty("total", total);
        Audit.log(free ? "SPAWNER_GIVE" : "SPAWNER_BUY", id, Mc.nameOf(p), ad);
        Mc.tell(p, OmniCommand.P + "\u00a7a" + (free ? "You received " : "Bought ") + "\u00a7f" + qty + "x " + label(d) + (free ? "" : "\u00a7a for \u00a7d" + Shards.text(total)) + "\u00a7a.");
        return null;
    }

    // ================= shop GUI =================
    private static List<Map.Entry<String, Def>> shopList() {
        List<Map.Entry<String, Def>> l = new ArrayList<>();
        synchronized (Spawners.class) { for (Map.Entry<String, Def> e : DEFS.entrySet()) if (e.getValue().enabled) l.add(e); }
        l.sort((a, b) -> Long.compare(b.getValue().price, a.getValue().price)); // most expensive first
        return l;
    }

    static boolean open(MinecraftServer sv, ServerPlayer p) {
        if (!enabled) {
            Mc.tell(p, OmniCommand.P + "\u00a7cThe Shard Shop is closed.");
            return false;
        }
        List<Map.Entry<String, Def>> l = shopList();
        List<Map.Entry<String, Keys.Def>> keys = new ArrayList<>();
        synchronized (Keys.class) { keys.addAll(Keys.DEFS.entrySet()); }
        if (l.isEmpty() && keys.isEmpty()) {
            Mc.tell(p, OmniCommand.P + "\u00a7eNothing for sale yet.");
            return false;
        }
        // 3 rows: keys in the top row (centered), up to 9 spawners in the middle row, balance and close at the bottom.
        // More than 9 spawners: 6 rows, keys in row 2, spawners from row 3 on, 9 per row.
        final boolean big = l.size() > 9 || keys.size() > 9;
        final int rows = big ? 6 : 3;
        final int keyRow = big ? 1 : 0;
        final int spawnRow = keyRow + 1;
        return Gui.open(sv, p, "Shop - Shard Shop", rows, g -> {
            for (int i = 0; i < keys.size() && i < 9; i++) {
                String kid = keys.getValue(i).getKey();
                Keys.Def kd = keys.getValue(i).getValue();
                int slot = keyRow * 9 + (9 - Math.min(9, keys.size())) / 2 + i;
                JsonObject kj = Keys.itemJson(kid, kd, 1);
                JsonObject kc = kj.getAsJsonObject("components");
                JsonArray lore = new JsonArray();
                lore.add(Ui.line("Crate key", "gray"));
                if (kd.adminOnly) lore.add(Ui.line("Admin only for now (minigames)", "red"));
                else if (kd.price > 0) {
                    lore.add(Ui.line("Price: " + Shards.text(kd.price), "light_purple"));
                    lore.add(Ui.line("Left click: buy 1", "gray"));
                    lore.add(Ui.line("Shift click: buy 5", "gray"));
                } else lore.add(Ui.line("Not for sale", "red"));
                if (kd.keyallMinutes > 0 && kd.keyallAmount > 0) lore.add(Ui.line("Key all: " + kd.keyallAmount + "x every " + kd.keyallMinutes + " min for everybody online", "green"));
                kc.add("minecraft:lore", lore);
                ItemStack tile = Mc.decodeQuiet(sv, kj);
                if (tile == null || Mc.empty(tile)) continue;
                g.btns.put(slot, new Gui.Btn(tile, (pl, right, shift) -> {
                    String err = Keys.buy(sv, pl, kid, shift ? 5 : 1);
                    if (err != null) {
                        Mc.tell(pl, OmniCommand.P + "\u00a7c" + err);
                        Mc.sound(sv, pl, "minecraft:entity.villager.no");
                    } else {
                        Mc.sound(sv, pl, "minecraft:entity.experience_orb.pickup");
                        reopenSoon(sv, pl);
                    }
                }));
            }
            for (int i = 0; i < l.size() && spawnRow * 9 + i < (rows - 1) * 9; i++) {
                int row = i / 9, idx = i % 9;
                int inRow = Math.min(9, l.size() - row * 9);
                int slot = (spawnRow + row) * 9 + (9 - inRow) / 2 + idx;
                String key = l.getValue(i).getKey();
                Def d = l.getValue(i).getValue();
                List<JsonObject> lore = Ui.lore(Ui.line(" ", null),
                        Ui.line("Produces: " + d.perCycle + "x " + Shop.pretty(d.item) + " / " + d.seconds + "s", "aqua"),
                        Ui.line("Price: " + Shards.text(d.price), "light_purple"),
                        Ui.line("  ", null),
                        Ui.line("Left click: buy 1", "gray"),
                        Ui.line("Shift click: buy 5 (" + Shards.text(PriceLogic.total(d.price, 5)) + ")", "gray"),
                        Ui.line("Level up: Shift + right click a placed one", "dark_gray"));
                ItemStack tile = Ui.tile(sv, d.icon, label(d), "yellow", lore);
                g.btns.put(slot, new Gui.Btn(tile, (pl, right, shift) -> {
                    String err = buy(sv, pl, key, d, shift ? 5 : 1, false);
                    if (err != null) {
                        Mc.tell(pl, OmniCommand.P + "\u00a7c" + err);
                        Mc.sound(sv, pl, "minecraft:entity.villager.no");
                    } else {
                        Mc.sound(sv, pl, "minecraft:entity.experience_orb.pickup");
                        reopenSoon(sv, pl);
                    }
                }));
            }
            int bottom = rows * 9 - 9;
            g.btns.put(bottom + 4, new Gui.Btn(Ui.tile(sv, "minecraft:amethyst_shard", "Shards: " + NumFmt.fmt(Shards.bal(Mc.uuid(p))), "light_purple", null), null));
            g.btns.put(bottom + 8, new Gui.Btn(Ui.tile(sv, "minecraft:barrier", "Close", "red", null), (pl, r, s) -> Mc.close(pl)));
        }) != null;
    }

    /** After a purchase the shop is drawn again so the balance tile is current. */
    private static void reopenSoon(MinecraftServer sv, ServerPlayer p) {
        Scheduler.later(50, "Spawners delayed work", () -> {
            try {
                if (p.currentScreenHandler instanceof Gui) open(sv, p);
            } catch (Throwable t) {
                Mc.LOG.warn("shop refresh failed: {}", t.toString());
            }
        });
    }

    // ================= placed spawners: world events =================
    private static boolean mayUse(ServerPlayer p, Placed sp) {
        return sp.owner.equals(Mc.uuid(p)) || OmniCommand.op(p.createCommandSourceStack());
    }

    /** Owner, operator, or anybody when the setting spawners.anyoneCanView is on (then the store is read-only for strangers). */
    private static boolean mayView(ServerPlayer p, Placed sp) {
        return mayUse(p, sp) || Farms.anyoneViewSpawners;
    }

    private static boolean isSpawnerBlock(ServerLevel w, int x, int y, int z) {
        String s = Mc.stateAt(w, x, y, z);
        return s != null && s.startsWith("minecraft:spawner");
    }

    /** Right click on a block. Returns true when the click was handled here (the vanilla action is cancelled). */
    static boolean onUse(MinecraftServer sv, ServerPlayer p, ServerLevel w, String wid, int x, int y, int z) {
        Placed sp = at(wid, x, y, z);
        ItemStack hand = Mc.mainHand(p);
        Held h = Mc.empty(hand) ? null : held(sv, hand);
        if (sp != null) {
            boolean sneak = p.isShiftKeyDown();
            if (sneak && h != null) {
                upgrade(sv, p, sp, h, hand);
                return true;
            }
            if (sneak && !Mc.empty(hand)) return false; // sneaking with another item: vanilla places it next to the spawner
            if (!mayView(p, sp)) {
                Mc.actionBar(p, "\u00a7cThis spawner belongs to " + sp.ownerName + ".");
                return true;
            }
            openStore(sv, p, sp);
            return true;
        }
        if (h != null && DEFS.containsKey(h.key)) watchPlacement(sv, p, w, wid, x, y, z, h);
        return false;
    }

    private static void upgrade(MinecraftServer sv, ServerPlayer p, Placed sp, Held h, ItemStack hand) {
        if (!mayUse(p, sp)) {
            Mc.actionBar(p, "\u00a7cThis spawner belongs to " + sp.ownerName + ".");
            return;
        }
        if (!h.key.equals(sp.type)) {
            Mc.tell(p, OmniCommand.P + "\u00a7cHold a \u00a7f" + labelOf(sp.type) + "\u00a7c to level this one up (you hold a " + labelOf(h.key) + ").");
            return;
        }
        long before = sp.level;
        produce(sp, System.currentTimeMillis()); // production so far is counted at the old level
        hand.decrement(1); // take the item first
        sp.level = EnchantValue.add(sp.level, h.level);
        blocksDirty = true;
        saveBlocks();
        Mc.sync(p);
        JsonObject ad = Audit.data();
        ad.addProperty("type", sp.type);
        ad.addProperty("from", before);
        ad.addProperty("to", sp.level);
        Audit.log("SPAWNER_UPGRADE", Mc.uuid(p), Mc.nameOf(p), ad);
        Mc.tell(p, OmniCommand.P + "\u00a7a" + labelOf(sp.type) + " is now \u00a76level " + sp.level + "\u00a7a (" + producedText(sp) + ").");
        Mc.sound(sv, p, "minecraft:entity.player.levelup");
    }

    /** A vanilla placement happens after this callback: look again a moment later for a new spawner block next to the click. */
    private static void watchPlacement(MinecraftServer sv, ServerPlayer p, ServerLevel w, String wid, int x, int y, int z, Held h) {
        final int[][] around = { { 0, 0, 0 }, { 1, 0, 0 }, { -1, 0, 0 }, { 0, 1, 0 }, { 0, -1, 0 }, { 0, 0, 1 }, { 0, 0, -1 } };
        final List<int[]> before = new ArrayList<>();
        for (int[] d : around) if (isSpawnerBlock(w, x + d[0], y + d[1], z + d[2])) before.add(new int[] { x + d[0], y + d[1], z + d[2] });
        final UUID owner = Mc.uuid(p);
        final String ownerName = Mc.nameOf(p);
        final String type = h.key;
        final long level = h.level;
        Scheduler.later(150, "Spawners delayed work", () -> {
            try {
                ServerLevel w2 = Mc.worldByName(sv, wid);
                if (w2 == null) return;
                for (int[] d : around) {
                    int bx = x + d[0], by = y + d[1], bz = z + d[2];
                    boolean was = false;
                    for (int[] b : before) if (b[0] == bx && b[1] == by && b[2] == bz) was = true;
                    if (was || at(wid, bx, by, bz) != null || !isSpawnerBlock(w2, bx, by, bz)) continue;
                    Placed np = new Placed();
                    np.world = wid;
                    np.x = bx;
                    np.y = by;
                    np.z = bz;
                    np.owner = owner;
                    np.ownerName = ownerName;
                    np.type = type;
                    np.level = level;
                    np.last = System.currentTimeMillis();
                    synchronized (Spawners.class) { PLACED.put(keyOf(wid, bx, by, bz), np); }
                    blocksDirty = true;
                    saveBlocks();
                    ServerPlayer pl = Mc.playerByUuid(sv, owner);
                    if (pl != null) Mc.tell(pl, OmniCommand.P + "\u00a7a" + labelOf(type) + " placed (level " + level + "): " + producedText(np) + ". \u00a77Right click it to open the store.");
                    return;
                }
            } catch (Throwable t) {
                Mc.LOG.warn("spawner placement check failed: {}", t.toString());
            }
        });
    }

    /** Silk Touch pickaxe in the main hand? */
    private static boolean silkPickaxe(MinecraftServer sv, ServerPlayer p) {
        ItemStack hand = Mc.mainHand(p);
        if (Mc.empty(hand)) return false;
        JsonElement j = Mc.encode(sv, hand);
        if (j == null || !j.isJsonObject() || !j.getAsJsonObject().has("id")) return false;
        if (!j.getAsJsonObject().getValue("id").getAsString().endsWith("_pickaxe")) return false;
        return EnchantValue.parse(j).containsKey("silk_touch");
    }

    /**
     * Called before a block is broken. Returns false to cancel.
     * Only a Silk Touch pickaxe breaks a production spawner (owner or operator). What is stored inside is lost, and the player
     * gets one level-1 spawner for every level the spawner had (level 100 = 100 spawners), in stacks nullToEmpty 64.
     */
    static boolean allowBreak(MinecraftServer sv, ServerPlayer p, String wid, int x, int y, int z) {
        Placed sp = at(wid, x, y, z);
        if (sp == null) {
            ServerLevel bw = Mc.worldByName(sv, wid);
            if (bw != null && isSpawnerBlock(bw, x, y, z)) {
                if (Farms.isPlacedNormal(wid, x, y, z)) { // placed from an OmniTools spawner item: it can be taken back with its mob
                    Farms.pickupNormalSpawner(sv, p, wid, x, y, z);
                    Farms.forgetNormal(wid, x, y, z);
                    return true;
                }
                if (Farms.protectNatural && !OmniCommand.op(p.createCommandSourceStack())) { // a natural spawner (dungeon, mineshaft, ...) stays where it is
                    Mc.actionBar(p, "\u00a7cThis spawner cannot be broken.");
                    return false;
                }
                Farms.pickupNormalSpawner(sv, p, wid, x, y, z); // protection is off, or an operator: old behaviour
            }
            return true;
        }
        if (!mayUse(p, sp) && !Farms.anyoneBreakSpawners) {
            Mc.actionBar(p, "\u00a7cThis spawner belongs to " + sp.ownerName + ".");
            return false;
        }
        if (!silkPickaxe(sv, p)) {
            Mc.tell(p, OmniCommand.P + "\u00a7cBreak it with a \u00a7fSilk Touch pickaxe\u00a7c. (Its stored items are lost, and you getValue back one spawner per level.)");
            return false;
        }
        Def d = DEFS.getValue(sp.type);
        long lost = sp.total();
        long give = Math.max(1, sp.level);
        if (d != null) {
            ItemStack probe = Mc.decodeQuiet(sv, itemJson(sp.type, d, 1, 1));
            if (probe == null || Mc.empty(probe)) {
                Mc.tell(p, OmniCommand.P + "\u00a7cThe spawner item could not be created (see logs/latest.log). Nothing was changed.");
                return false;
            }
            long left = give;
            int stacks = 0;
            while (left > 0 && stacks < 2000) {
                int n = (int) Math.min(left, 64);
                ItemStack st = Mc.decodeQuiet(sv, itemJson(sp.type, d, n, 1));
                if (st == null || Mc.empty(st)) break;
                SellChests.giveBack(sv, p, st);
                left -= n;
                stacks++;
            }
            if (left > 0) Mc.tell(p, OmniCommand.P + "\u00a7e" + NumFmt.fmt(left) + " spawner(s) were not handed out (limit nullToEmpty 2000 stacks at once).");
        }
        synchronized (Spawners.class) { PLACED.remove(keyOf(wid, x, y, z)); }
        blocksDirty = true;
        saveBlocks();
        Mc.sync(p);
        JsonObject ad = Audit.data();
        ad.addProperty("type", sp.type);
        ad.addProperty("level", sp.level);
        ad.addProperty("lostItems", lost);
        Audit.log("SPAWNER_BREAK", Mc.uuid(p), Mc.nameOf(p), ad);
        Mc.tell(p, OmniCommand.P + "\u00a7e" + labelOf(sp.type) + " broken: you got \u00a7f" + NumFmt.fmt(give) + "x\u00a7e spawner(s)" + (lost > 0 ? " \u00a77(" + NumFmt.fmt(lost) + " stored item(s) were lost)" : "") + ".");
        return true;
    }

    // ================= production =================
    private static String producedText(Placed sp) {
        Def d = DEFS.getValue(sp.type);
        if (d == null) return "unknown type";
        long per = (long) d.perCycle * sp.level;
        if (sp.level > Long.MAX_VALUE / Math.max(1, d.perCycle)) per = Long.MAX_VALUE;
        return NumFmt.fmt(per) + "x " + Shop.pretty(d.item) + " every " + d.seconds + "s";
    }

    private static long capOf(Placed sp) {
        long lvl = Math.max(1, sp.level);
        return storePerLevel > Long.MAX_VALUE / lvl ? Long.MAX_VALUE : storePerLevel * lvl;
    }

    private static void produce(Placed sp, long now) {
        Def d = DEFS.getValue(sp.type);
        if (d == null) return;
        long step = Math.max(1, d.seconds) * 1000L;
        long cycles = (now - sp.last) / step;
        if (cycles <= 0) return;
        long used = Math.min(cycles, MAX_CATCHUP);
        long lvl = Math.max(1, sp.level);
        long per = lvl > Long.MAX_VALUE / d.perCycle ? Long.MAX_VALUE : lvl * d.perCycle;
        long room = Math.max(0, capOf(sp) - sp.total());
        long add = per > Long.MAX_VALUE / used ? Long.MAX_VALUE : per * used;
        add = Math.min(add, room);
        if (add > 0) {
            sp.items.merge(d.item, add, EnchantValue::add);
            blocksDirty = true;
        }
        sp.last = cycles > MAX_CATCHUP ? now : sp.last + cycles * step; // beyond the catch up limit the rest is dropped
    }

    /** Every second: produce for every placed spawner and redraw the open stores. */
    static void tick() {
        MinecraftServer sv = Ticker.server();
        if (sv == null) return;
        long now = System.currentTimeMillis();
        if (enabled) {
            List<Placed> all;
            synchronized (Spawners.class) { all = new ArrayList<>(PLACED.values()); }
            for (Placed sp : all) produce(sp, now);
        }
        List<UUID> gone = new ArrayList<>();
        for (Map.Entry<UUID, Open> e : OPEN.entrySet()) {
            ServerPlayer p = Mc.playerByUuid(sv, e.getKey());
            Open o = e.getValue();
            if (p == null || p.currentScreenHandler != o.gui || !PLACED.containsValue(o.sp)) {
                gone.add(e.getKey());
                continue;
            }
            try {
                Lang.VIEW.set(e.getKey());
                try {
                    o.gui.btns.clear();
                    build(sv, o.gui, o.sp, o.readOnly);
                    o.gui.render();
                } finally {
                    Lang.VIEW.remove();
                }
            } catch (Throwable t) {
                Mc.LOG.warn("spawner store redraw failed: {}", t.toString());
                gone.add(e.getKey());
            }
        }
        for (UUID id : gone) OPEN.remove(id);
    }

    // ================= the store (large chest) =================
    private static final class Open {
        Gui gui;
        Placed sp;
        boolean readOnly;
    }

    private static final Map<UUID, Open> OPEN = new HashMap<>();

    static void openStore(MinecraftServer sv, ServerPlayer p, Placed sp) {
        produce(sp, System.currentTimeMillis());
        Def d = DEFS.getValue(sp.type);
        String title = (d == null ? "Spawner" : label(d).replaceAll("\u00a7.", "")) + " - Lv " + sp.level;
        final boolean ro = !mayUse(p, sp);
        Gui g = Gui.open(sv, p, title + (ro ? " (view only)" : ""), 6, gui -> build(sv, gui, sp, ro));
        if (g == null) return;
        g.live(); // changes are sent to the player from now on
        Open o = new Open();
        o.gui = g;
        o.sp = sp;
        o.readOnly = ro;
        OPEN.put(Mc.uuid(p), o);
        Mc.sound(sv, p, "minecraft:block.chest.open");
    }

    private static int stackMax(MinecraftServer sv, String id) {
        ItemStack one = Mc.decodeQuiet(sv, Ui.itemJson(id, 1, null, null));
        int m = one == null ? 64 : Mc.max(one);
        return Math.max(1, m);
    }

    private static void build(MinecraftServer sv, Gui g, Placed sp, boolean readOnly) {
        Def d = DEFS.getValue(sp.type);
        int slot = 0;
        long shown = 0;
        synchronized (Spawners.class) {
            for (Map.Entry<String, Long> e : sp.items.entrySet()) {
                final String id = e.getKey();
                long left = e.getValue();
                int max = stackMax(sv, id);
                while (left > 0 && slot < ITEM_SLOTS) {
                    int n = (int) Math.min(left, max);
                    ItemStack st = Mc.decodeQuiet(sv, Ui.itemJson(id, n, null, null));
                    if (st == null || Mc.empty(st)) break;
                    final int amount = n;
                    g.btns.put(slot, new Gui.Btn(st, readOnly ? null : (pl, right, shift) -> take(sv, pl, sp, id, amount)));
                    slot++;
                    shown += n;
                    left -= n;
                }
            }
        }
        long total = sp.total();
        long cap = capOf(sp);
        ItemStack f = Ui.filler(sv);
        for (int i = ITEM_SLOTS; i < 54; i++) g.btns.put(i, new Gui.Btn(f, null));
        List<JsonObject> info = new ArrayList<>();
        info.add(Ui.line("Level: " + sp.level + "  (no limit)", "gold"));
        info.add(Ui.line("Produces: " + producedText(sp), "aqua"));
        if (d != null) {
            long step = Math.max(1, d.seconds) * 1000L;
            long left = Math.max(0, step - (System.currentTimeMillis() - sp.last));
            info.add(Ui.line("Next items in: " + ((left + 999) / 1000) + "s", "green"));
        }
        info.add(Ui.line("Stored: " + NumFmt.fmt(total) + " / " + NumFmt.fmt(cap), total >= cap ? "red" : "white"));
        if (shown < total) info.add(Ui.line(NumFmt.fmt(total - shown) + " more not shown: take some first", "yellow"));
        info.add(Ui.line("Owner: " + sp.ownerName, "gray"));
        info.add(Ui.line(" ", null));
        info.add(Ui.line("Level up: hold the same spawner and", "dark_gray"));
        info.add(Ui.line("Shift + right click this block.", "dark_gray"));
        String icon = d == null ? "minecraft:spawner" : d.icon;
        g.btns.put(45, new Gui.Btn(Ui.tile(sv, icon, d == null ? "Spawner" : label(d), "yellow", info), null));
        if (readOnly) {
            g.btns.put(49, new Gui.Btn(Ui.tile(sv, "minecraft:spyglass", "View only", "yellow",
                    Ui.lore(Ui.line("This spawner belongs to " + sp.ownerName + ".", "gray"), Ui.line("You can look, not take.", "gray"))), null));
        } else {
            g.btns.put(49, new Gui.Btn(Ui.tile(sv, "minecraft:hopper", "Collect all", "green",
                    Ui.lore(Ui.line("Moves everything that fits into", "gray"), Ui.line("your inventory.", "gray"))),
                    (pl, right, shift) -> collectAll(sv, pl, sp)));
        }
        g.btns.put(53, new Gui.Btn(Ui.tile(sv, "minecraft:barrier", "Close", "red", null), (pl, r, s) -> Mc.close(pl)));
    }

    /** Moves up to "amount" nullToEmpty one item into the inventory (only what fits; nothing is lost). Returns how many were moved. */
    private static long move(MinecraftServer sv, ServerPlayer p, Placed sp, String id, long amount) {
        long have;
        synchronized (Spawners.class) { have = sp.items.getOrDefault(id, 0L); }
        long want = Math.min(have, amount);
        long moved = 0;
        int max = stackMax(sv, id);
        while (want > 0) {
            int n = (int) Math.min(want, max);
            ItemStack st = Mc.decodeQuiet(sv, Ui.itemJson(id, n, null, null));
            if (st == null || Mc.empty(st)) break;
            int fit = Math.min(Mc.fitCount(p, st), n);
            if (fit <= 0) break;
            Mc.insert(p, Mc.copy(st, fit));
            moved += fit;
            want -= fit;
            if (fit < n) break;
        }
        if (moved > 0) {
            synchronized (Spawners.class) {
                long rest = sp.items.getOrDefault(id, 0L) - moved;
                if (rest > 0) sp.items.put(id, rest); else sp.items.remove(id);
            }
            blocksDirty = true;
        }
        return moved;
    }

    private static void take(MinecraftServer sv, ServerPlayer p, Placed sp, String id, int amount) {
        if (!mayUse(p, sp)) return;
        long moved = move(sv, p, sp, id, amount);
        if (moved <= 0) {
            Mc.actionBar(p, "\u00a7cYour inventory is full.");
            return;
        }
        Mc.sync(p);
        saveBlocksIfDirty();
        Mc.sound(sv, p, "minecraft:entity.item.pickup");
    }

    private static void collectAll(MinecraftServer sv, ServerPlayer p, Placed sp) {
        if (!mayUse(p, sp)) return;
        long total = 0;
        List<String> ids;
        synchronized (Spawners.class) { ids = new ArrayList<>(sp.items.keySet()); }
        for (String id : ids) total += move(sv, p, sp, id, Long.MAX_VALUE);
        if (total <= 0) {
            Mc.actionBar(p, sp.total() > 0 ? "\u00a7cYour inventory is full." : "\u00a77Nothing to collect yet.");
            return;
        }
        Mc.sync(p);
        saveBlocksIfDirty();
        Mc.actionBar(p, "\u00a7aCollected \u00a7f" + NumFmt.fmt(total) + "\u00a7a item(s)" + (sp.total() > 0 ? " \u00a77(inventory full, " + NumFmt.fmt(sp.total()) + " left)" : ""));
        Mc.sound(sv, p, "minecraft:entity.item.pickup");
    }

    // ================= commands =================
    static LiteralArgumentBuilder<CommandSourceStack> playerNode() {
        return lit("spawners").executes(c -> {
            ServerPlayer p;
            try {
                p = c.getSource().getPlayerOrThrow();
            } catch (CommandSyntaxException e) {
                return fail(c.getSource(), "Only players can open the Shard Shop.");
            }
            Store.ensure();
            Ticker.touch(c.getSource().getServer());
            return open(c.getSource().getServer(), p) ? 1 : 0;
        });
    }

    private static com.mojang.brigadier.suggestion.SuggestionProvider<CommandSourceStack> keys() {
        return (c, b) -> {
            synchronized (Spawners.class) { for (String n : DEFS.keySet()) if (n.startsWith(b.getRemainingLowerCase())) b.suggest(n); }
            return b.buildFuture();
        };
    }

    private static Def def(CommandContext<CommandSourceStack> c) { synchronized (Spawners.class) { return DEFS.getValue(Store.norm(str(c, "mob"))); } }

    static LiteralArgumentBuilder<CommandSourceStack> adminTree() {
        return lit("spawners").requires(OmniCommand::admin)
                .executes(Spawners::list)
                .then(lit("list").executes(Spawners::list))
                .then(lit("placed").executes(Spawners::placed))
                .then(lit("forget").then(arg("index", IntegerArgumentType.integer(1)).executes(Spawners::forget)))
                .then(lit("enabled").then(arg("value", com.mojang.brigadier.arguments.BoolArgumentType.bool()).executes(c -> {
                    enabled = com.mojang.brigadier.arguments.BoolArgumentType.getBool(c, "value");
                    save();
                    ok(c.getSource(), "Shard Shop " + (enabled ? "open" : "closed") + ".");
                    return 1;
                })))
                .then(lit("add").then(arg("mob", StringArgumentType.word()).then(arg("price", StringArgumentType.word()).then(arg("item", StringArgumentType.word()).executes(c -> add(c, 1, 30, null))
                        .then(arg("perCycle", IntegerArgumentType.integer(1, 10000)).executes(c -> add(c, IntegerArgumentType.getInteger(c, "perCycle"), 30, null))
                                .then(arg("seconds", IntegerArgumentType.integer(1, 86400)).executes(c -> add(c, IntegerArgumentType.getInteger(c, "perCycle"), IntegerArgumentType.getInteger(c, "seconds"), null))
                                        .then(arg("icon", StringArgumentType.word()).executes(c -> add(c, IntegerArgumentType.getInteger(c, "perCycle"), IntegerArgumentType.getInteger(c, "seconds"), str(c, "icon"))))))))))
                .then(lit("remove").then(arg("mob", StringArgumentType.word()).suggests(keys()).executes(c -> {
                    Def d = def(c);
                    if (d == null) return fail(c.getSource(), "No such spawner.");
                    synchronized (Spawners.class) { DEFS.remove(Store.norm(str(c, "mob"))); }
                    save();
                    ok(c.getSource(), "Removed (placed spawners nullToEmpty this type stop producing).");
                    return 1;
                })))
                .then(lit("price").then(arg("mob", StringArgumentType.word()).suggests(keys()).then(arg("price", StringArgumentType.word()).executes(c -> {
                    Def d = def(c);
                    if (d == null) return fail(c.getSource(), "No such spawner.");
                    long v = PriceLogic.parseAmount(str(c, "price"));
                    if (v < 0) return fail(c.getSource(), "Price in Shards: a whole number (5000, 5k, 1.5m).");
                    d.price = v;
                    save();
                    ok(c.getSource(), label(d) + ": " + Shards.text(v));
                    return 1;
                }))))
                .then(lit("rate").then(arg("mob", StringArgumentType.word()).suggests(keys()).then(arg("perCycle", IntegerArgumentType.integer(1, 10000)).then(arg("seconds", IntegerArgumentType.integer(1, 86400)).executes(c -> {
                    Def d = def(c);
                    if (d == null) return fail(c.getSource(), "No such spawner.");
                    d.perCycle = IntegerArgumentType.getInteger(c, "perCycle");
                    d.seconds = IntegerArgumentType.getInteger(c, "seconds");
                    save();
                    ok(c.getSource(), label(d) + ": " + d.perCycle + "x " + Shop.pretty(d.item) + " every " + d.seconds + "s per level.");
                    return 1;
                })))))
                .then(lit("name").then(arg("mob", StringArgumentType.word()).suggests(keys()).then(arg("text", StringArgumentType.greedyString()).executes(c -> {
                    Def d = def(c);
                    if (d == null) return fail(c.getSource(), "No such spawner.");
                    d.name = str(c, "text").equalsIgnoreCase("none") ? "" : str(c, "text");
                    save();
                    ok(c.getSource(), "Name set.");
                    return 1;
                }))))
                .then(lit("give").then(arg("player", StringArgumentType.word()).then(arg("mob", StringArgumentType.word()).suggests(keys()).executes(c -> give(c, 1))
                        .then(arg("amount", IntegerArgumentType.integer(1, 64)).executes(c -> give(c, IntegerArgumentType.getInteger(c, "amount")))))))
                .then(lit("reset").executes(c -> {
                    synchronized (Spawners.class) { DEFS.clear(); seed(); }
                    save();
                    ok(c.getSource(), "Default Shard list restored.");
                    return 1;
                }));
    }

    private static int add(CommandContext<CommandSourceStack> c, int perCycle, int seconds, String icon) {
        String key = Store.norm(str(c, "mob")).replace("minecraft:", "");
        if (!PriceLogic.validKey(key)) return fail(c.getSource(), "Mob names use a-z, 0-9 and _ (for example zombie).");
        long price = PriceLogic.parseAmount(str(c, "price"));
        if (price < 0) return fail(c.getSource(), "Price in Shards: a whole number (5000, 5k, 1.5m).");
        String item = Store.norm(str(c, "item"));
        if (!item.contains(":")) item = "minecraft:" + item;
        if (Mc.decodeQuiet(c.getSource().getServer(), Ui.itemJson(item, 1, null, null)) == null) return fail(c.getSource(), "Unknown item: " + item);
        Def d = new Def();
        d.entity = "minecraft:" + key;
        d.price = price;
        d.item = item;
        d.perCycle = perCycle;
        d.seconds = seconds;
        d.icon = icon == null ? "minecraft:" + key + "_spawn_egg" : (icon.contains(":") ? icon : "minecraft:" + icon);
        synchronized (Spawners.class) {
            if (DEFS.size() >= 50) return fail(c.getSource(), "At most 50 spawners.");
            DEFS.put(key, d);
        }
        save();
        ok(c.getSource(), "Added " + label(d) + " for " + Shards.text(price) + ": " + perCycle + "x " + Shop.pretty(item) + " every " + seconds + "s per level.");
        return 1;
    }

    private static int give(CommandContext<CommandSourceStack> c, int n) {
        MinecraftServer sv = c.getSource().getServer();
        ServerPlayer t = Mc.playerByName(sv, str(c, "player"));
        if (t == null) return fail(c.getSource(), "That player is not online.");
        Def d = def(c);
        if (d == null) return fail(c.getSource(), "No such spawner.");
        String err = buy(sv, t, Store.norm(str(c, "mob")), d, n, true);
        if (err != null) return fail(c.getSource(), err);
        ok(c.getSource(), "Gave " + n + "x " + label(d) + " to " + Mc.nameOf(t) + ".");
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> c) {
        Store.ensure();
        ok(c.getSource(), "Shard Shop: " + (enabled ? "open" : "closed") + ", " + DEFS.size() + " spawner(s)");
        synchronized (Spawners.class) {
            for (Map.Entry<String, Def> e : DEFS.entrySet()) {
                Def d = e.getValue();
                line(c.getSource(), "\u00a7f" + e.getKey() + " \u00a77" + d.entity + " - \u00a7d" + Shards.text(d.price) + " \u00a77-> " + d.perCycle + "x " + Shop.pretty(d.item) + " / " + d.seconds + "s" + (d.enabled ? "" : " \u00a7c(hidden)"));
            }
        }
        return 1;
    }

    private static int placed(CommandContext<CommandSourceStack> c) {
        Store.ensure();
        ok(c.getSource(), "Placed spawners: " + PLACED.size());
        List<Placed> l;
        synchronized (Spawners.class) { l = new ArrayList<>(PLACED.values()); }
        int i = 0;
        for (Placed p : l) {
            i++;
            if (i > 30) {
                line(c.getSource(), "\u00a77... and " + (l.size() - 30) + " more");
                break;
            }
            line(c.getSource(), "\u00a7e#" + i + " \u00a7f" + p.type + " Lv" + p.level + " \u00a77" + p.ownerName + " " + p.world + " " + p.x + " " + p.y + " " + p.z + " stored " + NumFmt.fmt(p.total()));
        }
        return 1;
    }

    private static int forget(CommandContext<CommandSourceStack> c) {
        int idx = IntegerArgumentType.getInteger(c, "index");
        List<Placed> l;
        synchronized (Spawners.class) { l = new ArrayList<>(PLACED.values()); }
        if (idx > l.size()) return fail(c.getSource(), "No such number (see /omni admin spawners placed).");
        Placed p = l.getValue(idx - 1);
        synchronized (Spawners.class) { PLACED.remove(keyOf(p.world, p.x, p.y, p.z)); }
        saveBlocks();
        ok(c.getSource(), "Forgot the record at " + p.world + " " + p.x + " " + p.y + " " + p.z + " (the block itself is not touched).");
        return 1;
    }
}
