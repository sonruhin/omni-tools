package com.omnitools.ported;

import com.google.gson.JsonObject;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.entity.player.Player;
import net.minecraft.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.slot.ClickType;
import net.minecraft.world.inventory.slot.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The virtual sell chest. A 6-row chest that is EMPTY for every player. Items can be put in (cursor click or
 * shift-click from the own inventory) and taken back with the cursor. Taking items out by shift-click, drag,
 * double-click, Q or number keys is blocked, so nothing can be duplicated or pulled around.
 *   slot 45 (hopper)  "Sell all": sells every priced stack and closes the chest
 *   slot 49 (book)    live total, updated after every click
 * Closing the chest without selling gives everything back (inventory first, then the claim box).
 */
final class SellMenu extends ChestMenu implements PriceTag.Menu {
    static final int SELL_SLOT = 45;
    static final int TOTAL_SLOT = 49;

    private final MinecraftServer sv;
    private final SimpleInventory box;
    private final SellChests.Profile prof;
    private final int usable;
    private boolean sold;
    private boolean ready;

    private SellMenu(int id, Inventory inv, SimpleInventory box, SellChests.Profile prof, MinecraftServer sv, ServerPlayer who) {
        super(MenuType.GENERIC_9X6, id, inv, box, 6);
        this.box = box;
        this.prof = prof;
        this.usable = prof.usable();
        this.sv = sv;
        drawControls(who);
    }

    static boolean open(MinecraftServer sv, ServerPlayer p, SellChests.Profile prof) {
        return Mc.open(p, OmniMenu.provider("Sell: " + prof.name, (id, inv) -> new SellMenu(id, inv, new SimpleInventory(54), prof, sv, p)));
    }

    /** the items put into the sell chest and the own inventory are real, the control row is not */
    @Override
    public boolean realSlot(int slot) { return slot < usable || slot >= 54; }

    // ---------- drawing ----------
    private void drawControls(ServerPlayer who) {
        ItemStack filler = Ui.filler(sv);
        for (int i = usable; i < 54; i++) box.setStack(i, Mc.copy(filler));
        box.setStack(SELL_SLOT, Ui.tile(sv, "minecraft:hopper", "Sell all", "green", Ui.lore(
                Ui.line("Sells everything in this chest", "gray"), Ui.line("and closes it.", "gray"))));
        box.setStack(47, Ui.tile(sv, "minecraft:barrier", "Close", "red", Ui.lore(Ui.line("Closing returns your items.", "gray"))));
        refreshTotal(who);
    }

    private UUID viewer;

    private void refreshTotal(ServerPlayer who) {
        if (who != null) viewer = Mc.uuid(who);
        int mult = viewer == null ? SellChests.multiplierPercent : SellChests.multiplierFor(viewer);
        long total = 0;
        int stacks = 0, blocked = 0;
        for (int i = 0; i < usable; i++) {
            ItemStack st = box.getItem(i);
            if (Mc.empty(st)) continue;
            stacks++;
            SellChests.Quote q = SellChests.quote(sv, prof, st, Mc.count(st), mult);
            if (q.unit < 0) blocked++;
            else total = total > Long.MAX_VALUE - q.total ? Long.MAX_VALUE : total + q.total;
        }
        List<JsonObject> lore = new ArrayList<>();
        lore.add(Ui.line("Total: " + Settings.money(total), "gold"));
        lore.add(Ui.line(stacks + " stack(s)" + (blocked > 0 ? ", " + blocked + " cannot be sold (they are returned)" : ""), "gray"));
        if (mult != 100) lore.add(Ui.line("Sell multiplier: " + mult + "%", "yellow"));
        box.setStack(TOTAL_SLOT, Ui.tile(sv, "minecraft:writable_book", "Total: " + Settings.money(total), "gold", Ui.lore(lore.toArray(new JsonObject[0]))));
    }

    // ---------- clicks ----------
    @Override
    public ItemStack quickMove(Player player, int slot) { return Mc.air(); }

    @Override
    public boolean canUse(Player player) { return true; }

    @Override
    public void onSlotClick(int slotId, int button, ClickType type, Player player) {
        ready = true;
        try {
            if (!(player instanceof ServerPlayer sp)) return;
            if (type == ClickType.QUICK_CRAFT || type == ClickType.PICKUP_ALL || type == ClickType.THROW && slotId >= 0 && slotId < 54) {
                // drag, double-click collect and Q on a chest slot: blocked (they could pull items out or spread them)
                resync(sp);
                return;
            }
            if (slotId >= 0 && slotId < 54) {
                chestClick(sp, slotId, button, type);
            } else if (slotId >= 54 && type == ClickType.QUICK_MOVE) {
                shiftIn(slotId);
            } else if (slotId >= 54 && type == ClickType.SWAP) {
                super.onSlotClick(slotId, button, type, player); // hotbar swap inside the own inventory
            } else {
                super.onSlotClick(slotId, button, type, player); // plain clicks in the own inventory / outside
            }
            resync(sp);
        } catch (RuntimeException e) {
            Mc.LOG.error("Sell chest click error", e);
        }
    }

    private void resync(ServerPlayer sp) {
        refreshTotal(sp);
        if (sp.currentScreenHandler == this) syncState();
    }

