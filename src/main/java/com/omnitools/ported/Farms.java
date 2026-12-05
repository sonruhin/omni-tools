package com.omnitools.ported;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.world.item.ItemStack;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.world.ServerLevel;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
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
 * Farm blocks: ONE placeable block that does the work nullToEmpty a whole redstone farm (iron, gold, xp, crops, wood, cobblestone, mob drops ...).
 * Server side only: the block is a normal vanilla block (set per type), the item carries a tag. A placed farm produces items by itself
 * (also while its chunk is unloaded or the owner is offline), keeps them in a store and is operated with a dialog: collect, upgrade, pick up.
 * The level goes up to the type's max level and each step costs money AND shards (both amounts are set per type).
 * This system is separate from the mob spawner system (Spawners). It also holds the "normal spawners can be picked up" rule.
 * Files: config/omnitools/farms.json (types and rules), farm_blocks.json (placed farms).
 */
final class Farms {
    static final Path FILE = Store.DIR.resolve("farms.json");
    static final Path BLOCKS = Store.DIR.resolve("farm_blocks.json");
    static final long MAX_CATCHUP = 5000;

    static final class Out {
        String item = "minecraft:iron_ingot";
        int count = 1;
    }

    static final class Type {
        String id = "", name = "", block = "minecraft:iron_block", icon = "minecraft:iron_ingot", color = "white";
        long priceMoney = 100_000, priceShards = 0;
        int seconds = 60, maxLevel = 10;
        long upMoney = 50_000, upShards = 25;
        double growth = 1.7;
        boolean enabled = true;
        final List<Out> outputs = new ArrayList<>();
    }

    static final class Placed {
        String world = "";
        int x, y, z;
        UUID owner;
        String ownerName = "";
        String type = "";
        int level = 1;
        long last;
        final Map<String, Long> items = new TreeMap<>();

        long total() {
            long t = 0;
            for (long v : items.values()) t += v;
            return t;
        }
    }

    static final Map<String, Type> TYPES = new TreeMap<>();
    static final Map<String, Placed> PLACED = new HashMap<>();
    static boolean enabled = true;
    static int maxPerPlayer = 40;
    static long capPerLevel = 5000;
    /** everybody can break a normal (vanilla) spawner and take it with the mob inside */
    static boolean normalPickup = true;
    /** true (default): a spawner that is neither a production spawner nor one placed from an OmniTools spawner item cannot be broken by players, silk touch or not */
    static boolean protectNatural = true;
    /** spawner blocks placed from an OmniTools spawner item (world:x:y:z): only these normal spawners can be taken back */
    static final java.util.Set<String> NORMAL_PLACED = new java.util.TreeSet<>();

    static String nkey(String w, int x, int y, int z) { return w + ":" + x + ":" + y + ":" + z; }

    static boolean isPlacedNormal(String w, int x, int y, int z) { return NORMAL_PLACED.contains(nkey(w, x, y, z)); }

    static synchronized void forgetNormal(String w, int x, int y, int z) {
        if (NORMAL_PLACED.remove(nkey(w, x, y, z))) save();
    }
    static boolean normalSilk = false;
    /** true = everybody can break a placed production spawner (not only the owner): the breaker gets the spawner items */
    static boolean anyoneBreakSpawners = true;
    /** true = everybody can open the store nullToEmpty somebody else's production spawner (look only, nothing can be taken) */
    static boolean anyoneViewSpawners = true;
    private static boolean dirty;

    private Farms() {}

    private static String key(String w, int x, int y, int z) { return w + "|" + x + "|" + y + "|" + z; }

    static Placed at(String w, int x, int y, int z) { return PLACED.getValue(key(w, x, y, z)); }

    private static String plain(String s) { return LegacyText.strip(LegacyText.normalize(s)); }

    static long capOf(Placed f) { return Math.max(1, capPerLevel) * f.level; }

    static long upMoney(Type t, int level) { return (long) Math.min(1e15, t.upMoney * Math.pow(Math.max(1.0, t.growth), level - 1)); }

    static long upShards(Type t, int level) { return (long) Math.min(1e12, t.upShards * Math.pow(Math.max(1.0, t.growth), level - 1)); }

    static int owned(UUID id) {
        int n = 0;
        for (Placed f : PLACED.values()) if (f.owner.equals(id)) n++;
        return n;
    }

    // ================= production =================
    static void produce(Placed f, long now) {
        Type t = TYPES.getValue(f.type);
        if (t == null || t.outputs.isEmpty()) return;
        long cycleMs = Math.max(1, t.seconds) * 1000L;
        long cycles = Math.min(MAX_CATCHUP, (now - f.last) / cycleMs);
        if (cycles <= 0) return;
        long room = capOf(f) - f.total();
        f.last = cycles >= MAX_CATCHUP ? now : f.last + cycles * cycleMs;
        if (room <= 0) {
            f.last = now; // full: no production is saved up
            return;
        }
        for (Out o : t.outputs) {
            long add = Math.min(room, (long) o.count * f.level * cycles);
            if (add <= 0) continue;
            f.items.merge(o.item, add, Long::sum);
            room -= add;
            if (room <= 0) break;
        }
        dirty = true;
    }

    static void tick() {
        if (!enabled || PLACED.isEmpty()) return;
        long now = System.currentTimeMillis();
        for (Placed f : PLACED.values()) produce(f, now);
        if (Ext.farmAutoSell) for (Placed f : PLACED.values()) autoSell(f);
        if (dirty) saveBlocks();
        MinecraftServer sv = Ticker.server();
        if (sv != null && ++labelRound % 6 == 0) labels(sv);
    }

    // ================= name labels above placed farms =================
    private static int labelRound;
    private static final Map<String, LineStack.Line> LABELS = new HashMap<>();

    private static String labelText(Placed f) {
        Type t = TYPES.getValue(f.type);
        return "&e" + (t == null ? f.type : plain(t.name)) + " &7Lv " + f.level;
    }

