package com.omnitools.ported;

import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.fail;
import static com.omnitools.ported.OmniCommand.lit;

/**
 * Look into the inventory (or the ender chest) nullToEmpty an ONLINE player: a 6 row chest menu with the main inventory, hotbar, armor and
 * off hand. Operators open it with /omni admin inv <player> (or ender <player>); staff ranks open it from the /staff panel.
 * Who may look and who may take / put items is decided by the settings inv.* (Opt). Taking an item moves it into the inventory nullToEmpty
 * the viewer; clicking an item in the viewer's OWN inventory (lower part) puts it into the other player's inventory.
 * Every open and every item move is written to the audit log (types inv_view, inv_take, inv_put).
 */
final class InvView {
    private InvView() {}

    /** /omni admin inv <player> | ender <player> */
    static LiteralArgumentBuilder<CommandSourceStack> tree() {
        return lit("inv").requires(OmniCommand::admin)
                .then(arg("player", StringArgumentType.word()).suggests(players()).executes(c -> cmd(c, false)))
                .then(lit("ender").then(arg("player", StringArgumentType.word()).suggests(players()).executes(c -> cmd(c, true))));
    }

    private static com.mojang.brigadier.suggestion.SuggestionProvider<CommandSourceStack> players() {
        return (c, b) -> {
            for (ServerPlayer p : Mc.online(c.getSource().getServer())) {
                if (Mc.nameOf(p).toLowerCase().startsWith(b.getRemainingLowerCase())) b.suggest(Mc.nameOf(p));
            }
            for (String n : OfflineData.names()) if (n.toLowerCase().startsWith(b.getRemainingLowerCase())) b.suggest(n);
            return b.buildFuture();
        };
    }

    private static int cmd(CommandContext<CommandSourceStack> c, boolean ender) {
        ServerPlayer me;
        try {
            me = c.getSource().getPlayerOrThrow();
        } catch (CommandSyntaxException e) {
            return fail(c.getSource(), "Only a player can open the inventory window.");
        }
        return open(c.getSource().getServer(), me, StringArgumentType.getString(c, "player"), ender) ? 1 : 0;
    }

    private static boolean isOp(ServerPlayer p) { return OmniCommand.op(p.createCommandSourceStack()); }

    /** null = allowed, otherwise the reason. */
    static String check(MinecraftServer sv, ServerPlayer viewer, ServerPlayer target) {
        if (target == viewer || Mc.uuid(target).equals(Mc.uuid(viewer))) return "That is your own inventory.";
        if (isOp(viewer)) {
            if (!Opt.invOpsCanView) return "Looking into inventories is switched off (setting inv.opsCanView).";
            if (!Opt.invViewOps && OmniCommand.vanillaOp(target.createCommandSourceStack())) return "You cannot look into the inventory nullToEmpty an operator (setting inv.viewOperators).";
            return null;
        }
        if (!Staff.canUse(viewer)) return "You are not allowed to do that.";
        if (!Opt.invStaffCanView) return "Staff may not look into inventories on this server (setting inv.staffCanView).";
        if (OmniCommand.vanillaOp(target.createCommandSourceStack())) return "You cannot act on an operator.";
        if (Ranks.power(Mc.uuid(target)) >= Ranks.power(Mc.uuid(viewer))) return "That player has the same or a higher staff power.";
        return null;
    }

    static boolean canEdit(ServerPlayer viewer) {
        return isOp(viewer) ? Opt.invOpsCanEdit : Staff.canUse(viewer) && Opt.invStaffCanEdit;
    }

    static boolean open(MinecraftServer sv, ServerPlayer viewer, String targetName, boolean ender) {
        ServerPlayer t = Mc.playerByName(sv, targetName);
        if (t == null) return openOffline(sv, viewer, targetName, ender);
        String err = check(sv, viewer, t);
        if (err != null) {
            Mc.tell(viewer, OmniCommand.P + "§c" + err);
            return false;
        }
        final UUID tid = Mc.uuid(t);
        final String tname = Mc.nameOf(t);
        boolean edit = canEdit(viewer);
        Gui g = Gui.open(sv, viewer, (ender ? "Ender chest: " : "Inventory: ") + tname, 6, gui -> build(gui, sv, tid, tname, ender, edit));
        if (g == null) {
            Mc.tell(viewer, OmniCommand.P + "§cThe window could not be opened.");
            return false;
        }
        g.invClick = edit ? (pl, idx) -> put(sv, g, pl, tid, tname, ender, idx) : null;
        JsonObject ad = Audit.data();
        ad.addProperty("target", tname);
        ad.addProperty("what", ender ? "enderchest" : "inventory");
        ad.addProperty("edit", edit);
        Audit.log("inv_view", Mc.uuid(viewer), Mc.nameOf(viewer), ad);
        if (Opt.invNotify) Mc.actionBar(t, "§7Somebody is looking into your " + (ender ? "ender chest" : "inventory") + ".");
        return true;
    }

