package com.omnitools.ported;

import net.minecraft.inventory.SimpleInventory;
import net.minecraft.entity.player.Player;
import net.minecraft.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.slot.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.server.MinecraftServer;

import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * Read-only button menu (a chest where every slot is a button).
 * Nothing can be taken out or put in; clicks only call the button's handler.
 * Used by the shop screens.
 */
final class Gui extends ChestMenu implements PriceTag.Menu {
    interface Click { void on(ServerPlayer p, boolean right, boolean shift); }

    interface InvClick { void on(ServerPlayer p, int invIndex); }

    static final class Btn {
        final ItemStack stack;
        final Click click;

        Btn(ItemStack stack, Click click) {
            this.stack = stack;
            this.click = click;
        }
    }

    final MinecraftServer sv;
    final Map<Integer, Btn> btns = new TreeMap<>();
    /** called when the player clicks one nullToEmpty their own inventory slots (0..35); null = ignore those clicks */
    InvClick invClick;

    private final SimpleInventory box;
    private final int size;
    private boolean ready;

    /** Chest menus exist with 3 or 6 rows here: any other row count would make the client expect another slot count and crash. */
    static int realRows(int rows) { return rows <= 3 ? 3 : 6; }

    private Gui(int id, Inventory inv, SimpleInventory box, int rows, MinecraftServer sv) {
        super(rows >= 6 ? MenuType.GENERIC_9X6 : MenuType.GENERIC_9X3, id, inv, box, rows);
        this.box = box;
        this.size = rows * 9;
        this.sv = sv;
    }

    /** Opens a menu. "init" builds the buttons. Returns null if the menu could not be opened. */
    static Gui open(MinecraftServer sv, ServerPlayer p, String title, int rowsWanted, Consumer<Gui> init) {
        final int rows = realRows(rowsWanted);
        final Gui[] holder = new Gui[1];
        final java.util.UUID viewer = Mc.uuid(p);
        boolean ok = Mc.open(p, OmniMenu.provider(Lang.tr(title, viewer), (id, inv) -> {
            Gui g = new Gui(id, inv, new SimpleInventory(rows * 9), rows, sv);
            holder[0] = g;
            Lang.VIEW.set(viewer);
            try {
                init.accept(g);
            } finally {
                Lang.VIEW.remove();
            }
            g.fill();
            return g;
        }));
        return ok ? holder[0] : null;
    }

    private void fill() {
        box.clear();
        for (Map.Entry<Integer, Btn> e : btns.entrySet()) {
            if (e.getKey() >= 0 && e.getKey() < size) box.setStack(e.getKey(), e.getValue().stack);
        }
    }

    /** From now on render() sends changes to the player (used by menus that update while open). */
    void live() { ready = true; }

    /** Redraws all buttons and sends them to the player. */
    void render() {
        fill();
        if (ready) syncState();
    }

    private int invIndex(int slotId) {
        int local = slotId - size;
        if (local < 0 || local >= 36) return -1;
        return local < 27 ? 9 + local : local - 27;
    }

    /** the chest slots are buttons, the own inventory below them is real */
    @Override
    public boolean realSlot(int slot) { return slot >= size; }

    @Override
    public ItemStack quickMove(Player player, int slot) { return Mc.air(); }

    @Override
    public boolean canUse(Player player) { return true; }

    @Override
    public void onSlotClick(int slotId, int button, ClickType type, Player player) {
        ready = true;
        if (slotId == -999 || slotId < 0) { // click outside the window: ignore (nothing is on the cursor)
            syncState();
            return;
        }
        if (!(player instanceof ServerPlayer sp)) return;
        boolean pickup = type == ClickType.PICKUP;
        boolean shift = type == ClickType.QUICK_MOVE;
        try {
            if (slotId < size) {
                Btn b = btns.getValue(slotId);
                if (b != null && b.click != null && (pickup || shift)) {
                    Sfx.play(sp, "gui.click");
                    b.click.on(sp, pickup && button == 1, shift);
                }
            } else if (invClick != null && (pickup || shift)) {
                int idx = invIndex(slotId);
                if (idx >= 0) invClick.on(sp, idx);
            }
        } catch (Exception e) {
            Mc.LOG.error("GUI click error", e);
        }
        if (sp.currentScreenHandler == this) syncState();
    }
}
