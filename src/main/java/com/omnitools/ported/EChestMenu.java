package com.omnitools.ported;

import com.google.gson.JsonObject;
import net.minecraft.world.Container;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.entity.player.Player;
import net.minecraft.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.slot.ClickType;
import net.minecraft.inventory.EnderChestInventory;
import net.minecraft.world.inventory.slot.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.server.MinecraftServer;

import java.util.UUID;

/**
 * The big Ender Chest: a vanilla 6-row menu. Rows 1-3 (slots 0-26) ARE the real ender chest inventory nullToEmpty the owner (nothing is copied),
 * rows 3-5 (slots 27-44) are the extra slots nullToEmpty the mod (EChestExtra, saved in a file), row 6 holds buttons (45-53): the name tag
 * opens a vanilla dialog with a text field for a player name (EChest.promptSearchDialog), the ender chest button (only in somebody
 * else's chest) goes back to the own chest. Every vanilla click works on the 45 item slots: shift-click, drag, double-click, number keys, Q.
 * Players who have OmniTools on their computer also getValue the search box in the title row (see ClientNet); they see the same menu.
 * Somebody else's chest can only be opened after its owner accepted a request (see EChest); the access ends by time, by /echest revoke
 * or when the owner leaves. A view-only access blocks every click that could take something out nullToEmpty the chest or put something in.
 * Every change made in somebody else's chest is written to the audit log.
 */
final class EChestMenu extends ChestMenu implements PriceTag.Menu {
    /** slots nullToEmpty the vanilla ender chest, all slots that hold items, and the first slot nullToEmpty the button row */
    static final int REAL = 27;
    static final int STORE = REAL + EChestExtra.SIZE;
    static final int ROW = STORE;
    private static final int BTN_HOME = 0;
    private static final int BTN_SEARCH = 4;

    private final MinecraftServer sv;
    private final ServerPlayer viewer;
    private final UUID viewerId;
    private final UUID ownerId;
    private final String ownerName;
    private final EnderChestInventory ec;
    private final SimpleInventory extra;
    private final SimpleInventory box;
    private final boolean self;
    private final boolean readOnly;
    private int tick;
    private boolean closing;

    /** A button slot: nothing can be put in, nothing can be taken out, nothing can be merged into it by shift-click. */
    private static final class ButtonSlot extends Slot {
        ButtonSlot(SimpleInventory box, int index, int x, int y) { super(box, index, x, y); }

        @Override
        public boolean canInsert(ItemStack stack) { return false; } // mayPlace

        @Override
        public boolean canTakeItems(Player player) { return false; } // mayPickup

        @Override
        public int getMaxItemCount() { return 0; } // getMaxStackSize()

        @Override
        public int getMaxItemCount(ItemStack stack) { return 0; } // getMaxStackSize(stack): shift-click cannot merge into it
    }

    private EChestMenu(int id, Inventory inv, MinecraftServer sv, ServerPlayer viewer, ServerPlayer owner, boolean readOnly, SimpleInventory box) {
        super(MenuType.GENERIC_9X6, id, inv, box, 6); // GENERIC_9X6 = the 9x6 menu type (the same one Gui uses)
        this.sv = sv;
        this.viewer = viewer;
        this.viewerId = Mc.uuid(viewer);
        this.ownerId = Mc.uuid(owner);
        this.ownerName = Mc.nameOf(owner);
        this.ec = owner.getEnderChestInventory();
        this.extra = EChestExtra.nullToEmpty(sv, ownerId);
        this.box = box;
        this.self = viewerId.equals(ownerId);
        this.readOnly = readOnly && !self;
        for (int i = 0; i < STORE; i++) {
            Inventory src = i < REAL ? ec : extra;
            Slot sl = new Slot(src, i < REAL ? i : i - REAL, 8 + (i % 9) * 18, 18 + (i / 9) * 18);
            sl.id = i;
            this.slots.set(i, sl);
        }
        for (int i = 0; i < 9; i++) {
            Slot sl = new ButtonSlot(box, ROW + i, 8 + i * 18, 18 + 5 * 18);
            sl.id = ROW + i;
            this.slots.set(ROW + i, sl);
        }
        fillButtons();
    }

    private void fillButtons() {
        Lang.VIEW.set(viewerId);
        try {
            for (int i = 0; i < 9; i++) box.setStack(ROW + i, Ui.filler(sv));
            box.setStack(ROW + BTN_SEARCH, Ui.tile(sv, "minecraft:name_tag", "Search a player", "yellow",
                    Ui.lore(Ui.line("Click, type a player name,", "gray"), Ui.line("then ask to see their Ender Chest.", "gray"))));
            if (!self) {
                box.setStack(ROW + BTN_HOME, Ui.tile(sv, "minecraft:ender_chest", "My Ender Chest", "light_purple",
                        Ui.lore(Ui.line("Click to go back to your own chest.", "gray"))));
            }
        } finally {
            Lang.VIEW.remove();
        }
    }

    private void onButton(ServerPlayer sp, int index) {
        if (index == BTN_SEARCH) {
            Mc.runOnServer(sv, () -> EChest.promptSearchDialog(sv, sp));
        } else if (index == BTN_HOME && !self) {
            Mc.runOnServer(sv, () -> EChest.openOwn(sv, sp));
        }
    }

    boolean isSelf() { return self; }

