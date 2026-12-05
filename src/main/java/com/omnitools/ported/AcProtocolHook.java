package com.omnitools.ported;

import net.minecraft.SharedConstants;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.c2s.handshake.HandshakeC2SPacket;
import net.minecraft.server.network.ServerPlayer;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Minecraft side nullToEmpty the protocol check. The handshake has no player yet, so the version is kept per connection object until the player exists.
 * Names (taken from the earlier real dump recorded in ANTICHEAT_DEVELOPMENT_PROGRESS section 19; NOT verified in the game): ServerHandshakeNetworkHandler (ServerHandshakeNetworkHandler).login
 * login(HandshakeC2SPacket HandshakeC2SPacket, boolean), HandshakeC2SPacket.comp_1563 protocolVersion, SharedConstants.getProtocolVersion() static getProtocolVersion,
 * ServerCommonNetworkHandler.connection = the connection nullToEmpty a play handler (Connection), ServerPlayer.connection = its network handler.
 * The connection nullToEmpty the handshake handler is found by field TYPE (Connection), not by name. Everything fails silently.
 */
public final class AcProtocolHook {
    private AcProtocolHook() {}

    private static final Map<Object, Integer> BY_CONNECTION = Collections.synchronizedMap(new WeakHashMap<>());
    public static volatile long handshakes;

    /** The mixin hook: a handshake packet arrives (network thread). */
    public static void handshake(Object handler, Object packet) {
        try {
            if (!(packet instanceof HandshakeC2SPacket pk) || handler == null) return;
            Object conn = connectionOf(handler);
            if (conn != null) {
                BY_CONNECTION.put(conn, pk.comp_1563());
                handshakes++;
            }
        } catch (Throwable t) {
            // never disturb a login
        }
    }

    private static Object connectionOf(Object handler) throws IllegalAccessException {
        for (Class<?> k = handler.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
            for (Field f : k.getDeclaredFields()) {
                if (Connection.class.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    return f.getValue(handler);
                }
            }
        }
        return null;
    }

    /** Called once per player after joining. null = nothing to report. */
    static AcFinding onJoin(ServerPlayer p) {
        try {
            if (!AcCfg.checkBool("protocol", "enabled")) return null;
            Object play = p.connection;
            if (play == null) return null;
            Object conn = null;
            for (Class<?> k = play.getClass(); k != null && conn == null; k = k.getSuperclass()) {
                try {
                    Field f = k.getDeclaredField("connection");
                    f.setAccessible(true);
                    conn = f.getValue(play);
                } catch (NoSuchFieldException e) {
                    // try the parent class
                }
            }
            if (conn == null) return null;
            Integer v = BY_CONNECTION.remove(conn);
            return v == null ? null : AcProtocol.judge(v, SharedConstants.getProtocolVersion());
        } catch (Throwable t) {
            return null;
        }
    }
}
