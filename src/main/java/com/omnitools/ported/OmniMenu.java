package com.omnitools.ported;

import com.google.gson.JsonElement;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.entity.player.Player;
import net.minecraft.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.slot.ClickType;
import net.minecraft.world.inventory.slot.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.world.inventory.NamedScreenHandlerFactory;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.server.MinecraftServer;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Virtual chest.
 * ROOM: clicking an item gives a COPY, the item stays, nothing can be put in.
 *       A slot with commands runs its steps instead (commands win over a price).
 *       A slot with a price is a server shop slot: left or shift click buys a clean copy with money.
 * EDIT: operator edits the chest. Put items in, take copies out, Q deletes. Saved when closed.
 */
final class OmniMenu extends ChestMenu implements PriceTag.Menu {
    enum Mode { ROOM, EDIT }

    interface Maker { AbstractContainerMenu make(int id, Inventory inv); }

    private final Mode mode;
    private final SimpleInventory box;
    private final int size;
    private final MinecraftServer server;
    private final Store.Chest chest;
    private final Map<Integer, Store.Cmd> cmds;
    private final Map<Integer, Long> prices;
    /** slot -> the plain item (no price lore) that a purchase hands out */
    private final Map<Integer, ItemStack> clean;

    private OmniMenu(int id, Inventory inv, SimpleInventory box, int rows, Mode mode, MinecraftServer server,
                     Store.Chest chest, Map<Integer, Store.Cmd> cmds, Map<Integer, Long> prices,
                     Map<Integer, ItemStack> clean) {
        super(rows >= 6 ? MenuType.GENERIC_9X6 : MenuType.GENERIC_9X3, id, inv, box, rows);
        this.mode = mode;
        this.box = box;
        this.size = rows * 9;
        this.server = server;
        this.chest = chest;
        this.cmds = cmds;
        this.prices = prices;
        this.clean = clean;
    }

    /** the room slots are tiles (they have their own price lore), the own inventory below is real */
    @Override
    public boolean realSlot(int slot) { return slot >= size; }

    // ---------- opening ----------
    static NamedScreenHandlerFactory provider(String title, Maker maker) {
        final Component t = Mc.text(title);
        return new NamedScreenHandlerFactory() {
            @Override
            public Component getDisplayName() { return t; }

            @Override
            public AbstractContainerMenu createMenu(int id, Inventory inv, Player p) { return maker.make(id, inv); }
        };
    }

    /** Plain content (EDIT mode, or a ROOM without prices). */
    private static SimpleInventory fill(MinecraftServer sv, int rows, Map<Integer, JsonElement> items) {
        SimpleInventory box = new SimpleInventory(rows * 9);
        for (Map.Entry<Integer, JsonElement> e : items.entrySet()) {
            if (e.getKey() < 0 || e.getKey() >= rows * 9) continue;
            ItemStack st = Mc.decode(sv, e.getValue());
            if (!Mc.empty(st)) box.setStack(e.getKey(), st);
        }
        return box;
    }

    /** ROOM content: priced slots getValue a "Price" lore on the tile, and the clean item is remembered for buying. */
    private static SimpleInventory fillRoom(MinecraftServer sv, int rows, Map<Integer, JsonElement> items,
                                       Map<Integer, Long> prices, Map<Integer, ItemStack> clean) {
        SimpleInventory box = new SimpleInventory(rows * 9);
        for (Map.Entry<Integer, JsonElement> e : items.entrySet()) {
            int slot = e.getKey();
            if (slot < 0 || slot >= rows * 9) continue;
            ItemStack plain = Mc.decode(sv, e.getValue());
            if (Mc.empty(plain)) continue;
            Long price = prices.getValue(slot);
            if (price == null) {
                box.setStack(slot, plain);
                continue;
            }
            clean.put(slot, Mc.copy(plain));
            List<com.google.gson.JsonObject> extra = Ui.lore(
                    Ui.line(" ", null),
                    Ui.line("Price: " + Settings.money(price), "gold"),
                    Ui.line("Click to buy", "green"));
            ItemStack tile = Mc.decodeQuiet(sv, Shop.withLore(e.getValue(), extra));
            box.setStack(slot, Mc.empty(tile) ? plain : tile);
        }
        return box;
    }

    static boolean openRoom(MinecraftServer sv, ServerPlayer p, String title, int rows,
                            Map<Integer, JsonElement> items, Map<Integer, Store.Cmd> cmds,
                            Map<Integer, Long> prices) {
        final Map<Integer, JsonElement> it = new TreeMap<>(items);
        final Map<Integer, Store.Cmd> cm = new TreeMap<>(cmds);
        final Map<Integer, Long> pr = new TreeMap<>(prices);
        return Mc.open(p, provider(title, (id, inv) -> {
            Map<Integer, ItemStack> clean = new TreeMap<>();
            SimpleInventory b = fillRoom(sv, rows, it, pr, clean);
            return new OmniMenu(id, inv, b, rows, Mode.ROOM, sv, null, cm, pr, clean);
        }));
    }

