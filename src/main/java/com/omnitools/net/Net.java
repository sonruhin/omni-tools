package com.omnitools.net;

import com.omnitools.core.Msg;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;

/**
 * Networking for the real client GUI.
 *
 * <p>The server describes a panel as plain slot data (item id, name, lore, model, glint) and the
 * client companion draws it as its own screen: no chest container, no inventory slots, no vanilla
 * window at all. Clients without the companion keep the chest fallback.</p>
 */
public final class Net {

    /** One button cell as it travels over the wire. */
    public record SlotData(int index, String item, int count, String name,
                           List<String> lore, List<String> model, boolean glint) {

        public static SlotData of(int index, ItemStack stack) {
            if (stack == null || stack.isEmpty()) return null;
            String id = String.valueOf(BuiltInRegistries.ITEM.getKey(stack.getItem()));
            Component name = stack.get(DataComponents.CUSTOM_NAME);
            List<String> lore = new ArrayList<>();
            ItemLore loreComponent = stack.get(DataComponents.LORE);
            if (loreComponent != null) {
                for (Component line : loreComponent.lines()) lore.add(Msg.legacy(line));
            }
            List<String> model = List.of();
            CustomModelData cmd = stack.get(DataComponents.CUSTOM_MODEL_DATA);
            if (cmd != null && !cmd.strings().isEmpty()) {
                model = List.copyOf(cmd.strings());
            }
            boolean glint = Boolean.TRUE.equals(stack.get(DataComponents.ENCHANTMENT_GLINT_OVERRIDE));
            return new SlotData(index, id, Math.max(1, stack.getCount()),
                    name == null ? "" : Msg.legacy(name), List.copyOf(lore), model, glint);
        }

        public ItemStack toStack() {
            Identifier key = Identifier.tryParse(item);
            if (key == null) return ItemStack.EMPTY;
            ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.getValue(key), count);
            if (!name.isEmpty()) stack.set(DataComponents.CUSTOM_NAME, Msg.c(name));
            if (!lore.isEmpty()) {
                List<Component> lines = new ArrayList<>(lore.size());
                for (String line : lore) lines.add(Msg.c(line));
                stack.set(DataComponents.LORE, new ItemLore(lines));
            }
            if (!model.isEmpty()) {
                stack.set(DataComponents.CUSTOM_MODEL_DATA,
                        new CustomModelData(List.of(), List.of(), model, List.of()));
            }
            if (glint) stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
            return stack;
        }
    }

    /** Server -> client: draw this panel. */
    public record OpenPanel(String title, int rows, List<SlotData> slots) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<OpenPanel> TYPE =
                new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("omnitools", "panel_open"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenPanel> CODEC = CustomPacketPayload.codec(
                Net::writePanel, Net::readPanel);

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Server -> client: the panel is gone (back button, player left the menu). */
    public record ClosePanel() implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<ClosePanel> TYPE =
                new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("omnitools", "panel_close"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ClosePanel> CODEC = CustomPacketPayload.codec(
                (ClosePanel value, RegistryFriendlyByteBuf buf) -> {},
                (RegistryFriendlyByteBuf buf) -> new ClosePanel());

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client -> server: a cell was clicked. */
    public record PanelClick(int slot) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<PanelClick> TYPE =
                new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("omnitools", "panel_click"));
        public static final StreamCodec<RegistryFriendlyByteBuf, PanelClick> CODEC = CustomPacketPayload.codec(
                (PanelClick value, RegistryFriendlyByteBuf buf) -> buf.writeVarInt(value.slot()),
                (RegistryFriendlyByteBuf buf) -> new PanelClick(buf.readVarInt()));

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client -> server: the player closed the screen with ESC. */
    public record PanelClosed() implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<PanelClosed> TYPE =
                new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("omnitools", "panel_closed"));
        public static final StreamCodec<RegistryFriendlyByteBuf, PanelClosed> CODEC = CustomPacketPayload.codec(
                (PanelClosed value, RegistryFriendlyByteBuf buf) -> {},
                (RegistryFriendlyByteBuf buf) -> new PanelClosed());

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Legacy handshake kept so older companions still answer. */
    public record ClientHello(int version) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<ClientHello> TYPE =
                new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("omnitools", "hello"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ClientHello> CODEC = CustomPacketPayload.codec(
                (ClientHello value, RegistryFriendlyByteBuf buf) -> buf.writeVarInt(value.version()),
                (RegistryFriendlyByteBuf buf) -> new ClientHello(buf.readVarInt()));

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static volatile boolean inited;

    private Net() {}

    public static void init() {
        if (inited) return;
        inited = true;
        PayloadTypeRegistry.playC2S().register(ClientHello.TYPE, ClientHello.CODEC);
        PayloadTypeRegistry.playC2S().register(PanelClick.TYPE, PanelClick.CODEC);
        PayloadTypeRegistry.playC2S().register(PanelClosed.TYPE, PanelClosed.CODEC);
        PayloadTypeRegistry.playS2C().register(OpenPanel.TYPE, OpenPanel.CODEC);
        PayloadTypeRegistry.playS2C().register(ClosePanel.TYPE, ClosePanel.CODEC);

        ServerPlayNetworking.registerGlobalReceiver(PanelClick.TYPE, (payload, context) ->
                context.server().execute(() -> {
                    com.omnitools.core.Log.info("PanelClick from " + context.player().getName().getString() + " slot=" + payload.slot());
                    com.omnitools.ui.UiService.handleClick(context.player(), payload.slot());
                }));

        ServerPlayNetworking.registerGlobalReceiver(PanelClosed.TYPE, (payload, context) ->
                context.server().execute(() ->
                        com.omnitools.ui.UiService.handleClosed(context.player())));
    }

    /** True when the player runs the OmniTools companion and can render the real screen. */
    public static boolean hasClientMod(ServerPlayer player) {
        try {
            return ServerPlayNetworking.canSend(player, OpenPanel.TYPE);
        } catch (Throwable t) {
            return false;
        }
    }

    public static void sendPanel(ServerPlayer player, String title, int rows, List<SlotData> slots) {
        ServerPlayNetworking.send(player, new OpenPanel(title, rows, slots));
    }

    public static void sendClose(ServerPlayer player) {
        ServerPlayNetworking.send(player, new ClosePanel());
    }

    private static void writePanel(OpenPanel panel, RegistryFriendlyByteBuf buf) {
        buf.writeUtf(panel.title(), 512);
        buf.writeVarInt(panel.rows());
        buf.writeVarInt(panel.slots().size());
        for (SlotData slot : panel.slots()) {
            buf.writeVarInt(slot.index());
            buf.writeUtf(slot.item(), 256);
            buf.writeVarInt(slot.count());
            buf.writeUtf(slot.name(), 4096);
            buf.writeVarInt(slot.lore().size());
            for (String line : slot.lore()) buf.writeUtf(line, 4096);
            buf.writeVarInt(slot.model().size());
            for (String model : slot.model()) buf.writeUtf(model, 256);
            buf.writeBoolean(slot.glint());
        }
    }

    private static OpenPanel readPanel(RegistryFriendlyByteBuf buf) {
        String title = buf.readUtf(512);
        int rows = buf.readVarInt();
        int size = Math.min(buf.readVarInt(), 6 * 9);
        List<SlotData> slots = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            int index = buf.readVarInt();
            String item = buf.readUtf(256);
            int count = buf.readVarInt();
            String name = buf.readUtf(4096);
            int loreSize = Math.min(buf.readVarInt(), 64);
            List<String> lore = new ArrayList<>(loreSize);
            for (int l = 0; l < loreSize; l++) lore.add(buf.readUtf(4096));
            int modelSize = Math.min(buf.readVarInt(), 16);
            List<String> model = new ArrayList<>(modelSize);
            for (int m = 0; m < modelSize; m++) model.add(buf.readUtf(256));
            boolean glint = buf.readBoolean();
            slots.add(new SlotData(index, item, count, name, List.copyOf(lore), List.copyOf(model), glint));
        }
        return new OpenPanel(title, rows, List.copyOf(slots));
    }
}
