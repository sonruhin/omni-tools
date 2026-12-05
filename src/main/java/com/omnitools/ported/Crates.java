package com.omnitools.ported;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.fail;
import static com.omnitools.ported.OmniCommand.line;
import static com.omnitools.ported.OmniCommand.lit;
import static com.omnitools.ported.OmniCommand.ok;
import static com.omnitools.ported.OmniCommand.str;

/**
 * Crates. A crate is a list nullToEmpty rewards (a reward = one or more item stacks, with a weight = chance). It is tied to a block
 * with the click system, exactly like /omni admin click:  /omni admin click chest crate <id>  (or /omni admin crates bind <id>),
 * then right-click the chest (or any block). Right click with a matching key in the hand opens it; right click without
 * a key shows what is inside (a chest menu with 3 or 6 rows). Ready crates: common, rare, legendary.
 * File: config/omnitools/crates.json. Admin: /omni admin crates ...
 */
final class Crates {
    static final Path FILE = Store.DIR.resolve("crates.json");
    private static final Random RND = new Random();

    static final class Reward {
        int weight = 1;
        String name = "";
        final List<JsonObject> items = new ArrayList<>();
    }

    static final class Crate {
        String name = "Crate";
        String color = "gold";
        /** 3 or 6 (a chest menu only exists with 3 or 6 rows) */
        int rows = 3;
        boolean announce;
        final List<Reward> rewards = new ArrayList<>();

        int totalWeight() {
            int t = 0;
            for (Reward r : rewards) t += Math.max(0, r.weight);
            return t;
        }
    }

    static final Map<String, Crate> DEFS = new LinkedHashMap<>();

    private Crates() {}

    // ================= ready made crates =================
    private static JsonObject item(String id, int count, Object... enchants) {
        JsonObject o = new JsonObject();
        o.addProperty("id", "minecraft:" + id);
        if (count != 1) o.addProperty("count", count);
        if (enchants.length > 0) {
            JsonObject e = new JsonObject();
            for (int i = 0; i + 1 < enchants.length; i += 2) e.addProperty("minecraft:" + enchants[i], (Integer) enchants[i + 1]);
            JsonObject comps = new JsonObject();
            comps.add("minecraft:enchantments", e);
            o.add("components", comps);
        }
        return o;
    }

    private static Reward reward(int weight, String name, JsonObject... items) {
        Reward r = new Reward();
        r.weight = weight;
        r.name = name;
        for (JsonObject i : items) r.items.add(i);
        return r;
    }

