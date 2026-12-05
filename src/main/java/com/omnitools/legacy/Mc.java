package com.example.omni_tools;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import net.minecraft.class_1657;
import net.minecraft.class_1661;
import net.minecraft.class_1799;
import net.minecraft.class_2168;
import net.minecraft.class_2338;
import net.minecraft.class_2561;
import net.minecraft.class_1937;
import net.minecraft.class_3218;
import net.minecraft.class_3222;
import net.minecraft.class_3908;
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
    static class_2561 text(String s) {
        if (LegacyText.FONT.get() != null && s != null && !s.isEmpty()) return styled(s); // a font is active for this player: always a styled component
        // text with hex/gradient colors (internal form: section sign + # + rrggbb) becomes a real styled component
        return s != null && s.indexOf("\u00a7#") >= 0 ? styled(s) : class_2561.method_43470(s);
    }

    private static final java.util.Map<String, class_2561> STYLED = new java.util.LinkedHashMap<String, class_2561>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(java.util.Map.Entry<String, class_2561> e) { return size() > 600; }
    };

    /**
     * Styled component for color markup incl. hex and gradients. No obfuscated names needed: the text is put in the custom_name of an
     * item JSON (the game parses the JSON text component for us) and read back with the item's name.
     */
    static synchronized class_2561 styled(String markup) {
        String n = LegacyText.normalize(markup);
        String fnt = LegacyText.FONT.get();
        String key = fnt == null ? n : fnt + "\u0001" + n;
        class_2561 hit = STYLED.get(key);
        if (hit != null) return hit;
        class_2561 res = null;
        MinecraftServer sv = Ticker.server();
        if (sv != null) {
            try {
                JsonObject o = new JsonObject();
                o.addProperty("id", "minecraft:stone");
                JsonObject comps = new JsonObject();
                comps.add("minecraft:custom_name", com.google.gson.JsonParser.parseString(LegacyText.toJson(n)));
                o.add("components", comps);
                class_1799 st = decodeQuiet(sv, o);
                if (st != null && !empty(st)) res = st.method_7964();
            } catch (RuntimeException e) {
                res = null;
            }
        }
        if (res == null) res = class_2561.method_43470(LegacyText.strip(n));
        STYLED.put(key, res);
        return res;
    }

    static String nameOf(class_3222 p) { return p.method_5477().getString(); }

    static void tell(class_3222 p, String s) {
        String t = Lang.tr(OmniCommand.op(p.method_64396()) ? s : Redact.forPlayer(s), uuid(p));
        Fonts.with(Fonts.of(p), () -> p.method_7353(text(t), false));
    }

    /** Color/gradient markup (&{ff8800}, &g{fire}text, & and section codes) shown to a player as real hex colors (tellraw). */
    static void rich(MinecraftServer sv, class_3222 p, String markup) {
        Fonts.with(Fonts.of(p), () -> consoleExec(sv, "tellraw " + uuid(p) + " " + LegacyText.toJson(markup)));
    }

    /** Same for a command source: a player gets the colors, the console gets plain text. */
    static void rich(net.minecraft.class_2168 src, String markup) {
        try {
            rich(src.method_9211(), src.method_9207(), markup);
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            src.method_9226(() -> text(LegacyText.strip(markup)), false);
        }
    }

    static void actionBar(class_3222 p, String s) {
        String t = Lang.tr(s, uuid(p));
        Fonts.with(Fonts.of(p), () -> p.method_7353(text(t), true));
    }

    // ---------- items ----------
    static boolean empty(class_1799 s) { return s == null || s.method_7960(); }

    static class_1799 air() { return class_1799.field_8037; }

    static class_1799 copy(class_1799 s) { return s.method_7972(); }

    static class_1799 copy(class_1799 s, int n) { return s.method_46651(n); }

    static int count(class_1799 s) { return s.method_7947(); }

    static int max(class_1799 s) { return s.method_7914(); }

    static boolean same(class_1799 a, class_1799 b) { return class_1799.method_31577(a, b); }

    static String itemName(class_1799 s) { return s.method_7964().getString(); }

    static class_1799 mainHand(class_3222 p) { return p.method_6047(); }

    /** The item in the hand of a hook call (Fabric passes the Hand enum): off hand = inventory slot 40, otherwise the main hand. */
    static class_1799 heldIn(class_3222 p, Object hand) {
        return "OFF_HAND".equals(String.valueOf(hand)) ? p.method_31548().method_5438(40) : p.method_6047();
    }

    /** Puts an item into the player's inventory (slots 0..35). Returns what did NOT fit (empty if everything fit). */
    static class_1799 insert(class_1657 p, class_1799 stack) {
        class_1661 inv = p.method_31548();
        class_1799 rest = stack.method_7972();
        int slots = Math.min(36, inv.method_5439());
        for (int i = 0; i < slots && !rest.method_7960(); i++) {
            class_1799 cur = inv.method_5438(i);
            if (!cur.method_7960() && same(cur, rest)) {
                int room = cur.method_7914() - cur.method_7947();
                if (room > 0) {
                    int mv = Math.min(room, rest.method_7947());
                    cur.method_7933(mv);
                    rest.method_7934(mv);
                }
            }
        }
        for (int i = 0; i < slots && !rest.method_7960(); i++) {
            if (inv.method_5438(i).method_7960()) {
                inv.method_5447(i, rest);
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
    static class_1799 insert(class_1657 p, class_1799 stack, int preferredSlot) {
        class_1661 inv = p.method_31548();
        if (preferredSlot >= 36 && preferredSlot <= 40 && preferredSlot < inv.method_5439()
                && inv.method_5438(preferredSlot).method_7960()) {
            inv.method_5447(preferredSlot, stack.method_7972());
            return air();
        }
        return insert(p, stack);
    }

    /** Adds an item to the player's inventory. Returns true if everything fit. */
    static boolean give(class_1657 p, class_1799 stack) { return insert(p, stack).method_7960(); }

    /**
     * How many items of this stack would fit into slots 0..35 (merging and empty slots), WITHOUT changing anything.
     * Uses the same rules as insert(), so insert(p, copy(stack, fitCount)) always succeeds completely.
     */
    static int fitCount(class_1657 p, class_1799 stack) {
        class_1661 inv = p.method_31548();
        int slots = Math.min(36, inv.method_5439());
        int want = stack.method_7947();
        int room = 0;
        for (int i = 0; i < slots && room < want; i++) {
            class_1799 cur = inv.method_5438(i);
            if (cur.method_7960()) room += stack.method_7914();
            else if (same(cur, stack)) room += Math.max(0, cur.method_7914() - cur.method_7947());
        }
        return Math.min(room, want);
    }

    static boolean canFit(class_1657 p, class_1799 stack) { return fitCount(p, stack) >= stack.method_7947(); }

    static void sync(class_3222 p) {
        p.field_7498.method_7623();
        p.field_7512.method_7623();
    }

    // ---------- JSON <-> ItemStack ----------
    private static Method opsMethod;
    private static boolean warnedDecode;

    @SuppressWarnings("unchecked")
    static synchronized DynamicOps<JsonElement> ops(MinecraftServer s) throws Exception {
        Object reg = s.method_30611();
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

    static JsonElement encode(MinecraftServer s, class_1799 st) {
        try {
            return class_1799.field_24671.encodeStart(ops(s), st).result().orElse(null);
        } catch (Exception e) {
            LOG.error("Could not encode item", e);
            return null;
        }
    }

    static class_1799 decode(MinecraftServer s, JsonElement j) {
        try {
            return class_1799.field_24671.parse(ops(s), j).result().orElse(null);
        } catch (Exception e) {
            LOG.error("Could not decode item", e);
            return null;
        }
    }

    /** Like decode, but a failure is not an error (used for GUI tiles that have a fallback). */
    static class_1799 decodeQuiet(MinecraftServer s, JsonElement j) {
        try {
            class_1799 r = class_1799.field_24671.parse(ops(s), j).result().orElse(null);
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
    static boolean open(class_3222 p, class_3908 factory) {
        try {
            boolean opened = p.method_17355(factory).isPresent();
            if (opened) Sfx.play(p, "gui.open");
            return opened;
        } catch (Exception e) {
            LOG.error("Could not open menu", e);
            return false;
        }
    }

    static void close(class_3222 p) {
        try {
            p.method_7346();
        } catch (Exception e) {
            LOG.warn("Could not close menu: {}", e.toString());
        }
    }

    /** Runs a task on the server thread (safe to call from other threads). */
    static void runOnServer(MinecraftServer sv, Runnable r) { ((Executor) sv).execute(r); }

    /**
     * Throws IllegalStateException if called from a background thread (once the server thread is known).
     * TODO verify against intermediary.jar: the vanilla equivalent is the thread-executor's "isOnThread()" (class_1255 / class_4093
     * is not in reference_classes.txt, so the thread is remembered by Scheduler instead of calling it).
     */
    static void assertServerThread() { Scheduler.assertServerThread("This operation"); }

    /**
     * Runs a command inside a trusted window (so /omni works for any player).
     * console=true: full permissions (silent), executor = the player. console=false: the player's own permissions.
     */
    static boolean exec(MinecraftServer s, class_3222 p, String cmd, boolean console) {
        cmd = OmniLayout.relocate(cmd); // a command with an old /omni path (omni smp ...) still runs: it is moved to the new one (omni tools smp ...)
        try {
            class_2168 src = console ? s.method_3739().method_9217().method_9232(p) : p.method_64396();
            // The console source sits at the world centre of the overworld, so "~ ~ ~", playsound and particle used the wrong
            // place and world. "execute as <uuid> at <uuid>" moves position, rotation and dimension to the player right now.
            final String run = console ? asAt(p, cmd) : cmd;
            Trust.run(() -> s.method_3734().method_44252(src, run));
            return true;
        } catch (Exception e) {
            LOG.warn("Command failed: {} ({})", cmd, e.toString());
            return false;
        }
    }

    /** Wraps a command so that it runs AT the player's current position, rotation and dimension. */
    static String asAt(class_3222 p, String cmd) {
        String id = uuid(p).toString();
        return "execute as " + id + " at " + id + " run " + cmd;
    }

    /** Silent console command without an executor (used by arenas and scoreboards). */
    static boolean consoleExec(MinecraftServer s, String cmd) {
        final String run = OmniLayout.relocate(cmd); // see exec
        try {
            class_2168 src = s.method_3739().method_9217();
            Trust.run(() -> s.method_3734().method_44252(src, run));
            return true;
        } catch (Exception e) {
            LOG.warn("Command failed: {} ({})", cmd, e.toString());
            return false;
        }
    }

    static void gamemode(MinecraftServer s, class_3222 p, String mode) { consoleExec(s, "gamemode " + mode + " " + nameOf(p)); }

    static String worldIdOf(class_1937 w) { return w.method_27983().method_29177().toString(); }

    /** "minecraft:oak_stairs[facing=north]" for the block at x,y,z, or null if it cannot be read. */
    static String stateAt(class_3218 w, int x, int y, int z) { return SnapCodec.stateOf(w.method_8320(new class_2338(x, y, z)).toString()); }

    /** Item id like "minecraft:golden_shovel" (via the item's JSON form), or "" if unknown. */
    static String itemId(MinecraftServer s, class_1799 st) {
        if (empty(st)) return "";
        JsonElement j = encode(s, st);
        return j != null && j.isJsonObject() && j.getAsJsonObject().has("id") ? j.getAsJsonObject().get("id").getAsString() : "";
    }

    /** Plays a sound to one player (through a silent console command). */
    static void sound(MinecraftServer s, class_3222 p, String soundId) {
        exec(s, p, "playsound " + soundId + " master " + nameOf(p) + " ~ ~ ~", true);
    }

    /** Sends the updated command list (tab-complete) to every online player. */
    static void refreshCommandTrees(MinecraftServer s) {
        try {
            for (class_3222 p : s.method_3760().method_14571()) s.method_3734().method_9241(p);
        } catch (Exception e) {
            LOG.warn("Could not refresh the command list: {}", e.toString());
        }
    }

    // ---------- players / worlds / teleport ----------
    static final class Loc {
        final class_3218 world;
        final double x, y, z;
        final float yaw, pitch;

        Loc(class_3218 world, double x, double y, double z, float yaw, float pitch) {
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
            this.pitch = pitch;
        }
    }

    static Loc loc(class_3222 p) {
        return new Loc(p.method_51469(), p.method_23317(), p.method_23318(), p.method_23321(), p.method_36454(), p.method_36455());
    }

    static boolean tp(class_3222 p, Loc l) { return tp(p, l.world, l.x, l.y, l.z, l.yaw, l.pitch); }

    static boolean tp(class_3222 p, class_3218 w, double x, double y, double z, float yaw, float pitch) {
        try {
            AcMc.noteForced(p.method_5667(), System.currentTimeMillis()); // AntiCheat: a teleport by OmniTools is not suspicious movement
            return p.method_48105(w, x, y, z, Set.of(), yaw, pitch, true);
        } catch (Exception e) {
            LOG.error("Teleport failed", e);
            return false;
        }
    }

    static UUID uuid(class_3222 p) { return p.method_5667(); }

    static boolean dead(class_3222 p) { return p.method_29504(); }

    static float health(class_3222 p) { return p.method_6032(); }

    static void healFull(class_3222 p) { p.method_6033(p.method_6063()); }

    static List<class_3222> online(MinecraftServer s) { return new ArrayList<>(s.method_3760().method_14571()); }

    static class_3222 playerByUuid(MinecraftServer s, UUID id) {
        for (class_3222 p : s.method_3760().method_14571()) {
            if (p.method_5667().equals(id)) return p;
        }
        return null;
    }

    static class_3222 playerByName(MinecraftServer s, String name) {
        for (class_3222 p : s.method_3760().method_14571()) {
            if (nameOf(p).equalsIgnoreCase(name)) return p;
        }
        return null;
    }

    static String worldId(class_3218 w) { return w.method_27983().method_29177().toString(); }

    static class_3218 worldByName(MinecraftServer s, String name) {
        Scheduler.assertServerThread("Mc.worldByName");
        String n = name.toLowerCase(java.util.Locale.ROOT);
        if (n.equals("nether")) n = "the_nether";
        if (n.equals("end")) n = "the_end";
        for (class_3218 w : s.method_3738()) {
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
    static double[] safeSpot(class_3218 w, int x, int z) {
        Scheduler.assertServerThread("Mc.safeSpot");
        String id = worldId(w);
        int top = 319, bottom = -63;
        if (id.contains("nether")) { top = 120; bottom = 33; }
        else if (id.contains("the_end")) { top = 100; bottom = 1; }
        for (int y = top; y > bottom; y--) {
            String s = w.method_8320(new class_2338(x, y, z)).toString();
            if (isAir(s)) continue;
            String up1 = w.method_8320(new class_2338(x, y + 1, z)).toString();
            String up2 = w.method_8320(new class_2338(x, y + 2, z)).toString();
            if (!isAir(up1) || !isAir(up2)) continue;
            if (unsafe(s)) return null;
            return new double[] { x + 0.5, y + 1.0, z + 0.5 };
        }
        return null;
    }
}
