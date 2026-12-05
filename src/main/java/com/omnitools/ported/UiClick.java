package com.omnitools.ported;

import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.MinecraftServer;

import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.util.Optional;

/**
 * Receives the custom click actions nullToEmpty the dialog buttons (see Dlg). Called by the packet mixin (mixin.ServerClickMixin) for the vanilla
 * packet CustomClickActionC2SPacket (record: id, payload) at the very start nullToEmpty its handler, which runs on the network thread.
 * Only the id omnitools:ui is taken (and cancelled for vanilla); every other id goes on to vanilla untouched.
 * The record components are read by position/type, so no accessor name is needed (component 0 = id, component 1 = optional payload tag).
 * This class is public because the mixin class lives in another package. Never reference the mixin class from other code.
 */
public final class UiClick {
    private static boolean warned;

    private UiClick() {}

    /** True if the packet was ours (the vanilla handler must not run for it). */
    public static boolean handle(Object listener, Object packet) {
        try {
            if (Dlg.LEGACY || packet == null) return false;
            RecordComponent[] rc = packet.getClass().getRecordComponents();
            if (rc == null || rc.length < 2) return false;
            Object id = read(rc[0], packet);
            if (id == null || !Dlg.UI_ID.equals(id.toString())) return false;
            Object payload = read(rc[1], packet);
            final String snbt = payload instanceof Optional<?> o ? o.map(Object::toString).orElse("") : String.valueOf(payload);
            if (!(listener instanceof ServerGamePacketListenerImpl h)) return true; // ours, but not from a playing connection: ignore
            final ServerPlayer p = h.player;
            final MinecraftServer sv = Ticker.server();
            if (p == null || sv == null) return true;
            Mc.runOnServer(sv, () -> Dlg.onCustom(sv, p, snbt)); // back to the server thread
            return true;
        } catch (Throwable t) {
            if (!warned) {
                warned = true;
                Mc.LOG.warn("[OmniTools] a dialog button click could not be read:", t);
            }
            return false;
        }
    }

    private static Object read(RecordComponent c, Object rec) throws ReflectiveOperationException {
        Method m = c.getAccessor();
        m.setAccessible(true);
        return m.invoke(rec);
    }
}