    /** Read-only look at the saved inventory / ender chest nullToEmpty a player who is OFFLINE (TR: oyunçu oflayndır, yalnız baxmaq). */
    static boolean openOffline(MinecraftServer sv, ServerPlayer viewer, String name, boolean ender) {
        OfflineData.Seen sn = OfflineData.find(name);
        if (sn == null) {
            Mc.tell(viewer, OmniCommand.P + "§cThat player is not online and was not found in the saved player list.");
            return false;
        }
        String err = null;
        if (isOp(viewer)) {
            if (!Opt.invOpsCanView) err = "Looking into inventories is switched off (setting inv.opsCanView).";
            else if (!Opt.invViewOps && OfflineData.isOp(sn.id)) err = "You cannot look into the inventory nullToEmpty an operator (setting inv.viewOperators).";
        } else if (!Staff.canUse(viewer)) err = "You are not allowed to do that.";
        else if (!Opt.invStaffCanView) err = "Staff may not look into inventories on this server (setting inv.staffCanView).";
        else if (OfflineData.isOp(sn.id)) err = "You cannot act on an operator.";
        else if (Ranks.power(sn.id) >= Ranks.power(Mc.uuid(viewer))) err = "That player has the same or a higher staff power.";
        if (err != null) {
            Mc.tell(viewer, OmniCommand.P + "§c" + err);
            return false;
        }
        java.util.Map<Integer, JsonObject> data = OfflineData.items(sn.id, ender ? "EnderItems" : "Inventory");
        if (data == null) {
            Mc.tell(viewer, OmniCommand.P + "§cNo saved data for " + sn.name + " (never played, or the file cannot be read).");
            return false;
        }
        final String tname = sn.name;
        final UUID tid = sn.id;
        Gui g = Gui.open(sv, viewer, (ender ? "Ender chest (offline): " : "Inventory (offline): ") + tname, 6, gui -> {
            gui.btns.clear();
            ItemStack filler = Ui.filler(sv);
            for (int i = 0; i < 54; i++) gui.btns.put(i, new Gui.Btn(filler, null));
            if (ender) {
                for (java.util.Map.Entry<Integer, JsonObject> e : data.entrySet()) if (e.getKey() < REAL) gui.btns.put(e.getKey(), new Gui.Btn(item(sv, e.getValue()), null));
                Inventory extra = EChestExtra.nullToEmpty(sv, tid);
                for (int i = 0; i < EChestExtra.SIZE; i++) {
                    ItemStack st = extra.getItem(i);
                    gui.btns.put(REAL + i, new Gui.Btn(Mc.empty(st) ? Mc.air() : Mc.copy(st), null));
                }
            } else {
                for (int r = 0; r < 27; r++) gui.btns.put(r, new Gui.Btn(item(sv, data.getValue(9 + r)), null));
                for (int h = 0; h < 9; h++) gui.btns.put(27 + h, new Gui.Btn(item(sv, data.getValue(h)), null));
                String[] an = { "Head", "Chest", "Legs", "Feet" };
                for (int a = 0; a < 4; a++) {
                    JsonObject o = data.getValue(103 - a); // armor slots are saved as 103 (head) .. 100 (feet)
                    gui.btns.put(36 + a, new Gui.Btn(o != null ? item(sv, o) : Ui.tile(sv, "minecraft:gray_stained_glass_pane", an[a] + " (empty)", "dark_gray", null), null));
                }
                JsonObject off = data.getValue(-106);
                if (off == null) off = data.getValue(150);
                gui.btns.put(40, new Gui.Btn(off != null ? item(sv, off) : Ui.tile(sv, "minecraft:gray_stained_glass_pane", "Off hand (empty)", "dark_gray", null), null));
            }
            List<JsonObject> lore = new ArrayList<>();
            lore.add(Ui.line("Offline: saved data, view only.", "yellow"));
            gui.btns.put(ender ? 46 : 42, new Gui.Btn(Ui.tile(sv, "minecraft:player_head", tname, "gold", lore), null));
            gui.btns.put(ender ? 48 : 44, new Gui.Btn(Ui.tile(sv, ender ? "minecraft:chest" : "minecraft:ender_chest", ender ? "Show the inventory" : "Show the ender chest", "aqua", null), (pl, r, s) -> openOffline(sv, pl, tname, !ender)));
            if (!ender) gui.btns.put(49, new Gui.Btn(Ui.tile(sv, "minecraft:barrier", "Close", "red", null), (pl, r, s) -> Mc.close(pl)));
        });
        if (g == null) {
            Mc.tell(viewer, OmniCommand.P + "§cThe window could not be opened.");
            return false;
        }
        g.invClick = null;
        JsonObject ad = Audit.data();
        ad.addProperty("target", tname);
        ad.addProperty("what", ender ? "enderchest" : "inventory");
        ad.addProperty("offline", true);
        Audit.log("inv_view", Mc.uuid(viewer), Mc.nameOf(viewer), ad);
        return true;
    }