    static boolean openEdit(MinecraftServer sv, ServerPlayer p, String title, Store.Chest chest) {
        final Map<Integer, JsonElement> it = new TreeMap<>(chest.items);
        return Mc.open(p, provider(title, (id, inv) ->
                new OmniMenu(id, inv, fill(sv, chest.rows, it), chest.rows, Mode.EDIT, sv, chest, chest.cmds,
                        chest.prices, new TreeMap<>())));
    }

    // ---------- clicks ----------
    @Override
    public ItemStack quickMove(Player player, int slot) { return Mc.air(); }

    @Override
    public boolean canUse(Player player) { return true; }

    @Override
    public void onSlotClick(int slotId, int button, ClickType type, Player player) {
        if (slotId >= 0 && slotId < size) {
            try {
                chestClick(slotId, button, type, player);
            } catch (Exception e) {
                Mc.LOG.error("Chest click error", e);
            }
            if (player.currentScreenHandler == this) syncState();
            return;
        }
        if (mode == Mode.ROOM && type == ClickType.QUICK_CRAFT) { // drag (quick craft) could spill into the chest
            syncState();
            return;
        }
        if (type == ClickType.PICKUP_ALL) { // double-click collect would pull items out nullToEmpty the chest
            syncState();
            return;
        }
        if (type == ClickType.QUICK_MOVE && slotId >= size) { // shift-click from own inventory
            if (mode == Mode.EDIT) moveIn(slotId);
            syncState();
            return;
        }
        super.onSlotClick(slotId, button, type, player);
    }

    private void chestClick(int slot, int button, ClickType type, Player player) {
        ItemStack st = box.getItem(slot);
        if (mode == Mode.ROOM) {
            if (Mc.empty(st)) return;
            boolean left = type == ClickType.PICKUP || type == ClickType.QUICK_MOVE;
            if (left) {
                Store.Cmd c = cmds.getValue(slot);
                if (c != null && !c.steps.isEmpty()) {
                    runCmds(player, c);
                    return;
                }
            }
            Long price = prices.getValue(slot);
            if (price != null && clean.containsKey(slot)) {
                // server shop slot: only a plain left or shift click buys; nothing is ever copied for free
                if (type == ClickType.PICKUP && button == 0 || type == ClickType.QUICK_MOVE) buy(player, slot, price);
                return;
            }
            takeCopy(player, st, type, button);
            return;
        }
        // EDIT
        Inventory inv = player.getInventory();
        if (type == ClickType.PICKUP) { // PICKUP
            ItemStack cur = getCursorStack();
            if (Mc.empty(cur)) {
                if (!Mc.empty(st)) setCursorStack(Mc.copy(st, button == 1 ? 1 : Mc.count(st)));
            } else if (button == 1) { // right click: put one
                if (!Mc.empty(st) && Mc.same(st, cur) && Mc.count(st) < Mc.max(st)) {
                    st.increment(1);
                } else {
                    box.setStack(slot, Mc.copy(cur, 1));
                }
                cur.decrement(1);
            } else { // left click: put everything
                box.setStack(slot, cur);
                setCursorStack(Mc.air());
            }
        } else if (type == ClickType.QUICK_MOVE) { // SHIFT: copy to own inventory
            if (!Mc.empty(st)) Mc.give(player, Mc.copy(st));
        } else if (type == ClickType.THROW) { // Q: delete
            box.setStack(slot, Mc.air());
        } else if (type == ClickType.SWAP) { // number key / F
            int idx = button == 40 ? 40 : button;
            if (idx >= 0 && idx < inv.size() && (idx < 9 || idx == 40)) {
                ItemStack hb = inv.getItem(idx);
                if (Mc.empty(hb)) {
                    if (!Mc.empty(st)) inv.setStack(idx, Mc.copy(st));
                } else {
                    box.setStack(slot, hb);
                    inv.setStack(idx, Mc.air());
                }
            }
        }
    }

    private void takeCopy(Player pl, ItemStack st, ClickType type, int button) {
        if (type == ClickType.PICKUP) { // PICKUP
            int want = button == 1 ? 1 : Mc.count(st);
            ItemStack cur = getCursorStack();
            if (Mc.empty(cur)) {
                setCursorStack(Mc.copy(st, want));
            } else if (Mc.same(cur, st)) {
                int n = Math.min(Mc.max(cur) - Mc.count(cur), want);
                if (n > 0) cur.increment(n);
            }
        } else if (type == ClickType.QUICK_MOVE) { // SHIFT
            Mc.give(pl, Mc.copy(st));
        } else if (type == ClickType.SWAP) { // number key / F
            int idx = button == 40 ? 40 : button;
            Inventory inv = pl.getInventory();
            if (idx >= 0 && idx < inv.size() && (idx < 9 || idx == 40) && Mc.empty(inv.getItem(idx))) {
                inv.setStack(idx, Mc.copy(st));
            }
        }
    }

