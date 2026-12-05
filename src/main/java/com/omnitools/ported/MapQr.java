package com.omnitools.ported;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.UNMAPPED_class_22;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.UNMAPPED_class_9209;
import net.minecraft.server.MinecraftServer;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Draws a QR code on a normal filled map (vanilla clients need no mod). The map state is created on the server
 * and sent by the game itself as soon as the item is in the player's inventory.
 * Map ids from BASE_ID upwards belong to this class (so old QR maps can be found and removed again).
 * Names (checked in the dump): class_22.method_32362 = create unfilled map state, class_22.field_122 = colors (128x128 bytes),
 * ServerLevel.method_17890(MapId, state) = store the state, class_9209 = MapId(int).
 */
final class MapQr {
    static final int BASE_ID = 1_900_000_000;
    private static final AtomicInteger NEXT = new AtomicInteger(BASE_ID + (int) (System.nanoTime() & 0x3FFFFFF));
    private static final byte WHITE = 8 * 4 + 2;  // MapColor.SNOW, full brightness = 255,255,255
    private static final byte BLACK = 29 * 4 + 3; // MapColor.COLOR_BLACK, darkest

    private MapQr() {}

    /** Pixels (128*128 map colors) of a QR code for text. Scale is as large as fits. Returns null if it cannot fit at all. */
    static byte[] pixels(String text) {
        Qr q = Qr.encode(text, 0); // L: the smallest code, the most pixels per module
        int quiet = 4;
        int scale = 128 / (q.size + 2 * quiet);
        if (scale < 1) {
            quiet = 2; // last resort for huge codes
            scale = 128 / (q.size + 2 * quiet);
            if (scale < 1) return null;
        }
        byte[] px = new byte[128 * 128];
        java.util.Arrays.fill(px, WHITE);
        int total = (q.size + 2 * quiet) * scale;
        int off = (128 - total) / 2 + quiet * scale;
        for (int y = 0; y < q.size; y++) {
            for (int x = 0; x < q.size; x++) {
                if (!q.dark[y][x]) continue;
                for (int dy = 0; dy < scale; dy++) {
                    for (int dx = 0; dx < scale; dx++) px[(off + y * scale + dy) * 128 + off + x * scale + dx] = BLACK;
                }
            }
        }
        return px;
    }

    /** Pixels per QR module that the text would get (1 is hard to scan, 2 is fine, 3+ is easy). */
    static int scaleOf(String text) {
        Qr q = Qr.encode(text, 0);
        return 128 / (q.size + 8);
    }

    /**
     * Makes a QR map that is NOT an item: the state is stored, the player's client gets the map data by packet and the dialog shows the map as an
     * item body. Returns the map id or -1.
     */
    static int forDialog(MinecraftServer sv, ServerPlayer p, String text) {
        try {
            byte[] px = pixels(text);
            if (px == null) return -1;
            ServerLevel w = p.method_51469();
            class_22 st = class_22.method_32362((byte) 0, true, w.method_27983());
            if (st.field_122 == null || st.field_122.length != px.length) return -1;
            System.arraycopy(px, 0, st.field_122, 0, px.length);
            int id = NEXT.incrementAndGet();
            if (id > 2_100_000_000) NEXT.set(BASE_ID);
            class_9209 mid = new class_9209(id);
            w.method_17890(mid, st);
            st.method_101(p); // the game now treats this player as a holder of the map
            net.minecraft.network.protocol.Packet<?> pkt = st.method_100(mid, p);
            if (pkt == null) return -1;
            p.field_13987.method_14364(pkt);
            return id;
        } catch (Throwable t) {
            Mc.LOG.error("[OmniTools] QR map for the dialog could not be made", t);
            return -1;
        }
    }

    /** Builds the map item for a player. Returns null if anything fails (the caller shows the link as text instead). */
    static ItemStack make(MinecraftServer sv, ServerPlayer p, String text, String name, java.util.List<JsonObject> lore) {
        try {
            byte[] px = pixels(text);
            if (px == null) return null;
            ServerLevel w = p.method_51469();
            class_22 st = class_22.method_32362((byte) 0, true, w.method_27983()); // scale 0, locked: the game never repaints it
            byte[] col = st.field_122;
            if (col == null || col.length != px.length) return null;
            System.arraycopy(px, 0, col, 0, px.length);
            int id = NEXT.incrementAndGet();
            if (id > 2_100_000_000) NEXT.set(BASE_ID);
            w.method_17890(new class_9209(id), st);

            JsonObject o = new JsonObject();
            o.addProperty("id", "minecraft:filled_map");
            JsonObject comps = new JsonObject();
            comps.addProperty("minecraft:map_id", id);
            comps.add("minecraft:custom_name", Ui.line(name, "gold"));
            if (lore != null && !lore.isEmpty()) {
                com.google.gson.JsonArray arr = new com.google.gson.JsonArray();
                for (JsonObject l : lore) arr.add(l);
                comps.add("minecraft:lore", arr);
            }
            JsonObject cd = new JsonObject();
            cd.addProperty("omni_qr", 1);
            comps.add("minecraft:custom_data", cd);
            o.add("components", comps);
            ItemStack stack = Mc.decode(sv, o);
            return Mc.empty(stack) ? null : stack;
        } catch (Throwable t) {
            Mc.LOG.error("[OmniTools] QR map could not be made", t);
            return null;
        }
    }

    /** Removes every QR map from the player's inventory (armor and offhand included). Returns how many. */
    static int removeAll(MinecraftServer sv, ServerPlayer p) {
        int n = 0;
        Inventory inv = p.method_31548();
        for (int i = 0; i < inv.method_5439(); i++) {
            ItemStack st = inv.method_5438(i);
            if (Mc.empty(st)) continue;
            if (!"minecraft:filled_map".equals(Mc.itemId(sv, st))) continue;
            JsonElement j = Mc.encode(sv, st);
            if (j == null || !j.isJsonObject()) continue;
            JsonObject c = j.getAsJsonObject().has("components") && j.getAsJsonObject().get("components").isJsonObject()
                    ? j.getAsJsonObject().getAsJsonObject("components") : null;
            if (c == null || !c.has("minecraft:map_id")) continue;
            try {
                if (c.get("minecraft:map_id").getAsInt() >= BASE_ID) {
                    inv.method_5447(i, Mc.air());
                    n++;
                }
            } catch (RuntimeException ignored) {
                // not a number: not ours
            }
        }
        if (n > 0) Mc.sync(p);
        return n;
    }
}
