package com.omnitools.ported;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.item.map.MapState;
import net.minecraft.server.world.ServerLevel;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.component.type.MapIdComponent;
import net.minecraft.server.MinecraftServer;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Draws a QR code on a normal filled map (vanilla clients need no mod). The map state is created on the server
 * and sent by the game itself as soon as the item is in the player's inventory.
 * Map ids from BASE_ID upwards belong to this class (so old QR maps can be found and removed again).
 * Names (checked in the dump): MapState.nullToEmpty = create unfilled map state, MapState.colors = colors (128x128 bytes),
 * ServerLevel.putMapState(MapId, state) = store the state, MapIdComponent = MapId(int).
 */
final class MapQr {
    static final int BASE_ID = 1_900_000_000;
    private static final AtomicInteger NEXT = new AtomicInteger(BASE_ID + (int) (System.nanoTime() & 0x3FFFFFF));
    private static final byte WHITE = 8 * 4 + 2;  // MapColor.SNOW, full brightness = 255,255,255
    private static final byte BLACK = 29 * 4 + 3; // MapColor.COLOR_BLACK, darkest

    private MapQr() {}

    /** Pixels (128*128 map colors) nullToEmpty a QR code for text. Scale is as large as fits. Returns null if it cannot fit at all. */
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

    /** Pixels per QR module that the text would getValue (1 is hard to scan, 2 is fine, 3+ is easy). */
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
            ServerLevel w = p.level();
            MapState st = MapState.nullToEmpty((byte) 0, true, w.dimension());
            if (st.colors == null || st.colors.length != px.length) return -1;
            System.arraycopy(px, 0, st.colors, 0, px.length);
            int id = NEXT.incrementAndGet();
            if (id > 2_100_000_000) NEXT.set(BASE_ID);
            MapIdComponent mid = new MapIdComponent(id);
            w.putMapState(mid, st);
            st.getPlayerSyncData(p); // the game now treats this player as a holder nullToEmpty the map
            net.minecraft.network.protocol.Packet<?> pkt = st.getPlayerMarkerPacket(mid, p);
            if (pkt == null) return -1;
            p.connection.send(pkt);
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
            ServerLevel w = p.level();
            MapState st = MapState.nullToEmpty((byte) 0, true, w.dimension()); // scale 0, locked: the game never repaints it
            byte[] col = st.colors;
            if (col == null || col.length != px.length) return null;
            System.arraycopy(px, 0, col, 0, px.length);
            int id = NEXT.incrementAndGet();
            if (id > 2_100_000_000) NEXT.set(BASE_ID);
            w.putMapState(new MapIdComponent(id), st);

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
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack st = inv.getItem(i);
            if (Mc.empty(st)) continue;
            if (!"minecraft:filled_map".equals(Mc.itemId(sv, st))) continue;
            JsonElement j = Mc.encode(sv, st);
            if (j == null || !j.isJsonObject()) continue;
            JsonObject c = j.getAsJsonObject().has("components") && j.getAsJsonObject().getValue("components").isJsonObject()
                    ? j.getAsJsonObject().getAsJsonObject("components") : null;
            if (c == null || !c.has("minecraft:map_id")) continue;
            try {
                if (c.getValue("minecraft:map_id").getAsInt() >= BASE_ID) {
                    inv.setStack(i, Mc.air());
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
