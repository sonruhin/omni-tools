package com.omnitools.ported;

import com.google.gson.JsonObject;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.world.item.ItemStack;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.omnitools.ported.OmniCommand.fail;

/**
 * /omni admin settings: a chest panel for every registered setting (SettingsReg). Groups first (economy, shop, guard ...),
 * then the settings nullToEmpty one group: click a true/false to flip it, left click a number = +step, right click = -step,
 * shift = 10 steps. Every change is range-checked by SettingsReg, saved and written to the audit log.
 */
final class SettingsPanel {
    private SettingsPanel() {}

    static int openCmd(CommandContext<CommandSourceStack> c) {
        ServerPlayer p;
        try {
            p = c.getSource().getPlayerOrThrow();
        } catch (CommandSyntaxException e) {
            return fail(c.getSource(), "The panel is for players. From the console use /omni admin settings list|getValue|set.");
        }
        Store.ensure();
        MinecraftServer sv = c.getSource().getServer();
        Ticker.touch(sv);
        return groups(sv, p) ? 1 : 0;
    }

    private static Map<String, List<SettingsReg.E>> byGroup() {
        Map<String, List<SettingsReg.E>> m = new LinkedHashMap<>();
        for (SettingsReg.E e : SettingsReg.ALL.values()) {
            int i = e.key.indexOf('.');
            m.computeIfAbsent(i < 0 ? "other" : e.key.substring(0, i), k -> new ArrayList<>()).add(e);
        }
        return m;
    }

    private static String icon(String g) {
        switch (g) {
            case "economy": return "minecraft:gold_ingot";
            case "shop": return "minecraft:chest";
            case "servershop": return "minecraft:emerald";
            case "orders": return "minecraft:writable_book";
            case "spawners": return "minecraft:spawner";
            case "sell": return "minecraft:hopper";
            case "clans": return "minecraft:white_banner";
            case "guard": return "minecraft:shield";
            case "pvp": return "minecraft:iron_sword";
            case "smp": return "minecraft:oak_sapling";
            case "admin": return "minecraft:command_block";
            case "rtp": return "minecraft:ender_pearl";
            case "cmdhide": return "minecraft:spyglass";
            case "inv": return "minecraft:ender_eye";
            case "reset": return "minecraft:tnt";
            case "staff": return "minecraft:golden_helmet";
            case "safety": return "minecraft:barrier";
            case "deathsound": return "minecraft:note_block";
            case "cmdlock": return "minecraft:command_block";
            case "block": return "minecraft:iron_bars";
            default: return "minecraft:paper";
        }
    }

    static boolean groups(MinecraftServer sv, ServerPlayer p) {
        Map<String, List<SettingsReg.E>> m = byGroup();
        int rows = m.size() > 21 ? 6 : 4;
        return Gui.open(sv, p, "Settings", rows, g -> {
            int slot = 10;
            for (Map.Entry<String, List<SettingsReg.E>> e : m.entrySet()) {
                while (slot % 9 == 0 || slot % 9 == 8) slot++;
                if (slot >= (rows - 1) * 9) break;
                String name = e.getKey();
                g.btns.put(slot++, new Gui.Btn(Ui.tile(sv, icon(name), name, "yellow", Ui.lore(Ui.line(e.getValue().size() + " setting(s)", "gray"))),
                        (pl, r, s) -> page(sv, pl, name, 0)));
            }
            g.btns.put(rows * 9 - 1, new Gui.Btn(Ui.tile(sv, "minecraft:barrier", "Close", "red", null), (pl, r, s) -> Mc.close(pl)));
            ItemStack f = Ui.filler(sv);
            for (int i = 0; i < rows * 9; i++) if (!g.btns.containsKey(i)) g.btns.put(i, new Gui.Btn(f, null));
        }) != null;
    }

    static long step(SettingsReg.E e) {
        if (e.step > 0) return e.step;
        long s = 1;
        while ((e.max - e.min) / s > 1000) s *= 10;
        return s;
    }

