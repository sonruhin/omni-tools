package com.omnitools.ui;

import com.omnitools.audio.Acoustic;
import com.omnitools.core.Log;
import com.omnitools.core.Sched;
import com.omnitools.net.Net;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * OmniTools panels.
 *
 * <p>Players running the companion get a real client screen: the server only sends the panel
 * description and the clicks come back as packets, so there is no chest window, no inventory and
 * no vanilla container at all. Everyone else keeps the {@link PanelMenu} fallback, which is a chest
 * menu whose {@code clicked} override routes the click to the button and never touches the stacks.</p>
 */
public final class UiService {
    private record Session(PanelMenu menu, Panel panel, long openedAt) {}

    private static final Map<UUID, Session> SESSIONS = new ConcurrentHashMap<>();

    private UiService() {}

    /** Kept for bootstrap symmetry; menus are vanilla types, so nothing to register. */
    public static void registerMenuType() {}

    public static void open(ServerPlayer player, Panel panel) {
        if (player == null) return;
        if (Net.hasClientMod(player)) {
            openClient(player, panel);
            return;
        }
        openChest(player, panel);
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
        SESSIONS.put(player.getUUID(), new Session(null, panel, System.currentTimeMillis()));
        Net.sendPanel(player, panel.title(), panel.rows(), slots);
        Acoustic.play(player, Acoustic.Cue.MENU_OPEN);
    }

    /** Chest fallback for clients without the companion. */
    private static void openChest(ServerPlayer player, Panel panel) {
        SimpleContainer container = new SimpleContainer(panel.rows() * 9);
        for (Map.Entry<Integer, Panel.Btn> e : panel.slots().entrySet()) {
            int slot = e.getKey();
            if (slot < 0 || slot >= panel.rows() * 9) continue;
            container.setItem(slot, e.getValue().icon());
        }
        MenuType<ChestMenu> type = switch (panel.rows()) {
            case 1 -> MenuType.GENERIC_9x1;
            case 2 -> MenuType.GENERIC_9x2;
            case 3 -> MenuType.GENERIC_9x3;
            case 4 -> MenuType.GENERIC_9x4;
            case 5 -> MenuType.GENERIC_9x5;
            default -> MenuType.GENERIC_9x6;
        };
        SESSIONS.put(player.getUUID(), new Session(null, panel, System.currentTimeMillis()));
        player.openMenu(new net.minecraft.world.MenuProvider() {
            @Override
            public net.minecraft.network.chat.Component getDisplayName() {
                return Icons.ui(panel.title());
            }

            @Override
            public AbstractContainerMenu createMenu(int syncId, Inventory inv, Player p) {
                PanelMenu menu = new PanelMenu(type, syncId, inv, container, panel.rows(), panel);
                SESSIONS.put(player.getUUID(), new Session(menu, panel, System.currentTimeMillis()));
                return menu;
            }
        });
        Acoustic.play(player, Acoustic.Cue.MENU_OPEN);
    }

    public static void close(ServerPlayer player) {
        if (player == null) return;
        Session session = SESSIONS.remove(player.getUUID());
        if (session != null && session.menu() == null) {
            Net.sendClose(player);
            return;
        }
        player.closeContainer();
    }

    /** Entry point for a click that arrived from the client screen. */
    public static void handleClick(ServerPlayer player, int slot) {
        Session session = SESSIONS.get(player.getUUID());
        if (session == null || session.menu() != null) return;
        run(player, session, slot);
    }

    /** Entry point for the client telling us the screen was closed with ESC. */
    public static void handleClosed(ServerPlayer player) {
        Session session = SESSIONS.get(player.getUUID());
        if (session != null && session.menu() == null) SESSIONS.remove(player.getUUID());
    }

    /** Runs the action bound to a slot of the player's open panel. */
    static void dispatch(ServerPlayer player, int slot) {
        Session session = SESSIONS.get(player.getUUID());
        if (session == null) return;
        if (session.menu() != null
                && !(player.containerMenu instanceof PanelMenu menu && menu == session.menu())) return;
        run(player, session, slot);
    }

    private static void run(ServerPlayer player, Session session, int slot) {
        if (slot < 0 || slot >= session.panel().rows() * 9) {
            Acoustic.play(player, Acoustic.Cue.SLIDER_TICK);
            return;
        }
        Panel.Btn btn = session.panel().btn(slot);
        if (btn != null) {
            try {
                btn.action().accept(player);
            } catch (Throwable t) {
                Log.error("GUI action failed on slot " + slot, t);
                Acoustic.play(player, Acoustic.Cue.ERROR);
            }
        } else {
            Acoustic.play(player, Acoustic.Cue.SLIDER_TICK);
        }
    }

    /** Clears the client's predicted cursor item after a click without touching real inventories. */
    static void resyncLater(Player player) {
        if (!(player instanceof ServerPlayer sp)) return;
        Sched.mainLater(() -> {
            try {
                AbstractContainerMenu menu = sp.containerMenu;
                if (menu instanceof PanelMenu) {
                    menu.sendAllDataToRemote();
                }
            } catch (Throwable t) {
                Log.debug("UI resync skipped: " + t.getMessage());
            }
        }, 1);
    }

    public static boolean hasOpenPanel(ServerPlayer player) {
        Session s = SESSIONS.get(player.getUUID());
        if (s == null) return false;
        if (s.menu() == null) return true;
        return player.containerMenu instanceof PanelMenu m && m == s.menu();
    }

    public static void forgot(UUID id) {
        SESSIONS.remove(id);
    }
}
