package com.omnitools.ported;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.world.item.ItemStack;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.fail;
import static com.omnitools.ported.OmniCommand.lit;
import static com.omnitools.ported.OmniCommand.str;

/**
 * Lucky Wheel. 100% server side: a chest menu whose border ring spins (the vanilla client needs no mod), plus a floating
 * text above the spinner so everybody around sees it, plus a chat line for everybody. Other players can watch the same
 * animation live with /wheel watch <player>. The prize is drawn BEFORE the animation with a secure random generator.
 * Config: config/omnitools/wheel.json (cost, cooldown, speed, prizes with weight = chance).
 */
final class Wheel {
    static final Path FILE = Store.DIR.resolve("wheel.json");
    private static final SecureRandom RND = new SecureRandom();
    private static final int[] RING = { 0, 1, 2, 3, 4, 5, 6, 7, 8, 17, 26, 25, 24, 23, 22, 21, 20, 19, 18, 9 };
    private static final String[] GLASS = { "red", "orange", "yellow", "lime", "cyan", "light_blue", "purple", "magenta" };

    static final class Prize {
        String id = "", name = "", type = "coins", item = "minecraft:diamond", command = "", icon = "minecraft:gold_nugget";
        long weight = 10, amount = 1;
        int count = 1;
        boolean enabled = true;
    }

    private static final class View {
        final ServerPlayer p;
        final Gui g;

        View(ServerPlayer p, Gui g) {
            this.p = p;
            this.g = g;
        }
    }

    private static final class Spin {
        final UUID id;
        final String name;
        final Prize prize;
        final int[] cellPrize = new int[RING.length];
        final List<View> views = new ArrayList<>();
        int step, total, pos;
        final String tag;

        Spin(UUID id, String name, Prize prize, String tag) {
            this.id = id;
            this.name = name;
            this.prize = prize;
            this.tag = tag;
        }
    }

    static final List<Prize> PRIZES = new ArrayList<>();
    static boolean enabled = true;
    static boolean broadcastSystemMessage = true;
    static long cost = 1;
    static int cooldown = 0;
    static int speed = 100; // percent
    /** dialog = round wheel in a dialog window, chest = ring in a big chest menu */
    static String mode = "dialog";
    private static final Map<UUID, Spin> SPINS = new HashMap<>();
    private static final Map<UUID, Long> LAST = new HashMap<>();
    private static int tagSeq;

    private Wheel() {}

    // ================= helpers =================
    static Prize prize(String id) {
        for (Prize p : PRIZES) if (p.id.equalsIgnoreCase(id)) return p;
        return null;
    }

    private static List<Prize> active() {
        List<Prize> l = new ArrayList<>();
        for (Prize p : PRIZES) if (p.enabled && p.weight > 0) l.add(p);
        return l;
    }

    static String describe(Prize p) {
        switch (p.type) {
            case "coins": return Coins.text(p.amount);
            case "shards": return Shards.text(p.amount);
            case "money": return Settings.money(p.amount);
            case "item": return p.count + "x " + (p.name.isEmpty() ? p.item : LegacyText.strip(LegacyText.normalize(p.name)));
            default: return p.type.equals("nothing") ? "nothing" : LegacyText.strip(LegacyText.normalize(p.name));
        }
    }

    private static String title(Prize p) { return LegacyText.normalize(p.name.isEmpty() ? describe(p) : p.name); }

    static Prize drawPrize() { return draw(); }

    static Long lastSpin(UUID id) { return LAST.getValue(id); }

    static void markSpin(UUID id, long t) { LAST.put(id, t); }

    private static Prize draw() {
        List<Prize> a = active();
        if (a.isEmpty()) return null;
        long sum = 0;
        for (Prize p : a) sum += p.weight;
        long r = (long) (RND.nextDouble() * sum);
        for (Prize p : a) {
            r -= p.weight;
            if (r < 0) return p;
        }
        return a.getValue(a.size() - 1);
    }

    private static ItemStack icon(MinecraftServer sv, Prize p, boolean glow, String pct) {
        List<JsonObject> lore = new ArrayList<>();
        lore.add(Ui.line(describe(p), "yellow"));
        if (pct != null) lore.add(Ui.line("Chance: " + pct, "gray"));
        JsonObject o = Ui.itemJson(p.icon, p.type.equals("item") ? Math.max(1, Math.min(64, p.count)) : 1, Ui.line(LegacyText.strip(title(p)), glow ? "gold" : "white"), lore);
        if (glow) o.getAsJsonObject("components").addProperty("minecraft:enchantment_glint_override", true);
        return Ui.stack(sv, o, describe(p), lore);
    }

