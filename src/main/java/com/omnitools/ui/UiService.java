package com.omnitools.ui;

import com.omnitools.audio.Acoustic;
import com.omnitools.core.Log;
import com.omnitools.core.Msg;
import com.omnitools.core.Sched;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.MenuProvider;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-side chest GUIs that work with 100% vanilla clients: a vanilla {@link ChestMenu} is opened
 * with our own container, and every click packet for it is consumed by
 * {@link com.omnitools.mixin.ServerGamePacketListenerMixin} before vanilla can move an item.
 */
public final class UiService {
    private record Session(SimpleContainer container, Panel panel, long openedAt) {}

    private static final Map<UUID, Session> SESSIONS = new ConcurrentHashMap<>();

    private UiService() {}

    /** Kept for bootstrap symmetry; menus are vanilla types, so nothing to register. */
    public static void registerMenuType() {}

    public static void open(ServerPlayer player, Panel panel) {
        if (player == null) return;
        SimpleContainer container = new SimpleContainer(panel.rows() * 9);
        for (Map.Entry<Integer, Panel.Btn> e : panel.slots().entrySet()) {
            int slot = e.getKey();
            if (slot < 0 || slot >= panel.rows() * 9) continue;
            container.setItem(slot, e.getValue().icon());
        }
        SESSIONS.put(player.getUUID(), new Session(container, panel, System.currentTimeMillis()));
        player.openMenu(new MenuProvider() {
            @Override
            public net.minecraft.network.chat.Component getDisplayName() {
                return Msg.c(panel.title());
            }

            @Override
            public AbstractContainerMenu createMenu(int syncId, Inventory inv, Player p) {
                MenuType<ChestMenu> type = switch (panel.rows()) {
                    case 1 -> MenuType.GENERIC_9x1;
                    case 2 -> MenuType.GENERIC_9x2;
                    case 3 -> MenuType.GENERIC_9x3;
                    case 4 -> MenuType.GENERIC_9x4;
                    case 5 -> MenuType.GENERIC_9x5;
                    default -> MenuType.GENERIC_9x6;
                };
                return new ChestMenu(type, syncId, inv, container, panel.rows());
            }
        });
        Acoustic.play(player, Acoustic.Cue.MENU_OPEN);
    }

    public static void close(ServerPlayer player) {
        SESSIONS.remove(player.getUUID());
        player.closeContainer();
    }

    /** @return true when the packet belonged to one of our panels and was fully handled. */
    public static boolean handleClick(ServerPlayer player, ServerboundContainerClickPacket packet) {
        Session session = SESSIONS.get(player.getUUID());
        if (session == null) return false;
        if (!(player.containerMenu instanceof ChestMenu menu)) return false;
        if (menu.getContainer() != session.container()) return false;
        if (packet.containerId() != menu.containerId) return false;

        int slot = packet.slotNum();
        int button = packet.buttonNum();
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
        Sched.mainLater(() -> {
            if (player.containerMenu == menu) {
                sync(player, session);
            }
        }, 1);
        return true;
    }

    /** Re-push container contents after an action mutated the panel. */
    public static void sync(ServerPlayer player, Session session) {
        try {
            SESSIONS.get(player.getUUID());
            if (player.containerMenu instanceof ChestMenu menu && menu.getContainer() == session.container()) {
                menu.broadcastChanges();
            }
        } catch (Throwable t) {
            Log.debug("UI sync skipped: " + t.getMessage());
        }
    }

    public static boolean hasOpenPanel(ServerPlayer player) {
        Session s = SESSIONS.get(player.getUUID());
        return s != null && player.containerMenu instanceof ChestMenu m && m.getContainer() == s.container();
    }

    public static void put(Session session, int slot, ItemStack stack) {
        session.container().setItem(slot, stack);
    }

    public static void forgot(UUID id) {
        SESSIONS.remove(id);
    }
}
