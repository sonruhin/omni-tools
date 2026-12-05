package com.omnitools.ported;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.lang.ref.WeakReference;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.WeakHashMap;

import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.fail;
import static com.omnitools.ported.OmniCommand.line;
import static com.omnitools.ported.OmniCommand.lit;
import static com.omnitools.ported.OmniCommand.ok;
import static com.omnitools.ported.OmniCommand.str;

/**
 * Lobby items: locked, functional items. Right-click runs a step sequence. The item is identified by a custom_data tag
 * ({omni_lobby:"name"}), so it is recognised even after a rename. Vanilla has no inventory-click or drop event for mods,
 * so the lock is a 100 ms check (see tick): an item that was moved goes back, copies are removed, an item in a chest or
 * crafting grid or on the cursor is taken away, a dropped item entity is killed, and the item is given again.
 * Data: config/omnitools/lobbyitems.json.
 */
final class LobbyItems {
    static final Path FILE = Store.DIR.resolve("lobbyitems.json");
    private static final int INV = 41;

    static final class Def {
        String name;
        // item
        JsonObject base;               // item JSON captured from a hand (null = material only)
        String material = "minecraft:compass";
        String title = "";             // legacy text with & codes
        final List<String> lore = new ArrayList<>();
        final Map<String, Integer> enchants = new TreeMap<>();
        Boolean glow;                  // null = settings.glowByDefault
        int amount = 1;
        int slot = -1;
        final List<Store.Step> steps = new ArrayList<>();
        // triggers
        boolean right = true, left, shift, drop, inventory;
        // locks
        boolean lockSlot = true, lockDrop = true, lockMove = true, lockContainer = true, lockCraft = true;
        // auto
        String world = "";
        boolean autoJoin, autoRespawn, autoWorldChange, clearOnLeave;
        // who
        boolean opOnly;
        String rank = "";
        int cooldownSec = -1;          // -1 = settings.defaultCooldownSeconds
        String sound = "", particle = "";
        // zone
        String zoneWorld = "";
        int[] z1, z2;
        boolean zoneRequire;

        int[] box() { return z1 == null || z2 == null ? null : TriggerLogic.box(z1, z2); }

        Def copy(String n) {
            Def d = new Def();
            d.name = n;
            d.base = base == null ? null : base.deepCopy();
            d.material = material;
            d.title = title;
            d.lore.addAll(lore);
            d.enchants.putAll(enchants);
            d.glow = glow;
            d.amount = amount;
            d.slot = slot;
            for (Store.Step s : steps) d.steps.add(s.copy());
            d.right = right; d.left = left; d.shift = shift; d.drop = drop; d.inventory = inventory;
            d.lockSlot = lockSlot; d.lockDrop = lockDrop; d.lockMove = lockMove; d.lockContainer = lockContainer; d.lockCraft = lockCraft;
            d.world = world; d.autoJoin = autoJoin; d.autoRespawn = autoRespawn; d.autoWorldChange = autoWorldChange; d.clearOnLeave = clearOnLeave;
            d.opOnly = opOnly; d.rank = rank; d.cooldownSec = cooldownSec; d.sound = sound; d.particle = particle;
            d.zoneWorld = zoneWorld;
            d.z1 = z1 == null ? null : z1.clone();
            d.z2 = z2 == null ? null : z2.clone();
            d.zoneRequire = zoneRequire;
            return d;
        }
    }

    static final Map<String, Def> DEFS = new TreeMap<>();
    /** player -> names nullToEmpty the lobby items the player holds (given by rules or by an operator); persisted */
    static final Map<UUID, Set<String>> GIVEN = new HashMap<>();

    // ---- settings ----
    static boolean enabled = true;
    static boolean lockDropGlobal = true, lockMoveGlobal = true, lockContainerGlobal = true, lockCraftGlobal = true;
    static boolean autoGiveOnJoin = true, autoGiveOnRespawn = true, autoGiveOnWorldChange = true;
    static int defaultCooldownSeconds = 1;
    static boolean glowByDefault = true;
    static boolean showCooldownInActionBar = true;
    static String cooldownMessage = "&cWait {seconds}s.";
    static String lockedDropMessage = "&cYou cannot drop this item.";
    static String lockedMoveMessage = "&cThis item is locked.";
    static String zoneRequiredMessage = "&cThis item does not work here.";

    // ---- runtime ----
    private static final Map<UUID, Map<String, Long>> USED = new HashMap<>();
    private static final Map<UUID, Map<String, Integer>> SLOT_OF = new HashMap<>();
    private static final class Seen {
        WeakReference<ServerPlayer> obj;
        String world = "";
        boolean dead;
    }
    private static final Map<UUID, Seen> SEEN = new HashMap<>();
    private static final Map<ItemStack, String> TAG_CACHE = new WeakHashMap<>();
    private static final Map<String, ItemStack> TEMPLATE = new HashMap<>();
    private static boolean started;
    private static int beat;

    private LobbyItems() {}

