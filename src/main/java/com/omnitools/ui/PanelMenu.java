package com.omnitools.ui;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;

/**
 * A chest menu whose top half is a pure button grid.
 *
 * <p>This is the real fix for "menu clicks act like a normal chest": the click is handled by this
 * menu itself (server side), so no item can ever be picked up, shift-clicked, thrown or dragged out
 * of an OmniTools panel. Only the button bound to the clicked slot runs.</p>
 */
public final class PanelMenu extends ChestMenu {
    private final Panel panel;

    public PanelMenu(MenuType<ChestMenu> type, int syncId, Inventory inventory,
                     SimpleContainer container, int rows, Panel panel) {
        super(type, syncId, inventory, container, rows);
        this.panel = panel;
    }

    public Panel panel() { return panel; }

    @Override
    public void clicked(int slotId, int button, ClickType clickType, Player player) {
        if (player instanceof ServerPlayer sp) {
            UiService.dispatch(sp, slotId);
        }
        // Deliberately no super.clicked(): the panel is read-only and the cursor is reset below.
        UiService.resyncLater(player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return true;
    }
}