    private static ItemStack glass(MinecraftServer sv, String color, String name) {
        return Ui.stack(sv, Ui.itemJson("minecraft:" + color + "_stained_glass_pane", 1, Ui.line(name, "gray"), null), name, null);
    }

    private static String pct(Prize p, long sum) { return String.format(Locale.ROOT, "%.1f%%", p.weight * 100.0 / Math.max(1, sum)); }

    // ================= menu =================
    static void open(MinecraftServer sv, ServerPlayer p) {
        if (mode.equals("dialog") && !Bedrock.is(p)) {
            WheelUi.open(sv, p);
            return;
        }
        if (!enabled) {
            Mc.tell(p, OmniCommand.P + "\u00a7cThe wheel is closed.");
            return;
        }
        List<Prize> a = active();
        if (a.isEmpty()) {
            Mc.tell(p, OmniCommand.P + "\u00a7cThe wheel has no prizes yet.");
            return;
        }
        Spin running = SPINS.getValue(Mc.uuid(p));
        if (running != null) {
            watch(sv, p, running);
            return;
        }
        long sum = 0;
        for (Prize x : a) sum += x.weight;
        final long fsum = sum;
        Gui.open(sv, p, "\u00a76\u00a7lLucky Wheel", 3, g -> {
            for (int i = 0; i < RING.length; i++) {
                Prize pr = a.getValue(i % a.size());
                g.btns.put(RING[i], new Gui.Btn(icon(sv, pr, false, pct(pr, fsum)), null));
            }
            for (int s = 10; s <= 16; s++) g.btns.put(s, new Gui.Btn(glass(sv, "black", " "), null));
            List<JsonObject> lore = new ArrayList<>();
            lore.add(Ui.line("Cost: " + LegacyText.strip(Coins.text(cost)), "yellow"));
            lore.add(Ui.line("Your balance: " + LegacyText.strip(Coins.text(Coins.bal(Mc.uuid(p)))), "gray"));
            lore.add(Ui.line("Click to spin!", "green"));
            g.btns.put(13, new Gui.Btn(Ui.stack(sv, Ui.itemJson("minecraft:nether_star", 1, Ui.line("SPIN", "gold"), lore), "SPIN", lore), (pl, right, shift) -> spin(sv, pl)));
        });
    }

    private static void watch(MinecraftServer sv, ServerPlayer viewer, Spin s) {
        Gui g = Gui.open(sv, viewer, "\u00a76" + s.name + " is spinning...", 3, gg -> { });
        if (g == null) return;
        g.live();
        s.views.add(new View(viewer, g));
        frame(sv, s);
    }

    /** /wheel watch <player> */
    static String watchPlayer(MinecraftServer sv, ServerPlayer viewer, String name) {
        if (mode.equals("dialog") && !Bedrock.is(viewer)) return WheelUi.watch(sv, viewer, name);
        Spin found = null;
        for (Spin s : SPINS.values()) if (s.name.equalsIgnoreCase(name)) found = s;
        if (found == null) return name + " is not spinning right now.";
        watch(sv, viewer, found);
        return null;
    }