    private static void seed() {
        Crate c = new Crate();
        c.name = "Common Crate";
        c.color = "green";
        c.rows = 3;
        c.rewards.add(reward(8, "Diamond Armor Set",
                item("diamond_helmet", 1, "protection", 1), item("diamond_chestplate", 1, "protection", 1),
                item("diamond_leggings", 1, "protection", 1), item("diamond_boots", 1, "protection", 1)));
        c.rewards.add(reward(10, "", item("diamond_sword", 1, "sharpness", 1)));
        c.rewards.add(reward(10, "", item("diamond_pickaxe", 1, "efficiency", 1)));
        c.rewards.add(reward(8, "", item("diamond_axe", 1, "unbreaking", 1)));
        c.rewards.add(reward(8, "", item("diamond_shovel", 1)));
        c.rewards.add(reward(6, "", item("diamond_hoe", 1)));
        c.rewards.add(reward(18, "", item("diamond", 8)));
        c.rewards.add(reward(5, "", item("diamond_block", 1)));
        c.rewards.add(reward(14, "", item("golden_apple", 4)));
        c.rewards.add(reward(14, "", item("experience_bottle", 16)));
        DEFS.put("common", c);

        Crate r = new Crate();
        r.name = "Rare Crate";
        r.color = "light_purple";
        r.rows = 3;
        r.announce = true;
        r.rewards.add(reward(8, "Netherite Armor Set",
                item("netherite_helmet", 1, "protection", 3, "unbreaking", 2, "respiration", 2),
                item("netherite_chestplate", 1, "protection", 3, "unbreaking", 2),
                item("netherite_leggings", 1, "protection", 3, "unbreaking", 2),
                item("netherite_boots", 1, "protection", 3, "unbreaking", 2, "feather_falling", 3)));
        r.rewards.add(reward(10, "", item("netherite_sword", 1, "sharpness", 3, "unbreaking", 2, "looting", 2)));
        r.rewards.add(reward(10, "", item("netherite_pickaxe", 1, "efficiency", 3, "unbreaking", 2, "fortune", 2)));
        r.rewards.add(reward(8, "", item("netherite_axe", 1, "sharpness", 3, "efficiency", 3, "unbreaking", 2)));
        r.rewards.add(reward(8, "", item("netherite_shovel", 1, "efficiency", 3, "unbreaking", 2)));
        r.rewards.add(reward(6, "", item("netherite_hoe", 1, "efficiency", 3, "unbreaking", 2)));
        r.rewards.add(reward(15, "", item("netherite_ingot", 4)));
        r.rewards.add(reward(10, "", item("enchanted_golden_apple", 2)));
        r.rewards.add(reward(12, "", item("diamond_block", 4)));
        DEFS.put("rare", r);

        Crate l = new Crate();
        l.name = "Legendary Crate";
        l.color = "gold";
        l.rows = 6;
        l.announce = true;
        l.rewards.add(reward(8, "Max Netherite Armor Set",
                item("netherite_helmet", 1, "protection", 4, "unbreaking", 3, "mending", 1, "respiration", 3, "aqua_affinity", 1, "thorns", 3),
                item("netherite_chestplate", 1, "protection", 4, "unbreaking", 3, "mending", 1, "thorns", 3),
                item("netherite_leggings", 1, "protection", 4, "unbreaking", 3, "mending", 1, "swift_sneak", 3),
                item("netherite_boots", 1, "protection", 4, "unbreaking", 3, "mending", 1, "feather_falling", 4, "depth_strider", 3, "soul_speed", 3)));
        l.rewards.add(reward(10, "Max Netherite Sword", item("netherite_sword", 1, "sharpness", 5, "sweeping_edge", 3, "looting", 3, "fire_aspect", 2, "unbreaking", 3, "mending", 1)));
        l.rewards.add(reward(10, "Max Netherite Pickaxe", item("netherite_pickaxe", 1, "efficiency", 5, "fortune", 3, "unbreaking", 3, "mending", 1)));
        l.rewards.add(reward(8, "Max Silk Touch Pickaxe", item("netherite_pickaxe", 1, "efficiency", 5, "silk_touch", 1, "unbreaking", 3, "mending", 1)));
        l.rewards.add(reward(8, "Max Netherite Axe", item("netherite_axe", 1, "sharpness", 5, "efficiency", 5, "unbreaking", 3, "mending", 1)));
        l.rewards.add(reward(8, "Max Netherite Shovel", item("netherite_shovel", 1, "efficiency", 5, "fortune", 3, "unbreaking", 3, "mending", 1)));
        l.rewards.add(reward(6, "Max Netherite Hoe", item("netherite_hoe", 1, "efficiency", 5, "fortune", 3, "unbreaking", 3, "mending", 1)));
        l.rewards.add(reward(6, "Max Bow", item("bow", 1, "power", 5, "punch", 2, "flame", 1, "unbreaking", 3, "mending", 1)));
        l.rewards.add(reward(5, "Max Crossbow", item("crossbow", 1, "quick_charge", 3, "piercing", 4, "unbreaking", 3, "mending", 1)));
        l.rewards.add(reward(3, "Max Mace", item("mace", 1, "density", 5, "fire_aspect", 2, "unbreaking", 3, "mending", 1)));
        l.rewards.add(reward(10, "", item("netherite_block", 2)));
        l.rewards.add(reward(8, "", item("totem_of_undying", 2)));
        l.rewards.add(reward(10, "", item("enchanted_golden_apple", 8)));
        DEFS.put("legendary", l);
    }

