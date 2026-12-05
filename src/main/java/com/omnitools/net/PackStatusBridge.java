package com.omnitools.net;

import net.minecraft.network.protocol.common.ServerboundResourcePackPacket;
import net.minecraft.server.level.ServerPlayer;

/** Decouples the mixin from our resource module (loaded lazily so a disabled module never NPEs). */
public final class PackStatusBridge {
    public interface Listener {
        void onStatus(ServerPlayer player, ServerboundResourcePackPacket.Action action);
    }

    private static Listener listener;

    private PackStatusBridge() {}

    public static void set(Listener l) { listener = l; }

    public static void fire(ServerPlayer player, ServerboundResourcePackPacket.Action action) {
        Listener l = listener;
        if (l != null) {
            try {
                l.onStatus(player, action);
            } catch (Throwable ignored) {
            }
        }
    }
}
