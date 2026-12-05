package com.omnitools.ported;

import net.minecraft.UNMAPPED_class_155;
import net.minecraft.network.Connection;
import net.minecraft.UNMAPPED_class_2889;
import net.minecraft.server.level.ServerPlayer;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Minecraft side of the protocol check. The handshake has no player yet, so the version is kept per connection object until the player exists.
 * Names (taken from the earlier real dump recorded in ANTICHEAT_DEVELOPMENT_PROGRESS section 19; NOT verified in the game): class_3246 (ServerHandshakeNetworkHandler).method_56048
 * login(HandshakeC2SPacket class_2889, boolean), class_2889.comp_1563 protocolVersion, class_155.method_31372() static getProtocolVersion,
 * class_8609.field_45013 = the connection of a play handler (Connection), ServerPlayer.field_13987 = its network handler.
 * The connection of the handshake handler is found by field TYPE (Connection), not by name. Everything fails silently.
 */
public final class AcProtocolHook {
    private AcProtocolHook() {}

    private static final Map<Object, Integer> BY_CONNECTION = Collections.synchronizedMap(new WeakHashMap<>());
    public static volatile long handshakes;

    /** The mixin hook: a handshake packet arrives (network thread). */
    public static void handshake(Object handler, Object packet) {
        try {
            if (!(packet instanceof class_2889 pk) || handler == null) return;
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
                    return f.get(handler);
                }
            }
        }
        return null;
    }

    /** Called once per player after joining. null = nothing to report. */
    static AcFinding onJoin(ServerPlayer p) {
        try {
            if (!AcCfg.checkBool("protocol", "enabled")) return null;
            Object play = p.field_13987;
            if (play == null) return null;
            Object conn = null;
            for (Class<?> k = play.getClass(); k != null && conn == null; k = k.getSuperclass()) {
                try {
                    Field f = k.getDeclaredField("field_45013");
                    f.setAccessible(true);
                    conn = f.get(play);
                } catch (NoSuchFieldException e) {
                    // try the parent class
                }
            }
            if (conn == null) return null;
            Integer v = BY_CONNECTION.remove(conn);
            return v == null ? null : AcProtocol.judge(v, class_155.method_31372());
        } catch (Throwable t) {
            return null;
        }
    }
}