    // ================= data =================
    static synchronized void load() {
        DEFS.clear();
        boolean exists = java.nio.file.Files.exists(FILE);
        Store.loadFile(FILE, root -> {
            if (!root.has("crates")) return;
            for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("crates").entrySet()) {
                JsonObject o = e.getValue().getAsJsonObject();
                Crate c = new Crate();
                c.name = o.has("name") ? o.getValue("name").getAsString() : e.getKey();
                if (o.has("color")) c.color = o.getValue("color").getAsString();
                if (o.has("rows")) c.rows = Gui.realRows(o.getValue("rows").getAsInt());
                c.announce = o.has("announce") && o.getValue("announce").getAsBoolean();
                if (o.has("rewards")) {
                    for (JsonElement re : o.getAsJsonArray("rewards")) {
                        JsonObject ro = re.getAsJsonObject();
                        Reward r = new Reward();
                        r.weight = Math.max(0, ro.getValue("weight").getAsInt());
                        if (ro.has("name")) r.name = ro.getValue("name").getAsString();
                        for (JsonElement it : ro.getAsJsonArray("items")) r.items.add(it.getAsJsonObject());
                        c.rewards.add(r);
                    }
                }
                DEFS.put(e.getKey(), c);
            }
        }, DEFS::clear);
        if (!exists || DEFS.isEmpty()) {
            DEFS.clear();
            seed();
            save();
        }
    }

    static synchronized void save() {
        try {
            JsonObject root = new JsonObject();
            JsonObject cs = new JsonObject();
            for (Map.Entry<String, Crate> e : DEFS.entrySet()) {
                Crate c = e.getValue();
                JsonObject o = new JsonObject();
                o.addProperty("name", c.name);
                o.addProperty("color", c.color);
                o.addProperty("rows", c.rows);
                o.addProperty("announce", c.announce);
                JsonArray rs = new JsonArray();
                for (Reward r : c.rewards) {
                    JsonObject ro = new JsonObject();
                    ro.addProperty("weight", r.weight);
                    ro.addProperty("name", r.name);
                    JsonArray items = new JsonArray();
                    for (JsonObject i : r.items) items.add(i);
                    ro.add("items", items);
                    rs.add(ro);
                }
                o.add("rewards", rs);
                cs.add(e.getKey(), o);
            }
            root.add("crates", cs);
            Store.write(FILE, Store.GSON.toJson(root));
        } catch (Exception e) {
            Mc.LOG.error("crates.json could not be written", e);
        }
    }

    // ================= using a crate =================
    /** The click action "crate <id>": open with a key, or look inside. */
    static void click(MinecraftServer sv, ServerPlayer p, String id) {
        Store.ensure();
        Crate c;
        synchronized (Crates.class) { c = DEFS.getValue(id); }
        if (c == null) {
            Mc.tell(p, OmniCommand.P + "\u00a7cThis crate does not exist (any more).");
            return;
        }
        ItemStack hand = Mc.mainHand(p);
        String key = Mc.empty(hand) ? null : Keys.heldKey(sv, hand);
        if (key == null) {
            preview(sv, p, id, c);
            Mc.actionBar(p, "\u00a77Hold a key and right click to open \u00a7f" + plain(c.name));
            return;
        }
        if (!Keys.opens(key, id)) {
            Mc.tell(p, OmniCommand.P + "\u00a7cThe \u00a7f" + Keys.label(key) + "\u00a7c does not open the \u00a7f" + plain(c.name) + "\u00a7c.");
            Sfx.play(sv, p, "crate.fail");
            return;
        }
        Reward r = roll(c);
        if (r == null) {
            Mc.tell(p, OmniCommand.P + "\u00a7cThis crate is empty. Your key was not used.");
            return;
        }
        List<ItemStack> stacks = new ArrayList<>();
        for (JsonObject j : r.items) {
            ItemStack st = Mc.decodeQuiet(sv, j);
            if (st != null && !Mc.empty(st)) stacks.add(st);
        }
        if (stacks.isEmpty()) {
            Mc.tell(p, OmniCommand.P + "\u00a7cThat reward is broken (see logs/latest.log). Your key was not used.");
            Mc.LOG.warn("[OmniTools] crate {} has a reward that cannot be created: {}", id, r.items);
            return;
        }
        hand.decrement(1); // the key is used up
        String shown = r.name.isEmpty() ? Mc.count(stacks.getValue(0)) + "x " + Mc.itemName(stacks.getValue(0)) : r.name;
        for (ItemStack st : stacks) SellChests.giveBack(sv, p, st);
        Mc.sync(p);
        JsonObject ad = Audit.data();
        ad.addProperty("crate", id);
        ad.addProperty("key", key);
        ad.addProperty("reward", shown);
        Audit.log("CRATE_OPEN", Mc.uuid(p), Mc.nameOf(p), ad);
        Mc.tell(p, OmniCommand.P + "\u00a7aYou opened the \u00a7f" + plain(c.name) + "\u00a7a and won \u00a7e" + shown + "\u00a7a!");
        Sfx.play(sv, p, "crate.win");
        Mc.exec(sv, p, "particle minecraft:firework ~ ~1.2 ~ 0.4 0.5 0.4 0.08 25", true);
        if (c.announce) {
            for (ServerPlayer o : Mc.online(sv)) if (o != p) Mc.tell(o, OmniCommand.P + "\u00a7e" + Mc.nameOf(p) + "\u00a77 opened a \u00a7f" + plain(c.name) + "\u00a77 and won \u00a7e" + shown);
        }
    }

    private static Reward roll(Crate c) {
        int total = c.totalWeight();
        if (total <= 0) return null;
        int x = RND.nextInt(total);
        for (Reward r : c.rewards) {
            x -= Math.max(0, r.weight);
            if (x < 0) return r;
        }
        return null;
    }

    private static String plain(String s) { return s == null ? "" : s.replace('&', '\u00a7').replaceAll("\u00a7.", ""); }

    static void preview(MinecraftServer sv, ServerPlayer p, String id, Crate c) {
        final int rows = Gui.realRows(c.rows);
        final int slots = rows * 9 - 9; // the bottom row holds the close button
        Gui.open(sv, p, plain(c.name) + " - rewards", rows, g -> {
            int total = Math.max(1, c.totalWeight());
            int slot = 0;
            for (Reward r : c.rewards) {
                if (slot >= slots || r.items.isEmpty()) continue;
                JsonObject first = r.items.getValue(0).deepCopy();
                JsonObject comps = first.has("components") ? first.getAsJsonObject("components") : new JsonObject();
                JsonArray lore = new JsonArray();
                double pct = 100.0 * Math.max(0, r.weight) / total;
                lore.add(Ui.line(String.format(java.util.Locale.ROOT, "Chance: %.1f%%", pct), "yellow"));
                if (r.items.size() > 1) lore.add(Ui.line("Contains " + r.items.size() + " items", "gray"));
                comps.add("minecraft:lore", lore);
                if (!r.name.isEmpty()) comps.add("minecraft:custom_name", Ui.line(r.name.replace('&', '\u00a7'), "aqua"));
                first.add("components", comps);
                ItemStack st = Mc.decodeQuiet(sv, first);
                if (st == null || Mc.empty(st)) continue;
                g.btns.put(slot++, new Gui.Btn(st, null));
            }
            ItemStack f = Ui.filler(sv);
            for (int i = slots; i < rows * 9; i++) g.btns.put(i, new Gui.Btn(f, null));
            g.btns.put(rows * 9 - 5, new Gui.Btn(Ui.tile(sv, "minecraft:tripwire_hook", plain(c.name), c.color,
                    Ui.lore(Ui.line("Hold a matching key and right click", "gray"), Ui.line("the crate to open it.", "gray"))), null));
            g.btns.put(rows * 9 - 1, new Gui.Btn(Ui.tile(sv, "minecraft:barrier", "Close", "red", null), (pl, r, s) -> Mc.close(pl)));
        });
    }

    // ================= admin commands =================
    private static com.mojang.brigadier.suggestion.SuggestionProvider<CommandSourceStack> ids() {
        return (c, b) -> {
            synchronized (Crates.class) { for (String n : DEFS.keySet()) if (n.startsWith(b.getRemainingLowerCase())) b.suggest(n); }
            return b.buildFuture();
        };
    }

    private static Crate crate(CommandContext<CommandSourceStack> c) { synchronized (Crates.class) { return DEFS.getValue(Store.norm(str(c, "crate"))); } }

    private static ServerPlayer player(CommandContext<CommandSourceStack> c) throws CommandSyntaxException { return c.getSource().getPlayerOrThrow(); }

    static LiteralArgumentBuilder<CommandSourceStack> adminTree() {
        return lit("crates").requires(OmniCommand::admin)
                .executes(Crates::list)
                .then(lit("list").executes(Crates::list))
                .then(lit("create").then(arg("crate", StringArgumentType.word()).executes(c -> create(c, 3))
                        .then(arg("rows", IntegerArgumentType.integer(1, 6)).executes(c -> create(c, IntegerArgumentType.getInteger(c, "rows"))))))
                .then(lit("delete").then(arg("crate", StringArgumentType.word()).suggests(ids()).executes(Crates::delete)))
                .then(lit("rows").then(arg("crate", StringArgumentType.word()).suggests(ids()).then(arg("rows", IntegerArgumentType.integer(1, 6)).executes(c -> {
                    Crate cr = crate(c);
                    if (cr == null) return fail(c.getSource(), "No such crate.");
                    int want = IntegerArgumentType.getInteger(c, "rows");
                    cr.rows = Gui.realRows(want);
                    save();
                    ok(c.getSource(), "Rewards menu size: " + cr.rows + " rows" + (want != cr.rows ? " (chest menus only exist with 3 or 6 rows)" : "") + ".");
                    return 1;
                }))))
                .then(lit("name").then(arg("crate", StringArgumentType.word()).suggests(ids()).then(arg("text", StringArgumentType.greedyString()).executes(c -> {
                    Crate cr = crate(c);
                    if (cr == null) return fail(c.getSource(), "No such crate.");
                    cr.name = str(c, "text");
                    save();
                    ok(c.getSource(), "Name set.");
                    return 1;
                }))))
                .then(lit("announce").then(arg("crate", StringArgumentType.word()).suggests(ids()).then(arg("value", BoolArgumentType.bool()).executes(c -> {
                    Crate cr = crate(c);
                    if (cr == null) return fail(c.getSource(), "No such crate.");
                    cr.announce = BoolArgumentType.getBool(c, "value");
                    save();
                    ok(c.getSource(), "Announce wins: " + cr.announce);
                    return 1;
                }))))
                .then(lit("rewards").then(arg("crate", StringArgumentType.word()).suggests(ids()).executes(Crates::rewards)))
                .then(lit("add").then(arg("crate", StringArgumentType.word()).suggests(ids()).then(arg("weight", IntegerArgumentType.integer(1, 100000)).executes(c -> add(c, false)))))
                .then(lit("addhotbar").then(arg("crate", StringArgumentType.word()).suggests(ids()).then(arg("weight", IntegerArgumentType.integer(1, 100000)).executes(c -> add(c, true)))))
                .then(lit("remove").then(arg("crate", StringArgumentType.word()).suggests(ids()).then(arg("index", IntegerArgumentType.integer(1)).executes(Crates::remove))))
                .then(lit("weight").then(arg("crate", StringArgumentType.word()).suggests(ids()).then(arg("index", IntegerArgumentType.integer(1)).then(arg("weight", IntegerArgumentType.integer(0, 100000)).executes(Crates::weight)))))
                .then(lit("preview").then(arg("crate", StringArgumentType.word()).suggests(ids()).executes(c -> {
                    Crate cr = crate(c);
                    if (cr == null) return fail(c.getSource(), "No such crate.");
                    try {
                        preview(c.getSource().getServer(), player(c), Store.norm(str(c, "crate")), cr);
                    } catch (CommandSyntaxException e) {
                        return fail(c.getSource(), "Only players can look inside.");
                    }
                    return 1;
                })))
                .then(lit("bind").then(arg("crate", StringArgumentType.word()).suggests(ids()).executes(c -> {
                    if (crate(c) == null) return fail(c.getSource(), "No such crate.");
                    return ClickActions.start(c, "block", "crate", Store.norm(str(c, "crate")));
                })))
                .then(lit("reset").executes(c -> {
                    synchronized (Crates.class) { DEFS.clear(); seed(); }
                    save();
                    ok(c.getSource(), "The ready crates common, rare and legendary were restored.");
                    return 1;
                }));
    }

    private static int list(CommandContext<CommandSourceStack> c) {
        Store.ensure();
        ok(c.getSource(), "Crates: " + DEFS.size() + "  (tie one to a block: /omni admin crates bind <crate> or /omni admin click chest crate <crate>)");
        synchronized (Crates.class) {
            for (Map.Entry<String, Crate> e : DEFS.entrySet()) {
                Crate cr = e.getValue();
                line(c.getSource(), "\u00a7f" + e.getKey() + " \u00a77" + plain(cr.name) + ", " + cr.rows + " rows, " + cr.rewards.size() + " reward(s)" + (cr.announce ? ", announces wins" : ""));
            }
        }
        return 1;
    }

    private static int create(CommandContext<CommandSourceStack> c, int rows) {
        String id = Store.norm(str(c, "crate"));
        if (!id.matches("[a-z0-9_-]{1,24}")) return fail(c.getSource(), "Crate ids use a-z, 0-9, _ and - (1..24).");
        if (DEFS.containsKey(id)) return fail(c.getSource(), "That crate exists.");
        if (DEFS.size() >= 50) return fail(c.getSource(), "At most 50 crates.");
        Crate cr = new Crate();
        cr.name = Character.toUpperCase(id.charAt(0)) + id.substring(1) + " Crate";
        cr.rows = Gui.realRows(rows);
        synchronized (Crates.class) { DEFS.put(id, cr); }
        save();
        ok(c.getSource(), "Crate '" + id + "' created (" + cr.rows + " rows). Hold an item and run /omni admin crates add " + id + " <weight> to fill it.");
        return 1;
    }

    private static int delete(CommandContext<CommandSourceStack> c) {
        String id = Store.norm(str(c, "crate"));
        synchronized (Crates.class) {
            if (DEFS.remove(id) == null) return fail(c.getSource(), "No such crate.");
        }
        save();
        ok(c.getSource(), "Crate deleted (blocks tied to it will say the crate does not exist).");
        return 1;
    }

    private static int rewards(CommandContext<CommandSourceStack> c) {
        Crate cr = crate(c);
        if (cr == null) return fail(c.getSource(), "No such crate.");
        int total = Math.max(1, cr.totalWeight());
        ok(c.getSource(), plain(cr.name) + ": " + cr.rewards.size() + " reward(s)");
        int i = 0;
        for (Reward r : cr.rewards) {
            i++;
            String id = r.items.isEmpty() ? "-" : String.valueOf(r.items.getValue(0).getValue("id")).replace("\"", "");
            line(c.getSource(), "\u00a7e" + i + ".  \u00a7f" + (r.name.isEmpty() ? id : r.name) + " \u00a77x" + r.items.size() + " item(s), weight " + r.weight
                    + String.format(java.util.Locale.ROOT, " (%.1f%%)", 100.0 * r.weight / total));
        }
        return 1;
    }

    private static int add(CommandContext<CommandSourceStack> c, boolean hotbar) {
        Crate cr = crate(c);
        if (cr == null) return fail(c.getSource(), "No such crate.");
        ServerPlayer p;
        try {
            p = player(c);
        } catch (CommandSyntaxException e) {
            return fail(c.getSource(), "Only players can add what they hold.");
        }
        MinecraftServer sv = c.getSource().getServer();
        Reward r = new Reward();
        r.weight = IntegerArgumentType.getInteger(c, "weight");
        if (hotbar) {
            Inventory inv = p.getInventory();
            for (int i = 0; i < 9; i++) {
                ItemStack st = inv.getItem(i);
                if (Mc.empty(st)) continue;
                JsonElement j = Mc.encode(sv, st);
                if (j != null && j.isJsonObject()) r.items.add(j.getAsJsonObject());
            }
        } else {
            ItemStack st = Mc.mainHand(p);
            if (Mc.empty(st)) return fail(c.getSource(), "Hold the reward item in your main hand.");
            JsonElement j = Mc.encode(sv, st);
            if (j != null && j.isJsonObject()) r.items.add(j.getAsJsonObject());
        }
        if (r.items.isEmpty()) return fail(c.getSource(), hotbar ? "Your hotbar is empty." : "That item could not be read.");
        if (cr.rewards.size() >= 200) return fail(c.getSource(), "At most 200 rewards per crate.");
        synchronized (Crates.class) { cr.rewards.add(r); }
        save();
        ok(c.getSource(), "Reward " + cr.rewards.size() + " added (" + r.items.size() + " item(s), weight " + r.weight + ").");
        return 1;
    }

    private static int remove(CommandContext<CommandSourceStack> c) {
        Crate cr = crate(c);
        if (cr == null) return fail(c.getSource(), "No such crate.");
        int i = IntegerArgumentType.getInteger(c, "index");
        if (i > cr.rewards.size()) return fail(c.getSource(), "No reward with that number (see /omni admin crates rewards).");
        synchronized (Crates.class) { cr.rewards.remove(i - 1); }
        save();
        ok(c.getSource(), "Reward removed.");
        return 1;
    }

    private static int weight(CommandContext<CommandSourceStack> c) {
        Crate cr = crate(c);
        if (cr == null) return fail(c.getSource(), "No such crate.");
        int i = IntegerArgumentType.getInteger(c, "index");
        if (i > cr.rewards.size()) return fail(c.getSource(), "No reward with that number (see /omni admin crates rewards).");
        cr.rewards.getValue(i - 1).weight = IntegerArgumentType.getInteger(c, "weight");
        save();
        ok(c.getSource(), "Weight set.");
        return 1;
    }
}
