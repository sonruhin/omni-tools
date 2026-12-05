package com.example.omni_tools;

import com.google.gson.JsonElement;
import net.minecraft.class_1277;
import net.minecraft.class_1657;
import net.minecraft.class_1661;
import net.minecraft.class_1703;
import net.minecraft.class_1707;
import net.minecraft.class_1713;
import net.minecraft.class_1735;
import net.minecraft.class_1799;
import net.minecraft.class_2561;
import net.minecraft.class_3222;
import net.minecraft.class_3908;
import net.minecraft.class_3917;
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
final class OmniMenu extends class_1707 implements PriceTag.Menu {
    enum Mode { ROOM, EDIT }

    interface Maker { class_1703 make(int id, class_1661 inv); }

    private final Mode mode;
    private final class_1277 box;
    private final int size;
    private final MinecraftServer server;
    private final Store.Chest chest;
    private final Map<Integer, Store.Cmd> cmds;
    private final Map<Integer, Long> prices;
    /** slot -> the plain item (no price lore) that a purchase hands out */
    private final Map<Integer, class_1799> clean;

    private OmniMenu(int id, class_1661 inv, class_1277 box, int rows, Mode mode, MinecraftServer server,
                     Store.Chest chest, Map<Integer, Store.Cmd> cmds, Map<Integer, Long> prices,
                     Map<Integer, class_1799> clean) {
        super(rows >= 6 ? class_3917.field_17327 : class_3917.field_17326, id, inv, box, rows);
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
    static class_3908 provider(String title, Maker maker) {
        final class_2561 t = Mc.text(title);
        return new class_3908() {
            @Override
            public class_2561 method_5476() { return t; }

            @Override
            public class_1703 createMenu(int id, class_1661 inv, class_1657 p) { return maker.make(id, inv); }
        };
    }

    /** Plain content (EDIT mode, or a ROOM without prices). */
    private static class_1277 fill(MinecraftServer sv, int rows, Map<Integer, JsonElement> items) {
        class_1277 box = new class_1277(rows * 9);
        for (Map.Entry<Integer, JsonElement> e : items.entrySet()) {
            if (e.getKey() < 0 || e.getKey() >= rows * 9) continue;
            class_1799 st = Mc.decode(sv, e.getValue());
            if (!Mc.empty(st)) box.method_5447(e.getKey(), st);
        }
        return box;
    }

    /** ROOM content: priced slots get a "Price" lore on the tile, and the clean item is remembered for buying. */
    private static class_1277 fillRoom(MinecraftServer sv, int rows, Map<Integer, JsonElement> items,
                                       Map<Integer, Long> prices, Map<Integer, class_1799> clean) {
        class_1277 box = new class_1277(rows * 9);
        for (Map.Entry<Integer, JsonElement> e : items.entrySet()) {
            int slot = e.getKey();
            if (slot < 0 || slot >= rows * 9) continue;
            class_1799 plain = Mc.decode(sv, e.getValue());
            if (Mc.empty(plain)) continue;
            Long price = prices.get(slot);
            if (price == null) {
                box.method_5447(slot, plain);
                continue;
            }
            clean.put(slot, Mc.copy(plain));
            List<com.google.gson.JsonObject> extra = Ui.lore(
                    Ui.line(" ", null),
                    Ui.line("Price: " + Settings.money(price), "gold"),
                    Ui.line("Click to buy", "green"));
            class_1799 tile = Mc.decodeQuiet(sv, Shop.withLore(e.getValue(), extra));
            box.method_5447(slot, Mc.empty(tile) ? plain : tile);
        }
        return box;
    }

    static boolean openRoom(MinecraftServer sv, class_3222 p, String title, int rows,
                            Map<Integer, JsonElement> items, Map<Integer, Store.Cmd> cmds,
                            Map<Integer, Long> prices) {
        final Map<Integer, JsonElement> it = new TreeMap<>(items);
        final Map<Integer, Store.Cmd> cm = new TreeMap<>(cmds);
        final Map<Integer, Long> pr = new TreeMap<>(prices);
        return Mc.open(p, provider(title, (id, inv) -> {
            Map<Integer, class_1799> clean = new TreeMap<>();
            class_1277 b = fillRoom(sv, rows, it, pr, clean);
            return new OmniMenu(id, inv, b, rows, Mode.ROOM, sv, null, cm, pr, clean);
        }));
    }

    static boolean openEdit(MinecraftServer sv, class_3222 p, String title, Store.Chest chest) {
        final Map<Integer, JsonElement> it = new TreeMap<>(chest.items);
        return Mc.open(p, provider(title, (id, inv) ->
                new OmniMenu(id, inv, fill(sv, chest.rows, it), chest.rows, Mode.EDIT, sv, chest, chest.cmds,
                        chest.prices, new TreeMap<>())));
    }

    // ---------- clicks ----------
    @Override
    public class_1799 method_7601(class_1657 player, int slot) { return Mc.air(); }

    @Override
    public boolean method_7597(class_1657 player) { return true; }

    @Override
    public void method_7593(int slotId, int button, class_1713 type, class_1657 player) {
        if (slotId >= 0 && slotId < size) {
            try {
                chestClick(slotId, button, type, player);
            } catch (Exception e) {
                Mc.LOG.error("Chest click error", e);
            }
            if (player.field_7512 == this) method_34252();
            return;
        }
        if (mode == Mode.ROOM && type == class_1713.field_7789) { // drag (quick craft) could spill into the chest
            method_34252();
            return;
        }
        if (type == class_1713.field_7793) { // double-click collect would pull items out of the chest
            method_34252();
            return;
        }
        if (type == class_1713.field_7794 && slotId >= size) { // shift-click from own inventory
            if (mode == Mode.EDIT) moveIn(slotId);
            method_34252();
            return;
        }
        super.method_7593(slotId, button, type, player);
    }

    private void chestClick(int slot, int button, class_1713 type, class_1657 player) {
        class_1799 st = box.method_5438(slot);
        if (mode == Mode.ROOM) {
            if (Mc.empty(st)) return;
            boolean left = type == class_1713.field_7790 || type == class_1713.field_7794;
            if (left) {
                Store.Cmd c = cmds.get(slot);
                if (c != null && !c.steps.isEmpty()) {
                    runCmds(player, c);
                    return;
                }
            }
            Long price = prices.get(slot);
            if (price != null && clean.containsKey(slot)) {
                // server shop slot: only a plain left or shift click buys; nothing is ever copied for free
                if (type == class_1713.field_7790 && button == 0 || type == class_1713.field_7794) buy(player, slot, price);
                return;
            }
            takeCopy(player, st, type, button);
            return;
        }
        // EDIT
        class_1661 inv = player.method_31548();
        if (type == class_1713.field_7790) { // PICKUP
            class_1799 cur = method_34255();
            if (Mc.empty(cur)) {
                if (!Mc.empty(st)) method_34254(Mc.copy(st, button == 1 ? 1 : Mc.count(st)));
            } else if (button == 1) { // right click: put one
                if (!Mc.empty(st) && Mc.same(st, cur) && Mc.count(st) < Mc.max(st)) {
                    st.method_7933(1);
                } else {
                    box.method_5447(slot, Mc.copy(cur, 1));
                }
                cur.method_7934(1);
            } else { // left click: put everything
                box.method_5447(slot, cur);
                method_34254(Mc.air());
            }
        } else if (type == class_1713.field_7794) { // SHIFT: copy to own inventory
            if (!Mc.empty(st)) Mc.give(player, Mc.copy(st));
        } else if (type == class_1713.field_7795) { // Q: delete
            box.method_5447(slot, Mc.air());
        } else if (type == class_1713.field_7791) { // number key / F
            int idx = button == 40 ? 40 : button;
            if (idx >= 0 && idx < inv.method_5439() && (idx < 9 || idx == 40)) {
                class_1799 hb = inv.method_5438(idx);
                if (Mc.empty(hb)) {
                    if (!Mc.empty(st)) inv.method_5447(idx, Mc.copy(st));
                } else {
                    box.method_5447(slot, hb);
                    inv.method_5447(idx, Mc.air());
                }
            }
        }
    }

    private void takeCopy(class_1657 pl, class_1799 st, class_1713 type, int button) {
        if (type == class_1713.field_7790) { // PICKUP
            int want = button == 1 ? 1 : Mc.count(st);
            class_1799 cur = method_34255();
            if (Mc.empty(cur)) {
                method_34254(Mc.copy(st, want));
            } else if (Mc.same(cur, st)) {
                int n = Math.min(Mc.max(cur) - Mc.count(cur), want);
                if (n > 0) cur.method_7933(n);
            }
        } else if (type == class_1713.field_7794) { // SHIFT
            Mc.give(pl, Mc.copy(st));
        } else if (type == class_1713.field_7791) { // number key / F
            int idx = button == 40 ? 40 : button;
            class_1661 inv = pl.method_31548();
            if (idx >= 0 && idx < inv.method_5439() && (idx < 9 || idx == 40) && Mc.empty(inv.method_5438(idx))) {
                inv.method_5447(idx, Mc.copy(st));
            }
        }
    }

    /** Server shop purchase. The money disappears (it is not paid to anyone). */
    private void buy(class_1657 pl, int slot, long price) {
        if (!(pl instanceof class_3222 sp)) return;
        class_1799 item = clean.get(slot);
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
        class_1735 s = method_7611(slotId);
        class_1799 st = s.method_7677();
        if (Mc.empty(st)) return;
        for (int i = 0; i < size; i++) {
            if (Mc.empty(box.method_5438(i))) {
                box.method_5447(i, Mc.copy(st));
                s.method_7673(Mc.air());
                return;
            }
        }
    }

    private void runCmds(class_1657 pl, Store.Cmd c) {
        if (!(pl instanceof class_3222 sp)) return;
        if (c.close) Mc.close(sp);
        Seq.run(server, sp, c.steps, "");
    }

    // ---------- save on close ----------
    @Override
    public void method_7595(class_1657 player) {
        super.method_7595(player);
        if (mode == Mode.EDIT && chest != null) {
            java.util.Map<Integer, JsonElement> before = new java.util.TreeMap<>(chest.items);
            boolean shop = !chest.prices.isEmpty();
            chest.items.clear();
            for (int i = 0; i < size; i++) {
                class_1799 st = box.method_5438(i);
                if (Mc.empty(st)) continue;
                JsonElement j = Mc.encode(server, st);
                if (j == null) { // never lose a configured item because encoding failed: keep what was there, or give it back
                    if (before.containsKey(i)) chest.items.put(i, before.get(i));
                    else if (player instanceof class_3222 sp) Mc.give(sp, st);
                    Mc.LOG.warn("[OmniTools] chest edit: slot {} could not be encoded", i);
                    continue;
                }
                if (shop && Settings.blockShulkerInShopChests && j.toString().contains("shulker_box") && j.toString().contains("minecraft:container")) {
                    // a shulker with contents in a shop would sell a whole inventory for one price
                    if (player instanceof class_3222 sp) {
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