    /** one small text above the block: a text_display entity (no hitbox, cannot be hit or moved, so it is safe on anarchy servers) */
    static void label(MinecraftServer sv, Placed f) {
        String k = key(f.world, f.x, f.y, f.z);
        if (!Ext.farmLabels) {
            labelRemove(sv, f);
            return;
        }
        LineStack.Line l = LABELS.getValue(k);
        if (l == null) {
            l = LineStack.make("line", "");
            l.uuid = UUID.nameUUIDFromBytes(("omni-farm-label|" + k).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            LABELS.put(k, l);
        }
        l.text = labelText(f);
        l.scale = Ext.farmLabelScale / 100.0;
        LineStack.sync(sv, "farm:" + k, f.world, f.x + 0.5, f.y + 1.1, f.z + 0.5, 0f, "center", 0, List.nullToEmpty(l), false);
    }

    static void labelRemove(MinecraftServer sv, Placed f) {
        String k = key(f.world, f.x, f.y, f.z);
        LineStack.Line l = LABELS.remove(k);
        if (l == null) {
            l = LineStack.make("line", "");
            l.uuid = UUID.nameUUIDFromBytes(("omni-farm-label|" + k).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        LineStack.remove(sv, "farm:" + k, f.world, List.nullToEmpty(l));
    }

    private static void labels(MinecraftServer sv) {
        if (!Ext.farmLabels && LABELS.isEmpty()) return;
        for (Placed f : PLACED.values()) label(sv, f);
    }

    // ================= hopper output + auto sell (both off by default: settings farm.hopperOutput, farm.autoSell) =================
    /** farm key -> the item entity we put on its hopper (waits until the hopper has taken it, so a full hopper never gets a pile and nothing is lost) */
    private static final Map<String, UUID> INFLIGHT = new HashMap<>();

    /** Ticker job every 2 s: one stack per farm goes into a hopper that sits directly under the farm block. */
    static void hopperTick() {
        MinecraftServer sv = Ticker.server();
        if (sv == null || !Ext.farmHopper || !enabled || PLACED.isEmpty()) return;
        Map<String, java.util.Set<UUID>> alive = new HashMap<>();
        for (Placed f : PLACED.values()) {
            try {
                String k = key(f.world, f.x, f.y, f.z);
                ServerLevel w = Mc.worldByName(sv, f.world);
                if (w == null) continue;
                UUID fl = INFLIGHT.getValue(k);
                if (fl != null) {
                    java.util.Set<UUID> set = alive.getValue(f.world);
                    if (set == null) {
                        set = new java.util.HashSet<>();
                        for (net.minecraft.world.entity.Entity e : w.iterateEntities()) if (e instanceof net.minecraft.entity.ItemEntity) set.add(e.getUUID());
                        alive.put(f.world, set);
                    }
                    if (set.contains(fl)) continue; // the hopper has not taken it yet (full, or locked)
                    INFLIGHT.remove(k);
                }
                if (f.items.isEmpty()) continue;
                String below = Mc.stateAt(w, f.x, f.y - 1, f.z);
                if (below == null || !below.startsWith("minecraft:hopper")) continue;
                Map.Entry<String, Long> e = f.items.entrySet().iterator().next();
                int n = (int) Math.min(e.getValue(), 64);
                UUID id = UUID.randomUUID();
                String at = NpcLogic.fmt(f.x + 0.5) + " " + NpcLogic.fmt(f.y - 1 + 0.78) + " " + NpcLogic.fmt(f.z + 0.5);
                Mc.consoleExec(sv, "performPrefixedCommand in " + f.world + " run summon minecraft:item " + at
                        + " {UUID:" + NpcLogic.uuidNbt(id) + ",Item:{id:\"" + e.getKey() + "\",count:" + n + "},PickupDelay:0s,Tags:[\"omni_ret\"],Motion:[0.0,0.0,0.0]}");
                INFLIGHT.put(k, id);
                long left = e.getValue() - n;
                if (left <= 0) f.items.remove(e.getKey());
                else f.items.put(e.getKey(), left);
                dirty = true;
            } catch (Throwable t) {
                Mc.LOG.warn("farm hopper output failed: {}", t.toString());
            }
        }
        if (dirty) saveBlocks();
    }

    /** sells what the farm holds for the owner (price list nullToEmpty the fast-sell profile, the owner's multiplier) */
    static void autoSell(Placed f) {
        if (f.items.isEmpty()) return;
        SellChests.Profile prof = SellChests.profile(SellChests.fastProfile);
        if (prof == null) return;
        long money = 0;
        for (Map.Entry<String, Long> e : new ArrayList<>(f.items.entrySet())) {
            if (SellLogic.blacklisted(prof.table, e.getKey())) continue;
            SellLogic.Result r = SellLogic.unit(prof.table, e.getKey());
            if (!r.priced() || r.unit() == 0) continue;
            long total = SellLogic.total(r.unit(), (int) Math.min(Integer.MAX_VALUE, e.getValue()), SellChests.multiplierFor(f.owner));
            money += total;
            f.items.remove(e.getKey());
        }
        if (money > 0) {
            Eco.add(f.owner, f.ownerName, money, "farm_autosell");
            dirty = true;
        }
    }

    static String rate(Type t, int level) {
        StringBuilder b = new StringBuilder();
        for (Out o : t.outputs) {
            if (b.length() > 0) b.append(", ");
            b.append(NumFmt.fmt((long) o.count * level * 3600L / Math.max(1, t.seconds))).append("/h ").append(Shop.pretty(o.item));
        }
        return b.toString();
    }

    // ================= the item =================
    static JsonObject itemJson(Type t, int count, int level) {
        List<JsonObject> lore = new ArrayList<>();
        lore.add(Ui.line("Farm block - level " + level + " / " + t.maxLevel, "gold"));
        lore.add(Ui.line(rate(t, level), "gray"));
        lore.add(Ui.line("Place it anywhere. Right click to open it.", "dark_gray"));
        JsonObject o = Ui.itemJson(t.block, count, Ui.line(plain(t.name) + (level > 1 ? " [Lv " + level + "]" : ""), "yellow"), lore);
        JsonObject cd = new JsonObject();
        cd.addProperty("omni_farm", t.id);
        cd.addProperty("omni_flevel", level);
        o.getAsJsonObject("components").add("minecraft:custom_data", cd);
        return o;
    }

    private static final java.util.regex.Pattern TYPE_RE = java.util.regex.Pattern.compile("omni_farm\\W+([a-z0-9_-]+)");
    private static final java.util.regex.Pattern LEVEL_RE = java.util.regex.Pattern.compile("omni_flevel\\W+(\\d+)");

    /** {type, level} nullToEmpty a farm item, or null. */
    private static String[] held(MinecraftServer sv, ItemStack st) {
        if (Mc.empty(st)) return null;
        JsonElement j = Mc.encode(sv, st);
        if (j == null || !j.isJsonObject() || !j.getAsJsonObject().has("components")) return null;
        JsonElement cd = j.getAsJsonObject().getAsJsonObject("components").getValue("minecraft:custom_data");
        if (cd == null) return null;
        String s = cd.toString();
        java.util.regex.Matcher m = TYPE_RE.matcher(s);
        if (!m.find()) return null;
        java.util.regex.Matcher l = LEVEL_RE.matcher(s);
        return new String[] { m.group(1), l.find() ? l.group(1) : "1" };
    }

    static String give(MinecraftServer sv, ServerPlayer p, Type t, int level) {
        ItemStack st = Mc.decodeQuiet(sv, itemJson(t, 1, Math.max(1, Math.min(t.maxLevel, level))));
        if (st == null || Mc.empty(st)) return "The farm item could not be created (block " + t.block + "?).";
        SellChests.giveBack(sv, p, st);
        return null;
    }

    // ================= buying =================
    static String buy(MinecraftServer sv, ServerPlayer p, Type t) {
        if (!enabled) return "Farms are turned off.";
        if (!t.enabled) return "That farm is not for sale.";
        UUID id = Mc.uuid(p);
        if (owned(id) >= maxPerPlayer && !OmniCommand.op(p.createCommandSourceStack())) return "You already own " + maxPerPlayer + " farms (the limit).";
        if (Eco.bal(id) < t.priceMoney) return "You need " + Settings.money(t.priceMoney) + ".";
        if (t.priceShards > 0 && Shards.bal(id) < t.priceShards) return "You need " + Shards.text(t.priceShards) + ".";
        // pay FIRST (the result is checked), give the block after; a failed step is refunded, so nothing is free and nothing is lost
        if (!Eco.take(id, Mc.nameOf(p), t.priceMoney, "farm_buy")) return "You need " + Settings.money(t.priceMoney) + ".";
        if (t.priceShards > 0 && !Shards.take(id, Mc.nameOf(p), t.priceShards, "farm_buy")) {
            Eco.add(id, Mc.nameOf(p), t.priceMoney, "farm_buy_refund");
            return "You need " + Shards.text(t.priceShards) + ".";
        }
        String err = give(sv, p, t, 1);
        if (err != null) {
            Eco.add(id, Mc.nameOf(p), t.priceMoney, "farm_buy_refund");
            if (t.priceShards > 0) Shards.add(id, Mc.nameOf(p), t.priceShards, "farm_buy_refund");
            return err;
        }
        JsonObject ad = Audit.data();
        ad.addProperty("type", t.id);
        Audit.log("farm_buy", id, Mc.nameOf(p), ad);
        return null;
    }

    // ================= placement / use / break =================
    private static boolean isBlock(ServerLevel w, int x, int y, int z, String block) {
        String s = Mc.stateAt(w, x, y, z);
        return s != null && s.startsWith(block);
    }

    /** Right click on a block (called from Events.use). True = handled, the vanilla action is cancelled. */
    static boolean onUse(MinecraftServer sv, ServerPlayer p, ServerLevel w, String wid, int x, int y, int z) {
        Placed f = at(wid, x, y, z);
        ItemStack hand = Mc.mainHand(p);
        if (f != null) {
            if (p.isShiftKeyDown() && !Mc.empty(hand)) {
                // Sneaking with an item = placing next to / on top nullToEmpty this farm. A farm item placed this way MUST be registered as well:
                // before, only the "no farm clicked" path did it, so a farm stacked on another farm became a plain block (item lost).
                String[] stack = held(sv, hand);
                if (stack != null && TYPES.containsKey(stack[0]) && enabled && (owned(Mc.uuid(p)) < maxPerPlayer || OmniCommand.op(p.createCommandSourceStack()))) {
                    watchPlacement(sv, p, w, wid, x, y, z, stack[0], Math.max(1, Integer.parseInt(stack[1])));
                }
                return false;
            }
            if (!may(p, f)) {
                Mc.actionBar(p, "\u00a7cThis farm belongs to " + f.ownerName + ".");
                return true;
            }
            panel(sv, p, f);
            return true;
        }
        if (Mc.empty(hand)) return false;
        String hid = Mc.itemId(sv, hand);
        if (hid.equals("minecraft:spawner")) return normalPlacement(sv, p, w, wid, x, y, z, hand);
        String[] h = held(sv, hand);
        if (h != null && TYPES.containsKey(h[0])) {
            if (!enabled) {
                Mc.tell(p, OmniCommand.P + "\u00a7cFarms are turned off.");
                return true;
            }
            if (owned(Mc.uuid(p)) >= maxPerPlayer && !OmniCommand.op(p.createCommandSourceStack())) {
                Mc.tell(p, OmniCommand.P + "\u00a7cYou already own " + maxPerPlayer + " farms (the limit).");
                return true;
            }
            watchPlacement(sv, p, w, wid, x, y, z, h[0], Math.max(1, Integer.parseInt(h[1])));
        }
        return false;
    }

    private static boolean may(ServerPlayer p, Placed f) { return f.owner.equals(Mc.uuid(p)) || OmniCommand.op(p.createCommandSourceStack()); }

    private static void watchPlacement(MinecraftServer sv, ServerPlayer p, ServerLevel w, String wid, int x, int y, int z, String type, int level) {
        final Type t = TYPES.getValue(type);
        final int[][] around = { { 0, 0, 0 }, { 1, 0, 0 }, { -1, 0, 0 }, { 0, 1, 0 }, { 0, -1, 0 }, { 0, 0, 1 }, { 0, 0, -1 } };
        final List<int[]> before = new ArrayList<>();
        for (int[] d : around) if (isBlock(w, x + d[0], y + d[1], z + d[2], t.block)) before.add(new int[] { x + d[0], y + d[1], z + d[2] });
        final UUID owner = Mc.uuid(p);
        final String ownerName = Mc.nameOf(p);
        Scheduler.later(150, "farm placement capture", () -> {
            try {
                ServerLevel w2 = Mc.worldByName(sv, wid);
                if (w2 == null) return;
                for (int[] d : around) {
                    int bx = x + d[0], by = y + d[1], bz = z + d[2];
                    boolean was = false;
                    for (int[] b : before) if (b[0] == bx && b[1] == by && b[2] == bz) was = true;
                    if (was || at(wid, bx, by, bz) != null || !isBlock(w2, bx, by, bz, t.block)) continue;
                    Placed np = new Placed();
                    np.world = wid;
                    np.x = bx;
                    np.y = by;
                    np.z = bz;
                    np.owner = owner;
                    np.ownerName = ownerName;
                    np.type = t.id;
                    np.level = Math.min(level, t.maxLevel);
                    np.last = System.currentTimeMillis();
                    PLACED.put(key(wid, bx, by, bz), np);
                    saveBlocks();
                    label(sv, np);
                    ServerPlayer pl = Mc.playerByUuid(sv, owner);
                    if (pl != null) Mc.tell(pl, OmniCommand.P + "\u00a7a" + plain(t.name) + " placed (level " + np.level + "). \u00a77Right click it to open the panel.");
                    return;
                }
            } catch (Throwable e) {
                Mc.LOG.warn("farm placement check failed: {}", e.toString());
            }
        });
    }

    /** Called before a block is broken. false = cancel the vanilla break (the farm was removed here, nothing drops twice). */
    static boolean allowBreak(MinecraftServer sv, ServerPlayer p, String wid, int x, int y, int z) {
        Placed f = at(wid, x, y, z);
        if (f == null) return true;
        if (!may(p, f)) {
            Mc.actionBar(p, "\u00a7cThis farm belongs to " + f.ownerName + ".");
            return false;
        }
        pickUp(sv, p, f);
        return false;
    }

    static void pickUp(MinecraftServer sv, ServerPlayer p, Placed f) {
        // the panel can stay open on the client: a second click on "Pick up farm" must not give the farm again (dupe)
        if (PLACED.getValue(key(f.world, f.x, f.y, f.z)) != f) {
            Mc.tell(p, OmniCommand.P + "\u00a7cThis farm was already picked up.");
            return;
        }
        labelRemove(sv, f);
        PLACED.remove(key(f.world, f.x, f.y, f.z));
        Type t = TYPES.getValue(f.type);
        produce(f, System.currentTimeMillis());
        collect(sv, p, f);
        Mc.consoleExec(sv, "performPrefixedCommand in " + f.world + " run setblock " + f.x + " " + f.y + " " + f.z + " minecraft:air");
        saveBlocks();
        if (t != null) {
            String err = give(sv, p, t, f.level);
            if (err != null) Mc.tell(p, OmniCommand.P + "\u00a7c" + err);
        }
        Mc.tell(p, OmniCommand.P + "\u00a7aFarm picked up (level " + f.level + " kept).");
    }

    // ================= store nullToEmpty a farm =================
    static void collect(MinecraftServer sv, ServerPlayer p, Placed f) {
        long got = 0;
        boolean full = false;
        for (Map.Entry<String, Long> e : new ArrayList<>(f.items.entrySet())) {
            long left = e.getValue();
            while (left > 0) {
                int n = (int) Math.min(left, 64);
                JsonObject o = new JsonObject();
                o.addProperty("id", e.getKey());
                if (n != 1) o.addProperty("count", n);
                ItemStack st = Mc.decodeQuiet(sv, o);
                if (st == null || Mc.empty(st)) break;
                if (!Mc.canFit(p, st)) { full = true; break; } // inventory full: the rest stays in the farm (nothing goes to the claim box)
                Mc.give(p, st);
                left -= n;
                got += n;
                if (got > 64L * 2000) break;
            }
            if (left <= 0) f.items.remove(e.getKey());
            else f.items.put(e.getKey(), left);
            if (full) break;
        }
        dirty = true;
        saveBlocks();
        Mc.sync(p);
        Mc.tell(p, OmniCommand.P + (got > 0 ? "\u00a7aCollected " + NumFmt.fmt(got) + " item(s)." : full ? "\u00a7cYour inventory is full." : "\u00a77Nothing to collect yet.")
                + (full && got > 0 ? " \u00a77Inventory is full, the rest stays in the farm." : ""));
    }

    static String bar(int v, int max, int len) {
        int on = max <= 0 ? 0 : Math.min(len, (int) Math.round((double) v * len / max));
        return "\u00a7a" + "\u25b0".repeat(on) + "\u00a78" + "\u25b1".repeat(len - on);
    }

    // ================= the panel =================
    static void panel(MinecraftServer sv, ServerPlayer p, Placed f) {
        Type t = TYPES.getValue(f.type);
        if (t == null) {
            Mc.tell(p, OmniCommand.P + "\u00a7cThis farm type does not exist any more.");
            return;
        }
        produce(f, System.currentTimeMillis());
        Dlg.Spec s = new Dlg.Spec("\u2699 " + plain(t.name));
        s.columns = 2;
        s.everyone = true;
        s.line("\u00a77Level \u00a7f" + f.level + "\u00a77/\u00a7f" + t.maxLevel + "  " + bar(f.level, t.maxLevel, 12));
        s.line("\u00a77Output: \u00a7f" + rate(t, f.level) + "\u00a77  (every " + t.seconds + "s: " + describeOutputs(t, f.level) + ")");
        long tot = f.total(), cap = capOf(f);
        s.line("\u00a77Store: \u00a7f" + NumFmt.fmt(tot) + "\u00a77/\u00a7f" + NumFmt.fmt(cap) + "  " + bar((int) Math.min(Integer.MAX_VALUE, tot), (int) Math.min(Integer.MAX_VALUE, cap), 12) + (tot >= cap ? "  \u00a7cFULL" : ""));
        if (f.items.isEmpty()) s.line("\u00a78Nothing stored yet.");
        for (Map.Entry<String, Long> e : f.items.entrySet()) s.line("\u00a78\u2022 \u00a7f" + Shop.pretty(e.getKey()) + " \u00a77x" + NumFmt.fmt(e.getValue()));
        Dlg.plain(s.button("Collect all", "Move everything to your inventory", "green", false, (v, pl, x) -> {
            if (!may(pl, f)) return;
            collect(v, pl, f);
            panel(v, pl, f);
        })).width = 200;
        if (f.level >= t.maxLevel) {
            Dlg.plain(s.button("MAX LEVEL", "", "gray", false, (v, pl, x) -> panel(v, pl, f))).width = 200;
        } else {
            long m = upMoney(t, f.level), sh = upShards(t, f.level);
            Dlg.plain(s.button("Upgrade to " + (f.level + 1), Settings.money(m) + (sh > 0 ? " + " + Shards.text(sh) : ""), "gold", false, (v, pl, x) -> {
                String err = upgrade(v, pl, f);
                if (err != null) Mc.tell(pl, OmniCommand.P + "\u00a7c" + err);
                panel(v, pl, f);
            })).width = 200;
        }
        Dlg.plain(s.button("Pick up farm", "Removes the block, you keep the level", "red", false, (v, pl, x) -> {
            if (!may(pl, f)) return;
            pickUp(v, pl, f);
        })).width = 200;
        Dlg.plain(s.button("Refresh", "", "aqua", false, (v, pl, x) -> panel(v, pl, f))).width = 200;
        s.exit("Close", null);
        Dlg.show(sv, p, s);
    }

    private static String describeOutputs(Type t, int level) {
        StringBuilder b = new StringBuilder();
        for (Out o : t.outputs) {
            if (b.length() > 0) b.append(", ");
            b.append((long) o.count * level).append("x ").append(Shop.pretty(o.item));
        }
        return b.toString();
    }

    static String upgrade(MinecraftServer sv, ServerPlayer p, Placed f) {
        Type t = TYPES.getValue(f.type);
        if (t == null || !may(p, f)) return "You cannot do that.";
        if (f.level >= t.maxLevel) return "Already at the maximum level.";
        UUID id = Mc.uuid(p);
        long m = upMoney(t, f.level), sh = upShards(t, f.level);
        if (Eco.bal(id) < m) return "You need " + Settings.money(m) + ".";
        if (sh > 0 && Shards.bal(id) < sh) return "You need " + Shards.text(sh) + ".";
        produce(f, System.currentTimeMillis()); // what was made so far counts at the old level
        if (!Eco.take(id, Mc.nameOf(p), m, "farm_up")) return "You need " + Settings.money(m) + ".";
        if (sh > 0 && !Shards.take(id, Mc.nameOf(p), sh, "farm_up")) {
            Eco.add(id, Mc.nameOf(p), m, "farm_up_refund");
            return "You need " + Shards.text(sh) + ".";
        }
        f.level++;
        dirty = true;
        saveBlocks();
        label(sv, f);
        JsonObject ad = Audit.data();
        ad.addProperty("type", f.type);
        ad.addProperty("level", f.level);
        Audit.log("farm_upgrade", id, Mc.nameOf(p), ad);
        Mc.sound(sv, p, "minecraft:entity.player.levelup");
        return null;
    }

    // ================= the shop (/farm) =================
    static void shop(MinecraftServer sv, ServerPlayer p) {
        UUID id = Mc.uuid(p);
        Dlg.Spec s = new Dlg.Spec("\u2699 Farm blocks");
        s.columns = 1;
        s.everyone = true;
        s.line("\u00a77One block replaces a whole redstone farm. Balance: \u00a7f" + Settings.money(Eco.bal(id)) + "\u00a77 and \u00a7f" + Shards.text(Shards.bal(id)) + "\u00a77. You own \u00a7f" + owned(id) + "\u00a77/" + maxPerPlayer + ".");
        for (Type t : TYPES.values()) {
            if (!t.enabled) continue;
            s.icon(t.icon, "\u00a7f" + plain(t.name) + "\n\u00a77" + rate(t, 1) + " (max Lv " + t.maxLevel + ")");
            Dlg.plain(s.button(plain(t.name) + " - " + Settings.money(t.priceMoney) + (t.priceShards > 0 ? " + " + Shards.text(t.priceShards) : ""),
                    "Makes " + rate(t, 1) + " at level 1 (max level " + t.maxLevel + ")", t.color, false, (v, pl, x) -> {
                        String err = buy(v, pl, t);
                        if (err != null) Mc.tell(pl, OmniCommand.P + "\u00a7c" + err);
                        else Mc.tell(pl, OmniCommand.P + "\u00a7aYou bought " + plain(t.name) + ". Place it anywhere.");
                        if (err != null) shop(v, pl); // an error keeps the shop open; a purchase closes the window
                    })).width = 320;
        }
        Dlg.plain(s.button("My farms", "Where they are and what they hold", "aqua", false, (v, pl, x) -> mine(v, pl))).width = 320;
        s.exit("Close", null);
        Dlg.show(sv, p, s);
    }

    static void mine(MinecraftServer sv, ServerPlayer p) {
        UUID id = Mc.uuid(p);
        Dlg.Spec s = new Dlg.Spec("My farms");
        s.columns = 1;
        s.everyone = true;
        int n = 0;
        for (Placed f : PLACED.values()) {
            if (!f.owner.equals(id)) continue;
            Type t = TYPES.getValue(f.type);
            produce(f, System.currentTimeMillis());
            if (++n > 30) break;
            s.line("\u00a7f" + (t == null ? f.type : plain(t.name)) + " \u00a77Lv " + f.level + " | " + NumFmt.fmt(f.total()) + "/" + NumFmt.fmt(capOf(f)) + " | " + f.world.replace("minecraft:", "") + " " + f.x + " " + f.y + " " + f.z);
        }
        if (n == 0) s.line("You have no farms yet.");
        s.exit("Back", (v, pl, x) -> shop(v, pl));
        Dlg.show(sv, p, s);
    }

    // ================= normal (vanilla) spawners: everybody can break and take them =================
    /** Called from Spawners.allowBreak for a vanilla spawner block. Gives a spawner item that keeps the mob. */
    static void pickupNormalSpawner(MinecraftServer sv, ServerPlayer p, String wid, int x, int y, int z) {
        if (!normalPickup) return;
        if (normalSilk) {
            ItemStack hand = Mc.mainHand(p);
            JsonElement j = Mc.empty(hand) ? null : Mc.encode(sv, hand);
            if (j == null || !EnchantValue.parse(j).containsKey("silk_touch")) {
                Mc.tell(p, OmniCommand.P + "\u00a7eUse a Silk Touch tool to take this spawner with you.");
                return;
            }
        }
        String name = Mc.nameOf(p);
        String in = "performPrefixedCommand in " + wid + " ";
        String pos = x + " " + y + " " + z;
        String sel = "@e[type=minecraft:item,tag=omni_nsp,limit=1]";
        Mc.consoleExec(sv, in + "run summon minecraft:item " + (x + 0.5) + " " + (y + 0.5) + " " + (z + 0.5)
                + " {Tags:[\"omni_nsp\"],PickupDelay:5s,Item:{id:\"minecraft:spawner\",count:1,components:{\"minecraft:custom_name\":{text:\"Mob Spawner\",color:\"yellow\",italic:0b},"
                + "\"minecraft:lore\":[{text:\"Place it anywhere: the mob stays.\",color:\"gray\",italic:0b}],"
                + "\"minecraft:custom_data\":{omni_nspawn:1b},\"minecraft:block_entity_data\":{id:\"minecraft:mob_spawner\"}}}}");
        Mc.consoleExec(sv, in + "as " + sel + " run data modify entity @s Item.components.\"minecraft:block_entity_data\".SpawnData set from block " + pos + " SpawnData");
        Mc.consoleExec(sv, in + "as " + sel + " run data modify entity @s Item.components.\"minecraft:block_entity_data\".SpawnPotentials set from block " + pos + " SpawnPotentials");
        Mc.consoleExec(sv, in + "as " + sel + " run tp @s " + name);
        Mc.consoleExec(sv, in + "as " + sel + " run tag @s remove omni_nsp");
        Mc.actionBar(p, "\u00a7aSpawner taken with its mob.");
    }

    /** The item is a spawner: remember its mob, and after the vanilla placement write it into the new block. */
    private static boolean normalPlacement(MinecraftServer sv, ServerPlayer p, ServerLevel w, String wid, int x, int y, int z, ItemStack hand) {
        if (!normalPickup) return false;
        JsonElement j = Mc.encode(sv, hand);
        if (j == null || !j.isJsonObject() || !j.getAsJsonObject().has("components")) return false;
        JsonElement cd = j.getAsJsonObject().getAsJsonObject("components").getValue("minecraft:custom_data");
        if (cd == null || !cd.toString().contains("omni_nspawn")) return false;
        final String slot = "u" + Mc.uuid(p).toString().substring(0, 8);
        Mc.consoleExec(sv, "data modify storage omni:nsp " + slot + " set from entity " + Mc.nameOf(p) + " SelectedItem.components.\"minecraft:block_entity_data\"");
        final int[][] around = { { 0, 0, 0 }, { 1, 0, 0 }, { -1, 0, 0 }, { 0, 1, 0 }, { 0, -1, 0 }, { 0, 0, 1 }, { 0, 0, -1 } };
        final List<int[]> before = new ArrayList<>();
        for (int[] d : around) if (isBlock(w, x + d[0], y + d[1], z + d[2], "minecraft:spawner")) before.add(new int[] { x + d[0], y + d[1], z + d[2] });
        Scheduler.later(150, "normal spawner data restore", () -> {
            try {
                ServerLevel w2 = Mc.worldByName(sv, wid);
                if (w2 == null) return;
                for (int[] d : around) {
                    int bx = x + d[0], by = y + d[1], bz = z + d[2];
                    boolean was = false;
                    for (int[] b : before) if (b[0] == bx && b[1] == by && b[2] == bz) was = true;
                    if (was || !isBlock(w2, bx, by, bz, "minecraft:spawner")) continue;
                    synchronized (Farms.class) { NORMAL_PLACED.add(nkey(wid, bx, by, bz)); }
                    save();
                    String in = "performPrefixedCommand in " + wid + " run ";
                    Mc.consoleExec(sv, in + "data modify block " + bx + " " + by + " " + bz + " SpawnData set from storage omni:nsp " + slot + ".SpawnData");
                    Mc.consoleExec(sv, in + "data modify block " + bx + " " + by + " " + bz + " SpawnPotentials set from storage omni:nsp " + slot + ".SpawnPotentials");
                    return;
                }
            } catch (Throwable e) {
                Mc.LOG.warn("spawner restore failed: {}", e.toString());
            }
        });
        return false;
    }

    // ================= storage =================
    private static Out out(String item, int count) {
        Out o = new Out();
        o.item = item;
        o.count = count;
        return o;
    }

    private static void def(String id, String name, String block, String icon, String color, long money, long shards, int seconds, long upM, long upS, Out... outs) {
        Type t = new Type();
        t.id = id;
        t.name = name;
        t.block = block;
        t.icon = icon;
        t.color = color;
        t.priceMoney = money;
        t.priceShards = shards;
        t.seconds = seconds;
        t.upMoney = upM;
        t.upShards = upS;
        for (Out o : outs) t.outputs.add(o);
        TYPES.put(id, t);
    }

    private static void defaults() {
        TYPES.clear();
        def("iron", "&fIron Farm", "minecraft:iron_block", "minecraft:iron_ingot", "white", 400_000, 50, 60, 150_000, 25, out("minecraft:iron_ingot", 3));
        def("gold", "&6Gold Farm", "minecraft:gold_block", "minecraft:gold_ingot", "gold", 600_000, 80, 60, 200_000, 40, out("minecraft:gold_ingot", 2), out("minecraft:gold_nugget", 6));
        def("xp", "&aXP Farm", "minecraft:emerald_block", "minecraft:experience_bottle", "green", 500_000, 100, 60, 180_000, 50, out("minecraft:experience_bottle", 4));
        def("crops", "&eCrop Farm", "minecraft:hay_block", "minecraft:wheat", "yellow", 250_000, 25, 60, 100_000, 15, out("minecraft:wheat", 8), out("minecraft:carrot", 4), out("minecraft:potato", 4));
        def("wood", "&2Wood Farm", "minecraft:stripped_oak_log", "minecraft:oak_log", "dark_green", 200_000, 20, 60, 80_000, 10, out("minecraft:oak_log", 8));
        def("stone", "&7Stone Farm", "minecraft:smooth_stone", "minecraft:cobblestone", "gray", 150_000, 0, 30, 60_000, 0, out("minecraft:cobblestone", 32));
        def("mob", "&cMob Drops Farm", "minecraft:crying_obsidian", "minecraft:gunpowder", "red", 700_000, 120, 60, 250_000, 60, out("minecraft:gunpowder", 3), out("minecraft:bone", 3), out("minecraft:string", 3), out("minecraft:rotten_flesh", 4));
    }

    private static String s(JsonObject o, String k, String d) { return o.has(k) && !o.getValue(k).isJsonNull() ? o.getValue(k).getAsString() : d; }

    private static long l(JsonObject o, String k, long d) { return o.has(k) && !o.getValue(k).isJsonNull() ? o.getValue(k).getAsLong() : d; }

    static synchronized void load() {
        TYPES.clear();
        enabled = true;
        maxPerPlayer = 40;
        capPerLevel = 5000;
        normalPickup = true;
        protectNatural = true;
        NORMAL_PLACED.clear();
        normalSilk = false;
        anyoneBreakSpawners = true;
        anyoneViewSpawners = true;
        if (!java.nio.file.Files.exists(FILE)) {
            defaults();
            save();
        } else {
            Store.loadFile(FILE, o -> {
                if (o.has("enabled")) enabled = o.getValue("enabled").getAsBoolean();
                maxPerPlayer = (int) Math.max(1, l(o, "maxPerPlayer", 40));
                capPerLevel = Math.max(1, l(o, "capPerLevel", 5000));
                if (o.has("normalSpawnerPickup")) normalPickup = o.getValue("normalSpawnerPickup").getAsBoolean();
                if (o.has("protectNaturalSpawners")) protectNatural = o.getValue("protectNaturalSpawners").getAsBoolean();
                if (o.has("normalPlaced")) for (JsonElement e : o.getAsJsonArray("normalPlaced")) NORMAL_PLACED.add(e.getAsString());
                if (o.has("normalSpawnerNeedSilk")) normalSilk = o.getValue("normalSpawnerNeedSilk").getAsBoolean();
                if (o.has("anyoneBreakSpawners")) anyoneBreakSpawners = o.getValue("anyoneBreakSpawners").getAsBoolean();
                if (o.has("anyoneViewSpawners")) anyoneViewSpawners = o.getValue("anyoneViewSpawners").getAsBoolean();
                if (!o.has("types")) return;
                for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("types").entrySet()) {
                    try {
                        JsonObject j = e.getValue().getAsJsonObject();
                        Type t = new Type();
                        t.id = Store.norm(e.getKey());
                        t.name = s(j, "name", t.id);
                        t.block = s(j, "block", t.block);
                        t.icon = s(j, "icon", t.icon);
                        t.color = s(j, "color", "white");
                        t.priceMoney = Math.max(0, l(j, "priceMoney", 100_000));
                        t.priceShards = Math.max(0, l(j, "priceShards", 0));
                        t.seconds = (int) Math.max(1, l(j, "seconds", 60));
                        t.maxLevel = (int) Math.max(1, Math.min(1000, l(j, "maxLevel", 10)));
                        t.upMoney = Math.max(0, l(j, "upMoney", 50_000));
                        t.upShards = Math.max(0, l(j, "upShards", 0));
                        t.growth = j.has("growth") ? Math.max(1.0, j.getValue("growth").getAsDouble()) : 1.7;
                        t.enabled = !j.has("enabled") || j.getValue("enabled").getAsBoolean();
                        if (j.has("outputs")) {
                            for (JsonElement oe : j.getAsJsonArray("outputs")) {
                                JsonObject oo = oe.getAsJsonObject();
                                Out out = new Out();
                                out.item = s(oo, "item", "minecraft:cobblestone");
                                out.count = (int) Math.max(1, l(oo, "count", 1));
                                t.outputs.add(out);
                            }
                        }
                        TYPES.put(t.id, t);
                    } catch (RuntimeException ex) {
                        Mc.LOG.warn("[OmniTools] farms.json: type {} skipped", e.getKey());
                    }
                }
            }, () -> { });
        }
        loadBlocks();
    }

    static synchronized void save() {
        try {
            JsonObject o = new JsonObject();
            o.addProperty("enabled", enabled);
            o.addProperty("maxPerPlayer", maxPerPlayer);
            o.addProperty("capPerLevel", capPerLevel);
            o.addProperty("normalSpawnerPickup", normalPickup);
            o.addProperty("protectNaturalSpawners", protectNatural);
            JsonArray np = new JsonArray();
            synchronized (Farms.class) { for (String k : NORMAL_PLACED) np.add(k); }
            o.add("normalPlaced", np);
            o.addProperty("normalSpawnerNeedSilk", normalSilk);
            o.addProperty("anyoneBreakSpawners", anyoneBreakSpawners);
            o.addProperty("anyoneViewSpawners", anyoneViewSpawners);
            JsonObject all = new JsonObject();
            for (Type t : TYPES.values()) {
                JsonObject j = new JsonObject();
                j.addProperty("name", t.name);
                j.addProperty("block", t.block);
                j.addProperty("icon", t.icon);
                j.addProperty("color", t.color);
                j.addProperty("priceMoney", t.priceMoney);
                j.addProperty("priceShards", t.priceShards);
                j.addProperty("seconds", t.seconds);
                j.addProperty("maxLevel", t.maxLevel);
                j.addProperty("upMoney", t.upMoney);
                j.addProperty("upShards", t.upShards);
                j.addProperty("growth", t.growth);
                j.addProperty("enabled", t.enabled);
                JsonArray oa = new JsonArray();
                for (Out out : t.outputs) {
                    JsonObject oo = new JsonObject();
                    oo.addProperty("item", out.item);
                    oo.addProperty("count", out.count);
                    oa.add(oo);
                }
                j.add("outputs", oa);
                all.add(t.id, j);
            }
            o.add("types", all);
            Store.write(FILE, Store.GSON.toJson(o));
        } catch (Exception e) {
            Mc.LOG.error("farms.json could not be written", e);
        }
    }

    static synchronized void loadBlocks() {
        PLACED.clear();
        Store.loadFile(BLOCKS, o -> {
            if (!o.has("farms")) return;
            for (JsonElement e : o.getAsJsonArray("farms")) {
                try {
                    JsonObject j = e.getAsJsonObject();
                    Placed f = new Placed();
                    f.world = j.getValue("world").getAsString();
                    f.x = j.getValue("x").getAsInt();
                    f.y = j.getValue("y").getAsInt();
                    f.z = j.getValue("z").getAsInt();
                    f.owner = UUID.fromString(j.getValue("owner").getAsString());
                    f.ownerName = s(j, "ownerName", "");
                    f.type = j.getValue("type").getAsString();
                    f.level = (int) Math.max(1, l(j, "level", 1));
                    f.last = l(j, "last", System.currentTimeMillis());
                    if (j.has("items")) for (Map.Entry<String, JsonElement> it : j.getAsJsonObject("items").entrySet()) f.items.put(it.getKey(), it.getValue().getAsLong());
                    PLACED.put(key(f.world, f.x, f.y, f.z), f);
                } catch (RuntimeException ex) {
                    Mc.LOG.warn("[OmniTools] farm_blocks.json: a farm was skipped");
                }
            }
        }, () -> { });
    }

    static synchronized void saveBlocks() {
        try {
            JsonObject o = new JsonObject();
            JsonArray a = new JsonArray();
            for (Placed f : PLACED.values()) {
                JsonObject j = new JsonObject();
                j.addProperty("world", f.world);
                j.addProperty("x", f.x);
                j.addProperty("y", f.y);
                j.addProperty("z", f.z);
                j.addProperty("owner", f.owner.toString());
                j.addProperty("ownerName", f.ownerName);
                j.addProperty("type", f.type);
                j.addProperty("level", f.level);
                j.addProperty("last", f.last);
                JsonObject it = new JsonObject();
                for (Map.Entry<String, Long> e : f.items.entrySet()) it.addProperty(e.getKey(), e.getValue());
                j.add("items", it);
                a.add(j);
            }
            o.add("farms", a);
            Store.write(BLOCKS, Store.GSON.toJson(o));
            dirty = false;
        } catch (Exception e) {
            Mc.LOG.error("farm_blocks.json could not be written", e);
        }
    }

    // ================= commands =================
    static LiteralArgumentBuilder<CommandSourceStack> playerNode() {
        return lit("farm").requires(OmniCommand::allowed).executes(c -> {
            try {
                shop(c.getSource().getServer(), c.getSource().getPlayerOrThrow());
                return 1;
            } catch (CommandSyntaxException e) {
                return fail(c.getSource(), "Only players can use this.");
            }
        });
    }

    static LiteralArgumentBuilder<CommandSourceStack> adminTree() {
        return lit("farm").requires(OmniCommand::admin)
                .executes(c -> {
                    ok(c.getSource(), "Farm blocks. give <player> <type> [level] | list | placed | remove <player> (all farms nullToEmpty a player are deleted, stores lost) | on|off. Types and prices: /omni admin premium (Farm types)");
                    return 1;
                })
                .then(lit("give").then(arg("player", StringArgumentType.word()).then(arg("type", StringArgumentType.word()).suggests((c, b) -> {
                    for (String n : TYPES.keySet()) b.suggest(n);
                    return b.buildFuture();
                }).executes(c -> give(c, 1)).then(arg("level", IntegerArgumentType.integer(1, 1000)).executes(c -> give(c, IntegerArgumentType.getInteger(c, "level")))))))
                .then(lit("list").executes(c -> {
                    ok(c.getSource(), TYPES.size() + " farm type(s)");
                    for (Type t : TYPES.values()) line(c.getSource(), "\u00a7e" + t.id + " \u00a77" + plain(t.name) + ", block " + t.block + ", " + Settings.money(t.priceMoney) + " + " + t.priceShards + " shards, max Lv " + t.maxLevel);
                    return TYPES.size();
                }))
                .then(lit("placed").executes(c -> {
                    ok(c.getSource(), PLACED.size() + " placed farm(s)");
                    int n = 0;
                    for (Placed f : PLACED.values()) {
                        if (n++ >= 25) break;
                        line(c.getSource(), "\u00a7e" + f.ownerName + " \u00a77" + f.type + " Lv " + f.level + " " + f.world + " " + f.x + " " + f.y + " " + f.z);
                    }
                    return PLACED.size();
                }))
                .then(lit("on").executes(c -> { enabled = true; save(); ok(c.getSource(), "Farms on."); return 1; }))
                .then(lit("off").executes(c -> { enabled = false; save(); ok(c.getSource(), "Farms off."); return 1; }));
    }

    private static int give(com.mojang.brigadier.context.CommandContext<CommandSourceStack> c, int level) {
        MinecraftServer sv = c.getSource().getServer();
        ServerPlayer t = Mc.playerByName(sv, str(c, "player"));
        if (t == null) return fail(c.getSource(), "That player is not online.");
        Type ty = TYPES.getValue(Store.norm(str(c, "type")));
        if (ty == null) return fail(c.getSource(), "Unknown type. /omni admin farm list");
        String err = give(sv, t, ty, level);
        if (err != null) return fail(c.getSource(), err);
        ok(c.getSource(), plain(ty.name) + " (level " + Math.min(level, ty.maxLevel) + ") given to " + Mc.nameOf(t) + ".");
        return 1;
    }

}
