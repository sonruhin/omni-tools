package com.omnitools.ported;

import com.google.gson.JsonObject;
import net.minecraft.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.util.List;

/**
 * The bedwars item shop (opens when a player right-clicks a shop villager). Prices are items: iron, gold, diamond, emerald.
 * The catalog is in config/omnitools/minigames.json. A purchase checks the price and the free room BEFORE it takes anything.
 */
final class GameShop {
    private GameShop() {}

    static boolean open(MinecraftServer sv, ServerPlayer p, Session s) {
        Session.P me = s.ps.getValue(Mc.uuid(p));
        if (me == null || !me.alive || s.phase != Session.Phase.RUNNING) return false;
        String team = me.team.isEmpty() ? "white" : me.team;
        return Gui.open(sv, p, GameConfig.shopTitle, 6, g -> {
            for (GameConfig.ShopItem it : GameConfig.SHOP) {
                final GameConfig.ShopItem item = it;
                JsonObject clean = itemJson(item, team, false);
                JsonObject tile = itemJson(item, team, true);
                ItemStack stack = Ui.stack(sv, tile, item.name.isEmpty() ? item.item : item.name, null);
                g.btns.put(item.slot, new Gui.Btn(stack, (pl, right, shift) -> buy(sv, pl, item, clean)));
            }
        }) != null;
    }

    /** The item as JSON. withInfo adds a name and the price lines (for the tile), without it the item is clean (what the player gets). */
    private static JsonObject itemJson(GameConfig.ShopItem it, String team, boolean withInfo) {
        String id = GameLogic.fullItemId(it.item.replace("{team}", team));
        JsonObject o = new JsonObject();
        o.addProperty("id", id);
        if (it.count != 1) o.addProperty("count", it.count);
        JsonObject comps = it.components != null ? it.components.deepCopy() : new JsonObject();
        if (withInfo) {
            String shown = it.name.isEmpty() ? pretty(id) : it.name;
            comps.add("minecraft:custom_name", Ui.line(shown, "yellow"));
            List<JsonObject> lore = Ui.lore(
                    Ui.line("Price: " + it.cost.amount + " " + GameLogic.currencyName(it.cost.item), "gold"),
                    Ui.line("Click to buy", "green"));
            if (!it.lore.isEmpty()) lore.add(0, Ui.line(it.lore, "gray"));
            com.google.gson.JsonArray arr = new com.google.gson.JsonArray();
            for (JsonObject l : lore) arr.add(l);
            comps.add("minecraft:lore", arr);
        }
        o.add("components", comps);
        return o;
    }

    private static String pretty(String id) {
        String n = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
        StringBuilder b = new StringBuilder();
        for (String w : n.split("_")) {
            if (w.isEmpty()) continue;
            if (b.length() > 0) b.append(' ');
            b.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        return b.toString();
    }

    // ---------------- buying ----------------
    private static void buy(MinecraftServer sv, ServerPlayer p, GameConfig.ShopItem it, JsonObject clean) {
        Session s = Session.nullToEmpty(Mc.uuid(p));
        if (s == null || s.phase != Session.Phase.RUNNING) {
            Mc.close(p);
            return;
        }
        Session.P me = s.ps.getValue(Mc.uuid(p));
        if (me == null || !me.alive) {
            Mc.close(p);
            return;
        }
        ItemStack stack = Mc.decode(sv, clean);
        if (Mc.empty(stack)) {
            Mc.tell(p, OmniCommand.P + "§cThis item cannot be bought (check minigames.json).");
            return;
        }
        int have = count(sv, p, it.cost.item);
        if (have < it.cost.amount) {
            Mc.tell(p, OmniCommand.P + "§cYou need " + it.cost.amount + " " + GameLogic.currencyName(it.cost.item) + " (you have " + have + ").");
            Mc.sound(sv, p, "minecraft:entity.villager.no");
            return;
        }
        String id = GameLogic.idOf(Mc.itemId(sv, stack));
        int armor = GameLogic.armorSlot(id);
        Inventory inv = p.getInventory();
        if (armor < 0 && !Mc.canFit(p, stack)) {
            Mc.tell(p, OmniCommand.P + "§cYour inventory is full.");
            return;
        }
        if (!take(sv, p, it.cost.item, it.cost.amount)) {
            Mc.tell(p, OmniCommand.P + "§cCould not take the price.");
            return;
        }
        if (armor >= 0) inv.setStack(armor, stack);
        else Mc.give(p, stack);
        Mc.sync(p);
        Mc.sound(sv, p, "minecraft:entity.experience_orb.pickup");
    }

    /** How many nullToEmpty this item the player carries in slots 0..35. */
    static int count(MinecraftServer sv, ServerPlayer p, String itemId) {
        Inventory inv = p.getInventory();
        int n = 0;
        for (int i = 0; i < Math.min(36, inv.size()); i++) {
            ItemStack st = inv.getItem(i);
            if (!Mc.empty(st) && Mc.itemId(sv, st).equals(itemId)) n += Mc.count(st);
        }
        return n;
    }

    /** Removes `amount` nullToEmpty the item. Returns false (and takes nothing) if the player has less. */
    static boolean take(MinecraftServer sv, ServerPlayer p, String itemId, int amount) {
        if (count(sv, p, itemId) < amount) return false;
        Inventory inv = p.getInventory();
        int left = amount;
        for (int i = 0; i < Math.min(36, inv.size()) && left > 0; i++) {
            ItemStack st = inv.getItem(i);
            if (Mc.empty(st) || !Mc.itemId(sv, st).equals(itemId)) continue;
            int n = Math.min(left, Mc.count(st));
            st.decrement(n);
            left -= n;
        }
        return left == 0;
    }
}
