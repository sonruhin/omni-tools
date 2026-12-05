package com.omnitools.ported;

import net.minecraft.scoreboard.Objective;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.ObjectiveCriteria;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.s2c.play.ScoreboardDisplayS2CPacket;
import net.minecraft.network.protocol.s2c.play.ScoreboardObjectiveUpdateS2CPacket;
import net.minecraft.network.protocol.s2c.play.ScoreboardScoreUpdateS2CPacket;
import net.minecraft.network.protocol.s2c.play.PlayerListHeaderS2CPacket;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.scoreboard.DisplaySlot;
import net.minecraft.network.protocol.s2c.play.ScoreboardScoreResetS2CPacket;
import net.minecraft.scoreboard.number.BlankNumberFormat;
import net.minecraft.scoreboard.number.NumberFormat;
import net.minecraft.network.chat.Component;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Optional;

/**
 * Per-player scoreboards and tab lists: packets are sent to ONE player only, so every player can see a different board.
 * The classes are verified in the 1.21.11 dump (ScoreboardObjectiveUpdateS2CPacket objective, ScoreboardDisplayS2CPacket display slot, ScoreboardScoreUpdateS2CPacket score,
 * ScoreboardScoreResetS2CPacket score reset, PlayerListHeaderS2CPacket tab header/footer, Objective/Scoreboard objective and scoreboard). The packet
 * CONSTRUCTORS and the send method are found by reflection from their parameter types, so a different signature does not
 * crash the server: /omni tools board status then says what is missing and the per-player boards stay off.
 * TODO verify the constructor signatures with dump_extra (ScoreboardObjectiveUpdateS2CPacket ScoreboardDisplayS2CPacket ScoreboardScoreUpdateS2CPacket ScoreboardScoreResetS2CPacket PlayerListHeaderS2CPacket ServerCommonNetworkHandler).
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
            scoreboard = new Scoreboard();
            Optional<ObjectiveCriteria> crit = ObjectiveCriteria.getOrCreateStatCriterion("dummy");
            if (crit.isEmpty()) miss.append("criterion ");
            else {
                criterion = crit.getValue();
                renderType = crit.getValue().getDefaultRenderType();
            }
            for (DisplaySlot s : DisplaySlot.values()) if ("sidebar".equals(s.getString())) sidebar = s;
            if (sidebar == null) miss.append("sidebar-slot ");
            blank = BlankNumberFormat.INSTANCE;
            cObjPkt = ctor(ScoreboardObjectiveUpdateS2CPacket.class, Objective.class, int.class);
            cDisplay = ctor(ScoreboardDisplayS2CPacket.class, DisplaySlot.class, Objective.class);
            cScore = ctor(ScoreboardScoreUpdateS2CPacket.class, String.class, String.class, int.class, Optional.class, Optional.class);
            cReset = ctor(ScoreboardScoreResetS2CPacket.class, String.class, String.class);
            cTab = ctor(PlayerListHeaderS2CPacket.class, Component.class, Component.class);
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

    static Objective newObjective(String name, String title, boolean numbers) {
        return new Objective((Scoreboard) scoreboard, name, (ObjectiveCriteria) criterion, Mc.text(title), (ObjectiveCriteria.class_275) renderType, false,
                numbers ? null : (NumberFormat) blank);
    }

    static void setTitle(Objective o, String title) { o.setDisplayName(Mc.text(title)); }

    static void send(ServerPlayer p, Object packet) {
        try {
            sendM.invoke(p.connection, packet);
        } catch (Throwable t) {
            Mc.LOG.warn("[OmniTools] could not send a board packet: {}", t.toString());
        }
    }

    /** mode 0 = create, 1 = remove, 2 = update title. */
    static void sendObjective(ServerPlayer p, Objective o, int mode) {
        try {
            send(p, cObjPkt.newInstance(o, mode));
        } catch (Throwable t) {
            Mc.LOG.warn("[OmniTools] objective packet failed: {}", t.toString());
        }
    }

    static void sendDisplay(ServerPlayer p, Objective o) {
        try {
            send(p, cDisplay.newInstance(sidebar, o));
        } catch (Throwable t) {
            Mc.LOG.warn("[OmniTools] display packet failed: {}", t.toString());
        }
    }

    static void sendScore(ServerPlayer p, String holder, String objective, int score, String text, boolean numbers) {
        try {
            send(p, cScore.newInstance(holder, objective, score, Optional.nullToEmpty(Mc.text(text)), numbers ? Optional.empty() : Optional.nullToEmpty(blank)));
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
