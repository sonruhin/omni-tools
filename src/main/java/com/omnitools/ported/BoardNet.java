package com.omnitools.ported;

import net.minecraft.UNMAPPED_class_266;
import net.minecraft.UNMAPPED_class_269;
import net.minecraft.UNMAPPED_class_274;
import net.minecraft.network.protocol.Packet;
import net.minecraft.UNMAPPED_class_2736;
import net.minecraft.UNMAPPED_class_2751;
import net.minecraft.UNMAPPED_class_2757;
import net.minecraft.UNMAPPED_class_2772;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.UNMAPPED_class_8646;
import net.minecraft.UNMAPPED_class_9006;
import net.minecraft.UNMAPPED_class_9020;
import net.minecraft.UNMAPPED_class_9022;
import net.minecraft.network.chat.Component;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Optional;

/**
 * Per-player scoreboards and tab lists: packets are sent to ONE player only, so every player can see a different board.
 * The classes are verified in the 1.21.11 dump (class_2751 objective, class_2736 display slot, class_2757 score,
 * class_9006 score reset, class_2772 tab header/footer, class_266/class_269 objective and scoreboard). The packet
 * CONSTRUCTORS and the send method are found by reflection from their parameter types, so a different signature does not
 * crash the server: /omni tools board status then says what is missing and the per-player boards stay off.
 * TODO verify the constructor signatures with dump_extra (class_2751 class_2736 class_2757 class_9006 class_2772 class_8609).
 */
final class BoardNet {
    private static boolean tried, ok, tabOk;
    private static String status = "not initialised";
    private static Object scoreboard, criterion, renderType, sidebar, blank;
    private static Constructor<?> cObjPkt, cDisplay, cScore, cReset, cTab;
    private static Method sendM;

    private BoardNet() {}

    static String status() {
        init();
        return status;
    }

    static boolean tabReady() { return init() && tabOk; }

    private static Constructor<?> ctor(Class<?> c, Class<?>... types) {
        try {
            Constructor<?> k = c.getDeclaredConstructor(types);
            k.setAccessible(true);
            return k;
        } catch (Throwable t) {
            return null;
        }
    }

    private static Method findSend() {
        for (Class<?> k = ServerGamePacketListenerImpl.class; k != null && k != Object.class; k = k.getSuperclass()) {
            for (Method m : k.getDeclaredMethods()) {
                if (!Modifier.isStatic(m.getModifiers()) && m.getParameterCount() == 1 && m.getParameterTypes()[0] == Packet.class && m.getReturnType() == void.class) {
                    m.setAccessible(true);
                    return m;
                }
            }
        }
        return null;
    }

    static synchronized boolean init() {
        if (tried) return ok;
        tried = true;
        StringBuilder miss = new StringBuilder();
        try {
            scoreboard = new class_269();
            Optional<class_274> crit = class_274.method_1224("dummy");
            if (crit.isEmpty()) miss.append("criterion ");
            else {
                criterion = crit.get();
                renderType = crit.get().method_1227();
            }
            for (class_8646 s : class_8646.values()) if ("sidebar".equals(s.method_15434())) sidebar = s;
            if (sidebar == null) miss.append("sidebar-slot ");
            blank = class_9020.field_47557;
            cObjPkt = ctor(class_2751.class, class_266.class, int.class);
            cDisplay = ctor(class_2736.class, class_8646.class, class_266.class);
            cScore = ctor(class_2757.class, String.class, String.class, int.class, Optional.class, Optional.class);
            cReset = ctor(class_9006.class, String.class, String.class);
            cTab = ctor(class_2772.class, Component.class, Component.class);
            sendM = findSend();
            if (cObjPkt == null) miss.append("objective-packet ");
            if (cDisplay == null) miss.append("display-packet ");
            if (cScore == null) miss.append("score-packet ");
            if (cReset == null) miss.append("reset-packet ");
            if (sendM == null) miss.append("send-method ");
            tabOk = cTab != null && sendM != null;
        } catch (Throwable t) {
            miss.append("error:").append(t.getClass().getSimpleName());
        }
        ok = miss.length() == 0;
        status = ok ? "ready (tab list " + (tabOk ? "ready" : "missing") + ")" : "unavailable, missing: " + miss.toString().trim();
        if (!ok) Mc.LOG.warn("[OmniTools] per-player scoreboard is off: {}", status);
        return ok;
    }

    static class_266 newObjective(String name, String title, boolean numbers) {
        return new class_266((class_269) scoreboard, name, (class_274) criterion, Mc.text(title), (class_274.class_275) renderType, false,
                numbers ? null : (class_9022) blank);
    }

    static void setTitle(class_266 o, String title) { o.method_1121(Mc.text(title)); }

    static void send(ServerPlayer p, Object packet) {
        try {
            sendM.invoke(p.field_13987, packet);
        } catch (Throwable t) {
            Mc.LOG.warn("[OmniTools] could not send a board packet: {}", t.toString());
        }
    }

    /** mode 0 = create, 1 = remove, 2 = update title. */
    static void sendObjective(ServerPlayer p, class_266 o, int mode) {
        try {
            send(p, cObjPkt.newInstance(o, mode));
        } catch (Throwable t) {
            Mc.LOG.warn("[OmniTools] objective packet failed: {}", t.toString());
        }
    }

    static void sendDisplay(ServerPlayer p, class_266 o) {
        try {
            send(p, cDisplay.newInstance(sidebar, o));
        } catch (Throwable t) {
            Mc.LOG.warn("[OmniTools] display packet failed: {}", t.toString());
        }
    }

    static void sendScore(ServerPlayer p, String holder, String objective, int score, String text, boolean numbers) {
        try {
            send(p, cScore.newInstance(holder, objective, score, Optional.of(Mc.text(text)), numbers ? Optional.empty() : Optional.of(blank)));
        } catch (Throwable t) {
            Mc.LOG.warn("[OmniTools] score packet failed: {}", t.toString());
        }
    }

    static void sendReset(ServerPlayer p, String holder, String objective) {
        try {
            send(p, cReset.newInstance(holder, objective));
        } catch (Throwable t) {
            Mc.LOG.warn("[OmniTools] reset packet failed: {}", t.toString());
        }
    }

    static void sendTab(ServerPlayer p, String header, String footer) {
        if (!tabOk) return;
        try {
            send(p, cTab.newInstance(Mc.text(header), Mc.text(footer)));
        } catch (Throwable t) {
            Mc.LOG.warn("[OmniTools] tab packet failed: {}", t.toString());
        }
    }
}