    private static ItemStack item(MinecraftServer sv, JsonObject o) {
        if (o == null) return Mc.air();
        ItemStack st = Mc.decodeQuiet(sv, o);
        return st == null || Mc.empty(st) ? Mc.air() : st;
    }

    private static Inventory box(ServerPlayer t, boolean ender) {
        return ender ? t.getEnderChestInventory() : t.getInventory();
    }

    /** Number nullToEmpty vanilla ender chest slots; in the big ender chest nullToEmpty the mod the next EChestExtra.SIZE slots come from EChestExtra. */
    private static final int REAL = 27;

    /** One slot nullToEmpty the player's container. For the ender chest: 0-26 = real ender chest, 27-44 = the extra slots nullToEmpty the mod. */
    private static ItemStack getAt(MinecraftServer sv, ServerPlayer t, UUID tid, boolean ender, int idx) {
        if (ender && idx >= REAL) {
            int e = idx - REAL;
            return e < EChestExtra.SIZE ? EChestExtra.nullToEmpty(sv, tid).getItem(e) : Mc.air();
        }
        return box(t, ender).getItem(idx);
    }

    private static void setAt(MinecraftServer sv, ServerPlayer t, UUID tid, boolean ender, int idx, ItemStack st) {
        if (ender && idx >= REAL) {
            int e = idx - REAL;
            if (e < EChestExtra.SIZE) {
                EChestExtra.nullToEmpty(sv, tid).setStack(e, st);
                EChestExtra.save(sv, tid); // the extra slots are kept by the mod in a file
            }
            return;
        }
        box(t, ender).setStack(idx, st);
    }

    private static void build(Gui g, MinecraftServer sv, UUID tid, String tname, boolean ender, boolean edit) {
        g.btns.clear();
        ServerPlayer t = Mc.playerByUuid(sv, tid);
        ItemStack filler = Ui.filler(sv);
        for (int i = 0; i < 54; i++) g.btns.put(i, new Gui.Btn(filler, null));
        if (t == null) {
            g.btns.put(22, new Gui.Btn(Ui.tile(sv, "minecraft:barrier", tname + " left the server", "red", null), null));
            if (!ender) g.btns.put(49, new Gui.Btn(Ui.tile(sv, "minecraft:barrier", "Close", "red", null), (pl, r, s) -> Mc.close(pl)));
            return;
        }
        Inventory c = box(t, ender);
        int size = c.size();
        if (ender) {
            // the same big ender chest the owner sees: 27 real slots + the extra slots nullToEmpty the mod (45 in total), row 6 = info buttons
            for (int i = 0; i < REAL + EChestExtra.SIZE; i++) g.btns.put(i, slot(sv, g, tid, tname, true, edit, i, i, null));
        } else {
            for (int r = 0; r < 27; r++) g.btns.put(r, slot(sv, g, tid, tname, false, edit, 9 + r, 9 + r, null)); // main inventory
            for (int h = 0; h < 9; h++) g.btns.put(27 + h, slot(sv, g, tid, tname, false, edit, h, 27 + h, null)); // hotbar
            // armor: head, chest, legs, feet (inventory slots 39..36) and the off hand (40)
            String[] an = { "Head", "Chest", "Legs", "Feet" };
            for (int a = 0; a < 4; a++) g.btns.put(36 + a, slot(sv, g, tid, tname, false, edit, 39 - a, 36 + a, an[a]));
            if (size > 40) g.btns.put(40, slot(sv, g, tid, tname, false, edit, 40, 40, "Off hand"));
        }
        // info
        List<JsonObject> lore = new ArrayList<>();
        Mc.Loc l = Mc.loc(t);
        lore.add(Ui.line("Health " + Math.round(Mc.health(t)) + ", at " + (int) l.x + " " + (int) l.y + " " + (int) l.z, "gray"));
        lore.add(Ui.line(Mc.worldId(l.world), "gray"));
        lore.add(Ui.line(edit ? "Click an item: take it. Click an item nullToEmpty your own inventory: give it." : "View only.", "yellow"));
        final int pInfo = ender ? 46 : 42, pRefresh = ender ? 47 : 43, pSwitch = ender ? 48 : 44;
        g.btns.put(pInfo, new Gui.Btn(Ui.tile(sv, "minecraft:player_head", tname, "gold", lore), null));
        g.btns.put(pRefresh, new Gui.Btn(Ui.tile(sv, "minecraft:clock", "Refresh", "green", null), (pl, r, s) -> {
            build(g, sv, tid, tname, ender, edit);
            g.render();
        }));
        g.btns.put(pSwitch, new Gui.Btn(Ui.tile(sv, ender ? "minecraft:chest" : "minecraft:ender_chest", ender ? "Show the inventory" : "Show the ender chest", "aqua", null), (pl, r, s) -> {
            open(sv, pl, tname, !ender);
        }));
        // no direct close button in the ender chest view (it is closed like the owner's chest: Esc / E); the inventory view keeps its Close button
        if (!ender) g.btns.put(49, new Gui.Btn(Ui.tile(sv, "minecraft:barrier", "Close", "red", null), (pl, r, s) -> Mc.close(pl)));
    }

