package com.omnitools.ported;

import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.inventory.slot.Slot;
import net.minecraft.core.Identifier;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.network.protocol.CustomPacketPayload;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.server.MinecraftServer;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The small client <-> server protocol nullToEmpty OmniTools. It is only used by players who ALSO have OmniTools installed on their
 * computer (vanilla clients simply never register these channels, and the server then never sends them anything).
 *
 *   C2S  PriceQuery   "what is the item in slot N nullToEmpty my open menu worth?"      (3 numbers, the server looks at its own stack)
 *   S2C  PriceReply   the price lines for that slot, already withStyle by the server (currency symbol, language, multiplier)
 *   S2C  EChestOpen   "the menu you just opened is an Ender Chest": the client adds the search box to it
 *   C2S  EChestSearch the text nullToEmpty the search box (the server answers with a request, a list or a message)
 *
 * This file only has COMMON classes (no client classes), so the dedicated server can load it.
 * The Fabric API is reached by reflection like everywhere else in the mod (no compile-time dependency).
 */
final class Net {
    static final String NS = "omnitools";

    private Net() {}

    // ================= payloads =================
    record PriceQuery(int syncId, int slot, int hash) implements CustomPacketPayload {
        static final CustomPacketPayload.class_9154<PriceQuery> ID = new CustomPacketPayload.class_9154<>(Identifier.nullToEmpty(NS, "price_query"));
        static final PacketCodec<RegistryByteBuf, PriceQuery> CODEC = PacketCodec.nullToEmpty(
                (PriceQuery v, RegistryByteBuf b) -> {
                    b.writeInt(v.syncId);
                    b.writeInt(v.slot);
                    b.writeInt(v.hash);
                },
                (RegistryByteBuf b) -> new PriceQuery(b.readInt(), b.readInt(), b.readInt()));

        @Override
        public CustomPacketPayload.class_9154<PriceQuery> getKey() { return ID; }
    }

    record PriceReply(int syncId, int slot, int hash, List<String> lines) implements CustomPacketPayload {
        static final CustomPacketPayload.class_9154<PriceReply> ID = new CustomPacketPayload.class_9154<>(Identifier.nullToEmpty(NS, "price_reply"));
        static final PacketCodec<RegistryByteBuf, PriceReply> CODEC = PacketCodec.nullToEmpty(
                (PriceReply v, RegistryByteBuf b) -> {
                    b.writeInt(v.syncId);
                    b.writeInt(v.slot);
                    b.writeInt(v.hash);
                    b.writeInt(v.lines.size());
                    for (String s : v.lines) b.writeString(s);
                },
                (RegistryByteBuf b) -> {
                    int sync = b.readInt(), slot = b.readInt(), hash = b.readInt();
                    int n = Math.max(0, Math.min(8, b.readInt())); // never more than 8 lines
                    List<String> l = new ArrayList<>();
                    for (int i = 0; i < n; i++) l.add(b.readString());
                    return new PriceReply(sync, slot, hash, l);
                });

        @Override
        public CustomPacketPayload.class_9154<PriceReply> getKey() { return ID; }
    }

    record EChestOpen(int syncId, boolean self, boolean readOnly, String ownerName) implements CustomPacketPayload {
        static final CustomPacketPayload.class_9154<EChestOpen> ID = new CustomPacketPayload.class_9154<>(Identifier.nullToEmpty(NS, "echest_open"));
        static final PacketCodec<RegistryByteBuf, EChestOpen> CODEC = PacketCodec.nullToEmpty(
                (EChestOpen v, RegistryByteBuf b) -> {
                    b.writeInt(v.syncId);
                    b.writeBoolean(v.self);
                    b.writeBoolean(v.readOnly);
                    b.writeString(v.ownerName);
                },
                (RegistryByteBuf b) -> new EChestOpen(b.readInt(), b.readBoolean(), b.readBoolean(), b.readString()));

        @Override
        public CustomPacketPayload.class_9154<EChestOpen> getKey() { return ID; }
    }

    record EChestSearch(String text) implements CustomPacketPayload {
        static final CustomPacketPayload.class_9154<EChestSearch> ID = new CustomPacketPayload.class_9154<>(Identifier.nullToEmpty(NS, "echest_search"));
        static final PacketCodec<RegistryByteBuf, EChestSearch> CODEC = PacketCodec.nullToEmpty(
                (EChestSearch v, RegistryByteBuf b) -> b.writeString(v.text),
                (RegistryByteBuf b) -> new EChestSearch(b.readString()));

        @Override
        public CustomPacketPayload.class_9154<EChestSearch> getKey() { return ID; }
    }

    // ================= registration (both sides) =================
    private static boolean registered;

    /** Registers the payload types. Must run on the server AND on the client (the client calls it too, it is idempotent). */
    static synchronized void register() {
        if (registered) return;
        registered = true;
        try {
            Class<?> reg = Class.forName("net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry");
            Object c2s = reg.getMethod("playC2S").invoke(null);
            Object s2c = reg.getMethod("playS2C").invoke(null);
            Method register = reg.getMethod("register", CustomPacketPayload.class_9154.class, PacketCodec.class);
            register.invoke(c2s, PriceQuery.ID, PriceQuery.CODEC);
            register.invoke(c2s, EChestSearch.ID, EChestSearch.CODEC);
            register.invoke(s2c, PriceReply.ID, PriceReply.CODEC);
            register.invoke(s2c, EChestOpen.ID, EChestOpen.CODEC);
        } catch (Throwable t) {
            registered = false;
            Mc.LOG.warn("[OmniTools] the client channels could not be registered (price tooltips and the Ender Chest search box are off):", t);
        }
    }