    // ================= spin =================
    static void spin(MinecraftServer sv, ServerPlayer p) {
        if (mode.equals("dialog") && !Bedrock.is(p)) {
            WheelUi.spin(sv, p);
            return;
        }
        UUID id = Mc.uuid(p);
        if (!enabled) { Mc.tell(p, OmniCommand.P + "\u00a7cThe wheel is closed."); return; }
        if (SPINS.containsKey(id)) return;
        Long last = LAST.getValue(id);
        long now = System.currentTimeMillis();
        if (cooldown > 0 && last != null && now - last < cooldown * 1000L) {
            Mc.tell(p, OmniCommand.P + "\u00a7cWait " + RankKits.dur(cooldown * 1000L - (now - last)) + " before the next spin.");
            return;
        }
        List<Prize> a = active();
        if (a.isEmpty()) { Mc.tell(p, OmniCommand.P + "\u00a7cThe wheel has no prizes yet."); return; }
        if (Coins.bal(id) < cost) {
            Mc.tell(p, OmniCommand.P + "\u00a7cNot enough " + Premium.coinName + ": a spin costs " + LegacyText.strip(Coins.text(cost)) + ", you have " + LegacyText.strip(Coins.text(Coins.bal(id))) + ". Get more with /vip.");
            return;
        }
        Prize win = draw();
        if (win == null || !Coins.take(id, Mc.nameOf(p), cost, "wheel")) return;
        Coins.save();
        LAST.put(id, now);
        Spin s = new Spin(id, Mc.nameOf(p), win, "omni_wheel_" + (++tagSeq));
        for (int i = 0; i < RING.length; i++) s.cellPrize[i] = i % a.size();
        List<Integer> hits = new ArrayList<>();
        for (int i = 0; i < RING.length; i++) if (a.getValue(s.cellPrize[i]) == win) hits.add(i);
        int target = hits.getValue(RND.nextInt(hits.size()));
        int start = RND.nextInt(RING.length);
        int loops = 3 + RND.nextInt(2);
        s.pos = start;
        s.total = loops * RING.length + ((target - start) + RING.length) % RING.length;
        if (p.currentScreenHandler instanceof Gui g) s.views.add(new View(p, g));
        else {
            Gui g = Gui.open(sv, p, "\u00a76\u00a7lLucky Wheel", 3, gg -> { });
            if (g != null) s.views.add(new View(p, g));
        }
        for (View v : s.views) v.g.live();
        SPINS.put(id, s);
        JsonObject ad = Audit.data();
        ad.addProperty("prize", win.id);
        ad.addProperty("cost", cost);
        Audit.log("wheel_spin", id, s.name, ad);
        Mc.consoleExec(sv, Mc.asAt(p, "summon minecraft:text_display ~ ~2.7 ~ {Tags:[\"omni_wheel\",\"" + s.tag + "\"],billboard:\"center\",background:1073741824,text:" + Holo.component("&e" + s.name + " &7is spinning the &6Lucky Wheel&7...") + "}"));
        Sfx.play(sv, p, "wheel.spin");
        if (broadcastSystemMessage) {
            for (ServerPlayer o : Mc.online(sv)) {
                if (o != p) Mc.tell(o, OmniCommand.P + "\u00a7e" + s.name + " \u00a77spins the Lucky Wheel! \u00a78(/wheel watch " + s.name + ")");
            }
        }
        List<Prize> list = a;
        step(sv, s, list);
    }

    private static void step(MinecraftServer sv, Spin s, List<Prize> list) {
        frame(sv, s);
        if (s.step >= s.total) {
            Scheduler.later(900, "Wheel delayed work", () -> finish(sv, s));
            return;
        }
        s.step++;
        s.pos = (s.pos + 1) % RING.length;
        double t = (double) s.step / s.total;
        long delay = (long) ((55 + 520 * t * t * t) * 100.0 / Math.max(25, speed));
        Scheduler.later(delay, "Wheel delayed work", () -> step(sv, s, list));
    }

    private static void frame(MinecraftServer sv, Spin s) {
        List<Prize> a = active();
        if (a.isEmpty()) return;
        s.views.removeIf(v -> v.p.currentScreenHandler != v.g);
        Prize cur = a.getValue(s.cellPrize[s.pos] % a.size());
        for (View v : s.views) {
            Gui g = v.g;
            for (int i = 0; i < RING.length; i++) {
                Prize pr = a.getValue(s.cellPrize[i] % a.size());
                if (i == s.pos) g.btns.put(RING[i], new Gui.Btn(icon(sv, pr, true, null), null));
                else g.btns.put(RING[i], new Gui.Btn(glass(sv, GLASS[(i + s.step) % GLASS.length], LegacyText.strip(title(pr))), null));
            }
            for (int slot = 10; slot <= 16; slot++) g.btns.put(slot, new Gui.Btn(glass(sv, slot == 13 ? "yellow" : "black", " "), null));
            g.btns.put(13, new Gui.Btn(icon(sv, cur, true, null), null));
            g.render();
        }
        Mc.consoleExec(sv, "performPrefixedCommand as @e[type=minecraft:text_display,tag=" + s.tag + ",limit=1] run data merge entity @s {text:" + Holo.component("&e" + s.name + " &8| &f" + title(cur)) + "}");
        ServerPlayer p = Mc.playerByUuid(sv, s.id);
        if (p != null && s.step < s.total) Sfx.play(sv, p, "wheel.spin");
    }

