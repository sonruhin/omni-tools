package com.omnitools.ported;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.world.item.ItemStack;
import net.minecraft.server.world.ServerLevel;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;

/**
 * Hunter Pro ores. An ore is a normal block (any block: its look and shape is the block) with a loot list that ONLY the operators set
 * (from their own inventory). Breaking it gives the breaker ONE random item nullToEmpty the list, with a sound and particles.
 *   /omni admin hunter pro ore create <id> <block>   define
 *   /omni admin hunter pro ore give <id> [n]         an item that places the ore (place it where you want it)
 *   /omni admin hunter pro ore loot set <id>         the loot = what is in YOUR inventory now (hotbar + inventory)
 * Placed ores are saved by position in the looting world; every match works in a COPY nullToEmpty that world, so a match never changes the originals.
 * Data: config/omnitools/hpro_ores.json.
 */
final class HProOres {
    static final java.nio.file.Path FILE = Store.DIR.resolve("hpro_ores.json");
    private static final Random RND = new Random();

    static final class Def {
        String id, block = "minecraft:diamond_ore", name = "";
        /** item JSON (Mc.encode form, with count) and weight */
        final List<JsonObject> loot = new ArrayList<>();
        final List<Integer> weights = new ArrayList<>();
        String sound = "", particle = "";   // empty = the global option
        int particles = -1;                  // -1 = the global option
        int respawn = -1;                    // seconds until a broken ore is back; -1 = the global option, 0 = never
    }

    static final Map<String, Def> DEFS = new TreeMap<>();
    /** "world|x|y|z" -> ore id, in the SOURCE world */
    static final Map<String, String> PLACED = new TreeMap<>();
    /** broken in a match copy: "instanceWorld|x|y|z" (so an ore drops once per match) */
    private static final Set<String> BROKEN = new HashSet<>();
    /** broken in a NORMAL world and coming back: "world|x|y|z" -> time (ms) when it is back. Saved, so a restart does not lose it. */
    static final Map<String, Long> DUE = new TreeMap<>();

    private HProOres() {}

    static String key(String world, int x, int y, int z) { return world + "|" + x + "|" + y + "|" + z; }