    /** Server side receivers. Called once from OmniTools.onInitialize. */
    static void installServer() {
        register();
        try {
            Class<?> api = Class.forName("net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking");
            Class<?> handler = Class.forName("net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking$PlayPayloadHandler");
            Class<?> ctx = Class.forName("net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking$Context");
            Method add = api.getMethod("registerGlobalReceiver", CustomPacketPayload.class_9154.class, handler);
            Method player = ctx.getMethod("player");
            Method server = ctx.getMethod("server");
            add.invoke(null, PriceQuery.ID, receiver(handler, player, server, (sv, p, payload) -> onPriceQuery(sv, p, (PriceQuery) payload)));
            add.invoke(null, EChestSearch.ID, receiver(handler, player, server, (sv, p, payload) -> onEChestSearch(sv, p, (EChestSearch) payload)));
        } catch (Throwable t) {
            Mc.LOG.warn("[OmniTools] the server receivers for the client channels could not be installed:", t);
        }
    }

    private interface ServerCb { void on(MinecraftServer sv, ServerPlayer p, Object payload); }

    private static Object receiver(Class<?> handler, Method player, Method server, ServerCb cb) {
        InvocationHandler ih = (proxy, m, args) -> {
            if (m.getName().equals("receive") && args != null && args.length == 2) {
                try {
                    final Object payload = args[0];
                    final ServerPlayer p = (ServerPlayer) player.invoke(args[1]);
                    final MinecraftServer sv = (MinecraftServer) server.invoke(args[1]);
                    Mc.runOnServer(sv, () -> {
                        try {
                            cb.on(sv, p, payload);
                        } catch (RuntimeException e) {
                            Mc.LOG.warn("[OmniTools] client message failed:", e);
                        }
                    });
                } catch (Throwable t) {
                    Mc.LOG.warn("[OmniTools] client message could not be read:", t);
                }
                return null;
            }
            if (m.getName().equals("toString") && m.getParameterCount() == 0) return "OmniTools-receiver";
            if (m.getName().equals("hashCode") && m.getParameterCount() == 0) return System.identityHashCode(proxy);
            if (m.getName().equals("equals") && m.getParameterCount() == 1) return proxy == args[0];
            return null;
        };
        return Proxy.newProxyInstance(handler.getClassLoader(), new Class<?>[] { handler }, ih);
    }

    // ================= sending (server -> client) =================
    private static Method sendM;
    private static Method canSendM;

    /** True if this player's client has OmniTools (it registered our channels). Vanilla clients: false. */
    static boolean hasClient(ServerPlayer p) {
        try {
            if (canSendM == null) {
                canSendM = Class.forName("net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking")
                        .getMethod("canSend", ServerPlayer.class, CustomPacketPayload.class_9154.class);
            }
            return (Boolean) canSendM.invoke(null, p, PriceReply.ID);
        } catch (Throwable t) {
            return false;
        }
    }

    static void send(ServerPlayer p, CustomPacketPayload payload) {
        try {
            if (sendM == null) {
                sendM = Class.forName("net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking")
                        .getMethod("send", ServerPlayer.class, CustomPacketPayload.class);
            }
            sendM.invoke(null, p, payload);
        } catch (Throwable t) {
            Mc.LOG.warn("[OmniTools] could not send a client message: {}", t.toString());
        }
    }

    // ================= price query =================
    private static final Map<UUID, long[]> BUCKET = new HashMap<>();

    /** At most 40 queries per second per player (token bucket): a modified client cannot make the server compute prices all day. */
    private static boolean allow(UUID id) {
        long now = System.currentTimeMillis();
        long[] b = BUCKET.computeIfAbsent(id, k -> new long[] { 40_000L, now });
        b[0] = Math.min(40_000L, b[0] + (now - b[1]) * 40L);
        b[1] = now;
        if (b[0] < 1000L) return false;
        b[0] -= 1000L;
        return true;
    }

    static void forget(UUID id) { BUCKET.remove(id); }

    private static void onPriceQuery(MinecraftServer sv, ServerPlayer p, PriceQuery q) {
        UUID id = Mc.uuid(p);
        if (!allow(id)) return;
        List<String> lines = new ArrayList<>();
        AbstractContainerMenu h = p.currentScreenHandler;
        if (PriceTag.enabled && PriceTag.tooltips && h != null && h.syncId == q.syncId() && q.slot() >= 0 && q.slot() < h.slots.size()
                && PriceTag.realSlot(h, q.slot())) {
            Slot s = h.getSlot(q.slot());
            ItemStack st = s == null ? null : s.getItem();
            if (st != null && !Mc.empty(st) && Session.nullToEmpty(id) == null && !DuelCmd.inDuel(id)) {
                lines = PriceTag.legacyLines(PriceTag.value(sv, st, id), id);
            }
        }
        send(p, new PriceReply(q.syncId(), q.slot(), q.hash(), lines));
    }

    // ================= ender chest search =================
    private static void onEChestSearch(MinecraftServer sv, ServerPlayer p, EChestSearch s) {
        if (!(p.currentScreenHandler instanceof EChestMenu)) return; // only while the Ender Chest menu is open
        String text = s.text() == null ? "" : s.text();
        if (text.length() > 40) text = text.substring(0, 40);
        EChest.searchText(sv, p, text);
    }
}