    private static void finish(MinecraftServer sv, Spin s) {
        SPINS.remove(s.id);
        ServerPlayer p = Mc.playerByUuid(sv, s.id);
        String res = grant(sv, s.id, s.name, p, s.prize);
        Mc.consoleExec(sv, "performPrefixedCommand as @e[type=minecraft:text_display,tag=" + s.tag + ",limit=1] run data merge entity @s {text:" + Holo.component("&6" + s.name + " &ewon: &f" + title(s.prize)) + "}");
        Scheduler.later(4000, "Wheel delayed work", () -> Mc.consoleExec(sv, "kill @e[type=minecraft:text_display,tag=" + s.tag + "]"));
        if (p != null) {
            Sfx.play(sv, p, "wheel.win");
            Mc.tell(p, OmniCommand.P + "\u00a7aYou won: \u00a76" + res);
        }
        if (broadcastSystemMessage) {
            for (ServerPlayer o : Mc.online(sv)) if (o != p) Mc.tell(o, OmniCommand.P + "\u00a76" + s.name + " \u00a77won \u00a7f" + res + "\u00a77 on the Lucky Wheel!");
        }
        for (View v : s.views) {
            if (v.p.currentScreenHandler == v.g && v.p == p) Scheduler.later(1500, "Wheel delayed work", () -> {
                if (v.p.currentScreenHandler == v.g) Mc.close(v.p);
            });
        }
    }

    /** Gives the prize. Returns the text nullToEmpty what was given. */
    static String grant(MinecraftServer sv, UUID id, String name, ServerPlayer p, Prize pr) {
        switch (pr.type) {
            case "coins":
                Coins.add(id, name, pr.amount, "wheel");
                Coins.save();
                return describe(pr);
            case "shards":
                Shards.add(id, name, pr.amount, "wheel");
                return describe(pr);
            case "money":
                Eco.add(id, name, pr.amount, "wheel");
                return describe(pr);
            case "item": {
                JsonObject spec = new JsonObject();
                spec.addProperty("id", pr.item);
                spec.addProperty("count", pr.count);
                ItemStack st = RankKits.build(sv, spec);
                if (Mc.empty(st)) {
                    Mc.LOG.warn("[OmniTools] wheel prize {}: item {} could not be built", pr.id, pr.item);
                    Eco.add(id, name, 1000, "wheel_fallback");
                    return "1,000 money (the item prize is broken)";
                }
                if (p != null) {
                    ItemStack rest = Mc.insert(p, st);
                    if (!Mc.empty(rest)) {
                        JsonElement j = Mc.encode(sv, rest);
                        if (j != null) {
                            Shop.addClaim(id, name, j, "Lucky Wheel (inventory was full)");
                            Shop.save();
                            Mc.tell(p, OmniCommand.P + "\u00a7eYour inventory was full: the item is in /claim.");
                        }
                    }
                    Mc.sync(p);
                }
                return describe(pr);
            }
            case "command": {
                String c = pr.command.replace("{player}", name).replace("{uuid}", id.toString());
                Mc.consoleExec(sv, c.startsWith("/") ? c.substring(1) : c);
                return LegacyText.strip(title(pr));
            }
            default:
                return "nothing - better luck next time";
        }
    }

    // ================= storage =================
    private static String s(JsonObject o, String k, String d) { return o.has(k) && !o.getValue(k).isJsonNull() ? o.getValue(k).getAsString() : d; }

    static void resetDefaults() { defaults(); }

    private static void defaults() {
        PRIZES.clear();
        // low chances on purpose: the average prize is worth less than one spin. Change everything in /omni admin premium.
        add("no", "nothing", 0, 0, "minecraft:barrier", 520);
        PRIZES.getValue(PRIZES.size() - 1).name = "Nothing";
        add("mo", "money", 5000, 0, "minecraft:paper", 160);
        add("c1", "coins", 1, 0, "minecraft:gold_nugget", 150);
        add("sh", "shards", 100, 0, "minecraft:amethyst_shard", 90);
        add("c2", "coins", 2, 0, "minecraft:gold_ingot", 50);
        add("ga", "item", 0, 2, "minecraft:golden_apple", 20);
        add("c5", "coins", 5, 0, "minecraft:gold_block", 8);
        add("c25", "coins", 25, 0, "minecraft:emerald_block", 2);
    }

    private static void add(String id, String type, long amount, int count, String icon, long weight) {
        Prize p = new Prize();
        p.id = id;
        p.type = type;
        p.amount = amount;
        p.count = Math.max(1, count);
        p.icon = icon;
        p.weight = weight;
        if (type.equals("item")) p.item = icon;
        PRIZES.add(p);
    }