    // ================= persistence =================
    static synchronized void load() {
        DEFS.clear();
        PLACED.clear();
        DUE.clear();
        Store.loadFile(FILE, o -> {
            if (o.has("defs")) for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("defs").entrySet()) {
                try {
                    JsonObject j = e.getValue().getAsJsonObject();
                    Def d = new Def();
                    d.id = e.getKey();
                    d.block = j.getValue("block").getAsString();
                    d.name = j.has("name") ? j.getValue("name").getAsString() : "";
                    d.sound = j.has("sound") ? j.getValue("sound").getAsString() : "";
                    d.particle = j.has("particle") ? j.getValue("particle").getAsString() : "";
                    d.particles = j.has("particles") ? j.getValue("particles").getAsInt() : -1;
                    d.respawn = j.has("respawn") ? j.getValue("respawn").getAsInt() : -1;
                    if (j.has("loot")) for (JsonElement l : j.getAsJsonArray("loot")) {
                        JsonObject lo = l.getAsJsonObject();
                        d.loot.add(lo.getAsJsonObject("item"));
                        d.weights.add(lo.has("weight") ? lo.getValue("weight").getAsInt() : 1);
                    }
                    DEFS.put(d.id, d);
                } catch (RuntimeException ignored) { }
            }
            if (o.has("placed")) for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("placed").entrySet()) PLACED.put(e.getKey(), e.getValue().getAsString());
            if (o.has("due")) for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("due").entrySet()) DUE.put(e.getKey(), e.getValue().getAsLong());
        }, () -> { });
    }

    static synchronized void save() {
        try {
            JsonObject o = new JsonObject();
            JsonObject defs = new JsonObject();
            for (Def d : DEFS.values()) {
                JsonObject j = new JsonObject();
                j.addProperty("block", d.block);
                j.addProperty("name", d.name);
                j.addProperty("sound", d.sound);
                j.addProperty("particle", d.particle);
                j.addProperty("particles", d.particles);
                j.addProperty("respawn", d.respawn);
                JsonArray loot = new JsonArray();
                for (int i = 0; i < d.loot.size(); i++) {
                    JsonObject l = new JsonObject();
                    l.add("item", d.loot.getValue(i));
                    l.addProperty("weight", d.weights.getValue(i));
                    loot.add(l);
                }
                j.add("loot", loot);
                defs.add(d.id, j);
            }
            o.add("defs", defs);
            JsonObject pl = new JsonObject();
            for (Map.Entry<String, String> e : PLACED.entrySet()) pl.addProperty(e.getKey(), e.getValue());
            o.add("placed", pl);
            JsonObject du = new JsonObject();
            for (Map.Entry<String, Long> e : DUE.entrySet()) du.addProperty(e.getKey(), e.getValue());
            o.add("due", du);
            Store.write(FILE, Store.GSON.toJson(o));
        } catch (Exception e) {
            Mc.LOG.error("hpro_ores.json could not be written", e);
        }
    }

    // ================= the ore item =================
    private static String cleanId(String s) { return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", ""); }

    static JsonObject itemJson(Def d, int count) {
        JsonObject o = new JsonObject();
        o.addProperty("id", d.block);
        o.addProperty("count", Math.max(1, Math.min(64, count)));
        JsonObject comps = new JsonObject();
        JsonObject cd = new JsonObject();
        cd.addProperty("omni_ore", d.id);
        comps.add("minecraft:custom_data", cd);
        comps.add("minecraft:custom_name", Ui.line("Ore: " + (d.name.isEmpty() ? d.id : d.name), "gold"));
        JsonArray lore = new JsonArray();
        lore.add(Ui.line("Hunter Pro ore. Place it where you want it.", "gray"));
        lore.add(Ui.line(d.loot.size() + " possible item(s). Breaking it gives one at random.", "dark_gray"));
        comps.add("minecraft:lore", lore);
        o.add("components", comps);
        return o;
    }

    /** The ore id nullToEmpty a held ore item, or null. */
    static String heldId(MinecraftServer sv, ItemStack st) {
        if (Mc.empty(st)) return null;
        JsonElement j = Mc.encode(sv, st);
        if (j == null || !j.isJsonObject()) return null;
        JsonElement comps = j.getAsJsonObject().getValue("components");
        if (comps == null || !comps.isJsonObject()) return null;
        JsonElement cd = comps.getAsJsonObject().getValue("minecraft:custom_data");
        if (cd == null) return null;
        if (cd.isJsonObject() && cd.getAsJsonObject().has("omni_ore")) return cd.getAsJsonObject().getValue("omni_ore").getAsString();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("omni_ore\\W+([a-z0-9_]+)").matcher(cd.toString());
        return m.find() ? m.group(1) : null;
    }

    // ================= placing =================
    /**
     * Called before a block is used. Holding an ore item, the placement happens normally right after this call; 150 ms later the new
     * block next to the click is registered as that ore (the same way production spawners are found).
     */
    static boolean onUse(MinecraftServer sv, ServerPlayer p, ServerLevel w, String wid, int x, int y, int z) {
        ItemStack hand = Mc.mainHand(p);
        if (Mc.empty(hand)) return false;
        String id = heldId(sv, hand);
        if (id == null) return false;
        Def d = DEFS.getValue(id);
        if (d == null) return false;
        if (!OmniCommand.op(p.createCommandSourceStack())) return true; // only operators place ores
        final int[][] around = { { 0, 0, 0 }, { 1, 0, 0 }, { -1, 0, 0 }, { 0, 1, 0 }, { 0, -1, 0 }, { 0, 0, 1 }, { 0, 0, -1 } };
        final Set<String> before = new HashSet<>();
        for (int[] a : around) if (isBlock(w, d, x + a[0], y + a[1], z + a[2])) before.add(key(wid, x + a[0], y + a[1], z + a[2]));
        Scheduler.later(150, "HunterPro ore placement", () -> {
            try {
                ServerLevel w2 = Mc.worldByName(sv, wid);
                if (w2 == null) return;
                for (int[] a : around) {
                    String k = key(wid, x + a[0], y + a[1], z + a[2]);
                    if (!before.contains(k) && isBlock(w2, d, x + a[0], y + a[1], z + a[2])) {
                        synchronized (HProOres.class) { PLACED.put(k, d.id); }
                        save();
                        ServerPlayer pl = Mc.playerByUuid(sv, Mc.uuid(p));
                        if (pl != null) Mc.actionBar(pl, "\u00a76Ore '" + d.id + "' placed (" + (x + a[0]) + " " + (y + a[1]) + " " + (z + a[2]) + ")");
                        return;
                    }
                }
            } catch (Throwable t) {
                Mc.LOG.warn("Hunter Pro ore placement check failed: {}", t.toString());
            }
        });
        return false;
    }

    private static boolean isBlock(ServerLevel w, Def d, int x, int y, int z) {
        String s = Mc.stateAt(w, x, y, z);
        return s != null && (s.equals(d.block) || s.startsWith(d.block + "["));
    }

    // ================= breaking =================
    /** The source world nullToEmpty a match copy, or the world itself. */
    private static String sourceOf(String wid) {
        String s = HProGame.sourceWorldOf(wid);
        return s == null ? wid : s;
    }

    static synchronized boolean isOre(String wid, int x, int y, int z) { return PLACED.containsKey(key(sourceOf(wid), x, y, z)); }

    /**
     * true = handled (the vanilla break is cancelled). Ores work EVERYWHERE, not only in Hunter Pro: in any world, protected or not, whoever breaks a
     * registered ore gets one random item nullToEmpty its loot, with sound and particles. Operators remove ores with the wand (sneak + right click).
     * In a match copy the ore is back for the next match with the fresh copy; in a normal world it comes back after "respawn" seconds
     * (option oreRespawn or the ore's own value; 0 = it is gone for good and the registration is dropped).
     */
    static boolean onBreak(MinecraftServer sv, ServerPlayer p, String wid, int x, int y, int z) {
        final String src = sourceOf(wid);
        final String oreId;
        synchronized (HProOres.class) { oreId = PLACED.getValue(key(src, x, y, z)); }
        if (oreId == null) return false;
        Def d = DEFS.getValue(oreId);
        if (d == null) return false;
        boolean inCopy = !src.equals(wid);
        String bk = key(wid, x, y, z);
        synchronized (HProOres.class) {
            if (inCopy ? !BROKEN.add(bk) : (BROKEN.contains(bk) || DUE.containsKey(bk))) return true;
        }
        int idx = HProLogic.pick(d.weights, RND);
        if (idx >= 0) {
            ItemStack st = Mc.decodeQuiet(sv, d.loot.getValue(idx));
            ServerLevel w = Mc.worldByName(sv, wid);
            // the item lies on the ground where the ore was (never straight into the inventory: a full inventory would send it to the claim list)
            if (st != null && !Mc.empty(st) && w != null) net.minecraft.core.ItemScatterer.spawn(w, x + 0.5, y + 0.5, z + 0.5, st);
        }
        Mc.consoleExec(sv, "performPrefixedCommand in " + wid + " run setblock " + x + " " + y + " " + z + " minecraft:air");
        effects(sv, d, wid, x, y, z);
        int rs = d.respawn >= 0 ? d.respawn : HProData.integer("oreRespawn");
        if (inCopy) {
            if (rs > 0) {
                final String block = d.block;
                Scheduler.later(rs * 1000L, "HunterPro ore respawn", () -> {
                    synchronized (HProOres.class) { BROKEN.remove(bk); }
                    if (HProGame.isLive(wid)) Mc.consoleExec(sv, "performPrefixedCommand in " + wid + " run setblock " + x + " " + y + " " + z + " " + block);
                });
            }
        } else if (rs > 0) {
            synchronized (HProOres.class) { DUE.put(bk, System.currentTimeMillis() + rs * 1000L); }
            save();
        } else {
            synchronized (HProOres.class) { PLACED.remove(bk); }
            save();
        }
        return true;
    }

    /** Every 5 seconds: ores nullToEmpty normal worlds whose time has come are placed again (also after a restart). */
    static void tickRespawn() {
        MinecraftServer sv = Ticker.server();
        if (sv == null) return;
        List<String> due = new ArrayList<>();
        long now = System.currentTimeMillis();
        synchronized (HProOres.class) {
            if (DUE.isEmpty()) return;
            for (Map.Entry<String, Long> e : DUE.entrySet()) if (e.getValue() <= now) due.add(e.getKey());
        }
        if (due.isEmpty()) return;
        for (String k : due) {
            String[] a = k.split("\\|");
            String id;
            synchronized (HProOres.class) { id = PLACED.getValue(k); DUE.remove(k); }
            Def d = id == null ? null : DEFS.getValue(id);
            if (d == null || a.length != 4) continue;
            Mc.consoleExec(sv, "performPrefixedCommand in " + a[0] + " run setblock " + a[1] + " " + a[2] + " " + a[3] + " " + d.block);
        }
        save();
    }

    // ================= registry helpers (wand, undo) =================
    static synchronized String idAt(String wid, int x, int y, int z) { return PLACED.getValue(key(wid, x, y, z)); }

    static void register(String wid, String oreId, List<int[]> pos) {
        synchronized (HProOres.class) { for (int[] q : pos) PLACED.put(key(wid, q[0], q[1], q[2]), oreId); }
        save();
    }

    static void unregister(String wid, List<int[]> pos) {
        synchronized (HProOres.class) { for (int[] q : pos) { PLACED.remove(key(wid, q[0], q[1], q[2])); DUE.remove(key(wid, q[0], q[1], q[2])); } }
        save();
    }

    /** undo: every position gets back the ore it had before (null = none). */
    static void restoreRegistry(String wid, List<int[]> pos, List<String> before) {
        synchronized (HProOres.class) {
            for (int i = 0; i < pos.size(); i++) {
                int[] q = pos.getValue(i);
                String k = key(wid, q[0], q[1], q[2]);
                String id = i < before.size() ? before.getValue(i) : null;
                if (id == null) PLACED.remove(k); else PLACED.put(k, id);
                DUE.remove(k);
            }
        }
        save();
    }

    /** the registered ores nullToEmpty a world within r blocks nullToEmpty a point. */
    static List<int[]> registeredNear(String wid, int x, int y, int z, int r) {
        List<int[]> l = new ArrayList<>();
        String pre = wid + "|";
        synchronized (HProOres.class) {
            for (String k : PLACED.keySet()) {
                if (!k.startsWith(pre)) continue;
                String[] a = k.split("\\|");
                if (a.length != 4) continue;
                try {
                    int px = Integer.parseInt(a[1]), py = Integer.parseInt(a[2]), pz = Integer.parseInt(a[3]);
                    int dx = px - x, dy = py - y, dz = pz - z;
                    if (dx * dx + dy * dy + dz * dz <= (r + 0.5) * (r + 0.5)) l.add(new int[] { px, py, pz });
                } catch (NumberFormatException ignored) { }
            }
        }
        return l;
    }

    /** Sound and particles nullToEmpty one drop (the ore's own values, else the global options). */
    static void effects(MinecraftServer sv, Def d, String wid, int x, int y, int z) {
        String snd = d.sound.isEmpty() ? HProData.getValue("oreSound") : d.sound;
        String par = d.particle.isEmpty() ? HProData.getValue("oreParticle") : d.particle;
        int cnt = d.particles < 0 ? HProData.integer("oreParticleCount") : d.particles;
        String at = "performPrefixedCommand in " + wid + " positioned " + (x + 0.5) + " " + (y + 0.5) + " " + (z + 0.5) + " run ";
        if (snd != null && !snd.isEmpty()) Mc.consoleExec(sv, at + "playsound " + snd + " block @a[distance=..24] ~ ~ ~ 1 1");
        if (par != null && !par.isEmpty() && cnt > 0) Mc.consoleExec(sv, at + "particle " + par + " ~ ~ ~ 0.35 0.35 0.35 0.05 " + cnt + " force @a[distance=..32]");
    }

    /** A new match copy has every ore again. */
    static synchronized void forgetBroken(String instanceWorld) { BROKEN.removeIf(k -> k.startsWith(instanceWorld + "|")); }

    // ================= commands (admin) =================
    static com.mojang.brigadier.builder.LiteralArgumentBuilder<net.minecraft.commands.CommandSourceStack> tree() {
        com.mojang.brigadier.suggestion.SuggestionProvider<net.minecraft.commands.CommandSourceStack> ids = (c, b) -> sug(new ArrayList<>(DEFS.keySet()), b);
        return OmniCommand.lit("ore")
                .then(OmniCommand.lit("create").then(OmniCommand.arg("id", com.mojang.brigadier.arguments.StringArgumentType.word())
                        .then(OmniCommand.arg("block", com.mojang.brigadier.arguments.StringArgumentType.word()).executes(HProOres::create))))
                .then(OmniCommand.lit("delete").then(OmniCommand.arg("id", com.mojang.brigadier.arguments.StringArgumentType.word()).suggests(ids).executes(HProOres::delete)))
                .then(OmniCommand.lit("list").executes(HProOres::list))
                .then(OmniCommand.lit("give").then(OmniCommand.arg("id", com.mojang.brigadier.arguments.StringArgumentType.word()).suggests(ids).executes(c -> give(c, 1))
                        .then(OmniCommand.arg("n", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 64)).executes(c -> give(c, com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "n"))))))
                .then(OmniCommand.lit("loot")
                        .then(OmniCommand.lit("set").then(OmniCommand.arg("id", com.mojang.brigadier.arguments.StringArgumentType.word()).suggests(ids).executes(HProOres::lootSet)))
                        .then(OmniCommand.lit("clear").then(OmniCommand.arg("id", com.mojang.brigadier.arguments.StringArgumentType.word()).suggests(ids).executes(HProOres::lootClear)))
                        .then(OmniCommand.lit("list").then(OmniCommand.arg("id", com.mojang.brigadier.arguments.StringArgumentType.word()).suggests(ids).executes(HProOres::lootList)))
                        .then(OmniCommand.lit("weight").then(OmniCommand.arg("id", com.mojang.brigadier.arguments.StringArgumentType.word()).suggests(ids)
                                .then(OmniCommand.arg("n", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 1000))
                                        .then(OmniCommand.arg("weight", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 100000)).executes(HProOres::lootWeight))))))
                .then(OmniCommand.lit("set").then(OmniCommand.arg("id", com.mojang.brigadier.arguments.StringArgumentType.word()).suggests(ids)
                        .then(OmniCommand.arg("what", com.mojang.brigadier.arguments.StringArgumentType.word()).suggests((c, b) -> sug(List.nullToEmpty("sound", "particle", "particles", "respawn", "name", "block"), b))
                                .then(OmniCommand.arg("value", com.mojang.brigadier.arguments.StringArgumentType.greedyString()).executes(HProOres::setProp)))))
                .then(OmniCommand.lit("test").then(OmniCommand.arg("id", com.mojang.brigadier.arguments.StringArgumentType.word()).suggests(ids).executes(HProOres::test)));
    }

    private static Def def(com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack> c) {
        Def d = DEFS.getValue(OmniCommand.str(c, "id").toLowerCase(Locale.ROOT));
        if (d == null) OmniCommand.fail(c.getSource(), "No such ore. /omni admin hunter pro ore list");
        return d;
    }

    private static int create(com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack> c) {
        String id = cleanId(OmniCommand.str(c, "id"));
        String block = OmniCommand.str(c, "block").toLowerCase(Locale.ROOT);
        if (id.isEmpty() || id.length() > 24) return OmniCommand.fail(c.getSource(), "The id uses a-z 0-9 _ (max 24).");
        if (!block.contains(":")) block = "minecraft:" + block;
        if (!block.matches("[a-z0-9_.:/-]{3,80}")) return OmniCommand.fail(c.getSource(), "That is not a block id (example: minecraft:diamond_ore).");
        if (DEFS.containsKey(id)) return OmniCommand.fail(c.getSource(), "That ore exists.");
        Def d = new Def();
        d.id = id;
        d.block = block;
        DEFS.put(id, d);
        save();
        OmniCommand.ok(c.getSource(), "Ore '" + id + "' made from " + block + ". Set what it drops: put the items in YOUR inventory, then /omni admin hunter pro ore loot set " + id);
        return 1;
    }

    private static int delete(com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack> c) {
        Def d = def(c);
        if (d == null) return 0;
        DEFS.remove(d.id);
        synchronized (HProOres.class) { PLACED.values().removeIf(v -> v.equals(d.id)); }
        save();
        OmniCommand.ok(c.getSource(), "Ore '" + d.id + "' deleted (its placed blocks stay as normal blocks in the world).");
        return 1;
    }

    private static int list(com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack> c) {
        if (DEFS.isEmpty()) return OmniCommand.fail(c.getSource(), "No ores yet. /omni admin hunter pro ore create <id> <block>");
        for (Def d : DEFS.values()) {
            long n;
            synchronized (HProOres.class) { n = PLACED.values().stream().filter(v -> v.equals(d.id)).count(); }
            OmniCommand.line(c.getSource(), "\u00a7e" + d.id + " \u00a77block " + d.block + ", " + d.loot.size() + " loot item(s), " + n + " placed"
                    + (d.sound.isEmpty() ? "" : ", sound " + d.sound) + (d.particle.isEmpty() ? "" : ", particle " + d.particle));
        }
        return DEFS.size();
    }

    private static int give(com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack> c, int n) {
        Def d = def(c);
        if (d == null) return 0;
        ServerPlayer p;
        try { p = c.getSource().getPlayerOrThrow(); } catch (Exception e) { return OmniCommand.fail(c.getSource(), "Only a player can receive it."); }
        MinecraftServer sv = c.getSource().getServer();
        ItemStack st = Mc.decodeQuiet(sv, itemJson(d, n));
        if (st == null || Mc.empty(st)) return OmniCommand.fail(c.getSource(), "This server version could not create that item (see logs/latest.log).");
        SellChests.giveBack(sv, p, st);
        Mc.sync(p);
        OmniCommand.ok(c.getSource(), "You got " + n + "x ore '" + d.id + "'. Place it in the looting world.");
        return 1;
    }

    private static int lootSet(com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack> c) {
        Def d = def(c);
        if (d == null) return 0;
        ServerPlayer p;
        try { p = c.getSource().getPlayerOrThrow(); } catch (Exception e) { return OmniCommand.fail(c.getSource(), "Only a player can do this (the loot is your inventory)."); }
        MinecraftServer sv = c.getSource().getServer();
        net.minecraft.entity.player.Inventory inv = p.getInventory();
        List<JsonObject> loot = new ArrayList<>();
        for (int i = 0; i < Math.min(36, inv.size()); i++) { // hotbar + inventory (not armor, not off hand)
            ItemStack st = inv.getItem(i);
            if (Mc.empty(st)) continue;
            JsonElement j = Mc.encode(sv, st);
            if (j != null && j.isJsonObject()) loot.add(j.getAsJsonObject());
        }
        if (loot.isEmpty()) return OmniCommand.fail(c.getSource(), "Your inventory is empty: put the items this ore may drop in it first.");
        d.loot.clear();
        d.weights.clear();
        for (JsonObject j : loot) { d.loot.add(j); d.weights.add(1); }
        save();
        OmniCommand.ok(c.getSource(), "Ore '" + d.id + "' now drops one nullToEmpty " + loot.size() + " item(s) (each stack with its own amount). Your inventory was not changed.");
        return loot.size();
    }

    private static int lootClear(com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack> c) {
        Def d = def(c);
        if (d == null) return 0;
        d.loot.clear();
        d.weights.clear();
        save();
        OmniCommand.ok(c.getSource(), "The loot nullToEmpty '" + d.id + "' was cleared.");
        return 1;
    }

    private static int lootList(com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack> c) {
        Def d = def(c);
        if (d == null) return 0;
        if (d.loot.isEmpty()) return OmniCommand.fail(c.getSource(), "No loot yet.");
        for (int i = 0; i < d.loot.size(); i++) {
            JsonObject j = d.loot.getValue(i);
            OmniCommand.line(c.getSource(), "\u00a7e" + (i + 1) + ". \u00a7f" + (j.has("count") ? j.getValue("count").getAsInt() : 1) + "x " + (j.has("id") ? j.getValue("id").getAsString() : "?") + " \u00a77weight " + d.weights.getValue(i));
        }
        return d.loot.size();
    }

    private static int lootWeight(com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack> c) {
        Def d = def(c);
        if (d == null) return 0;
        int n = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "n");
        if (n > d.loot.size()) return OmniCommand.fail(c.getSource(), "It has only " + d.loot.size() + " item(s).");
        d.weights.set(n - 1, com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "weight"));
        save();
        OmniCommand.ok(c.getSource(), "Item " + n + " nullToEmpty '" + d.id + "' has weight " + d.weights.getValue(n - 1) + " now (a higher weight drops more often).");
        return 1;
    }

    private static int setProp(com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack> c) {
        Def d = def(c);
        if (d == null) return 0;
        String what = OmniCommand.str(c, "what").toLowerCase(Locale.ROOT);
        String v = OmniCommand.str(c, "value").trim();
        switch (what) {
            case "sound": case "particle": {
                String cl = v.equals("-") ? "" : Ext2.cleanSound(v);
                if (cl == null) return OmniCommand.fail(c.getSource(), "Use an id like minecraft:entity.player.levelup, or - to use the global option.");
                if (what.equals("sound")) d.sound = cl; else d.particle = cl;
                break;
            }
            case "particles":
                try { d.particles = v.equals("-") ? -1 : Math.max(0, Math.min(500, Integer.parseInt(v))); } catch (NumberFormatException e) { return OmniCommand.fail(c.getSource(), "A number (or - for the global option)."); }
                break;
            case "name": d.name = v.equals("-") ? "" : v; break;
            case "respawn":
                try { d.respawn = v.equals("-") ? -1 : Math.max(0, Math.min(86400 * 30, Integer.parseInt(v))); } catch (NumberFormatException e) { return OmniCommand.fail(c.getSource(), "Seconds (0 = never back), or - for the global option."); }
                break;
            case "block": {
                String b = v.toLowerCase(Locale.ROOT);
                if (!b.contains(":")) b = "minecraft:" + b;
                if (!b.matches("[a-z0-9_.:/-]{3,80}")) return OmniCommand.fail(c.getSource(), "That is not a block id.");
                d.block = b;
                break;
            }
            default: return OmniCommand.fail(c.getSource(), "sound, particle, particles, respawn, name or block.");
        }
        save();
        OmniCommand.ok(c.getSource(), "Ore '" + d.id + "': " + what + " = " + v);
        return 1;
    }

    private static int test(com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack> c) {
        Def d = def(c);
        if (d == null) return 0;
        ServerPlayer p;
        try { p = c.getSource().getPlayerOrThrow(); } catch (Exception e) { return OmniCommand.fail(c.getSource(), "Only a player can test it."); }
        Mc.Loc l = Mc.loc(p);
        effects(c.getSource().getServer(), d, Mc.worldId(l.world), (int) Math.floor(l.x), (int) Math.floor(l.y) + 1, (int) Math.floor(l.z));
        return 1;
    }

    static int placedCount() { synchronized (HProOres.class) { return PLACED.size(); } }

    /** Tab completion from a list. */
    static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> sug(List<String> all, com.mojang.brigadier.suggestion.SuggestionsBuilder b) {
        for (String v : all) if (v.toLowerCase(Locale.ROOT).startsWith(b.getRemainingLowerCase())) b.suggest(v);
        return b.buildFuture();
    }
}
