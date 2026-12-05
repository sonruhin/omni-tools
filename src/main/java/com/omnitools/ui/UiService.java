package com.omnitools.ui;

import com.omnitools.audio.Acoustic;
import com.omnitools.core.Log;
import com.omnitools.core.Sched;
import com.omnitools.net.Net;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * OmniTools panels.
 *
 * <p>Every player who runs the OmniTools companion gets the real client screen: the server only
 * sends the panel description and the companion draws and handles it, so there is no chest window,
 * no inventory and no vanilla container at all. Players without the companion are told to install
 * the client mod; the chest fallback is gone on purpose.</p>
 */
public final class UiService {
    private record Session(Panel panel, long openedAt) {}

    private static final Map<UUID, Session> SESSIONS = new ConcurrentHashMap<>();

    private UiService() {}

    public static void open(ServerPlayer player, Panel panel) {
        if (player == null) return;
        if (Net.hasClientMod(player)) {
            Log.info("UiService.open -> " + panel.title() + " for " + player.getName().getString());
            openClient(player, panel);
            return;
        }
        player.sendSystemMessage(com.omnitools.core.Msg.c(
                "&c&lOmniTools client is required for this panel. Install the companion mod."));
    }

    /** Real client GUI: send the description, the companion draws and handles it. */
    private static void openClient(ServerPlayer player, Panel panel) {
        List<Net.SlotData> slots = new ArrayList<>();
        for (Map.Entry<Integer, Panel.Btn> e : panel.slots().entrySet()) {
            int slot = e.getKey();
            if (slot < 0 || slot >= panel.rows() * 9) continue;
            Net.SlotData data = Net.SlotData.of(slot, e.getValue().icon());
            if (data != null) slots.add(data);
        }
        SESSIONS.put(player.getUUID(), new Session(panel, System.currentTimeMillis()));
        Net.sendPanel(player, panel.title(), panel.rows(), slots);
        Acoustic.play(player, Acoustic.Cue.MENU_OPEN);
    }

    public static void close(ServerPlayer player) {
        if (player == null) return;
        Session session = SESSIONS.remove(player.getUUID());
        if (session != null) Net.sendClose(player);
    }

    private static final Map<UUID, Long> LAST_CLICK = new ConcurrentHashMap<>();
    private static final Map<UUID, Integer> LAST_SLOT = new ConcurrentHashMap<>();

    /** Entry point for a click that arrived from the client screen. */
    public static void handleClick(ServerPlayer player, int slot) {
        long now = System.currentTimeMillis();
        Long last = LAST_CLICK.get(player.getUUID());
        Integer lastSlot = LAST_SLOT.get(player.getUUID());
        if (last != null && lastSlot != null && lastSlot == slot && (now - last) < 250) {
            return; // duplicate packet
        }
        LAST_CLICK.put(player.getUUID(), now);
        LAST_SLOT.put(player.getUUID(), slot);

        Session session = SESSIONS.get(player.getUUID());
        if (session == null) {
            com.omnitools.core.Log.info("PanelClick ignored: no session for " + player.getName().getString());
            return;
        }
        dispatch(player, session, slot);
    }

    /** Entry point for the client telling us the screen was closed with ESC. */
    public static void handleClosed(ServerPlayer player) {
        Session session = SESSIONS.get(player.getUUID());
        Log.info("PanelClosed from " + player.getName().getString() + " hadSession=" + (session != null));
        if (session != null) SESSIONS.remove(player.getUUID());
    }

    /** Runs the action bound to a slot of the player's open panel. */
    static void dispatch(ServerPlayer player, Session session, int slot) {
        if (slot < 0 || slot >= session.panel().rows() * 9) {
            Acoustic.play(player, Acoustic.Cue.SLIDER_TICK);
            return;
        }
        Panel.Btn btn = session.panel().btn(slot);
        if (btn != null) {
            Log.info("PanelClick dispatch slot=" + slot + " title=" + session.panel().title());
            try {
                btn.action().accept(player);
            } catch (Throwable t) {
                Log.error("GUI action failed on slot " + slot, t);
                Acoustic.play(player, Acoustic.Cue.ERROR);
            }
        } else {
            Log.info("PanelClick no button at slot=" + slot + " title=" + session.panel().title());
            Acoustic.play(player, Acoustic.Cue.SLIDER_TICK);
        }
    }

    public static boolean hasOpenPanel(ServerPlayer player) {
        return player != null && SESSIONS.containsKey(player.getUUID());
    }

    public static void forgot(UUID id) {
        SESSIONS.remove(id);
        LAST_CLICK.remove(id);
        LAST_SLOT.remove(id);
    }
}