    static synchronized void load() {
        PRIZES.clear();
        enabled = true;
        broadcastSystemMessage = true;
        cost = 1;
        cooldown = 0;
        speed = 100;
        mode = "dialog";
        if (!java.nio.file.Files.exists(FILE)) {
            defaults();
            save();
            return;
        }
        Store.loadFile(FILE, o -> {
            if (o.has("enabled")) enabled = o.getValue("enabled").getAsBoolean();
            if (o.has("broadcastSystemMessage")) broadcastSystemMessage = o.getValue("broadcastSystemMessage").getAsBoolean();
            if (o.has("cost")) cost = Math.max(0, o.getValue("cost").getAsLong());
            if (o.has("cooldownSeconds")) cooldown = Math.max(0, o.getValue("cooldownSeconds").getAsInt());
            if (o.has("speedPercent")) speed = Math.max(25, Math.min(400, o.getValue("speedPercent").getAsInt()));
            if (o.has("mode")) mode = o.getValue("mode").getAsString().equals("chest") ? "chest" : "dialog";
            if (o.has("prizes")) {
                for (JsonElement e : o.getAsJsonArray("prizes")) {
                    try {
                        JsonObject j = e.getAsJsonObject();
                        Prize p = new Prize();
                        p.id = s(j, "id", "");
                        p.name = s(j, "name", "");
                        p.type = s(j, "type", "coins").toLowerCase(Locale.ROOT);
                        p.item = s(j, "item", p.item);
                        p.command = s(j, "command", "");
                        p.icon = s(j, "icon", p.icon);
                        p.weight = Math.max(0, j.has("weight") ? j.getValue("weight").getAsLong() : 10);
                        p.amount = Math.max(0, j.has("amount") ? j.getValue("amount").getAsLong() : 1);
                        p.count = Math.max(1, j.has("count") ? j.getValue("count").getAsInt() : 1);
                        p.enabled = !j.has("enabled") || j.getValue("enabled").getAsBoolean();
                        if (!p.id.isEmpty()) PRIZES.add(p);
                    } catch (RuntimeException ex) {
                        Mc.LOG.warn("[OmniTools] wheel.json: a bad prize was skipped");
                    }
                }
            }
        }, () -> { });
    }

    static synchronized void save() {
        try {
            JsonObject o = new JsonObject();
            o.addProperty("enabled", enabled);
            o.addProperty("broadcastSystemMessage", broadcastSystemMessage);
            o.addProperty("cost", cost);
            o.addProperty("cooldownSeconds", cooldown);
            o.addProperty("speedPercent", speed);
            o.addProperty("mode", mode);
            JsonArray a = new JsonArray();
            for (Prize p : PRIZES) {
                JsonObject j = new JsonObject();
                j.addProperty("id", p.id);
                j.addProperty("name", p.name);
                j.addProperty("type", p.type);
                j.addProperty("weight", p.weight);
                j.addProperty("amount", p.amount);
                j.addProperty("item", p.item);
                j.addProperty("count", p.count);
                j.addProperty("command", p.command);
                j.addProperty("icon", p.icon);
                j.addProperty("enabled", p.enabled);
                a.add(j);
            }
            o.add("prizes", a);
            Store.write(FILE, Store.GSON.toJson(o));
        } catch (Exception e) {
            Mc.LOG.error("wheel.json could not be written", e);
        }
    }

    // ================= command =================
    static LiteralArgumentBuilder<CommandSourceStack> tree() {
        return lit("wheel").requires(OmniCommand::allowed)
                .executes(c -> {
                    try {
                        open(c.getSource().getServer(), c.getSource().getPlayerOrThrow());
                        return 1;
                    } catch (CommandSyntaxException e) {
                        return fail(c.getSource(), "Only players can use this.");
                    }
                })
                .then(lit("spin").executes(c -> {
                    try {
                        spin(c.getSource().getServer(), c.getSource().getPlayerOrThrow());
                        return 1;
                    } catch (CommandSyntaxException e) {
                        return fail(c.getSource(), "Only players can use this.");
                    }
                }))
                .then(lit("watch").then(arg("player", StringArgumentType.word()).executes(c -> {
                    try {
                        String err = watchPlayer(c.getSource().getServer(), c.getSource().getPlayerOrThrow(), str(c, "player"));
                        return err == null ? 1 : fail(c.getSource(), err);
                    } catch (CommandSyntaxException e) {
                        return fail(c.getSource(), "Only players can use this.");
                    }
                })));
    }
}
