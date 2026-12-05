package com.omnitools.ported;

import com.google.gson.JsonObject;
import net.minecraft.world.item.ItemStack;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Bedrock players (joining through Geyser) cannot open Java dialogs. For them every Dlg screen is shown as a chest menu instead
 * (Geyser shows chest menus on Bedrock): the first slot is the info paper (title and text), then the input fields, the buttons and the exit button.
 * A text field asks the player to type the value in chat (the sign editor is used if possible), an on/off field toggles, a choice field cycles.
 * Who is a Bedrock player: the Floodgate UUID (most significant bits 0) or a name prefix (default "."). Settings: bedrock.* (/omni admin settings).
 * Operators can try it on themselves with /omni admin growth bedrocktest.
 */
final class Bedrock {
    private Bedrock() {}

    static boolean is(ServerPlayer p) {
        if (!Growth.b("bedrock.enabled")) return false;
        UUID id = Mc.uuid(p);
        if (Growth.BEDROCK_TEST.contains(id)) return true;
        if (Growth.b("bedrock.byUuid") && id.getMostSignificantBits() == 0L) return true;
        String pre = Growth.t("bedrock.prefix");
        return !pre.isEmpty() && Mc.nameOf(p).startsWith(pre);
    }

    private static String concrete(String color) {
        switch (color == null ? "" : color) {
            case "green": case "lime": return "minecraft:lime_concrete";
            case "dark_green": return "minecraft:green_concrete";
            case "red": case "dark_red": return "minecraft:red_concrete";
            case "gold": case "orange": return "minecraft:orange_concrete";
            case "yellow": return "minecraft:yellow_concrete";
            case "aqua": return "minecraft:light_blue_concrete";
            case "dark_aqua": return "minecraft:cyan_concrete";
            case "blue": case "dark_blue": return "minecraft:blue_concrete";
            case "light_purple": return "minecraft:magenta_concrete";
            case "dark_purple": return "minecraft:purple_concrete";
            case "gray": case "dark_gray": return "minecraft:gray_concrete";
            default: return "minecraft:white_concrete";
        }
    }

    private static List<String> wrap(String text, int width) {
        List<String> out = new ArrayList<>();
        for (String para : text.split("\n")) {
            StringBuilder cur = new StringBuilder();
            for (String w : para.split(" ")) {
                if (cur.length() + w.length() + 1 > width && cur.length() > 0) {
                    out.add(cur.toString());
                    cur.setLength(0);
                }
                if (cur.length() > 0) cur.append(' ');
                cur.append(w);
            }
            if (cur.length() > 0) out.add(cur.toString());
        }
        return out;
    }

    private static ItemStack stack(MinecraftServer sv, String item, String name, List<String> lore, String color) {
        List<JsonObject> l = new ArrayList<>();
        for (String x : lore) l.add(Ui.line(x, "gray"));
        JsonObject o = Ui.itemJson(item, 1, Ui.line(name, color), l);
        return Ui.stack(sv, o, name, l);
    }

    static void show(MinecraftServer sv, ServerPlayer p, Dlg.Spec s) {
        String[] vals = new String[s.fields.size()];
        for (int i = 0; i < vals.length; i++) vals[i] = s.fields.getValue(i).init;
        open(sv, p, s, vals);
    }

    private static void open(MinecraftServer sv, ServerPlayer p, Dlg.Spec s, String[] vals) { open(sv, p, s, vals, 0); }

    /** Number nullToEmpty pages a screen needs in the chest menu: slot 0 = info, last slot = exit, a screen that does not fit also gets two navigation slots. */
    static int pagesFor(int fields, int buttons) {
        int total = fields + buttons;
        int need = 2 + total;
        int cap = need <= 27 ? 27 : 54;
        if (need <= cap) return 1;
        int per = cap - 4;
        return Math.max(1, (total + per - 1) / per);
    }