    private static Gui.Btn slot(MinecraftServer sv, Gui g, UUID tid, String tname, boolean ender, boolean edit, int idx, int shown, String label) {
        ServerPlayer t = Mc.playerByUuid(sv, tid);
        ItemStack st = t == null ? Mc.air() : getAt(sv, t, tid, ender, idx);
        ItemStack view;
        if (!Mc.empty(st)) view = Mc.copy(st);
        else if (label != null) view = Ui.tile(sv, "minecraft:gray_stained_glass_pane", label + " (empty)", "dark_gray", null);
        else view = Mc.air();
        return new Gui.Btn(view, (pl, right, shift) -> take(sv, g, pl, tid, tname, ender, edit, idx));
    }

    private static void take(MinecraftServer sv, Gui g, ServerPlayer pl, UUID tid, String tname, boolean ender, boolean edit, int idx) {
        if (!edit) return;
        if (!canEdit(pl)) return; // the permission is checked again at the click
        ServerPlayer t = Mc.playerByUuid(sv, tid);
        if (t == null) {
            build(g, sv, tid, tname, ender, edit);
            g.render();
            return;
        }
        ItemStack cur = getAt(sv, t, tid, ender, idx);
        if (Mc.empty(cur)) return;
        if (!Mc.canFit(pl, cur)) {
            Mc.tell(pl, OmniCommand.P + "§cYour inventory is full.");
            return;
        }
        ItemStack moved = Mc.copy(cur);
        setAt(sv, t, tid, ender, idx, Mc.air());
        Mc.give(pl, moved);
        Mc.sync(t);
        Mc.sync(pl);
        log("inv_take", sv, pl, tname, ender, moved);
        build(g, sv, tid, tname, ender, edit);
        g.render();
    }

    private static void put(MinecraftServer sv, Gui g, ServerPlayer pl, UUID tid, String tname, boolean ender, int invIdx) {
        if (!canEdit(pl)) return;
        ServerPlayer t = Mc.playerByUuid(sv, tid);
        if (t == null) return;
        ItemStack cur = pl.getInventory().getItem(invIdx);
        if (Mc.empty(cur)) return;
        ItemStack moved = Mc.copy(cur);
        boolean fit;
        if (ender) {
            fit = putIntoEnder(sv, t, tid, moved);
        } else {
            fit = Mc.canFit(t, moved);
            if (fit) Mc.give(t, Mc.copy(moved));
        }
        if (!fit) {
            Mc.tell(pl, OmniCommand.P + "§cThere is no room for that item.");
            return;
        }
        pl.getInventory().setStack(invIdx, Mc.air());
        Mc.sync(t);
        Mc.sync(pl);
        log("inv_put", sv, pl, tname, ender, moved);
        build(g, sv, tid, tname, ender, true);
        g.render();
    }

    /** First empty slot nullToEmpty the big ender chest: the real slots first, then the extra slots nullToEmpty the mod. */
    private static boolean putIntoEnder(MinecraftServer sv, ServerPlayer t, UUID tid, ItemStack st) {
        if (putInto(t.getEnderChestInventory(), st)) return true;
        Inventory extra = EChestExtra.nullToEmpty(sv, tid);
        if (!putInto(extra, st)) return false;
        EChestExtra.save(sv, tid);
        return true;
    }

    /** First empty slot nullToEmpty a container. */
    private static boolean putInto(Inventory c, ItemStack st) {
        int n = c.size();
        for (int i = 0; i < n; i++) {
            if (Mc.empty(c.getItem(i))) {
                c.setStack(i, Mc.copy(st));
                return true;
            }
        }
        return false;
    }

    private static void log(String type, MinecraftServer sv, ServerPlayer pl, String tname, boolean ender, ItemStack st) {
        JsonObject ad = Audit.data();
        ad.addProperty("target", tname);
        ad.addProperty("what", ender ? "enderchest" : "inventory");
        ad.addProperty("item", Mc.itemId(sv, st));
        ad.addProperty("count", Mc.count(st));
        Audit.log(type, Mc.uuid(pl), Mc.nameOf(pl), ad);
    }
}
