package com.omnitools.net;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

/**
 * Optional client companion handshake. Nothing is required for players: the channel simply makes
 * {@link #hasClientMod} true for players running OmniToolsClient.
 */
public final class Net {
    public record ClientHello(int version) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<ClientHello> TYPE =
                new CustomPacketPayload.Type<>(net.minecraft.resources.Identifier.fromNamespaceAndPath("omnitools", "hello"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ClientHello> CODEC = CustomPacketPayload.codec(
                (ClientHello value, RegistryFriendlyByteBuf buf) -> buf.writeVarInt(value.version()),
                (RegistryFriendlyByteBuf buf) -> new ClientHello(buf.readVarInt()));

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private Net() {}

    public static void init() {
        PayloadTypeRegistry.playC2S().register(ClientHello.TYPE, ClientHello.CODEC);
    }

    public static boolean hasClientMod(ServerPlayer player) {
        try {
            return ServerPlayNetworking.canSend(player, ClientHello.TYPE);
        } catch (Throwable t) {
            return false;
        }
    }
}