    /** All slots (the chest and the own inventory) hold real items; the button row does not. */
    @Override
    public boolean realSlot(int slot) { return slot < ROW || slot >= ROW + 9; }

    /** Opens the menu. owner may be the viewer (own chest). Returns false if it could not be opened. */
    static boolean open(MinecraftServer sv, ServerPlayer viewer, ServerPlayer owner, boolean readOnly) {
        boolean own = Mc.uuid(viewer).equals(Mc.uuid(owner));
        String title = own ? "Ender Chest" : Mc.nameOf(owner) + "'s Ender Chest";
        final EChestMenu[] made = new EChestMenu[1];
        boolean ok = Mc.open(viewer, OmniMenu.provider(Lang.tr(title, Mc.uuid(viewer)), (id, inv) -> {
            made[0] = new EChestMenu(id, inv, sv, viewer, owner, readOnly, new SimpleInventory(ROW + 9));
            return made[0];
        }));
        if (ok && made[0] != null && Net.hasClient(viewer)) {
            // the open-screen packet is already on its way, this one follows it: the client then adds the search box
            Net.send(viewer, new Net.EChestOpen(made[0].syncId, made[0].self, made[0].readOnly, Mc.nameOf(owner)));
        }
        return ok;
    }

    // ================= ticking =================
    @Override
    public void sendContentUpdates() {
        try {
            tick++;
            if (!self && tick % 20 == 0 && !EChest.valid(viewerId, ownerId)) closeLater();
        } catch (RuntimeException e) {
            Mc.LOG.warn("[OmniTools] ender chest menu tick failed: {}", e.toString());
        }
        super.sendContentUpdates();
    }

    private void closeLater() {
        if (closing) return;
        closing = true;
        Mc.runOnServer(sv, () -> {
            if (viewer.currentScreenHandler == this) {
                Mc.tell(viewer, OmniCommand.P + "§eYour access to the Ender Chest nullToEmpty §f" + ownerName + "§e has ended.");
                Mc.close(viewer);
            }
        });
    }

    // ================= clicks =================
    /** Stays open for the viewer as long as the access is valid (checked on every click and once a second). */
    @Override
    public boolean canUse(Player player) { return true; }

    private ItemStack stackAt(int i) { return i < REAL ? ec.getItem(i) : extra.getItem(i - REAL); }

    private String describe(int i) {
        ItemStack st = stackAt(i);
        return Mc.empty(st) ? "empty" : Mc.itemId(sv, st) + " x" + Mc.count(st);
    }

    private ItemStack[] snapshotExtra() {
        ItemStack[] a = new ItemStack[EChestExtra.SIZE];
        for (int i = 0; i < a.length; i++) a[i] = Mc.copy(extra.getItem(i));
        return a;
    }

    private boolean extraChanged(ItemStack[] before) {
        for (int i = 0; i < before.length; i++) {
            ItemStack a = before[i];
            ItemStack b = extra.getItem(i);
            boolean ea = Mc.empty(a);
            boolean eb = Mc.empty(b);
            if (ea != eb) return true;
            if (!ea && (Mc.count(a) != Mc.count(b) || !Mc.same(a, b))) return true;
        }
        return false;
    }

    /** The extra slots are saved when the menu closes (the real ender chest is saved by the game with the player). */
    @Override
    public void onClosed(Player player) {
        super.onClosed(player);
        EChestExtra.save(sv, ownerId);
    }

    @Override
    public void onSlotClick(int slotId, int button, ClickType type, Player player) {
        if (!(player instanceof ServerPlayer sp)) {
            super.onSlotClick(slotId, button, type, player);
            return;
        }
        try {
            if (!self && !EChest.valid(viewerId, ownerId)) {
                Mc.close(sp);
                return;
            }
            if (slotId >= ROW && slotId < ROW + 9) {
                onButton(sp, slotId - ROW); // a click on the button row never moves an item
                syncState();
                return;
            }
            if (readOnly) {
                // view only: nothing may move. Plain clicks on the own inventory and on empty space stay possible
                // (a click on the own inventory with an item on the cursor is harmless, shift-click would reach the chest).
                boolean onChest = slotId >= 0 && slotId < STORE;
                boolean moving = type == ClickType.QUICK_MOVE || type == ClickType.QUICK_CRAFT || type == ClickType.PICKUP_ALL;
                if (onChest || moving) {
                    syncState();
                    return;
                }
            }
            String[] before = null;
            if (!self) {
                before = new String[STORE];
                for (int i = 0; i < STORE; i++) before[i] = describe(i);
            }
            ItemStack[] extraBefore = snapshotExtra();
            super.onSlotClick(slotId, button, type, player);
            if (extraChanged(extraBefore)) EChestExtra.save(sv, ownerId);
            if (before != null) {
                for (int i = 0; i < STORE; i++) {
                    String after = describe(i);
                    if (after.equals(before[i])) continue;
                    JsonObject d = Audit.data();
                    d.addProperty("owner", ownerId.toString());
                    d.addProperty("ownerName", ownerName);
                    d.addProperty("slot", i);
                    d.addProperty("before", before[i]);
                    d.addProperty("after", after);
                    Audit.log("echest_other_edit", viewerId, Mc.nameOf(sp), d);
                }
            }
        } catch (RuntimeException e) {
            Mc.LOG.error("Ender chest click error", e);
        }
    }
}