    private void chestClick(ServerPlayer sp, int slot, int button, ClickType type) {
        if (slot >= usable) {
            if (slot == SELL_SLOT && type == ClickType.PICKUP) sellAll(sp);
            else if (slot == 47 && type == ClickType.PICKUP) Mc.close(sp);
            return;
        }
        if (type != ClickType.PICKUP) return; // shift-click out, number keys, clone: blocked
        ItemStack st = box.getItem(slot);
        ItemStack cur = getCursorStack();
        if (Mc.empty(cur)) {
            if (Mc.empty(st)) return;
            int take = button == 1 ? (Mc.count(st) + 1) / 2 : Mc.count(st);
            setCursorStack(Mc.copy(st, take));
            st.decrement(take);
            if (st.isEmpty()) box.setStack(slot, Mc.air());
            return;
        }
        if (button == 1) { // right click: put one
            if (Mc.empty(st)) {
                box.setStack(slot, Mc.copy(cur, 1));
                cur.decrement(1);
            } else if (Mc.same(st, cur) && Mc.count(st) < Mc.max(st)) {
                st.increment(1);
                cur.decrement(1);
            }
            return;
        }
        if (Mc.empty(st)) { // left click: put everything
            box.setStack(slot, cur);
            setCursorStack(Mc.air());
        } else if (Mc.same(st, cur)) {
            int n = Math.min(Mc.max(st) - Mc.count(st), Mc.count(cur));
            if (n > 0) {
                st.increment(n);
                cur.decrement(n);
            }
        } else { // swap
            ItemStack old = Mc.copy(st);
            box.setStack(slot, cur);
            setCursorStack(old);
        }
    }

    /** Shift-click from the own inventory into the chest: merge into equal stacks first, then the first empty slot. */
    private void shiftIn(int slotId) {
        Slot s = getSlot(slotId);
        ItemStack st = s.getItem();
        if (Mc.empty(st)) return;
        for (int i = 0; i < usable && !st.isEmpty(); i++) {
            ItemStack t = box.getItem(i);
            if (!Mc.empty(t) && Mc.same(t, st) && Mc.count(t) < Mc.max(t)) {
                int n = Math.min(Mc.max(t) - Mc.count(t), Mc.count(st));
                t.increment(n);
                st.decrement(n);
            }
        }
        for (int i = 0; i < usable && !st.isEmpty(); i++) {
            if (Mc.empty(box.getItem(i))) {
                box.setStack(i, Mc.copy(st));
                st.decrement(Mc.count(st));
            }
        }
        if (st.isEmpty()) s.setStackNoCallbacks(Mc.air());
    }

    // ---------- selling ----------
    private void sellAll(ServerPlayer sp) {
        UUID id = Mc.uuid(sp);
        String name = Mc.nameOf(sp);
        int mult = SellChests.multiplierFor(id);
        long balance = Eco.bal(id);
        long earned = 0;
        long itemsSold = 0;
        int stacksSold = 0;
        int returned = 0;
        for (int i = 0; i < usable; i++) {
            ItemStack st = box.getItem(i);
            if (Mc.empty(st)) continue;
            int count = Mc.count(st);
            SellChests.Quote q = SellChests.quote(sv, prof, st, count, mult);
            if (q.unit < 0) { returned += count; continue; }
            long n = SellLogic.fitCount(q.unit, mult, balance + earned, Settings.maxBalance, count);
            if (n <= 0) { returned += count; continue; }
            earned += SellLogic.total(q.unit, n, mult);
            itemsSold += n;
            stacksSold++;
            st.decrement((int) n);
            returned += count - (int) n;
            if (st.isEmpty()) box.setStack(i, Mc.air());
        }
        if (itemsSold == 0) {
            Mc.tell(sp, OmniCommand.P + "§cNothing in the chest can be sold. Close it to getValue your items back.");
            Mc.sound(sv, sp, "minecraft:entity.villager.no");
            return;
        }
        long paid = Eco.add(id, name, earned, "sellchest");
        Inflation.printed(paid);
        Eco.save();
        sold = true;
        JsonObject ad = Audit.data();
        ad.addProperty("profile", prof.name);
        ad.addProperty("items", itemsSold);
        ad.addProperty("stacks", stacksSold);
        ad.addProperty("returned", returned);
        ad.addProperty("paid", paid);
        ad.addProperty("multiplierPercent", mult);
        Audit.log("sellchest_sell", id, name, ad);
        Mc.tell(sp, OmniCommand.P + "§aSold §f" + NumFmt.fmt(itemsSold) + " item(s)§a for §6" + Settings.money(paid) + "§a."
                + (returned > 0 ? " §e" + returned + " item(s) could not be sold and were returned to you." : ""));
        Mc.actionBar(sp, "§a+" + Settings.money(paid));
        Mc.sound(sv, sp, "minecraft:entity.experience_orb.pickup");
        Mc.close(sp); // onClosed gives the unsold rest back
    }

    // ---------- closing: nothing is ever lost ----------
    @Override
    public void onClosed(Player player) {
        // cursor first (an item held in the hand when the chest closes)
        super.onClosed(player);
        if (!(player instanceof ServerPlayer sp)) return;
        int claim = 0, items = 0;
        for (int i = 0; i < usable; i++) {
            ItemStack st = box.getItem(i);
            if (Mc.empty(st)) continue;
            items += Mc.count(st);
            box.setStack(i, Mc.air());
            claim += SellChests.giveBack(sv, sp, st);
        }
        Mc.sync(sp);
        if (items > 0 && !sold) {
            Mc.tell(sp, OmniCommand.P + "§7Sell chest closed. Your items were returned" + (claim > 0 ? "; the ones that did not fit are in your claim box (/" + Settings.cmd("claim") + ")." : "."));
        } else if (items > 0 && claim > 0) {
            Mc.tell(sp, OmniCommand.P + "§eSome returned items are in your claim box (/" + Settings.cmd("claim") + ").");
        }
    }
}