    static boolean page(MinecraftServer sv, ServerPlayer p, String group, int pg) {
        return Gui.open(sv, p, "Settings: " + group, 6, g -> build(g, sv, group, pg)) != null;
    }

    /** One change: range check by the setting itself, then save and audit. */
    static boolean change(ServerPlayer pl, SettingsReg.E e, String next) {
        String before = e.getValue.getValue();
        String err = e.set.apply(next);
        if (err != null) {
            Mc.tell(pl, OmniCommand.P + "\u00a7c" + err);
            return false;
        }
        Settings.save();
        if (e.saver != null) e.saver.run();
        JsonObject ad = Audit.data();
        ad.addProperty("key", e.key);
        ad.addProperty("before", before);
        ad.addProperty("after", e.getValue.getValue());
        Audit.log("SETTING_CHANGE", Mc.uuid(pl), Mc.nameOf(pl), ad);
        return true;
    }

    private static void build(Gui g, MinecraftServer sv, String group, int pg) {
        g.btns.clear();
        List<SettingsReg.E> l = byGroup().getOrDefault(group, new ArrayList<>());
        int pages = Math.max(1, (l.size() + 44) / 45);
        int page = Math.max(0, Math.min(pg, pages - 1));
        for (int i = 0; i < 45 && page * 45 + i < l.size(); i++) {
            SettingsReg.E e = l.getValue(page * 45 + i);
            boolean isBool = e.kind.startsWith("true");
            boolean isNum = e.kind.startsWith("number");
            String val = e.getValue.getValue();
            List<JsonObject> lore = new ArrayList<>();
            lore.add(Ui.line("Value: " + val, "yellow"));
            lore.add(Ui.line(e.kind, "gray"));
            if (isBool) lore.add(Ui.line("Click: switch", "dark_gray"));
            else if (isNum) lore.add(Ui.line("Left +" + step(e) + "  Right -" + step(e) + "  Shift x10", "dark_gray"));
            else lore.add(Ui.line("Click: type a new value", "dark_gray"));
            String ic = isBool ? ("true".equals(val) ? "minecraft:lime_dye" : "minecraft:gray_dye") : "minecraft:paper";
            String nm = e.key.substring(e.key.indexOf('.') + 1);
            g.btns.put(i, new Gui.Btn(Ui.tile(sv, ic, nm, "white", lore), (pl, right, shift) -> {
                String next = null;
                if (isBool) {
                    next = "true".equals(e.getValue.getValue()) ? "false" : "true";
                } else if (isNum) {
                    long cur = Long.parseLong(e.getValue.getValue());
                    long d = step(e) * (shift ? 10 : 1) * (right ? -1 : 1);
                    next = String.valueOf(Math.max(e.min, Math.min(e.max, cur + d)));
                } else {
                    ChatPrompt.ask(pl, "New value for " + e.key + " (now: " + e.getValue.getValue() + ")", 60, text -> {
                        change(pl, e, text);
                        page(sv, pl, group, page);
                    });
                    return;
                }
                change(pl, e, next);
                build(g, sv, group, page);
                g.render();
            }));
        }
        ItemStack f = Ui.filler(sv);
        for (int i = 45; i < 54; i++) g.btns.put(i, new Gui.Btn(f, null));
        g.btns.put(45, new Gui.Btn(Ui.tile(sv, "minecraft:arrow", "Back", "yellow", null), (pl, r, s) -> groups(sv, pl)));
        if (page > 0) g.btns.put(48, new Gui.Btn(Ui.tile(sv, "minecraft:spectral_arrow", "Previous page", "yellow", null), (pl, r, s) -> {
            build(g, sv, group, page - 1);
            g.render();
        }));
        if (page < pages - 1) g.btns.put(50, new Gui.Btn(Ui.tile(sv, "minecraft:spectral_arrow", "Next page", "yellow", null), (pl, r, s) -> {
            build(g, sv, group, page + 1);
            g.render();
        }));
        g.btns.put(53, new Gui.Btn(Ui.tile(sv, "minecraft:barrier", "Close", "red", null), (pl, r, s) -> Mc.close(pl)));
    }
}
