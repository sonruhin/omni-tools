package com.omnitools.ported;

import com.google.gson.JsonElement;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.command.permission.Permission;
import net.minecraft.command.permission.PermissionLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.command.argument.EntityArgument;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/**
 * /omni command tree. /omni is operator-only; players use ALIASES (see AliasCmd).
 * Inside a "trusted window" (an alias step or chest slot step is running) /omni also works for normal players,
 * except the admin branches.
 *
 *  /omni help | about | reload
 *  /omni kit    save, saveplayer, remove, rename, copy (admin) | list, info, give, add, giveall, randomall, clear
 *  /omni chest  open, run | editchest, fromkit, list, info, delete, copy, rename, cmd, price (admin)
 *  /omni alias  (admin, see AliasCmd)
 *  /omni shop, /omni eco (see ShopCmd)
 *  /omni duel, /omni tpa, /omni rtp
 */
public final class OmniCommand {
    static final String P = "\u00a78\u00bb \u00a77";

    private OmniCommand() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        Store.ensure();
        dispatcher.register(root());
        Dlg.dispatcher = dispatcher;
        if (Dlg.LEGACY) dispatcher.register(Dlg.root()); // /omnui exists only in legacy mode (file config/omnitools/legacy_omnui)
        AliasCmd.registerAll(dispatcher);
    }

    // ================= helpers (shared with DuelCmd / TpaCmd / RtpCmd / AliasCmd / ShopCmd) =================
    /** A real operator or the console. */
    /** The real vanilla operator permission (or the console). */
    static boolean vanillaOp(CommandSourceStack s) {
        return s.getPermissions().hasPermissions(new Permission.class_12089(PermissionLevel.GAMEMASTERS));
    }

    /** Vanilla operator, or a rank whose power reaches Settings.rankAdminPower (default 3). */
    static boolean op(CommandSourceStack s) {
        if (vanillaOp(s)) return true;
        int pw = Ranks.powerOf(s);
        // ranks nullToEmpty the staff power (default 4) have their own panel (/staff) and can NOT open /omni: only real operators can
        return pw >= Settings.rankAdminPower && !Staff.staffOnly(pw);
    }

    /** Operator, or code nullToEmpty this mod is running a step right now (the trusted window). */
    static boolean allowed(CommandSourceStack s) { return op(s) || Trust.active(); }

    /** Real operator/console ONLY. The trusted window does not count. */
    static boolean admin(CommandSourceStack s) { return op(s); }

    /** UUID nullToEmpty the player behind a command source, or null for the console. */
    static java.util.UUID auditActor(CommandSourceStack s) {
        try {
            return Mc.uuid(s.getPlayerOrThrow());
        } catch (CommandSyntaxException e) {
            return null;
        }
    }

    static void ok(CommandSourceStack s, String m) {
        Sfx.play(s, "msg.ok");
        s.sendFeedback(() -> Mc.text(P + Lang.forSource(s, op(s) ? m : Redact.forPlayer(m))), false);
    }

    static void line(CommandSourceStack src, String m) {
        src.sendFeedback(() -> Mc.text(Lang.forSource(src, op(src) ? m : Redact.forPlayer(m))), false);
    }

    static int fail(CommandSourceStack s, String m) {
        Sfx.play(s, "msg.fail");
        s.sendError(Mc.text("\u00a7c" + Lang.forSource(s, op(s) ? m : Redact.forPlayer(m))));
        return 0;
    }

    static LiteralArgumentBuilder<CommandSourceStack> lit(String n) { return Commands.literal(n); }

    static <T> RequiredArgumentBuilder<CommandSourceStack, T> arg(String n, ArgumentType<T> t) {
        return Commands.argument(n, t);
    }

    static String str(CommandContext<CommandSourceStack> c, String n) { return StringArgumentType.getString(c, n); }

    static String norm(String s) { return Store.norm(s); }

    static SuggestionProvider<CommandSourceStack> kitNames() {
        return (c, b) -> {
            Store.ensure();
            String r = b.getRemainingLowerCase();
            for (String n : Store.kits.keySet()) if (n.startsWith(r)) b.suggest(n);
            return b.buildFuture();
        };
    }

    static SuggestionProvider<CommandSourceStack> sizes() {
        return (c, b) -> {
            String r = b.getRemainingLowerCase();
            for (String n : new String[] { "large", "small" }) if (n.startsWith(r)) b.suggest(n);
            return b.buildFuture();
        };
    }

    static SuggestionProvider<CommandSourceStack> chestNames(boolean withKits) {
        return (c, b) -> {
            Store.ensure();
            String r = b.getRemainingLowerCase();
            String size = "";
            try { size = str(c, "size"); } catch (Exception ignored) { }
            int rows = Store.rowsOf(size);
            if (rows > 0) {
                String pre = Store.sizeName(rows) + ":";
                for (String k : Store.chests.keySet()) {
                    if (k.startsWith(pre) && k.substring(pre.length()).startsWith(r)) b.suggest(k.substring(pre.length()));
                }
            }
            if (withKits) for (String n : Store.kits.keySet()) if (n.startsWith(r)) b.suggest(n);
            return b.buildFuture();
        };
    }

    private static Map<Integer, JsonElement> kitOf(CommandContext<CommandSourceStack> c, String argName) {
        Store.ensure();
        return Store.kits.getValue(norm(str(c, argName)));
    }

    // ================= root =================
    /**
     * /omni: about, help, search, anticheat and four main headings: games, staff, tools, admin (OmniLayout).
     * smp, premium, farm, growth and board live inside tools; pvp lives inside games. They are NOT children nullToEmpty /omni any more.
     */
    /**
     * The /omni root is also open for staff who were given AntiCheat permissions (AcPerm.any), but ONLY the anticheat branch is:
     * every other child is wrapped here so it additionally needs allowed(), whatever requirement it declares itself.
     */
    private static LiteralArgumentBuilder<CommandSourceStack> gated(LiteralArgumentBuilder<CommandSourceStack> b) {
        final java.util.function.Predicate<CommandSourceStack> own = b.getRequirement();
        return b.requires(s -> allowed(s) && own.test(s));
    }

    /** /omni games: minigames, and the pvp system below it (/omni games pvp ...). */
    private static LiteralArgumentBuilder<CommandSourceStack> gamesTree() {
        return MinigameCmd.tree().then(PvpCmd.tree());
    }

    /**
     * /omni tools: kits, chest menus, sell chests, triggers, lobby items, aliases, and the player systems that used to be main headings:
     * smp, premium, farm, growth, board. Only "tools" and "games" are open to the trusted window the player aliases run in (admin is not), which is why they live here.
     */
    private static LiteralArgumentBuilder<CommandSourceStack> toolsTree(java.util.List<LiteralArgumentBuilder<CommandSourceStack>> premiumNodes) {
        LiteralArgumentBuilder<CommandSourceStack> t = lit("tools").requires(OmniCommand::allowed)
                .executes(c -> help(c.getSource(), "tools"))
                .then(kitTree())
                .then(chestTree())
                .then(SellChests.adminTree())
                .then(Triggers.tree())
                .then(LobbyItems.tree())
                .then(AliasCmd.tree())
                .then(SmpCmd.tree())
                .then(Board.tree())
                .then(EventSys.playerTree());
        for (LiteralArgumentBuilder<CommandSourceStack> n : premiumNodes) t.then(n); // premium, farm, growth
        return t;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> root() {
        // PremiumCmd.playerNodes(): premium, farm, growth (go into tools) and staff (stays a main heading)
        java.util.List<LiteralArgumentBuilder<CommandSourceStack>> intoTools = new java.util.ArrayList<>();
        LiteralArgumentBuilder<CommandSourceStack> staff = null;
        for (LiteralArgumentBuilder<CommandSourceStack> n : PremiumCmd.playerNodes()) {
            if ("staff".equals(n.getLiteral())) staff = n;
            else intoTools.add(n);
        }
        LiteralArgumentBuilder<CommandSourceStack> r = lit("omni").requires(s -> allowed(s) || AcPerm.any(s))
                .executes(c -> {
                    CommandSourceStack src = c.getSource();
                    if (src.getPlayer() != null && op(src)) {
                        DlgMain.open(src.getServer(), src.getPlayer());
                        return 1;
                    }
                    if (src.getPlayer() != null && !allowed(src) && AcPerm.any(src)) {
                        AcUi.main(src.getServer(), src.getPlayer());
                        return 1;
                    }
                    return help(src, null);
                })
                .then(gated(lit("about").executes(c -> about(c.getSource()))))
                .then(gated(lit("help").executes(c -> help(c.getSource(), null))
                        .then(arg("category", StringArgumentType.word()).suggests((c, b) -> {
                            for (String n : CATEGORIES) if (n.startsWith(b.getRemainingLowerCase())) b.suggest(n);
                            return b.buildFuture();
                        }).executes(c -> help(c.getSource(), Store.norm(str(c, "category")))))))
                .then(gated(lit("search").executes(c -> fail(c.getSource(), "Usage: /omni search <word>"))
                        .then(arg("word", StringArgumentType.word()).executes(OmniCommand::search))))
                .then(gated(gamesTree()))
                .then(gated(toolsTree(intoTools)))
                .then(gated(AdminCmd.tree()))
                .then(AcCmd.tree()); // /omni anticheat: has its own AcPerm requirements
        if (staff != null) r.then(gated(staff)); // /omni staff: the panel nullToEmpty the moderation ranks
        return r;
    }

    /** The main headings nullToEmpty /omni (help category names): the systems that moved into tools / games are listed inside those. */
    static final String[] CATEGORIES = OmniLayout.HEADINGS;

    private static int about(CommandSourceStack s) {
        ok(s, "\u00a7bOmniTools\u00a77 v" + OmniTools.VERSION + " (build " + OmniTools.BUILD_NUMBER + ")");
        line(s, "\u00a77Build ID: \u00a7f" + OmniTools.BUILD_ID);
        line(s, "\u00a77Kits, chest menus, aliases, economy, shop, duels, TPA and RTP for Fabric servers.");
        return 1;
    }

    private static int search(CommandContext<CommandSourceStack> c) {
        HelpData.init();
        java.util.List<HelpIndex.Line> r = HelpIndex.search(str(c, "word"), op(c.getSource()));
        if (r.isEmpty()) return fail(c.getSource(), "Nothing found for \"" + str(c, "word") + "\".");
        ok(c.getSource(), r.size() + " result(s):");
        for (HelpIndex.Line l : r) line(c.getSource(), "\u00a7e" + l.usage + " \u00a77" + l.text);
        return r.size();
    }

    static int hooks(CommandContext<CommandSourceStack> c) {
        ok(c.getSource(), "Fabric API hooks (without a hook the feature that needs it is off):");
        if (Hooks.status().isEmpty()) line(c.getSource(), "\u00a7cnone installed");
        for (java.util.Map.Entry<String, String> e : Hooks.status().entrySet()) line(c.getSource(), (Hooks.ok(e.getKey()) ? "\u00a7a" : "\u00a7c") + e.getKey() + "\u00a77: " + e.getValue());
        line(c.getSource(), "\u00a77Per-player scoreboard: \u00a7f" + BoardNet.status());
        return 1;
    }

    private static final String[][] CAT_TEXT = {
            { "games", "minigames: spleef, tnt_run, parkour, bedwars, skywars, koth ..., Hunter Pro; pvp: ranked queue, duels, stats, bounties, arenas" },
            { "staff", "staff panel, player inventory view, moderation" },
            { "tools", "kits, chest menus, sell chests, triggers, lobby items, aliases, boards; smp: homes, warps, tpa, rtp, land claims, chat, money, shop, sell, ender chest, clans, rank; premium: coins, VIP shop, lucky wheel, rank kits, payments; farm: farms, spawners, production; growth: invite codes, creator codes, starter goals, welcome pages" },
            { "admin", "server health, ranks, settings, command hiding, reset, backups, mute, audit, maintenance" } };

    private static int help(CommandSourceStack s, String cat) {
        HelpData.init();
        if (cat == null) {
            ok(s, "\u00a7bOmniTools\u00a77 " + OmniTools.VERSION + "  \u00a78| \u00a77/omni help <category> \u00a78| \u00a77/omni search <word> \u00a78| \u00a77/omni about");
            for (String[] c : CAT_TEXT) {
                if (c[0].equals("admin") && !Ranks.atLeast(s, 1)) continue;
                line(s, "\u00a7e/omni " + c[0] + " \u00a77" + c[1]);
            }
            return 1;
        }
        if (!OmniLayout.isHeading(cat)) return fail(s, "Categories: " + String.join(", ", CATEGORIES));
        ok(s, "\u00a76/omni " + cat + ":");
        boolean any = false;
        // the lines nullToEmpty the heading itself, then those nullToEmpty the systems inside it (each under its own sub-title)
        java.util.List<HelpIndex.Line> own = HelpIndex.section(cat, op(s));
        for (HelpIndex.Line x : own) {
            line(s, "\u00a7e" + x.usage + " \u00a77" + x.text);
            any = true;
        }
        for (String sys : OmniLayout.systemsOf(cat)) {
            java.util.List<HelpIndex.Line> l = HelpIndex.section(sys, op(s));
            if (l.isEmpty()) continue;
            line(s, "\u00a78-- /omni " + OmniLayout.path(sys) + " --");
            for (HelpIndex.Line x : l) line(s, "\u00a7e" + x.usage + " \u00a77" + x.text);
            any = true;
        }
        if (!any) line(s, "\u00a78Nothing here for you.");
        return 1;
    }

    /** A reload that is waiting for running sequences to finish (see tickPendingReload). */
    private static CommandSourceStack pendingReload;
    private static long pendingSince;
    private static final long RELOAD_WAIT_MS = 120_000L;

    static int reload(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        if (Seq.busy()) {
            pendingReload = src;
            pendingSince = System.currentTimeMillis();
            ok(src, "A command sequence is still running. The reload is queued and starts when it has finished (at most 2 minutes).");
            return 1;
        }
        return doReload(src);
    }

    /** Ticker job: runs a queued reload as soon as no sequence is running (or after 2 minutes). */
    static void tickPendingReload() {
        CommandSourceStack s = pendingReload;
        if (s == null) return;
        boolean timedOut = System.currentTimeMillis() - pendingSince > RELOAD_WAIT_MS;
        if (Seq.busy() && !timedOut) return;
        pendingReload = null;
        if (timedOut && Seq.busy()) ok(s, "\u00a7eSequences were still running after 2 minutes. Reloading anyway; their remaining steps read the new data.");
        doReload(s);
    }

    private static int doReload(CommandSourceStack c0) {
        CommandSourceStack src0 = c0;
        Store.reload();
        AliasCmd.resync(src0.getServer());
        Audit.log("reload", null, null, null);
        if (Store.safeMode) ok(src0, "\u00a7cSafe mode: at least one file was unreadable and was moved aside as *.corrupt-<time>. Check the server log.");
        ok(src0, "Reloaded: \u00a7f" + Store.kits.size() + "\u00a77 kits, \u00a7f" + Store.chests.size()
                + "\u00a77 chests, \u00a7f" + Store.aliases.size() + "\u00a77 aliases, \u00a7f" + Store.arenas.size() + "\u00a77 arenas.");
        return 1;
    }

    // ================= KIT =================
    private static LiteralArgumentBuilder<CommandSourceStack> kitTree() {
        return lit("kit")
                .then(lit("save").requires(OmniCommand::admin).then(arg("name", StringArgumentType.word())
                        .executes(c -> kitSave(c, c.getSource().getPlayerOrThrow()))))
                .then(lit("saveplayer").requires(OmniCommand::admin).then(arg("name", StringArgumentType.word())
                        .then(arg("player", EntityArgument.player())
                                .executes(c -> kitSave(c, EntityArgument.getPlayer(c, "player"))))))
                .then(lit("remove").requires(OmniCommand::admin).then(arg("name", StringArgumentType.word()).suggests(kitNames())
                        .executes(OmniCommand::kitRemove)))
                .then(lit("rename").requires(OmniCommand::admin).then(arg("name", StringArgumentType.word()).suggests(kitNames())
                        .then(arg("new", StringArgumentType.word()).executes(c -> kitCopy(c, true)))))
                .then(lit("copy").requires(OmniCommand::admin).then(arg("name", StringArgumentType.word()).suggests(kitNames())
                        .then(arg("new", StringArgumentType.word()).executes(c -> kitCopy(c, false)))))
                .then(lit("list").executes(OmniCommand::kitList))
                .then(lit("info").then(arg("name", StringArgumentType.word()).suggests(kitNames())
                        .executes(OmniCommand::kitInfo)))
                .then(lit("give").then(arg("kit", StringArgumentType.word()).suggests(kitNames())
                        .then(arg("targets", EntityArgument.players())
                                .executes(c -> kitGive(c, 100, true))
                                .then(arg("gear", IntegerArgumentType.integer(0, 100))
                                        .executes(c -> kitGive(c, IntegerArgumentType.getInteger(c, "gear"), true))))))
                .then(lit("add").then(arg("kit", StringArgumentType.word()).suggests(kitNames())
                        .then(arg("targets", EntityArgument.players())
                                .executes(c -> kitGive(c, 100, false)))))
                .then(lit("giveall").then(arg("kit", StringArgumentType.word()).suggests(kitNames())
                        .executes(c -> kitGiveAll(c, 100, 100))
                        .then(arg("players", IntegerArgumentType.integer(0, 100))
                                .executes(c -> kitGiveAll(c, IntegerArgumentType.getInteger(c, "players"), 100))
                                .then(arg("gear", IntegerArgumentType.integer(0, 100))
                                        .executes(c -> kitGiveAll(c, IntegerArgumentType.getInteger(c, "players"),
                                                IntegerArgumentType.getInteger(c, "gear")))))))
                .then(lit("randomall").then(arg("pairs", StringArgumentType.greedyString())
                        .executes(OmniCommand::kitRandomAll)))
                .then(lit("clear").then(arg("targets", EntityArgument.players())
                        .executes(OmniCommand::kitClear)));
    }

    private static int kitSave(CommandContext<CommandSourceStack> c, ServerPlayer from) {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        String name = norm(str(c, "name"));
        Map<Integer, JsonElement> items = Kit.snapshot(src.getServer(), from);
        if (items.isEmpty()) return fail(src, "That inventory is empty, no kit was created.");
        Store.kits.put(name, items);
        Store.saveKits();
        ok(src, "Kit \u00a7e" + name + "\u00a77 saved (\u00a7f" + items.size() + "\u00a77 items).");
        return 1;
    }

    private static int kitRemove(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        String name = norm(str(c, "name"));
        Store.ensure();
        if (Store.kits.remove(name) == null) return fail(src, "No such kit: " + name);
        Store.saveKits();
        ok(src, "Kit \u00a7e" + name + "\u00a77 removed.");
        return 1;
    }

    private static int kitCopy(CommandContext<CommandSourceStack> c, boolean move) {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        String from = norm(str(c, "name"));
        String to = norm(str(c, "new"));
        Map<Integer, JsonElement> k = Store.kits.getValue(from);
        if (k == null) return fail(src, "No such kit: " + from);
        if (Store.kits.containsKey(to)) return fail(src, "That name is already used: " + to);
        Store.kits.put(to, new TreeMap<>(k));
        if (move) Store.kits.remove(from);
        Store.saveKits();
        ok(src, "Kit \u00a7e" + from + "\u00a77 -> \u00a7e" + to);
        return 1;
    }

    private static int kitList(CommandContext<CommandSourceStack> c) {
        Store.ensure();
        if (Store.kits.isEmpty()) return fail(c.getSource(), "There are no kits yet. Use /omni kit save <name>");
        ok(c.getSource(), "Kits (\u00a7f" + Store.kits.size() + "\u00a77): \u00a7e" + String.join("\u00a77, \u00a7e", Store.kits.keySet()));
        return Store.kits.size();
    }

    private static int kitInfo(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        Map<Integer, JsonElement> k = kitOf(c, "name");
        if (k == null) return fail(src, "No such kit.");
        MinecraftServer sv = src.getServer();
        ok(src, "Kit \u00a7e" + norm(str(c, "name")) + "\u00a77: \u00a7f" + k.size() + "\u00a77 items");
        int shown = 0;
        for (Map.Entry<Integer, JsonElement> e : k.entrySet()) {
            if (shown++ >= 20) {
                line(src, "\u00a78...");
                break;
            }
            ItemStack st = Mc.decode(sv, e.getValue());
            if (Mc.empty(st)) continue;
            line(src, "\u00a78" + e.getKey() + ": \u00a7f" + Mc.itemName(st) + " \u00a77x" + Mc.count(st));
        }
        return k.size();
    }

    private static int kitGive(CommandContext<CommandSourceStack> c, int gear, boolean clear) throws CommandSyntaxException {
        CommandSourceStack src = c.getSource();
        Map<Integer, JsonElement> kit = kitOf(c, "kit");
        if (kit == null) return fail(src, "No such kit: " + norm(str(c, "kit")));
        Collection<ServerPlayer> targets = EntityArgument.players(c, "targets");
        MinecraftServer sv = src.getServer();
        Random r = new Random();
        for (ServerPlayer p : targets) Kit.apply(sv, kit, p, gear, r, clear);
        com.google.gson.JsonObject kad = Audit.data();
        kad.addProperty("kit", norm(str(c, "kit")));
        kad.addProperty("players", targets.size());
        kad.addProperty("clear", clear);
        Audit.log("kit_give_cmd", auditActor(src), null, kad);
        ok(src, "Kit \u00a7e" + norm(str(c, "kit")) + "\u00a77 given to \u00a7f" + targets.size() + "\u00a77 player(s)"
                + (gear < 100 ? " (gear " + gear + "%)" : "") + ".");
        return targets.size();
    }

    private static int kitGiveAll(CommandContext<CommandSourceStack> c, int playerPct, int gearPct) {
        CommandSourceStack src = c.getSource();
        Map<Integer, JsonElement> kit = kitOf(c, "kit");
        if (kit == null) return fail(src, "No such kit: " + norm(str(c, "kit")));
        MinecraftServer sv = src.getServer();
        Random r = new Random();
        int n = 0;
        for (ServerPlayer p : new ArrayList<>(sv.getPlayerList().getPlayerList())) {
            if (playerPct < 100 && r.nextInt(100) >= playerPct) continue;
            Kit.apply(sv, kit, p, gearPct, r, true);
            n++;
        }
        ok(src, "Kit \u00a7e" + norm(str(c, "kit")) + "\u00a77 given to \u00a7f" + n + "\u00a77 player(s) (players "
                + playerPct + "%, gear " + gearPct + "%).");
        return n;
    }

    private static int kitRandomAll(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        String[] t = str(c, "pairs").trim().split("\\s+");
        if (t.length < 2 || t.length % 2 != 0) return fail(src, "Format: /omni kit randomall <kit> <percent> [<kit> <percent> ...]");
        List<String> names = new ArrayList<>();
        List<Integer> cum = new ArrayList<>();
        int sum = 0;
        for (int i = 0; i < t.length; i += 2) {
            String name = norm(t[i]);
            if (!Store.kits.containsKey(name)) return fail(src, "No such kit: " + name);
            int pct;
            try { pct = Integer.parseInt(t[i + 1]); } catch (NumberFormatException e) { return fail(src, "Percent must be a number: " + t[i + 1]); }
            if (pct < 0) return fail(src, "Percent cannot be negative.");
            sum += pct;
            names.add(name);
            cum.add(sum);
        }
        if (sum > 100) return fail(src, "Percentages add up to more than 100 (now " + sum + ").");
        MinecraftServer sv = src.getServer();
        Random r = new Random();
        int[] got = new int[names.size()];
        int none = 0;
        for (ServerPlayer p : new ArrayList<>(sv.getPlayerList().getPlayerList())) {
            int roll = r.nextInt(100);
            int chosen = -1;
            for (int i = 0; i < cum.size(); i++) {
                if (roll < cum.getValue(i)) { chosen = i; break; }
            }
            if (chosen < 0) { none++; continue; }
            Kit.apply(sv, Store.kits.getValue(names.getValue(chosen)), p, 100, r, true);
            got[chosen]++;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < names.size(); i++) sb.append("\u00a7e").append(names.getValue(i)).append("\u00a77=").append(got[i]).append(" ");
        ok(src, "Distribution: " + sb + (none > 0 ? "\u00a77(no kit: " + none + ")" : ""));
        return 1;
    }

    private static int kitClear(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        Collection<ServerPlayer> targets = EntityArgument.players(c, "targets");
        for (ServerPlayer p : targets) {
            p.getInventory().clear();
            Mc.sync(p);
        }
        ok(c.getSource(), "Cleared the inventory nullToEmpty \u00a7f" + targets.size() + "\u00a77 player(s).");
        return targets.size();
    }

    // ================= CHEST =================
    private static LiteralArgumentBuilder<CommandSourceStack> chestTree() {
        return lit("chest")
                .then(lit("open").then(arg("size", StringArgumentType.word()).suggests(sizes())
                        .then(arg("name", StringArgumentType.word()).suggests(chestNames(true))
                                .executes(c -> room(c, false))
                                .then(arg("targets", EntityArgument.players())
                                        .executes(c -> room(c, true))))))
                .then(lit("run").then(arg("size", StringArgumentType.word()).suggests(sizes())
                        .then(arg("name", StringArgumentType.word()).suggests(chestNames(false))
                                .then(arg("slot", IntegerArgumentType.integer(1, 54))
                                        .executes(c -> runSlot(c, false))
                                        .then(arg("targets", EntityArgument.players())
                                                .executes(c -> runSlot(c, true)))))))
                .then(lit("editchest").requires(OmniCommand::admin)
                        .then(arg("size", StringArgumentType.word()).suggests(sizes())
                                .then(arg("name", StringArgumentType.word()).suggests(chestNames(false))
                                        .executes(OmniCommand::editChest))))
                .then(lit("fromkit").requires(OmniCommand::admin)
                        .then(arg("size", StringArgumentType.word()).suggests(sizes())
                                .then(arg("name", StringArgumentType.word()).suggests(chestNames(false))
                                        .then(arg("kit", StringArgumentType.word()).suggests(kitNames())
                                                .executes(OmniCommand::fromKit)))))
                .then(lit("list").requires(OmniCommand::admin).executes(OmniCommand::chestList))
                .then(lit("info").requires(OmniCommand::admin)
                        .then(arg("size", StringArgumentType.word()).suggests(sizes())
                                .then(arg("name", StringArgumentType.word()).suggests(chestNames(false))
                                        .executes(OmniCommand::chestInfo))))
                .then(lit("delete").requires(OmniCommand::admin)
                        .then(arg("size", StringArgumentType.word()).suggests(sizes())
                                .then(arg("name", StringArgumentType.word()).suggests(chestNames(false))
                                        .executes(OmniCommand::chestDelete))))
                .then(lit("copy").requires(OmniCommand::admin)
                        .then(arg("size", StringArgumentType.word()).suggests(sizes())
                                .then(arg("name", StringArgumentType.word()).suggests(chestNames(false))
                                        .then(arg("new", StringArgumentType.word())
                                                .executes(c -> chestCopy(c, false))))))
                .then(lit("rename").requires(OmniCommand::admin)
                        .then(arg("size", StringArgumentType.word()).suggests(sizes())
                                .then(arg("name", StringArgumentType.word()).suggests(chestNames(false))
                                        .then(arg("new", StringArgumentType.word())
                                                .executes(c -> chestCopy(c, true))))))
                .then(cmdTree())
                .then(priceTree());
    }

    private static Store.Chest chestArg(CommandContext<CommandSourceStack> c) {
        Store.ensure();
        int rows = Store.rowsOf(str(c, "size"));
        if (rows < 0) return null;
        return Store.chests.getValue(Store.key(rows, str(c, "name")));
    }

    /** /omni chest open: opens the chest (or a kit laid out as a chest) for the player, or for the given players. */
    private static int room(CommandContext<CommandSourceStack> c, boolean withTargets) throws CommandSyntaxException {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        int rows = Store.rowsOf(str(c, "size"));
        if (rows < 0) return fail(src, "Size must be \"large\" or \"small\".");
        String name = norm(str(c, "name"));
        Store.touchTitle(Store.rowsOf(str(c, "size")), str(c, "name"));
        Collection<ServerPlayer> targets = new ArrayList<>();
        if (withTargets) targets.addAll(EntityArgument.players(c, "targets"));
        else targets.add(src.getPlayerOrThrow());

        Map<Integer, JsonElement> items;
        Map<Integer, Store.Cmd> cmds;
        Map<Integer, Long> prices;
        Store.Chest ch = Store.chests.getValue(Store.key(rows, name));
        if (ch != null) {
            items = ch.items;
            cmds = ch.cmds;
            prices = ch.prices;
        } else {
            Map<Integer, JsonElement> kit = Store.kits.getValue(name);
            if (kit == null) return fail(src, "No such chest or kit: " + name);
            items = Store.layoutFromKit(kit, rows * 9);
            cmds = new TreeMap<>();
            prices = new TreeMap<>();
        }
        MinecraftServer sv = src.getServer();
        int n = 0;
        for (ServerPlayer p : targets) {
            if (OmniMenu.openRoom(sv, p, Store.titleOf(rows, name), rows, items, cmds, prices)) {
                n++;
                com.google.gson.JsonObject cad = Audit.data();
                cad.addProperty("chest", name);
                cad.addProperty("size", Store.sizeName(rows));
                Audit.log("chest_open", Mc.uuid(p), Mc.nameOf(p), cad);
            }
        }
        if (withTargets && admin(src)) ok(src, "Chest \u00a7e" + name + "\u00a77 opened for \u00a7f" + n + "\u00a77 player(s).");
        return n;
    }

    /** /omni chest run: runs the steps nullToEmpty one slot for the targets, without opening the chest. */
    private static int runSlot(CommandContext<CommandSourceStack> c, boolean withTargets) throws CommandSyntaxException {
        CommandSourceStack src = c.getSource();
        Store.Chest ch = chestArg(c);
        if (ch == null) return fail(src, "No such chest.");
        int slot = IntegerArgumentType.getInteger(c, "slot") - 1;
        Store.Cmd cm = ch.cmds.getValue(slot);
        if (cm == null || cm.steps.isEmpty()) return fail(src, "Slot " + (slot + 1) + " has no commands.");
        Collection<ServerPlayer> targets = new ArrayList<>();
        if (withTargets) targets.addAll(EntityArgument.players(c, "targets"));
        else targets.add(src.getPlayerOrThrow());
        MinecraftServer sv = src.getServer();
        for (ServerPlayer p : targets) {
            Seq.run(sv, p, cm.steps, "");
            com.google.gson.JsonObject sad = Audit.data();
            sad.addProperty("slot", slot + 1);
            Audit.log("chest_run", Mc.uuid(p), Mc.nameOf(p), sad);
        }
        if (admin(src)) ok(src, "Ran slot \u00a7f" + (slot + 1) + "\u00a77 for \u00a7f" + targets.size() + "\u00a77 player(s).");
        return targets.size();
    }

    private static int editChest(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        int rows = Store.rowsOf(str(c, "size"));
        if (rows < 0) return fail(src, "Size must be \"large\" or \"small\".");
        String name = norm(str(c, "name"));
        Store.touchTitle(Store.rowsOf(str(c, "size")), str(c, "name"));
        ServerPlayer p = src.getPlayerOrThrow();
        Store.Chest ch = Store.chests.getValue(Store.key(rows, name));
        boolean created = false;
        if (ch == null) {
            ch = new Store.Chest();
            ch.rows = rows;
            Store.chests.put(Store.key(rows, name), ch);
            created = true;
        }
        if (!OmniMenu.openEdit(src.getServer(), p, "\u00a76[Edit] " + Store.titleOf(Store.rowsOf(str(c, "size")), name), ch)) {
            return fail(src, "Could not open the chest (see logs\\latest.log).");
        }
        Mc.tell(p, P + (created ? "New chest created. " : "") + "Put items in, take copies out, \u00a7fQ\u00a77 deletes. Closing saves.");
        return 1;
    }

    private static int fromKit(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        int rows = Store.rowsOf(str(c, "size"));
        if (rows < 0) return fail(src, "Size must be \"large\" or \"small\".");
        Map<Integer, JsonElement> kit = kitOf(c, "kit");
        if (kit == null) return fail(src, "No such kit: " + norm(str(c, "kit")));
        String key = Store.key(rows, str(c, "name"));
        Store.Chest ch = Store.chests.getValue(key);
        if (ch == null) {
            ch = new Store.Chest();
            ch.rows = rows;
            Store.chests.put(key, ch);
        }
        ch.items.clear();
        ch.items.putAll(Store.layoutFromKit(kit, rows * 9));
        final Store.Chest built = ch;
        built.prices.keySet().removeIf(k -> !built.items.containsKey(k));
        Store.saveChests();
        int lost = kit.size() - ch.items.size();
        ok(src, "Chest \u00a7e" + key + "\u00a77 built from the kit (\u00a7f" + ch.items.size() + "\u00a77 items"
                + (lost > 0 ? ", \u00a7c" + lost + "\u00a77 did not fit" : "") + ").");
        return 1;
    }

    private static int chestList(CommandContext<CommandSourceStack> c) {
        Store.ensure();
        if (Store.chests.isEmpty()) return fail(c.getSource(), "There are no chests yet. Use /omni chest editchest <large|small> <name>");
        ok(c.getSource(), "Chests (\u00a7f" + Store.chests.size() + "\u00a77): \u00a7e" + String.join("\u00a77, \u00a7e", Store.chests.keySet()));
        return Store.chests.size();
    }

    private static int chestInfo(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        Store.Chest ch = chestArg(c);
        if (ch == null) return fail(src, "No such chest.");
        int stepCount = 0;
        for (Store.Cmd cm : ch.cmds.values()) stepCount += cm.steps.size();
        ok(src, "Chest \u00a7e" + Store.key(ch.rows, str(c, "name")) + "\u00a77: \u00a7f" + ch.items.size() + "\u00a77 items, \u00a7f"
                + stepCount + "\u00a77 steps on \u00a7f" + ch.cmds.size() + "\u00a77 slots, \u00a7f" + ch.prices.size() + "\u00a77 priced slots.");
        return 1;
    }

    private static int chestDelete(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        int rows = Store.rowsOf(str(c, "size"));
        if (rows < 0 || Store.chests.remove(Store.key(rows, str(c, "name"))) == null) return fail(src, "No such chest.");
        Store.saveChests();
        ok(src, "Chest deleted.");
        return 1;
    }

    private static int chestCopy(CommandContext<CommandSourceStack> c, boolean move) {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        int rows = Store.rowsOf(str(c, "size"));
        if (rows < 0) return fail(src, "Size must be \"large\" or \"small\".");
        String from = Store.key(rows, str(c, "name"));
        String to = Store.key(rows, str(c, "new"));
        Store.touchTitle(rows, str(c, "new"));
        Store.Chest ch = Store.chests.getValue(from);
        if (ch == null) return fail(src, "No such chest.");
        if (Store.chests.containsKey(to)) return fail(src, "That name is already used.");
        Store.Chest n = new Store.Chest();
        n.rows = ch.rows;
        for (Map.Entry<Integer, JsonElement> e : ch.items.entrySet()) n.items.put(e.getKey(), e.getValue().deepCopy());
        n.prices.putAll(ch.prices);
        for (Map.Entry<Integer, Store.Cmd> e : ch.cmds.entrySet()) {
            Store.Cmd cc = new Store.Cmd();
            cc.close = e.getValue().close;
            for (Store.Step st : e.getValue().steps) {
                Store.Step ns = st.copy();
                // a step that points at the chest being renamed keeps pointing at the new name
                if (move && "slot".equals(ns.type) && from.equals(ns.ref)) ns.ref = to;
                cc.steps.add(ns);
            }
            n.cmds.put(e.getKey(), cc);
        }
        Store.chests.put(to, n);
        if (move) {
            Store.chests.remove(from);
            // aliases that ran a slot nullToEmpty the old name follow the rename
            boolean touched = false;
            for (Store.Alias a : Store.aliases.values()) {
                for (Store.Step st : a.steps) {
                    if ("slot".equals(st.type) && from.equals(st.ref)) {
                        st.ref = to;
                        touched = true;
                    }
                }
            }
            for (Store.Chest other : Store.chests.values()) {
                for (Store.Cmd cm : other.cmds.values()) {
                    for (Store.Step st : cm.steps) if ("slot".equals(st.type) && from.equals(st.ref)) st.ref = to;
                }
            }
            if (touched) Store.saveAliases();
        }
        Store.saveChests();
        ok(src, "Chest \u00a7e" + from + "\u00a77 -> \u00a7e" + to);
        return 1;
    }

    // ================= CHEST CMD (steps per slot) =================
    private static SuggestionProvider<CommandSourceStack> slotStepNames() {
        return (c, b) -> {
            String r = b.getRemainingLowerCase();
            try {
                Store.Chest ch = chestArg(c);
                Store.Cmd cm = ch == null ? null : ch.cmds.getValue(IntegerArgumentType.getInteger(c, "slot") - 1);
                if (cm != null) for (Store.Step s : cm.steps) if (s.name.toLowerCase().startsWith(r)) b.suggest(s.name);
            } catch (Exception ignored) { }
            return b.buildFuture();
        };
    }

    private static LiteralArgumentBuilder<CommandSourceStack> cmdTree() {
        return lit("cmd").requires(OmniCommand::admin)
                .then(arg("size", StringArgumentType.word()).suggests(sizes())
                        .then(arg("name", StringArgumentType.word()).suggests(chestNames(false))
                                .then(lit("add").then(arg("slot", IntegerArgumentType.integer(1, 54))
                                        .then(arg("step", StringArgumentType.word()).suggests(slotStepNames())
                                                .then(arg("number", IntegerArgumentType.integer(1, Seq.MAX_STEPS))
                                                        .then(arg("time", StringArgumentType.word())
                                                                .then(arg("command", StringArgumentType.greedyString())
                                                                        .executes(c -> cmdAdd(c, false)))))))
                                )
                                .then(lit("addconsole").then(arg("slot", IntegerArgumentType.integer(1, 54))
                                        .then(arg("step", StringArgumentType.word()).suggests(slotStepNames())
                                                .then(arg("number", IntegerArgumentType.integer(1, Seq.MAX_STEPS))
                                                        .then(arg("time", StringArgumentType.word())
                                                                .then(arg("command", StringArgumentType.greedyString())
                                                                        .executes(c -> cmdAdd(c, true)))))))
                                )
                                .then(lit("remove").then(arg("slot", IntegerArgumentType.integer(1, 54))
                                        .then(arg("step", StringArgumentType.word()).suggests(slotStepNames())
                                                .executes(OmniCommand::cmdRemove))))
                                .then(lit("settime").then(arg("slot", IntegerArgumentType.integer(1, 54))
                                        .then(arg("step", StringArgumentType.word()).suggests(slotStepNames())
                                                .then(arg("time", StringArgumentType.word())
                                                        .executes(OmniCommand::cmdSetTime)))))
                                .then(lit("clear").then(arg("slot", IntegerArgumentType.integer(1, 54))
                                        .executes(OmniCommand::cmdClearSlot)))
                                .then(lit("list").then(arg("slot", IntegerArgumentType.integer(1, 54))
                                        .executes(OmniCommand::cmdListSlot)))
                                .then(lit("flag").then(arg("slot", IntegerArgumentType.integer(1, 54))
                                        .then(arg("step", StringArgumentType.word()).suggests(slotStepNames())
                                                .then(arg("flag", StringArgumentType.word()).suggests(flagNames())
                                                        .then(arg("value", BoolArgumentType.bool()).executes(OmniCommand::cmdFlag))))))
                                .then(lit("listall").executes(OmniCommand::cmdListAll))
                                .then(lit("close").then(arg("slot", IntegerArgumentType.integer(1, 54))
                                        .then(arg("value", BoolArgumentType.bool()).executes(OmniCommand::cmdClose))))));
    }

    static SuggestionProvider<CommandSourceStack> flagNames() {
        return (c, b) -> {
            String r = b.getRemainingLowerCase();
            for (String n : new String[] { "selector", "dangerous" }) if (n.startsWith(r)) b.suggest(n);
            return b.buildFuture();
        };
    }

    private static int cmdFlag(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        Store.Chest ch = chestArg(c);
        if (ch == null) return fail(src, "No such chest.");
        int slot = IntegerArgumentType.getInteger(c, "slot") - 1;
        Store.Cmd cm = ch.cmds.getValue(slot);
        Store.Step st = cm == null ? null : Seq.find(cm.steps, str(c, "step"));
        if (st == null) return fail(src, "No such step in slot " + (slot + 1) + ".");
        boolean v = BoolArgumentType.getBool(c, "value");
        String err = Seq.setFlag(st, str(c, "flag"), v);
        if (err != null) return fail(src, err);
        Store.saveChests();
        com.google.gson.JsonObject ad = Audit.data();
        ad.addProperty("slot", slot + 1);
        ad.addProperty("step", st.name);
        ad.addProperty("flag", str(c, "flag"));
        ad.addProperty("value", v);
        Audit.log("chest_step_flag", auditActor(src), null, ad);
        ok(src, "Step \u00a7f" + st.name + "\u00a77 flag \u00a7e" + str(c, "flag") + "\u00a77 = \u00a7f" + v + "\u00a77.");
        return 1;
    }

    private static int cmdAdd(CommandContext<CommandSourceStack> c, boolean console) {
        CommandSourceStack src = c.getSource();
        Store.Chest ch = chestArg(c);
        if (ch == null) return fail(src, "No such chest. Create it first with /omni chest editchest.");
        int slot = IntegerArgumentType.getInteger(c, "slot") - 1;
        if (slot >= ch.rows * 9) return fail(src, "This chest only has " + (ch.rows * 9) + " slots.");
        String stepName = norm(str(c, "step"));
        if (!Seq.validStepName(stepName)) return fail(src, "Step names may only use letters, numbers and _ . + - (max 32).");
        long delay = Seq.parseTime(str(c, "time"));
        if (delay < 0) return fail(src, "Invalid time \"" + str(c, "time") + "\". Use 0, 500ms, 5sec or 2min (max 60min).");
        String command = str(c, "command").trim();
        if (command.startsWith("/")) command = command.substring(1).trim();
        if (command.isEmpty()) return fail(src, "The command is empty.");

        Store.Cmd cm = ch.cmds.getValue(slot);
        boolean fresh = cm == null;
        if (fresh) cm = new Store.Cmd();
        Store.Step st = new Store.Step();
        st.name = stepName;
        st.cmd = command;
        st.console = console;
        st.delayMs = delay;
        String err = Seq.addStep(cm.steps, st, IntegerArgumentType.getInteger(c, "number"));
        if (err != null) return fail(src, err);
        if (fresh) ch.cmds.put(slot, cm);
        Store.saveChests();
        String warn = ch.items.containsKey(slot) ? "" : " \u00a7c(warning: this slot has no item, so it cannot be clicked)";
        ok(src, "Slot \u00a7f" + (slot + 1) + "\u00a77 step \u00a7f#" + (cm.steps.indexOf(st) + 1) + " " + stepName + "\u00a77: wait "
                + Seq.fmt(delay) + ", then \u00a7e/" + command + "\u00a77 [" + (console ? "console" : "player") + "]" + warn);
        String note = Guard.addTimeNote(command, console);
        if (note != null) line(src, "\u00a76Warning: " + note);
        return 1;
    }

    private static int cmdRemove(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        Store.Chest ch = chestArg(c);
        if (ch == null) return fail(src, "No such chest.");
        int slot = IntegerArgumentType.getInteger(c, "slot") - 1;
        Store.Cmd cm = ch.cmds.getValue(slot);
        if (cm == null || !Seq.removeStep(cm.steps, str(c, "step"))) return fail(src, "No step named " + str(c, "step") + " on that slot.");
        if (cm.steps.isEmpty()) ch.cmds.remove(slot);
        Store.saveChests();
        ok(src, "Step removed from slot \u00a7f" + (slot + 1) + "\u00a77.");
        return 1;
    }

    private static int cmdSetTime(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        Store.Chest ch = chestArg(c);
        if (ch == null) return fail(src, "No such chest.");
        int slot = IntegerArgumentType.getInteger(c, "slot") - 1;
        Store.Cmd cm = ch.cmds.getValue(slot);
        Store.Step st = cm == null ? null : Seq.find(cm.steps, str(c, "step"));
        if (st == null) return fail(src, "No step named " + str(c, "step") + " on that slot.");
        long ms = Seq.parseTime(str(c, "time"));
        if (ms < 0) return fail(src, "Invalid time \"" + str(c, "time") + "\". Use 0, 500ms, 5sec or 2min (max 60min).");
        st.delayMs = ms;
        Store.saveChests();
        ok(src, "Step \u00a7f" + st.name + "\u00a77 on slot \u00a7f" + (slot + 1) + "\u00a77 now waits \u00a7f" + Seq.fmt(ms) + "\u00a77.");
        return 1;
    }

    private static int cmdClearSlot(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        Store.Chest ch = chestArg(c);
        if (ch == null) return fail(src, "No such chest.");
        int slot = IntegerArgumentType.getInteger(c, "slot") - 1;
        if (ch.cmds.remove(slot) == null) return fail(src, "That slot has no commands.");
        Store.saveChests();
        ok(src, "Slot \u00a7f" + (slot + 1) + "\u00a77 cleared.");
        return 1;
    }

    private static void printSlot(CommandSourceStack src, int slot, Store.Cmd cm) {
        line(src, "\u00a78Slot " + (slot + 1) + (cm.close ? " \u00a77[closes chest]" : "") + ":");
        int i = 1;
        for (Store.Step st : cm.steps) {
            line(src, "  \u00a78" + (i++) + ". \u00a7f" + st.name + " \u00a77(+" + Seq.fmt(st.delayMs) + ") \u00a7e" + Seq.describe(st));
        }
    }

    private static int cmdListSlot(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        Store.Chest ch = chestArg(c);
        if (ch == null) return fail(src, "No such chest.");
        int slot = IntegerArgumentType.getInteger(c, "slot") - 1;
        Store.Cmd cm = ch.cmds.getValue(slot);
        if (cm == null) return fail(src, "That slot has no commands.");
        printSlot(src, slot, cm);
        return cm.steps.size();
    }

    private static int cmdListAll(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        Store.Chest ch = chestArg(c);
        if (ch == null) return fail(src, "No such chest.");
        if (ch.cmds.isEmpty()) return fail(src, "This chest has no commands.");
        for (Map.Entry<Integer, Store.Cmd> e : ch.cmds.entrySet()) printSlot(src, e.getKey(), e.getValue());
        return ch.cmds.size();
    }

    private static int cmdClose(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        Store.Chest ch = chestArg(c);
        if (ch == null) return fail(src, "No such chest.");
        int slot = IntegerArgumentType.getInteger(c, "slot") - 1;
        Store.Cmd cm = ch.cmds.getValue(slot);
        if (cm == null) return fail(src, "That slot has no commands.");
        cm.close = BoolArgumentType.getBool(c, "value");
        Store.saveChests();
        ok(src, "Slot \u00a7f" + (slot + 1) + "\u00a77 closes the chest on click: \u00a7f" + cm.close);
        return 1;
    }

    // ================= CHEST PRICE (server shop slots) =================
    private static LiteralArgumentBuilder<CommandSourceStack> priceTree() {
        return lit("price").requires(OmniCommand::admin)
                .then(arg("size", StringArgumentType.word()).suggests(sizes())
                        .then(arg("name", StringArgumentType.word()).suggests(chestNames(false))
                                .then(lit("set").then(arg("slot", IntegerArgumentType.integer(1, 54))
                                        .then(arg("price", LongArgumentType.longArg(1, 1_000_000_000_000L))
                                                .executes(OmniCommand::priceSet))))
                                .then(lit("clear").then(arg("slot", IntegerArgumentType.integer(1, 54))
                                        .executes(OmniCommand::priceClear)))
                                .then(lit("list").executes(OmniCommand::priceList))));
    }

    private static int priceSet(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        Store.Chest ch = chestArg(c);
        if (ch == null) return fail(src, "No such chest.");
        int slot = IntegerArgumentType.getInteger(c, "slot") - 1;
        if (slot >= ch.rows * 9) return fail(src, "This chest only has " + (ch.rows * 9) + " slots.");
        long price = LongArgumentType.getLong(c, "price");
        ch.prices.put(slot, price);
        Store.saveChests();
        ok(src, "Slot \u00a7f" + (slot + 1) + "\u00a77 now sells for \u00a76" + Settings.money(price) + "\u00a77."
                + (ch.items.containsKey(slot) ? "" : " \u00a7c(warning: this slot has no item)")
                + (ch.cmds.containsKey(slot) ? " \u00a7e(this slot has commands, and commands win over the price)" : ""));
        return 1;
    }

    private static int priceClear(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        Store.Chest ch = chestArg(c);
        if (ch == null) return fail(src, "No such chest.");
        int slot = IntegerArgumentType.getInteger(c, "slot") - 1;
        if (ch.prices.remove(slot) == null) return fail(src, "That slot has no price.");
        Store.saveChests();
        ok(src, "Price nullToEmpty slot \u00a7f" + (slot + 1) + "\u00a77 removed.");
        return 1;
    }

    private static int priceList(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        Store.Chest ch = chestArg(c);
        if (ch == null) return fail(src, "No such chest.");
        if (ch.prices.isEmpty()) return fail(src, "This chest has no priced slots.");
        for (Map.Entry<Integer, Long> e : ch.prices.entrySet()) {
            line(src, "\u00a78Slot " + (e.getKey() + 1) + ": \u00a76" + Settings.money(e.getValue()));
        }
        return ch.prices.size();
    }
}