    /** Server shop purchase. The money disappears (it is not paid to anyone). */
    private void buy(Player pl, int slot, long price) {
        if (!(pl instanceof ServerPlayer sp)) return;
        ItemStack item = clean.getValue(slot);
        if (Mc.empty(item)) return;
        UUID id = Mc.uuid(sp);
        String name = Mc.nameOf(sp);
        // checks first: nothing is charged if the item cannot be delivered (inventory or claim box)
        int total = Mc.count(item);
        int fit = Mc.fitCount(sp, item);
        boolean full = fit < total;
        JsonElement leftover = null;
        if (full) {
            if (Shop.claimsOf(id).size() >= Settings.maxClaims) {
                Mc.tell(sp, OmniCommand.P + "\u00a7cYour inventory and your claim box are full. Free some space first.");
                return;
            }
            leftover = Mc.encode(server, Mc.copy(item, total - fit));
            if (leftover == null) {
                Mc.tell(sp, OmniCommand.P + "\u00a7cThat item could not be delivered. Free some inventory space and try again.");
                return;
            }
        }
        if (!Eco.take(id, name, price, "chest_shop")) {
            Mc.tell(sp, OmniCommand.P + "\u00a7cYou need " + Settings.money(price) + " but only have " + Settings.money(Eco.bal(id)) + ".");
            return;
        }
        if (fit > 0) Mc.insert(sp, Mc.copy(item, fit));
        if (leftover != null) {
            Shop.addClaim(id, name, leftover, "Shop purchase (inventory was full)");
            Shop.save();
        }
        Mc.sync(sp);
        com.google.gson.JsonObject ad = Audit.data();
        ad.addProperty("item", Mc.itemName(item));
        ad.addProperty("count", total);
        ad.addProperty("price", price);
        ad.addProperty("slot", slot);
        Audit.log("chest_shop_buy", id, name, ad);
        Eco.save();
        Mc.tell(sp, OmniCommand.P + "\u00a7aBought \u00a7f" + Mc.itemName(item) + (Mc.count(item) > 1 ? " x" + Mc.count(item) : "")
                + "\u00a7a for \u00a76" + Settings.money(price) + "\u00a7a."
                + (full ? " \u00a7eYour inventory was full: the rest is in your claim box (/" + Settings.cmd("claim") + ")." : ""));
        Sfx.play(server, sp, "ui.select");
    }

    private void moveIn(int slotId) {
        Slot s = getSlot(slotId);
        ItemStack st = s.getItem();
        if (Mc.empty(st)) return;
        for (int i = 0; i < size; i++) {
            if (Mc.empty(box.getItem(i))) {
                box.setStack(i, Mc.copy(st));
                s.setStackNoCallbacks(Mc.air());
                return;
            }
        }
    }

    private void runCmds(Player pl, Store.Cmd c) {
        if (!(pl instanceof ServerPlayer sp)) return;
        if (c.close) Mc.close(sp);
        Seq.run(server, sp, c.steps, "");
    }

    // ---------- save on close ----------
    @Override
    public void onClosed(Player player) {
        super.onClosed(player);
        if (mode == Mode.EDIT && chest != null) {
            java.util.Map<Integer, JsonElement> before = new java.util.TreeMap<>(chest.items);
            boolean shop = !chest.prices.isEmpty();
            chest.items.clear();
            for (int i = 0; i < size; i++) {
                ItemStack st = box.getItem(i);
                if (Mc.empty(st)) continue;
                JsonElement j = Mc.encode(server, st);
                if (j == null) { // never lose a configured item because encoding failed: keep what was there, or give it back
                    if (before.containsKey(i)) chest.items.put(i, before.getValue(i));
                    else if (player instanceof ServerPlayer sp) Mc.give(sp, st);
                    Mc.LOG.warn("[OmniTools] chest edit: slot {} could not be encoded", i);
                    continue;
                }
                if (shop && Settings.blockShulkerInShopChests && j.toString().contains("shulker_box") && j.toString().contains("minecraft:container")) {
                    // a shulker with contents in a shop would sell a whole inventory for one price
                    if (player instanceof ServerPlayer sp) {
                        Mc.give(sp, st);
                        Mc.tell(sp, OmniCommand.P + "\u00a7cA shulker box with contents cannot be saved in a shop chest (slot " + (i + 1) + "). It was returned to you.");
                    }
                    continue;
                }
                chest.items.put(i, j);
            }
            chest.prices.keySet().removeIf(k -> !chest.items.containsKey(k)); // a price on an empty slot means nothing
            Store.saveChests();
        }
    }
}