    // ================= data =================
    static synchronized void load() {
        DEFS.clear();
        GIVEN.clear();
        TEMPLATE.clear();
        enabled = true;
        Store.loadFile(FILE, root -> {
            if (root.has("settings")) readSettings(root.getAsJsonObject("settings"));
            if (root.has("items")) {
                for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("items").entrySet()) {
                    Def d = readDef(e.getKey(), e.getValue().getAsJsonObject());
                    DEFS.put(d.name, d);
                }
            }
            if (root.has("given")) {
                for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("given").entrySet()) {
                    try {
                        Set<String> s = new HashSet<>();
                        for (JsonElement x : e.getValue().getAsJsonArray()) s.add(x.getAsString());
                        GIVEN.put(UUID.fromString(e.getKey()), s);
                    } catch (IllegalArgumentException ignored) {
                        // skip a bad uuid
                    }
                }
            }
        }, DEFS::clear);
    }

    private static void readSettings(JsonObject s) {
        enabled = bool(s, "enabled", enabled);
        lockDropGlobal = bool(s, "lockDropGlobal", lockDropGlobal);
        lockMoveGlobal = bool(s, "lockMoveGlobal", lockMoveGlobal);
        lockContainerGlobal = bool(s, "lockContainerGlobal", lockContainerGlobal);
        lockCraftGlobal = bool(s, "lockCraftGlobal", lockCraftGlobal);
        autoGiveOnJoin = bool(s, "autoGiveOnJoin", autoGiveOnJoin);
        autoGiveOnRespawn = bool(s, "autoGiveOnRespawn", autoGiveOnRespawn);
        autoGiveOnWorldChange = bool(s, "autoGiveOnWorldChange", autoGiveOnWorldChange);
        if (s.has("defaultCooldownSeconds")) defaultCooldownSeconds = Math.max(0, Math.min(3600, s.getValue("defaultCooldownSeconds").getAsInt()));
        glowByDefault = bool(s, "glowByDefault", glowByDefault);
        showCooldownInActionBar = bool(s, "showCooldownInActionBar", showCooldownInActionBar);
        if (s.has("messages")) {
            JsonObject m = s.getAsJsonObject("messages");
            if (m.has("cooldown")) cooldownMessage = m.getValue("cooldown").getAsString();
            if (m.has("lockedDrop")) lockedDropMessage = m.getValue("lockedDrop").getAsString();
            if (m.has("lockedMove")) lockedMoveMessage = m.getValue("lockedMove").getAsString();
            if (m.has("zoneRequired")) zoneRequiredMessage = m.getValue("zoneRequired").getAsString();
        }
    }

    private static boolean bool(JsonObject o, String k, boolean d) { return o.has(k) ? o.getValue(k).getAsBoolean() : d; }

    private static String sv(JsonObject o, String k, String d) { return o.has(k) ? o.getValue(k).getAsString() : d; }

    private static Def readDef(String name, JsonObject o) {
        Def d = new Def();
        d.name = name;
        if (o.has("base") && o.getValue("base").isJsonObject()) d.base = o.getAsJsonObject("base");
        d.material = sv(o, "material", d.material);
        d.title = sv(o, "title", "");
        if (o.has("lore")) for (JsonElement l : o.getAsJsonArray("lore")) d.lore.add(l.getAsString());
        if (o.has("enchants")) for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("enchants").entrySet()) d.enchants.put(e.getKey(), e.getValue().getAsInt());
        if (o.has("glow") && !o.getValue("glow").isJsonNull()) d.glow = o.getValue("glow").getAsBoolean();
        if (o.has("amount")) d.amount = Math.max(1, Math.min(64, o.getValue("amount").getAsInt()));
        if (o.has("slot")) d.slot = Math.max(-1, Math.min(40, o.getValue("slot").getAsInt()));
        if (o.has("steps")) {
            int i = 0;
            for (JsonElement s : o.getAsJsonArray("steps")) d.steps.add(Store.readStep(s.getAsJsonObject(), i++));
        }
        d.right = bool(o, "right", true); d.left = bool(o, "left", false); d.shift = bool(o, "shift", false);
        d.drop = bool(o, "dropTrigger", false); d.inventory = bool(o, "inventoryTrigger", false);
        d.lockSlot = bool(o, "lockSlot", true); d.lockDrop = bool(o, "lockDrop", true); d.lockMove = bool(o, "lockMove", true);
        d.lockContainer = bool(o, "lockContainer", true); d.lockCraft = bool(o, "lockCraft", true);
        d.world = sv(o, "world", "");
        d.autoJoin = bool(o, "autoJoin", false); d.autoRespawn = bool(o, "autoRespawn", false);
        d.autoWorldChange = bool(o, "autoWorldChange", false); d.clearOnLeave = bool(o, "clearOnLeave", false);
        d.opOnly = bool(o, "opOnly", false);
        d.rank = sv(o, "rank", "");
        if (o.has("cooldownSec")) d.cooldownSec = o.getValue("cooldownSec").getAsInt();
        d.sound = sv(o, "sound", "");
        d.particle = sv(o, "particle", "");
        d.zoneWorld = sv(o, "zoneWorld", "");
        if (o.has("z1")) d.z1 = ints(o.getAsJsonArray("z1"));
        if (o.has("z2")) d.z2 = ints(o.getAsJsonArray("z2"));
        d.zoneRequire = bool(o, "zoneRequire", false);
        return d;
    }

    private static int[] ints(JsonArray a) {
        int[] r = new int[3];
        for (int i = 0; i < 3 && i < a.size(); i++) r[i] = a.getValue(i).getAsInt();
        return r;
    }

    private static JsonArray arr(int[] v) {
        JsonArray a = new JsonArray();
        for (int i : v) a.add(i);
        return a;
    }

    static synchronized void save() {
        try {
            JsonObject root = new JsonObject();
            JsonObject s = new JsonObject();
            s.addProperty("enabled", enabled);
            s.addProperty("lockDropGlobal", lockDropGlobal);
            s.addProperty("lockMoveGlobal", lockMoveGlobal);
            s.addProperty("lockContainerGlobal", lockContainerGlobal);
            s.addProperty("lockCraftGlobal", lockCraftGlobal);
            s.addProperty("autoGiveOnJoin", autoGiveOnJoin);
            s.addProperty("autoGiveOnRespawn", autoGiveOnRespawn);
            s.addProperty("autoGiveOnWorldChange", autoGiveOnWorldChange);
            s.addProperty("defaultCooldownSeconds", defaultCooldownSeconds);
            s.addProperty("glowByDefault", glowByDefault);
            s.addProperty("showCooldownInActionBar", showCooldownInActionBar);
            JsonObject m = new JsonObject();
            m.addProperty("cooldown", cooldownMessage);
            m.addProperty("lockedDrop", lockedDropMessage);
            m.addProperty("lockedMove", lockedMoveMessage);
            m.addProperty("zoneRequired", zoneRequiredMessage);
            s.add("messages", m);
            root.add("settings", s);
            JsonObject items = new JsonObject();
            for (Def d : DEFS.values()) {
                JsonObject o = new JsonObject();
                if (d.base != null) o.add("base", d.base);
                o.addProperty("material", d.material);
                o.addProperty("title", d.title);
                JsonArray la = new JsonArray();
                for (String l : d.lore) la.add(l);
                o.add("lore", la);
                JsonObject en = new JsonObject();
                for (Map.Entry<String, Integer> e : d.enchants.entrySet()) en.addProperty(e.getKey(), e.getValue());
                o.add("enchants", en);
                if (d.glow != null) o.addProperty("glow", d.glow);
                o.addProperty("amount", d.amount);
                o.addProperty("slot", d.slot);
                JsonArray sa = new JsonArray();
                for (Store.Step st : d.steps) sa.add(Store.writeStep(st));
                o.add("steps", sa);
                o.addProperty("right", d.right); o.addProperty("left", d.left); o.addProperty("shift", d.shift);
                o.addProperty("dropTrigger", d.drop); o.addProperty("inventoryTrigger", d.inventory);
                o.addProperty("lockSlot", d.lockSlot); o.addProperty("lockDrop", d.lockDrop); o.addProperty("lockMove", d.lockMove);
                o.addProperty("lockContainer", d.lockContainer); o.addProperty("lockCraft", d.lockCraft);
                o.addProperty("world", d.world);
                o.addProperty("autoJoin", d.autoJoin); o.addProperty("autoRespawn", d.autoRespawn);
                o.addProperty("autoWorldChange", d.autoWorldChange); o.addProperty("clearOnLeave", d.clearOnLeave);
                o.addProperty("opOnly", d.opOnly);
                o.addProperty("rank", d.rank);
                o.addProperty("cooldownSec", d.cooldownSec);
                o.addProperty("sound", d.sound);
                o.addProperty("particle", d.particle);
                o.addProperty("zoneWorld", d.zoneWorld);
                if (d.z1 != null) o.add("z1", arr(d.z1));
                if (d.z2 != null) o.add("z2", arr(d.z2));
                o.addProperty("zoneRequire", d.zoneRequire);
                items.add(d.name, o);
            }
            root.add("items", items);
            JsonObject g = new JsonObject();
            for (Map.Entry<UUID, Set<String>> e : GIVEN.entrySet()) {
                if (e.getValue().isEmpty()) continue;
                JsonArray a = new JsonArray();
                for (String n : e.getValue()) a.add(n);
                g.add(e.getKey().toString(), a);
            }
            root.add("given", g);
            Store.write(FILE, Store.GSON.toJson(root));
        } catch (Exception e) {
            Mc.LOG.error("lobbyitems.json could not be written", e);
        }
    }

    // ================= building the item =================
    static JsonObject itemJson(Def d) {
        JsonObject o = d.base != null ? d.base.deepCopy() : new JsonObject();
        if (!o.has("id")) o.addProperty("id", d.material);
        o.addProperty("count", d.amount);
        JsonObject comps = o.has("components") && o.getValue("components").isJsonObject() ? o.getAsJsonObject("components") : new JsonObject();
        if (!d.title.isEmpty()) comps.add("minecraft:custom_name", JsonParser.parseString(LegacyText.toJson(d.title)));
        if (!d.lore.isEmpty()) {
            JsonArray la = new JsonArray();
            for (String l : d.lore) la.add(JsonParser.parseString(LegacyText.toJson(l)));
            comps.add("minecraft:lore", la);
        }
        if (!d.enchants.isEmpty()) {
            JsonObject en = new JsonObject();
            for (Map.Entry<String, Integer> e : d.enchants.entrySet()) en.addProperty(e.getKey(), e.getValue());
            comps.add("minecraft:enchantments", en);
        }
        boolean glow = d.glow != null ? d.glow : glowByDefault;
        if (glow) comps.addProperty("minecraft:enchantment_glint_override", true);
        JsonObject cd = new JsonObject();
        cd.addProperty(LobbyLogic.TAG_KEY, d.name);
        comps.add("minecraft:custom_data", cd);
        o.add("components", comps);
        return o;
    }

    private static ItemStack stackOf(MinecraftServer sv, Def d) {
        ItemStack t = TEMPLATE.getValue(d.name);
        if (t == null) {
            t = Mc.decodeQuiet(sv, itemJson(d));
            if (Mc.empty(t)) return null;
            TEMPLATE.put(d.name, t);
        }
        return Mc.copy(t);
    }

    private static void rebuild(Def d) {
        TEMPLATE.remove(d.name);
        JsonObject j = itemJson(d);
        MinecraftServer sv = Ticker.server();
        if (sv != null && Mc.empty(Mc.decodeQuiet(sv, j))) Mc.LOG.warn("[OmniTools] lobby item '{}' cannot be built from {}", d.name, j);
    }

    /** The lobby item name nullToEmpty a stack, or null. Cached per stack object (the JSON form is only built for new stack objects). */
    private static String tagOf(MinecraftServer sv, ItemStack st) {
        if (Mc.empty(st)) return null;
        String t = TAG_CACHE.getValue(st);
        if (t != null) return t.isEmpty() ? null : t;
        JsonElement j = Mc.encode(sv, st);
        String n = j == null ? null : LobbyLogic.tagOf(j.toString());
        TAG_CACHE.put(st, n == null ? "" : n);
        return n;
    }

    // ================= rules =================
    private static boolean permitted(ServerPlayer p, Def d) {
        if (d.opOnly && !OmniCommand.op(p.createCommandSourceStack())) return false;
        return d.rank.isEmpty() || Ranks.name(Mc.uuid(p)).equalsIgnoreCase(d.rank);
    }

    private static boolean inWorld(ServerPlayer p, Def d) {
        return d.world.isEmpty() || d.world.equals(Mc.worldId(p.level()));
    }

    private static boolean inZone(ServerPlayer p, Def d) {
        int[] b = d.box();
        if (b == null) return true;
        Mc.Loc l = Mc.loc(p);
        if (!d.zoneWorld.isEmpty() && !d.zoneWorld.equals(Mc.worldId(l.world))) return false;
        return LobbyLogic.inBox((int) Math.floor(l.x), (int) Math.floor(l.y), (int) Math.floor(l.z), b);
    }

    private static int cooldownSec(Def d) { return d.cooldownSec >= 0 ? d.cooldownSec : defaultCooldownSeconds; }

    private static void grant(UUID id, Def d) { GIVEN.computeIfAbsent(id, k -> new HashSet<>()).add(d.name); }

    // ================= the 100 ms check =================
    static void start() {
        if (started) return;
        started = true;
        Ticker.fastJob(LobbyItems::tick);
    }

    private static void tick() {
        if (!enabled || DEFS.isEmpty()) return;
        MinecraftServer sv = Ticker.server();
        if (sv == null) return;
        beat++;
        boolean killDrops = beat % 2 == 0;
        boolean dirty = false;
        for (ServerPlayer p : Mc.online(sv)) {
            try {
                dirty |= events(p);
                dirty |= enforce(sv, p);
            } catch (RuntimeException e) {
                Mc.LOG.warn("[OmniTools] lobby item check failed for a player: {}", e.toString());
            }
        }
        if (killDrops) killDropped(sv);
        if (dirty) save();
    }

    /** join / respawn / world change -> grant per the auto rules. */
    private static boolean events(ServerPlayer p) {
        UUID id = Mc.uuid(p);
        Seen s = SEEN.getValue(id);
        String w = Mc.worldId(p.level());
        boolean dead = Mc.dead(p);
        boolean dirty = false;
        if (s == null) {
            s = new Seen();
            SEEN.put(id, s);
            for (Def d : DEFS.values()) {
                if (autoGiveOnJoin && d.autoJoin && inWorld(p, d) && permitted(p, d)) { grant(id, d); dirty = true; }
            }
        } else {
            boolean respawned = s.dead && !dead || s.obj != null && s.obj.getValue() != null && s.obj.getValue() != p;
            boolean moved = !s.world.equals(w);
            for (Def d : DEFS.values()) {
                if (!permitted(p, d)) continue;
                if (respawned && autoGiveOnRespawn && d.autoRespawn && inWorld(p, d)) { grant(id, d); dirty = true; }
                if (moved && autoGiveOnWorldChange && d.autoWorldChange && inWorld(p, d)) { grant(id, d); dirty = true; }
                if (moved && d.clearOnLeave && !d.world.isEmpty() && !inWorld(p, d)) {
                    Set<String> g = GIVEN.getValue(id);
                    if (g != null && g.remove(d.name)) dirty = true;
                }
            }
        }
        s.obj = new WeakReference<>(p);
        s.world = w;
        s.dead = dead;
        return dirty;
    }

    /** Looks at the inventory, the open menu and the cursor and fixes what the rules say. */
    private static boolean enforce(MinecraftServer sv, ServerPlayer p) {
        if (Mc.dead(p)) return false;
        UUID id = Mc.uuid(p);
        Set<String> given = GIVEN.getOrDefault(id, Set.nullToEmpty());
        Inventory inv = p.getInventory();
        AbstractContainerMenu menu = p.currentScreenHandler;
        // 1) cursor, crafting grid, containers
        ItemStack cur = menu.getCursorStack();
        String ct = tagOf(sv, cur);
        if (ct != null) {
            Def d = DEFS.getValue(ct);
            if (d == null || d.lockMove && lockMoveGlobal) {
                menu.setCursorStack(Mc.air());
                if (d != null) Mc.actionBar(p, lockedMoveMessage.replace('&', '§'));
            }
        }
        if (menu != p.playerScreenHandler) wipeFromContainer(sv, p, menu);
        else wipeFromCraftGrid(sv, p, menu);
        // 2) the inventory
        String[] tags = new String[INV];
        int size = Math.min(INV, inv.size());
        for (int i = 0; i < size; i++) tags[i] = tagOf(sv, inv.getItem(i));
        Map<String, LobbyLogic.Spec> specs = new TreeMap<>();
        for (Def d : DEFS.values()) {
            LobbyLogic.Spec s = new LobbyLogic.Spec();
            Map<String, Integer> mine = SLOT_OF.getValue(id);
            s.desired = d.slot >= 0 ? d.slot : (mine != null && mine.containsKey(d.name) ? mine.getValue(d.name) : -1);
            s.lockSlot = d.lockSlot && d.lockMove && lockMoveGlobal;
            boolean worldOk = d.world.isEmpty() || inWorld(p, d) || !d.clearOnLeave;
            s.hold = permitted(p, d) && worldOk && (given.contains(d.name) || d.inventory && given.contains(d.name));
            s.removeIfNotHold = d.clearOnLeave || !permitted(p, d);
            specs.put(d.name, s);
        }
        boolean changed = false;
        for (LobbyLogic.Action a : LobbyLogic.plan(tags, specs)) {
            switch (a.kind()) {
                case REMOVE:
                    inv.setStack(a.a(), Mc.air());
                    changed = true;
                    break;
                case MOVE: {
                    ItemStack from = inv.getItem(a.a());
                    ItemStack to = inv.getItem(a.b());
                    inv.setStack(a.b(), from);
                    inv.setStack(a.a(), to);
                    changed = true;
                    Mc.actionBar(p, lockedMoveMessage.replace('&', '§'));
                    break;
                }
                default: {
                    Def d = DEFS.getValue(a.name());
                    ItemStack st = d == null ? null : stackOf(sv, d);
                    if (st == null) break;
                    placeNew(sv, p, id, d, st, a.b());
                    changed = true;
                }
            }
        }
        if (changed) Mc.sync(p);
        return false;
    }

    private static void placeNew(MinecraftServer sv, ServerPlayer p, UUID id, Def d, ItemStack st, int want) {
        Inventory inv = p.getInventory();
        int slot = want;
        if (slot < 0 || slot >= inv.size()) {
            slot = -1;
            for (int i = 0; i < 36 && slot < 0; i++) if (Mc.empty(inv.getItem(i))) slot = i;
            if (slot < 0) slot = 8;
        }
        ItemStack displaced = inv.getItem(slot);
        inv.setStack(slot, st);
        if (!Mc.empty(displaced)) SellChests.giveBack(sv, p, displaced);
        SLOT_OF.computeIfAbsent(id, k -> new HashMap<>()).put(d.name, slot);
    }

    private static void wipeFromCraftGrid(MinecraftServer sv, ServerPlayer p, AbstractContainerMenu menu) {
        for (int i = 0; i <= 4; i++) { // result + 2x2 grid nullToEmpty the own inventory
            if (!wipeSlot(sv, p, menu, i, false)) break;
        }
    }

    private static void wipeFromContainer(MinecraftServer sv, ServerPlayer p, AbstractContainerMenu menu) {
        int total = 0;
        while (true) {
            try {
                menu.getSlot(total);
                total++;
            } catch (IndexOutOfBoundsException e) {
                break;
            }
        }
        int own = Math.min(36, total); // the last 36 slots nullToEmpty a container screen are the player's inventory
        for (int i = 0; i < total - own; i++) wipeSlot(sv, p, menu, i, true);
    }

    /** Clears slot i if it holds a lobby item whose lock covers it. Returns false when the slot does not exist. */
    private static boolean wipeSlot(MinecraftServer sv, ServerPlayer p, AbstractContainerMenu menu, int i, boolean container) {
        net.minecraft.world.inventory.slot.Slot slot;
        try {
            slot = menu.getSlot(i);
        } catch (IndexOutOfBoundsException e) {
            return false;
        }
        ItemStack st = slot.getItem();
        String t = tagOf(sv, st);
        if (t == null) return true;
        Def d = DEFS.getValue(t);
        boolean lock = d == null || (container ? d.lockContainer && lockContainerGlobal : d.lockCraft && lockCraftGlobal);
        if (lock) {
            slot.setStackNoCallbacks(Mc.air());
            Mc.actionBar(p, lockedMoveMessage.replace('&', '§'));
        }
        return true;
    }

    /** Dropped lobby items (item entities with the tag) are removed; the check above gives the item back. */
    private static void killDropped(MinecraftServer sv) {
        for (Def d : DEFS.values()) {
            if (!(d.lockDrop && lockDropGlobal)) continue;
            Mc.consoleExec(sv, "performPrefixedCommand as @a at @s run kill @e[type=item,distance=..8,nbt={Item:{components:{\"minecraft:custom_data\":{" + LobbyLogic.TAG_KEY + ":\"" + d.name + "\"}}}}]");
        }
    }

    // ================= using the item =================
    /** click: "right" or "left". Returns true if the click belonged to a lobby item (the vanilla action is then cancelled). */
    static boolean onClick(MinecraftServer sv, ServerPlayer p, ItemStack held, String click) {
        if (!enabled || DEFS.isEmpty()) return false;
        String name = tagOf(sv, held);
        if (name == null) return false;
        Def d = DEFS.getValue(name);
        if (d == null) return true; // an orphan: the check removes it, do nothing meanwhile
        if (!permitted(p, d)) return true;
        if (!LobbyLogic.clickAllowed(click, p.isShiftKeyDown(), d.right, d.left, d.shift)) return true;
        if (d.zoneRequire && !inZone(p, d)) {
            Mc.actionBar(p, zoneRequiredMessage.replace('&', '§'));
            return true;
        }
        UUID id = Mc.uuid(p);
        long now = System.currentTimeMillis();
        Map<String, Long> m = USED.computeIfAbsent(id, k -> new HashMap<>());
        long left = LobbyLogic.cooldownLeft(now, m.getOrDefault(name, 0L), cooldownSec(d) * 1000L);
        if (left > 0) {
            if (showCooldownInActionBar) Mc.actionBar(p, cooldownMessage.replace("{seconds}", String.valueOf(left)).replace('&', '§'));
            return true;
        }
        m.put(name, now);
        if (!d.steps.isEmpty()) Seq.run(sv, p, d.steps, "");
        if (!d.sound.isEmpty()) Mc.sound(sv, p, d.sound);
        if (!d.particle.isEmpty()) {
            Mc.Loc l = Mc.loc(p);
            Mc.exec(sv, p, "particle " + d.particle + " " + String.format(Locale.ROOT, "%.2f %.2f %.2f", l.x, l.y + 1.0, l.z) + " 0.3 0.5 0.3 0.05 10 force " + Mc.nameOf(p), true);
        }
        JsonObject ad = Audit.data();
        ad.addProperty("item", name);
        ad.addProperty("click", click);
        ad.addProperty("steps", d.steps.size());
        Audit.log("lobbyitem_use", id, Mc.nameOf(p), ad);
        return true;
    }

    /** UseItem hook: the item in the hand (main or off hand). */
    static Object onUseItem(Object player, Object hand) {
        if (!(player instanceof ServerPlayer p)) return null;
        MinecraftServer sv = Ticker.server();
        if (sv == null) return null;
        ItemStack held = "OFF_HAND".equals(String.valueOf(hand)) ? p.getInventory().getItem(40) : Mc.mainHand(p);
        if (HunterPro.inMatch(Mc.uuid(p))) HunterPro.onUseItem(sv, p, held); // Hunter Pro horn
        return onClick(sv, p, held, "right") ? Boolean.TRUE : null;
    }

    /** Attack hook (left click on a block or entity). */
    static boolean onAttack(ServerPlayer p) {
        MinecraftServer sv = Ticker.server();
        if (sv == null) return false;
        return onClick(sv, p, Mc.mainHand(p), "left");
    }

    static void onLeave(UUID id) {
        SEEN.remove(id);
        USED.remove(id);
        SLOT_OF.remove(id);
    }

    // ---- placeholders ----
    static int activeCount(ServerPlayer p) {
        int n = 0;
        for (Def d : DEFS.values()) if (permitted(p, d) && inWorld(p, d)) n++;
        return n;
    }

    static long cooldownOfHeld(ServerPlayer p) {
        MinecraftServer sv = Ticker.server();
        if (sv == null) return 0;
        String name = tagOf(sv, Mc.mainHand(p));
        Def d = name == null ? null : DEFS.getValue(name);
        if (d == null) return 0;
        Map<String, Long> m = USED.getValue(Mc.uuid(p));
        return m == null ? 0 : LobbyLogic.cooldownLeft(System.currentTimeMillis(), m.getOrDefault(name, 0L), cooldownSec(d) * 1000L);
    }

    // ================= commands =================
    private static com.mojang.brigadier.suggestion.SuggestionProvider<CommandSourceStack> names() {
        return (c, b) -> {
            for (String n : DEFS.keySet()) if (n.startsWith(b.getRemainingLowerCase())) b.suggest(n);
            return b.buildFuture();
        };
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> nameArg() { return arg("name", StringArgumentType.word()).suggests(names()); }

    private static Def need(CommandContext<CommandSourceStack> c) {
        Store.ensure();
        Def d = DEFS.getValue(Store.norm(str(c, "name")));
        if (d == null) fail(c.getSource(), "No lobby item called '" + str(c, "name") + "'.");
        return d;
    }

    private static void changed(CommandContext<CommandSourceStack> c, Def d, String what) {
        if (d != null) rebuild(d);
        save();
        JsonObject a = Audit.data();
        a.addProperty("detail", what);
        Audit.log("lobbyitem_edit", OmniCommand.auditActor(c.getSource()), null, a);
    }

    private static ServerPlayer player(CommandSourceStack src) {
        try {
            return src.getPlayerOrThrow();
        } catch (CommandSyntaxException e) {
            fail(src, "Only players can use this command.");
            return null;
        }
    }

    interface Edit { String apply(CommandContext<CommandSourceStack> c, Def d); }

    /** name + a value node that runs the edit and saves. */
    private static LiteralArgumentBuilder<CommandSourceStack> edit(String lit, com.mojang.brigadier.builder.ArgumentBuilder<CommandSourceStack, ?> value, Edit e) {
        return lit(lit).then(nameArg().then(value.executes(c -> {
            Def d = need(c);
            if (d == null) return 0;
            String msg = e.apply(c, d);
            if (msg != null && msg.startsWith("!")) return fail(c.getSource(), msg.substring(1));
            changed(c, d, lit + " " + d.name);
            ok(c.getSource(), msg == null ? "Done." : msg);
            return 1;
        })));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> boolEdit(String lit, Edit e) {
        return edit(lit, arg("value", BoolArgumentType.bool()), e);
    }

    private static LiteralArgumentBuilder<CommandSourceStack> boolNode(String lit, java.util.function.BiConsumer<Def, Boolean> set, String what) {
        return lit(lit).then(arg("value", BoolArgumentType.bool()).executes(c -> {
            Def d = need(c);
            if (d == null) return 0;
            boolean v = BoolArgumentType.getBool(c, "value");
            set.accept(d, v);
            changed(c, d, lit + " " + d.name);
            ok(c.getSource(), "'" + d.name + "' " + what + ": " + v);
            return 1;
        }));
    }

    static LiteralArgumentBuilder<CommandSourceStack> tree() {
        LiteralArgumentBuilder<CommandSourceStack> t = lit("lobbyitem")
                .executes(LobbyItems::list)
                .then(lit("list").executes(LobbyItems::list))
                .then(lit("create").then(arg("name", StringArgumentType.word()).executes(c -> {
                    Store.ensure();
                    String n = Store.norm(str(c, "name"));
                    if (!LobbyLogic.validName(n)) return fail(c.getSource(), "Names use a-z, 0-9, _ and - (max 32).");
                    if (DEFS.containsKey(n)) return fail(c.getSource(), "'" + n + "' already exists.");
                    Def d = new Def();
                    d.name = n;
                    DEFS.put(n, d);
                    changed(c, d, "create " + n);
                    ok(c.getSource(), "Lobby item '" + n + "' created (a compass). Set the item with /omni tools lobbyitem item " + n + " set, add steps with step " + n + " add ...");
                    return 1;
                })))
                .then(lit("remove").then(nameArg().executes(c -> {
                    Def d = need(c);
                    if (d == null) return 0;
                    DEFS.remove(d.name);
                    TEMPLATE.remove(d.name);
                    for (Set<String> g : GIVEN.values()) g.remove(d.name);
                    changed(c, null, "remove " + d.name);
                    ok(c.getSource(), "Lobby item '" + d.name + "' removed. Copies in inventories disappear within a moment.");
                    return 1;
                })))
                .then(lit("rename").then(nameArg().then(arg("new", StringArgumentType.word()).executes(c -> copyRename(c, true)))))
                .then(lit("copy").then(nameArg().then(arg("new", StringArgumentType.word()).executes(c -> copyRename(c, false)))))
                .then(lit("info").then(nameArg().executes(LobbyItems::info)))
                .then(itemTree())
                .then(lit("trigger").then(nameArg()
                        .then(boolNode("rightclick", (d, v) -> d.right = v, "right-click"))
                        .then(boolNode("leftclick", (d, v) -> d.left = v, "left-click (on a block or an entity)"))
                        .then(boolNode("shiftclick", (d, v) -> d.shift = v, "sneak + click"))
                        .then(boolNode("drop", (d, v) -> d.drop = v, "drop attempt"))
                        .then(boolNode("inventory", (d, v) -> d.inventory = v, "inventory"))))
                .then(lit("lock").then(nameArg()
                        .then(boolNode("slot", (d, v) -> d.lockSlot = v, "slot lock"))
                        .then(boolNode("drop", (d, v) -> d.lockDrop = v, "drop lock"))
                        .then(boolNode("move", (d, v) -> d.lockMove = v, "move lock"))
                        .then(boolNode("container", (d, v) -> d.lockContainer = v, "container lock"))
                        .then(boolNode("craft", (d, v) -> d.lockCraft = v, "craft lock"))))
                .then(lit("give").then(nameArg().then(arg("player", StringArgumentType.word()).executes(c -> give(c, false)))))
                .then(lit("giveall").then(nameArg().executes(c -> give(c, true))))
                .then(lit("take").then(nameArg().then(arg("player", StringArgumentType.word()).executes(c -> take(c, false)))))
                .then(lit("takeall").then(nameArg().executes(c -> take(c, true))))
                .then(lit("reset").then(nameArg().then(arg("player", StringArgumentType.word()).executes(LobbyItems::reset))))
                .then(lit("auto").then(nameArg()
                        .then(lit("world").then(arg("dimension", StringArgumentType.word()).executes(c -> {
                            Def d = need(c);
                            if (d == null) return 0;
                            String w = str(c, "dimension");
                            if (w.equalsIgnoreCase("any")) d.world = "";
                            else {
                                String id = Dims.resolveId(c.getSource().getServer(), w);
                                if (id == null) return fail(c.getSource(), "Unknown world '" + w + "' (use any for every world).");
                                d.world = id;
                            }
                            changed(c, d, "auto world " + d.name);
                            ok(c.getSource(), "'" + d.name + "' is for: " + (d.world.isEmpty() ? "every world" : d.world));
                            return 1;
                        })))
                        .then(boolNode("join", (d, v) -> d.autoJoin = v, "given on join"))
                        .then(boolNode("respawn", (d, v) -> d.autoRespawn = v, "given on respawn"))
                        .then(boolNode("worldchange", (d, v) -> d.autoWorldChange = v, "given on world change"))
                        .then(boolNode("clearonleave", (d, v) -> d.clearOnLeave = v, "removed when leaving its world"))))
                .then(lit("permission").then(nameArg().then(arg("who", StringArgumentType.word()).executes(c -> {
                    Def d = need(c);
                    if (d == null) return 0;
                    String w = str(c, "who").toLowerCase(Locale.ROOT);
                    if (!w.equals("everyone") && !w.equals("op")) return fail(c.getSource(), "Use everyone or op.");
                    d.opOnly = w.equals("op");
                    changed(c, d, "permission " + d.name);
                    ok(c.getSource(), "'" + d.name + "' is for " + w + ".");
                    return 1;
                }))))
                .then(lit("rank").then(nameArg().then(arg("rank", StringArgumentType.word()).executes(c -> {
                    Def d = need(c);
                    if (d == null) return 0;
                    String r = str(c, "rank").toLowerCase(Locale.ROOT);
                    d.rank = r.equals("none") || r.equals("any") ? "" : r;
                    changed(c, d, "rank " + d.name);
                    ok(c.getSource(), d.rank.isEmpty() ? "No rank needed." : "Only rank '" + d.rank + "' gets '" + d.name + "'.");
                    return 1;
                }))))
                .then(lit("cooldown").then(nameArg().then(arg("seconds", IntegerArgumentType.integer(0, 3600)).executes(c -> {
                    Def d = need(c);
                    if (d == null) return 0;
                    d.cooldownSec = IntegerArgumentType.getInteger(c, "seconds");
                    changed(c, d, "cooldown " + d.name);
                    ok(c.getSource(), "Cooldown nullToEmpty '" + d.name + "': " + d.cooldownSec + "s per player.");
                    return 1;
                }))))
                .then(lit("sound").then(nameArg().then(arg("id", StringArgumentType.greedyString()).executes(c -> {
                    Def d = need(c);
                    if (d == null) return 0;
                    String x = str(c, "id").trim();
                    d.sound = x.equalsIgnoreCase("none") ? "" : x;
                    changed(c, d, "sound " + d.name);
                    ok(c.getSource(), d.sound.isEmpty() ? "Sound removed." : "Sound: " + d.sound);
                    return 1;
                }))))
                .then(lit("particle").then(nameArg().then(arg("id", StringArgumentType.greedyString()).executes(c -> {
                    Def d = need(c);
                    if (d == null) return 0;
                    String x = str(c, "id").trim();
                    d.particle = x.equalsIgnoreCase("none") ? "" : x;
                    changed(c, d, "particle " + d.name);
                    ok(c.getSource(), d.particle.isEmpty() ? "Particle removed." : "Particle: " + d.particle);
                    return 1;
                }))))
                .then(lit("zone").then(nameArg()
                        .then(lit("pos1").executes(c -> zone(c, 1)))
                        .then(lit("pos2").executes(c -> zone(c, 2)))
                        .then(lit("clear").executes(c -> {
                            Def d = need(c);
                            if (d == null) return 0;
                            d.z1 = null;
                            d.z2 = null;
                            d.zoneWorld = "";
                            changed(c, d, "zone clear " + d.name);
                            ok(c.getSource(), "Zone removed.");
                            return 1;
                        }))
                        .then(boolNode("require", (d, v) -> d.zoneRequire = v, "works only inside its zone"))));
        LiteralArgumentBuilder<CommandSourceStack> step = lit("step");
        RequiredArgumentBuilder<CommandSourceStack, String> nm = nameArg();
        for (LiteralArgumentBuilder<CommandSourceStack> n : StepEdit.nodes(c -> {
            Def d = need(c);
            return d == null ? null : d.steps;
        }, c -> changed(c, DEFS.getValue(Store.norm(str(c, "name"))), "steps nullToEmpty " + str(c, "name")), "lobby item")) nm.then(n);
        t.then(step.then(nm));
        return t;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> itemTree() {
        return lit("item").then(nameArg()
                .then(lit("set").executes(c -> {
                    Def d = need(c);
                    ServerPlayer p = d == null ? null : player(c.getSource());
                    if (p == null) return 0;
                    ItemStack h = Mc.mainHand(p);
                    if (Mc.empty(h)) return fail(c.getSource(), "Hold the item you want to use as the template.");
                    JsonElement j = Mc.encode(c.getSource().getServer(), h);
                    if (j == null || !j.isJsonObject()) return fail(c.getSource(), "That item cannot be saved.");
                    JsonObject o = j.getAsJsonObject();
                    if (LobbyLogic.tagOf(o.toString()) != null) return fail(c.getSource(), "That is already a lobby item. Hold a normal item.");
                    d.base = o;
                    d.material = o.has("id") ? o.getValue("id").getAsString() : d.material;
                    d.amount = o.has("count") ? Math.max(1, Math.min(64, o.getValue("count").getAsInt())) : 1;
                    d.title = "";
                    d.lore.clear();
                    d.enchants.clear();
                    changed(c, d, "item set " + d.name);
                    ok(c.getSource(), "'" + d.name + "' now looks like the item in your hand (" + d.material + ").");
                    return 1;
                }))
                .then(lit("clear").executes(c -> {
                    Def d = need(c);
                    if (d == null) return 0;
                    d.base = null;
                    d.title = "";
                    d.lore.clear();
                    d.enchants.clear();
                    changed(c, d, "item clear " + d.name);
                    ok(c.getSource(), "Template cleared (back to " + d.material + ").");
                    return 1;
                }))
                .then(lit("material").then(arg("block_id", StringArgumentType.greedyString()).executes(c -> {
                    Def d = need(c);
                    if (d == null) return 0;
                    String m = SellLogic.norm(str(c, "block_id"));
                    if (!m.matches("[a-z0-9_.-]+:[a-z0-9_/.-]+")) return fail(c.getSource(), "That is not an item id.");
                    d.material = m;
                    if (d.base != null) d.base.addProperty("id", m);
                    changed(c, d, "item material " + d.name);
                    ok(c.getSource(), "Material: " + m);
                    return 1;
                })))
                .then(lit("name").then(arg("text", StringArgumentType.greedyString()).executes(c -> {
                    Def d = need(c);
                    if (d == null) return 0;
                    String x = str(c, "text").trim();
                    d.title = x.equalsIgnoreCase("none") ? "" : x;
                    changed(c, d, "item name " + d.name);
                    ok(c.getSource(), d.title.isEmpty() ? "Name removed." : "Name set (& colour codes work).");
                    return 1;
                })))
                .then(lit("lore")
                        .then(lit("add").then(arg("text", StringArgumentType.greedyString()).executes(c -> {
                            Def d = need(c);
                            if (d == null) return 0;
                            if (d.lore.size() >= 20) return fail(c.getSource(), "At most 20 lore lines.");
                            d.lore.add(str(c, "text"));
                            changed(c, d, "item lore add " + d.name);
                            ok(c.getSource(), "Lore line " + d.lore.size() + " added.");
                            return 1;
                        })))
                        .then(lit("clear").executes(c -> {
                            Def d = need(c);
                            if (d == null) return 0;
                            d.lore.clear();
                            changed(c, d, "item lore clear " + d.name);
                            ok(c.getSource(), "Lore cleared.");
                            return 1;
                        })))
                .then(lit("enchant").then(arg("args", StringArgumentType.greedyString()).executes(c -> {
                    Def d = need(c);
                    if (d == null) return 0;
                    String[] a = str(c, "args").trim().split("\\s+");
                    if (a.length != 2) return fail(c.getSource(), "Usage: item <name> enchant <enchantment> <level>");
                    String id = SellLogic.norm(a[0]);
                    int lvl;
                    try {
                        lvl = Integer.parseInt(a[1]);
                    } catch (NumberFormatException e) {
                        return fail(c.getSource(), "The level must be a number (0 removes the enchantment).");
                    }
                    if (lvl < 0 || lvl > 255) return fail(c.getSource(), "Level 0..255.");
                    if (lvl == 0) d.enchants.remove(id);
                    else d.enchants.put(id, lvl);
                    changed(c, d, "item enchant " + d.name);
                    ok(c.getSource(), lvl == 0 ? "Removed " + id : id + " " + lvl);
                    return 1;
                })))
                .then(lit("glow").then(arg("value", BoolArgumentType.bool()).executes(c -> {
                    Def d = need(c);
                    if (d == null) return 0;
                    d.glow = BoolArgumentType.getBool(c, "value");
                    changed(c, d, "item glow " + d.name);
                    ok(c.getSource(), "Glow: " + d.glow);
                    return 1;
                })))
                .then(lit("amount").then(arg("n", IntegerArgumentType.integer(1, 64)).executes(c -> {
                    Def d = need(c);
                    if (d == null) return 0;
                    d.amount = IntegerArgumentType.getInteger(c, "n");
                    changed(c, d, "item amount " + d.name);
                    ok(c.getSource(), "Amount: " + d.amount);
                    return 1;
                })))
                .then(lit("slot").then(arg("slot", IntegerArgumentType.integer(0, 40)).executes(c -> {
                    Def d = need(c);
                    if (d == null) return 0;
                    d.slot = IntegerArgumentType.getInteger(c, "slot");
                    changed(c, d, "item slot " + d.name);
                    ok(c.getSource(), "Slot: " + d.slot + " (0-8 hotbar, 9-35 inventory, 36-39 armor, 40 off hand)");
                    return 1;
                }))));
    }

    private static int list(CommandContext<CommandSourceStack> c) {
        Store.ensure();
        ok(c.getSource(), DEFS.size() + " lobby item(s), system " + (enabled ? "on" : "off"));
        for (Def d : DEFS.values()) {
            line(c.getSource(), "§e" + d.name + " §7" + d.material + ", " + d.steps.size() + " step(s), world "
                    + (d.world.isEmpty() ? "any" : d.world) + (d.opOnly ? ", op only" : ""));
        }
        return DEFS.size();
    }

    private static int info(CommandContext<CommandSourceStack> c) {
        Def d = need(c);
        if (d == null) return 0;
        CommandSourceStack s = c.getSource();
        ok(s, "§e" + d.name + " §7" + d.material + " x" + d.amount + ", slot " + (d.slot < 0 ? "first free" : d.slot));
        line(s, "§7name §f" + (d.title.isEmpty() ? "default" : d.title) + "§7, lore lines §f" + d.lore.size() + "§7, enchants §f" + d.enchants.size()
                + "§7, glow §f" + (d.glow == null ? "default (" + glowByDefault + ")" : d.glow));
        line(s, "§7clicks: right §f" + d.right + "§7, left §f" + d.left + "§7, shift §f" + d.shift + "§7, cooldown §f" + cooldownSec(d) + "s");
        line(s, "§7locks: slot §f" + d.lockSlot + "§7, drop §f" + d.lockDrop + "§7, move §f" + d.lockMove + "§7, container §f" + d.lockContainer + "§7, craft §f" + d.lockCraft);
        line(s, "§7auto: world §f" + (d.world.isEmpty() ? "any" : d.world) + "§7, join §f" + d.autoJoin + "§7, respawn §f" + d.autoRespawn
                + "§7, worldchange §f" + d.autoWorldChange + "§7, clear on leave §f" + d.clearOnLeave);
        line(s, "§7who: §f" + (d.opOnly ? "op" : "everyone") + (d.rank.isEmpty() ? "" : ", rank " + d.rank) + "§7, zone §f"
                + (d.box() == null ? "none" : d.zoneWorld) + (d.zoneRequire ? " (required)" : ""));
        return 1;
    }

    private static int copyRename(CommandContext<CommandSourceStack> c, boolean rename) {
        Def d = need(c);
        if (d == null) return 0;
        String nn = Store.norm(str(c, "new"));
        if (!LobbyLogic.validName(nn)) return fail(c.getSource(), "Names use a-z, 0-9, _ and - (max 32).");
        if (DEFS.containsKey(nn)) return fail(c.getSource(), "'" + nn + "' already exists.");
        Def n = d.copy(nn);
        DEFS.put(nn, n);
        if (rename) {
            DEFS.remove(d.name);
            TEMPLATE.remove(d.name);
            for (Set<String> g : GIVEN.values()) if (g.remove(d.name)) g.add(nn);
        }
        changed(c, n, (rename ? "rename " : "copy ") + d.name + " -> " + nn);
        ok(c.getSource(), (rename ? "Renamed '" : "Copied '") + d.name + "' to '" + nn + "'."
                + (rename ? " Items already in inventories carry the old name and are replaced by the new item within a moment." : ""));
        return 1;
    }

    private static int give(CommandContext<CommandSourceStack> c, boolean all) {
        Def d = need(c);
        if (d == null) return 0;
        MinecraftServer sv = c.getSource().getServer();
        List<ServerPlayer> who = new ArrayList<>();
        if (all) who.addAll(Mc.online(sv));
        else {
            ServerPlayer p = Mc.playerByName(sv, str(c, "player"));
            if (p == null) return fail(c.getSource(), "That player is not online.");
            who.add(p);
        }
        for (ServerPlayer p : who) grant(Mc.uuid(p), d);
        changed(c, d, "give " + d.name + " " + who.size());
        ok(c.getSource(), "'" + d.name + "' given to " + who.size() + " player(s) (it appears within a moment, and comes back after death).");
        return who.size();
    }

    private static int take(CommandContext<CommandSourceStack> c, boolean all) {
        Def d = need(c);
        if (d == null) return 0;
        MinecraftServer sv = c.getSource().getServer();
        int n = 0;
        if (all) {
            for (Set<String> g : GIVEN.values()) if (g.remove(d.name)) n++;
        } else {
            ServerPlayer p = Mc.playerByName(sv, str(c, "player"));
            if (p == null) return fail(c.getSource(), "That player is not online.");
            Set<String> g = GIVEN.getValue(Mc.uuid(p));
            if (g != null && g.remove(d.name)) n++;
        }
        changed(c, d, "take " + d.name + " " + n);
        ok(c.getSource(), "'" + d.name + "' taken from " + n + " player(s).");
        String target = all ? null : str(c, "player");
        for (ServerPlayer p : Mc.online(sv)) removeCopies(sv, p, d.name, all || Mc.nameOf(p).equalsIgnoreCase(target));
        return n;
    }

    private static void removeCopies(MinecraftServer sv, ServerPlayer p, String name, boolean doIt) {
        if (!doIt) return;
        Set<String> g = GIVEN.getValue(Mc.uuid(p));
        if (g != null && g.contains(name)) return;
        Inventory inv = p.getInventory();
        boolean any = false;
        for (int i = 0; i < Math.min(INV, inv.size()); i++) {
            if (name.equals(tagOf(sv, inv.getItem(i)))) {
                inv.setStack(i, Mc.air());
                any = true;
            }
        }
        if (any) Mc.sync(p);
    }

    private static int reset(CommandContext<CommandSourceStack> c) {
        Def d = need(c);
        if (d == null) return 0;
        ServerPlayer p = Mc.playerByName(c.getSource().getServer(), str(c, "player"));
        if (p == null) return fail(c.getSource(), "That player is not online.");
        UUID id = Mc.uuid(p);
        Set<String> g = GIVEN.getValue(id);
        if (g != null) g.remove(d.name);
        Map<String, Long> u = USED.getValue(id);
        if (u != null) u.remove(d.name);
        Map<String, Integer> s = SLOT_OF.getValue(id);
        if (s != null) s.remove(d.name);
        removeCopies(c.getSource().getServer(), p, d.name, true);
        if (permitted(p, d) && inWorld(p, d) && (d.autoJoin || d.autoRespawn || d.autoWorldChange)) grant(id, d);
        changed(c, d, "reset " + d.name + " " + Mc.nameOf(p));
        ok(c.getSource(), "State nullToEmpty '" + d.name + "' reset for " + Mc.nameOf(p) + " (cooldown, slot, and the item; auto items are given again).");
        return 1;
    }

    private static int zone(CommandContext<CommandSourceStack> c, int which) {
        Def d = need(c);
        ServerPlayer p = d == null ? null : player(c.getSource());
        if (p == null) return 0;
        Mc.Loc l = Mc.loc(p);
        int[] pos = { (int) Math.floor(l.x), (int) Math.floor(l.y), (int) Math.floor(l.z) };
        String w = Mc.worldId(l.world);
        if (!d.zoneWorld.isEmpty() && !d.zoneWorld.equals(w)) {
            d.z1 = null;
            d.z2 = null;
        }
        d.zoneWorld = w;
        if (which == 1) d.z1 = pos;
        else d.z2 = pos;
        changed(c, d, "zone " + d.name);
        ok(c.getSource(), "Zone corner " + which + " = " + pos[0] + " " + pos[1] + " " + pos[2] + (d.box() == null ? ". Set the other corner too." : ". Zone is set."));
        return 1;
    }

    // ================= /omni admin lobbyitem =================
    static LiteralArgumentBuilder<CommandSourceStack> adminTree() {
        LiteralArgumentBuilder<CommandSourceStack> t = lit("lobbyitem").requires(OmniCommand::admin)
                .executes(LobbyItems::list)
                .then(lit("list").executes(LobbyItems::list))
                .then(lit("log").executes(c -> {
                    List<String> lines = Audit.tail("lobbyitem", 10);
                    ok(c.getSource(), lines.size() + " latest lobby item event(s):");
                    for (String l : lines) line(c.getSource(), "§8" + l);
                    return lines.size();
                }))
                .then(lit("settings").executes(c -> {
                    ok(c.getSource(), "Lobby items: enabled " + enabled + ", locks drop/move/container/craft " + lockDropGlobal + "/" + lockMoveGlobal + "/" + lockContainerGlobal + "/" + lockCraftGlobal);
                    line(c.getSource(), "§7auto give on join/respawn/worldchange: §f" + autoGiveOnJoin + "/" + autoGiveOnRespawn + "/" + autoGiveOnWorldChange
                            + "§7, default cooldown §f" + defaultCooldownSeconds + "s§7, glow §f" + glowByDefault + "§7, cooldown bar §f" + showCooldownInActionBar);
                    line(c.getSource(), "§8/omni admin lobbyitem settings <key> <value>   keys: enabled lockDropGlobal lockMoveGlobal lockContainerGlobal lockCraftGlobal autoGiveOnJoin autoGiveOnRespawn autoGiveOnWorldChange defaultCooldownSeconds glowByDefault showCooldownInActionBar cooldownMessage lockedDropMessage lockedMoveMessage zoneRequiredMessage");
                    return 1;
                }).then(arg("key", StringArgumentType.word()).then(arg("value", StringArgumentType.greedyString()).executes(LobbyItems::setting))));
        return t;
    }

    private static int setting(CommandContext<CommandSourceStack> c) {
        String k = str(c, "key");
        String v = str(c, "value").trim();
        boolean b = v.equalsIgnoreCase("true");
        boolean isBool = v.equalsIgnoreCase("true") || v.equalsIgnoreCase("false");
        switch (k) {
            case "enabled": if (!isBool) return fail(c.getSource(), "true or false"); enabled = b; break;
            case "lockDropGlobal": if (!isBool) return fail(c.getSource(), "true or false"); lockDropGlobal = b; break;
            case "lockMoveGlobal": if (!isBool) return fail(c.getSource(), "true or false"); lockMoveGlobal = b; break;
            case "lockContainerGlobal": if (!isBool) return fail(c.getSource(), "true or false"); lockContainerGlobal = b; break;
            case "lockCraftGlobal": if (!isBool) return fail(c.getSource(), "true or false"); lockCraftGlobal = b; break;
            case "autoGiveOnJoin": if (!isBool) return fail(c.getSource(), "true or false"); autoGiveOnJoin = b; break;
            case "autoGiveOnRespawn": if (!isBool) return fail(c.getSource(), "true or false"); autoGiveOnRespawn = b; break;
            case "autoGiveOnWorldChange": if (!isBool) return fail(c.getSource(), "true or false"); autoGiveOnWorldChange = b; break;
            case "glowByDefault": if (!isBool) return fail(c.getSource(), "true or false"); glowByDefault = b; TEMPLATE.clear(); break;
            case "showCooldownInActionBar": if (!isBool) return fail(c.getSource(), "true or false"); showCooldownInActionBar = b; break;
            case "defaultCooldownSeconds":
                try {
                    int n = Integer.parseInt(v);
                    if (n < 0 || n > 3600) return fail(c.getSource(), "0..3600");
                    defaultCooldownSeconds = n;
                } catch (NumberFormatException e) {
                    return fail(c.getSource(), "A whole number is needed.");
                }
                break;
            case "cooldownMessage": cooldownMessage = v; break;
            case "lockedDropMessage": lockedDropMessage = v; break;
            case "lockedMoveMessage": lockedMoveMessage = v; break;
            case "zoneRequiredMessage": zoneRequiredMessage = v; break;
            default: return fail(c.getSource(), "Unknown setting '" + k + "'.");
        }
        save();
        JsonObject a = Audit.data();
        a.addProperty("detail", k + "=" + v);
        Audit.log("lobbyitem_setting", OmniCommand.auditActor(c.getSource()), null, a);
        ok(c.getSource(), k + " = " + v);
        return 1;
    }
}