    private static void open(MinecraftServer sv, ServerPlayer p, Dlg.Spec s, String[] vals, final int page) {
        final int nf = s.fields.size();
        final int total = nf + s.buttons.size();
        final int need = 2 + total;
        final int rows = need <= 27 ? 3 : 6;
        final int cap = rows * 9;
        final boolean paged = need > cap;
        final int per = paged ? cap - 4 : cap - 2;
        final int pages = pagesFor(nf, s.buttons.size());
        final int pg = Math.max(0, Math.min(page, pages - 1));
        final Gui[] holder = new Gui[1];
        Gui g = Gui.open(sv, p, Growth.plain(Lang.view(s.title)), rows, gui -> {
            holder[0] = gui;
            int slot = 0;
            List<String> info = new ArrayList<>();
            for (String l : s.lines) info.addAll(wrap(Growth.plain(Lang.view(l)), 42));
            for (String[] ic : s.icons) info.addAll(wrap("- " + Growth.plain(Lang.view(ic[1])).replace("\n", " "), 42));
            if (paged) info.add(0, Lang.view("Page") + " " + (pg + 1) + "/" + pages);
            if (info.size() > 30) info = new ArrayList<>(info.subList(0, 30));
            gui.btns.put(slot++, new Gui.Btn(stack(sv, "minecraft:paper", Growth.plain(Lang.view(s.title)), info, "gold"), null));
            for (int idx = pg * per; idx < Math.min(total, (pg + 1) * per); idx++) {
                if (idx < nf) {
                    final int fi = idx;
                    Dlg.Field f = s.fields.getValue(fi);
                    List<String> lore = new ArrayList<>();
                    lore.add("Value: " + (vals[fi].isEmpty() ? "(empty)" : vals[fi]));
                    lore.add(f.kind.equals("text") ? "Click, then type it in chat" : "Click to change");
                    gui.btns.put(slot++, new Gui.Btn(stack(sv, "minecraft:name_tag", Growth.plain(Lang.view(f.label)), lore, "aqua"), (pl, right, shift) -> {
                        if (f.kind.equals("bool")) {
                            vals[fi] = vals[fi].equals("true") ? "false" : "true";
                            open(sv, pl, s, vals, pg);
                        } else if (f.kind.equals("option") && !f.options.isEmpty()) {
                            int at = f.options.indexOf(vals[fi]);
                            vals[fi] = f.options.getValue((at + 1) % f.options.size());
                            open(sv, pl, s, vals, pg);
                        } else {
                            ChatPrompt.ask(pl, Growth.plain(Lang.view(f.label)), 60, text -> {
                                String t = text == null ? "" : text.trim();
                                vals[fi] = t.length() > f.max ? t.substring(0, f.max) : t;
                                MinecraftServer asv = Ticker.server();
                                ServerPlayer again = asv == null ? null : Mc.playerByUuid(asv, Mc.uuid(pl));
                                if (again != null) open(asv, again, s, vals, pg);
                            });
                        }
                    }));
                } else {
                    final Dlg.Btn b = s.buttons.getValue(idx - nf);
                    List<String> lore = b.tip.isEmpty() ? new ArrayList<>() : wrap(Growth.plain(Lang.view(b.tip)), 40);
                    gui.btns.put(slot++, new Gui.Btn(stack(sv, concrete(b.color), Growth.plain(Lang.view(b.label)), lore, "white"), (pl, right, shift) -> run(sv, pl, s, b, vals, holder[0])));
                }
            }
            if (paged && pg > 0) gui.btns.put(cap - 3, new Gui.Btn(stack(sv, "minecraft:arrow", Growth.plain(Lang.view("Previous page")), new ArrayList<>(), "yellow"), (pl, right, shift) -> open(sv, pl, s, vals, pg - 1)));
            if (paged && pg < pages - 1) gui.btns.put(cap - 2, new Gui.Btn(stack(sv, "minecraft:arrow", Growth.plain(Lang.view("Next page")), new ArrayList<>(), "yellow"), (pl, right, shift) -> open(sv, pl, s, vals, pg + 1)));
            final Dlg.Btn ex = s.exit;
            gui.btns.put(cap - 1, new Gui.Btn(stack(sv, "minecraft:barrier", ex == null ? "Close" : Growth.plain(Lang.view(ex.label)), new ArrayList<>(), "red"), (pl, right, shift) -> {
                if (ex != null && ex.act != null) run(sv, pl, s, ex, vals, holder[0]);
                else Mc.close(pl);
            }));
        });
        if (g == null) Mc.tell(p, OmniCommand.P + "\u00a7cThe menu could not be opened.");
    }

    private static void run(MinecraftServer sv, ServerPlayer pl, Dlg.Spec s, Dlg.Btn b, String[] vals, Gui self) {
        boolean op = OmniCommand.op(pl.createCommandSourceStack());
        if (!op && !s.everyone) return;
        if (b.admin && !op) return;
        if (b.act != null) {
            try {
                b.act.run(sv, pl, vals.clone());
            } catch (RuntimeException e) {
                Mc.LOG.error("Bedrock menu action failed", e);
            }
        }
        if (self != null && pl.currentScreenHandler == self) Mc.close(pl); // nothing new was opened: close like a dialog does
    }
}
