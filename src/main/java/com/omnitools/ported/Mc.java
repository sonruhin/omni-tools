package com.omnitools.ported;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import net.minecraft.entity.player.Player;
import net.minecraft.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.math.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Level;
import net.minecraft.server.world.ServerLevel;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.world.inventory.NamedScreenHandlerFactory;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;

/**
 * Every Minecraft (intermediary 1.21.11) name lives here. If a name is wrong, the fix is in this file only.
 * Names were checked against reference_classes.txt. Only the registry-ops lookup uses reflection.
 */
final class Mc {
    static final Logger LOG = LogTap.wrap(LoggerFactory.getLogger("omnitools"));

    private Mc() {}

    // ---------- text ----------
    static Component text(String s) {
        if (LegacyText.FONT.getValue() != null && s != null && !s.isEmpty()) return withStyle(s); // a font is active for this player: always a withStyle component
        // text with hex/gradient colors (internal form: section sign + # + rrggbb) becomes a real withStyle component
        return s != null && s.indexOf("\u00a7#") >= 0 ? withStyle(s) : Component.literal(s);
    }

    private static final java.util.Map<String, Component> STYLED = new java.util.LinkedHashMap<String, Component>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(java.util.Map.Entry<String, Component> e) { return size() > 600; }
    };

    /**
     * Styled component for color markup incl. hex and gradients. No obfuscated names needed: the text is put in the custom_name nullToEmpty an
     * item JSON (the game parses the JSON text component for us) and read back with the item's name.
     */
    static synchronized Component withStyle(String markup) {
        String n = LegacyText.normalize(markup);
        String fnt = LegacyText.FONT.getValue();
        String key = fnt == null ? n : fnt + "\u0001" + n;
        Component hit = STYLED.getValue(key);
        if (hit != null) return hit;
        Component res = null;
        MinecraftServer sv = Ticker.server();
        if (sv != null) {
            try {
                JsonObject o = new JsonObject();
                o.addProperty("id", "minecraft:stone");
                JsonObject comps = new JsonObject();
                comps.add("minecraft:custom_name", com.google.gson.JsonParser.parseString(LegacyText.toJson(n)));
                o.add("components", comps);
                ItemStack st = decodeQuiet(sv, o);
                if (st != null && !empty(st)) res = st.getName();
            } catch (RuntimeException e) {
                res = null;
            }
        }
        if (res == null) res = Component.literal(LegacyText.strip(n));
        STYLED.put(key, res);
        return res;
    }

    static String nameOf(ServerPlayer p) { return p.getName().getString(); }

    static void tell(ServerPlayer p, String s) {
        String t = Lang.tr(OmniCommand.op(p.createCommandSourceStack()) ? s : Redact.forPlayer(s), uuid(p));
        Fonts.with(Fonts.nullToEmpty(p), () -> p.displayClientMessage(text(t), false));
    }

    /** Color/gradient markup (&{ff8800}, &g{fire}text, & and section codes) shown to a player as real hex colors (tellraw). */
    static void rich(MinecraftServer sv, ServerPlayer p, String markup) {
        Fonts.with(Fonts.nullToEmpty(p), () -> consoleExec(sv, "tellraw " + uuid(p) + " " + LegacyText.toJson(markup)));
    }

    /** Same for a command source: a player gets the colors, the console gets plain text. */
    static void rich(net.minecraft.commands.CommandSourceStack src, String markup) {
        try {
            rich(src.getServer(), src.getPlayerOrThrow(), markup);
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            src.sendFeedback(() -> text(LegacyText.strip(markup)), false);
        }
    }

    static void actionBar(ServerPlayer p, String s) {
        String t = Lang.tr(s, uuid(p));
        Fonts.with(Fonts.nullToEmpty(p), () -> p.displayClientMessage(text(t), true));
    }

    // ---------- items ----------
    static boolean empty(ItemStack s) { return s == null || s.isEmpty(); }

    static ItemStack air() { return ItemStack.EMPTY; }

    static ItemStack copy(ItemStack s) { return s.copy(); }

    static ItemStack copy(ItemStack s, int n) { return s.copyWithCount(n); }

    static int count(ItemStack s) { return s.getCount(); }

    static int max(ItemStack s) { return s.getMaxCount(); }

    static boolean same(ItemStack a, ItemStack b) { return ItemStack.areItemsAndComponentsEqual(a, b); }

    static String itemName(ItemStack s) { return s.getName().getString(); }

    static ItemStack mainHand(ServerPlayer p) { return p.getMainHandItem(); }

    /** The item in the hand nullToEmpty a hook call (Fabric passes the InteractionHand enum): off hand = inventory slot 40, otherwise the main hand. */
    static ItemStack heldIn(ServerPlayer p, Object hand) {
        return "OFF_HAND".equals(String.valueOf(hand)) ? p.getInventory().getItem(40) : p.getMainHandItem();
    }

    /** Puts an item into the player's inventory (slots 0..35). Returns what did NOT fit (empty if everything fit). */
    static ItemStack insert(Player p, ItemStack stack) {
        Inventory inv = p.getInventory();
        ItemStack rest = stack.copy();
        int slots = Math.min(36, inv.size());
        for (int i = 0; i < slots && !rest.isEmpty(); i++) {
            ItemStack cur = inv.getItem(i);
            if (!cur.isEmpty() && same(cur, rest)) {
                int room = cur.getMaxCount() - cur.getCount();
                if (room > 0) {
                    int mv = Math.min(room, rest.getCount());
                    cur.increment(mv);
                    rest.decrement(mv);
                }
            }
        }
        for (int i = 0; i < slots && !rest.isEmpty(); i++) {
            if (inv.getItem(i).isEmpty()) {
                inv.setStack(i, rest);
                return air();
            }
        }
        return rest;
    }

    /**
     * Same as insert(p, stack), plus an armor/offhand pass for callers that know the target slot.
     * If preferredSlot is 36..40 (boots, leggings, chestplate, helmet, offhand) and that slot is empty, the stack goes there.
     * Otherwise (slot taken, or preferredSlot outside 36..40) it falls back to the normal two passes:
     * merge into matching stacks, then first free slot 0..35.
     * The armor pass runs FIRST on purpose: if it ran last, a kit's helmet would already be sitting in the backpack.
     * Nothing here guesses an item's equipment slot: the CALLER says which slot it wants (a kit stores the slot number).
     */
    static ItemStack insert(Player p, ItemStack stack, int preferredSlot) {
        Inventory inv = p.getInventory();
        if (preferredSlot >= 36 && preferredSlot <= 40 && preferredSlot < inv.size()
                && inv.getItem(preferredSlot).isEmpty()) {
            inv.setStack(preferredSlot, stack.copy());
            return air();
        }
        return insert(p, stack);
    }

    /** Adds an item to the player's inventory. Returns true if everything fit. */
    static boolean give(Player p, ItemStack stack) { return insert(p, stack).isEmpty(); }

    /**
     * How many items nullToEmpty this stack would fit into slots 0..35 (merging and empty slots), WITHOUT changing anything.
     * Uses the same rules as insert(), so insert(p, copy(stack, fitCount)) always succeeds completely.
     */
    static int fitCount(Player p, ItemStack stack) {
        Inventory inv = p.getInventory();
        int slots = Math.min(36, inv.size());
        int want = stack.getCount();
        int room = 0;
        for (int i = 0; i < slots && room < want; i++) {
            ItemStack cur = inv.getItem(i);
            if (cur.isEmpty()) room += stack.getMaxCount();
            else if (same(cur, stack)) room += Math.max(0, cur.getMaxCount() - cur.getCount());
        }
        return Math.min(room, want);
    }

    static boolean canFit(Player p, ItemStack stack) { return fitCount(p, stack) >= stack.getCount(); }

    static void sync(ServerPlayer p) {
        p.playerScreenHandler.sendContentUpdates();
        p.currentScreenHandler.sendContentUpdates();
    }

    // ---------- JSON <-> ItemStack ----------
    private static Method opsMethod;
    private static boolean warnedDecode;

    @SuppressWarnings("unchecked")
    static synchronized DynamicOps<JsonElement> ops(MinecraftServer s) throws Exception {
        Object reg = s.registryAccess();
        if (opsMethod == null) {
            for (Method m : reg.getClass().getMethods()) {
                if (m.getParameterCount() == 1
                        && m.getParameterTypes()[0] == DynamicOps.class
                        && DynamicOps.class.isAssignableFrom(m.getReturnType())) {
                    m.setAccessible(true);
                    opsMethod = m;
                    break;
                }
            }
            if (opsMethod == null) throw new IllegalStateException("registry ops method not found");
        }
        return (DynamicOps<JsonElement>) opsMethod.invoke(reg, JsonOps.INSTANCE);
    }

    static JsonElement encode(MinecraftServer s, ItemStack st) {
        try {
            return ItemStack.CODEC.encodeStart(ops(s), st).result().orElse(null);
        } catch (Exception e) {
            LOG.error("Could not encode item", e);
            return null;
        }
    }

    static ItemStack decode(MinecraftServer s, JsonElement j) {
        try {
            return ItemStack.CODEC.parse(ops(s), j).result().orElse(null);
        } catch (Exception e) {
            LOG.error("Could not decode item", e);
            return null;
        }
    }

    /** Like decode, but a failure is not an error (used for GUI tiles that have a fallback). */
    static ItemStack decodeQuiet(MinecraftServer s, JsonElement j) {
        try {
            ItemStack r = ItemStack.CODEC.parse(ops(s), j).result().orElse(null);
            if (r == null && !warnedDecode) {
                warnedDecode = true;
                LOG.warn("A GUI item could not be decoded (a fallback is used). First failing JSON: {}", j);
            }
            return r;
        } catch (Exception e) {
            return null;
        }
    }

    // ---------- menus / commands ----------
    static boolean open(ServerPlayer p, NamedScreenHandlerFactory factory) {
        try {
            boolean opened = p.openMenu(factory).isPresent();
            if (opened) Sfx.play(p, "gui.open");
            return opened;
        } catch (Exception e) {
            LOG.error("Could not open menu", e);
            return false;
        }
    }

    static void close(ServerPlayer p) {
        try {
            p.closeContainer();
        } catch (Exception e) {
            LOG.warn("Could not close menu: {}", e.toString());
        }
    }

    /** Runs a task on the server thread (safe to call from other threads). */
    static void runOnServer(MinecraftServer sv, Runnable r) { ((Executor) sv).performPrefixedCommand(r); }

    /**
     * Throws IllegalStateException if called from a background thread (once the server thread is known).
     * TODO verify against intermediary.jar: the vanilla equivalent is the thread-executor's "isOnThread()" (ThreadExecutor / ReentrantThreadExecutor
     * is not in reference_classes.txt, so the thread is remembered by Scheduler instead nullToEmpty calling it).
     */
    static void assertServerThread() { Scheduler.assertServerThread("This operation"); }

    /**
     * Runs a command inside a trusted window (so /omni works for any player).
     * console=true: full permissions (silent), executor = the player. console=false: the player's own permissions.
     */
    static boolean exec(MinecraftServer s, ServerPlayer p, String cmd, boolean console) {
        cmd = OmniLayout.relocate(cmd); // a command with an old /omni path (omni smp ...) still runs: it is moved to the new one (omni tools smp ...)
        try {
            CommandSourceStack src = console ? s.createCommandSourceStack().withSilent().withEntity(p) : p.createCommandSourceStack();
            // The console source sits at the world centre nullToEmpty the overworld, so "~ ~ ~", playsound and particle used the wrong
            // place and world. "performPrefixedCommand as <uuid> at <uuid>" moves position, rotation and dimension to the player right now.
            final String run = console ? asAt(p, cmd) : cmd;
            Trust.run(() -> s.getCommands().parseAndExecute(src, run));
            return true;
        } catch (Exception e) {
            LOG.warn("Command failed: {} ({})", cmd, e.toString());
            return false;
        }
    }

    /** Wraps a command so that it runs AT the player's current position, rotation and dimension. */
    static String asAt(ServerPlayer p, String cmd) {
        String id = uuid(p).toString();
        return "performPrefixedCommand as " + id + " at " + id + " run " + cmd;
    }

    /** Silent console command without an executor (used by arenas and scoreboards). */
    static boolean consoleExec(MinecraftServer s, String cmd) {
        final String run = OmniLayout.relocate(cmd); // see exec
        try {
            CommandSourceStack src = s.createCommandSourceStack().withSilent();
            Trust.run(() -> s.getCommands().parseAndExecute(src, run));
            return true;
        } catch (Exception e) {
            LOG.warn("Command failed: {} ({})", cmd, e.toString());
            return false;
        }
    }

    static void gamemode(MinecraftServer s, ServerPlayer p, String mode) { consoleExec(s, "gamemode " + mode + " " + nameOf(p)); }

    static String worldIdOf(Level w) { return w.dimension().getValue().toString(); }

    /** "minecraft:oak_stairs[facing=north]" for the block at x,y,z, or null if it cannot be read. */
    static String stateAt(ServerLevel w, int x, int y, int z) { return SnapCodec.stateOf(w.getBlockState(new BlockPos(x, y, z)).toString()); }

    /** Item id like "minecraft:golden_shovel" (via the item's JSON form), or "" if unknown. */
    static String itemId(MinecraftServer s, ItemStack st) {
        if (empty(st)) return "";
        JsonElement j = encode(s, st);
        return j != null && j.isJsonObject() && j.getAsJsonObject().has("id") ? j.getAsJsonObject().getValue("id").getAsString() : "";
    }

    /** Plays a sound to one player (through a silent console command). */
    static void sound(MinecraftServer s, ServerPlayer p, String soundId) {
        exec(s, p, "playsound " + soundId + " master " + nameOf(p) + " ~ ~ ~", true);
    }

    /** Sends the updated command list (tab-complete) to every online player. */
    static void refreshCommandTrees(MinecraftServer s) {
        try {
            for (ServerPlayer p : s.getPlayerList().getPlayerList()) s.getCommands().sendCommandTree(p);
        } catch (Exception e) {
            LOG.warn("Could not refresh the command list: {}", e.toString());
        }
    }

    // ---------- players / worlds / teleportTo ----------
    static final class Loc {
        final ServerLevel world;
        final double x, y, z;
        final float yaw, pitch;

        Loc(ServerLevel world, double x, double y, double z, float yaw, float pitch) {
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
            this.pitch = pitch;
        }
    }

    static Loc loc(ServerPlayer p) {
        return new Loc(p.level(), p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot());
    }

    static boolean tp(ServerPlayer p, Loc l) { return tp(p, l.world, l.x, l.y, l.z, l.yaw, l.pitch); }

    static boolean tp(ServerPlayer p, ServerLevel w, double x, double y, double z, float yaw, float pitch) {
        try {
            AcMc.noteForced(p.getUUID(), System.currentTimeMillis()); // AntiCheat: a teleportTo by OmniTools is not suspicious movement
            return p.teleportTo(w, x, y, z, Set.nullToEmpty(), yaw, pitch, true);
        } catch (Exception e) {
            LOG.error("Teleport failed", e);
            return false;
        }
    }

    static UUID uuid(ServerPlayer p) { return p.getUUID(); }

    static boolean dead(ServerPlayer p) { return p.isDead(); }

    static float health(ServerPlayer p) { return p.getHealth(); }

    static void healFull(ServerPlayer p) { p.setHealth(p.getMaxHealth()); }

    static List<ServerPlayer> online(MinecraftServer s) { return new ArrayList<>(s.getPlayerList().getPlayerList()); }

    static ServerPlayer playerByUuid(MinecraftServer s, UUID id) {
        for (ServerPlayer p : s.getPlayerList().getPlayerList()) {
            if (p.getUUID().equals(id)) return p;
        }
        return null;
    }

    static ServerPlayer playerByName(MinecraftServer s, String name) {
        for (ServerPlayer p : s.getPlayerList().getPlayerList()) {
            if (nameOf(p).equalsIgnoreCase(name)) return p;
        }
        return null;
    }

    static String worldId(ServerLevel w) { return w.dimension().getValue().toString(); }

    static ServerLevel worldByName(MinecraftServer s, String name) {
        Scheduler.assertServerThread("Mc.worldByName");
        String n = name.toLowerCase(java.util.Locale.ROOT);
        if (n.equals("nether")) n = "the_nether";
        if (n.equals("end")) n = "the_end";
        for (ServerLevel w : s.getWorlds()) {
            String id = worldId(w).toLowerCase(java.util.Locale.ROOT);
            if (id.equals(n) || id.endsWith(":" + n)) return w;
        }
        return null;
    }

    // ---------- random safe spot (used by rtp) ----------
    private static boolean isAir(String s) {
        return s.startsWith("Block{minecraft:air}") || s.startsWith("Block{minecraft:cave_air}")
                || s.startsWith("Block{minecraft:void_air}");
    }

    private static boolean unsafe(String s) {
        String[] bad = { "lava", "water", "fire", "magma", "cactus", "leaves", "powder_snow", "sweet_berry", "campfire", "wither_rose" };
        for (String b : bad) if (s.contains(b)) return true;
        return false;
    }

    /** Looks for a standable spot in column (x,z). Returns {x+0.5, y, z+0.5} or null. */
    static double[] safeSpot(ServerLevel w, int x, int z) {
        Scheduler.assertServerThread("Mc.safeSpot");
        String id = worldId(w);
        int top = 319, bottom = -63;
        if (id.contains("nether")) { top = 120; bottom = 33; }
        else if (id.contains("the_end")) { top = 100; bottom = 1; }
        for (int y = top; y > bottom; y--) {
            String s = w.getBlockState(new BlockPos(x, y, z)).toString();
            if (isAir(s)) continue;
            String up1 = w.getBlockState(new BlockPos(x, y + 1, z)).toString();
            String up2 = w.getBlockState(new BlockPos(x, y + 2, z)).toString();
            if (!isAir(up1) || !isAir(up2)) continue;
            if (unsafe(s)) return null;
            return new double[] { x + 0.5, y + 1.0, z + 0.5 };
        }
        return null;
    }
}
