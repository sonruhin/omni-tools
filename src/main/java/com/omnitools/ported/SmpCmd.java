package com.omnitools.ported;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.omnitools.ported.OmniCommand.admin;
import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.fail;
import static com.omnitools.ported.OmniCommand.line;
import static com.omnitools.ported.OmniCommand.lit;
import static com.omnitools.ported.OmniCommand.ok;
import static com.omnitools.ported.OmniCommand.str;

/**
 * /omni tools smp ... (SMP basics: homes, warps, spawn, back).
 * Players reach these through aliases (/home, /sethome, ...). An operator installs them once with /omni admin install.
 */
final class SmpCmd {
    /** alias name -> command it runs */
    /** Player aliases made by /omni admin install: name, command, usage (what the player sees after the name). */
    static final String[][] ALIASES = {
            { "sethome", "omni tools smp sethome {args}", "[name]" }, { "home", "omni tools smp home {args}", "[name]" },
            { "delhome", "omni tools smp delhome {args}", "<name>" }, { "homes", "omni tools smp homes", "" },
            { "warp", "omni tools smp warp {args}", "<name>" }, { "warps", "omni tools smp warps", "" },
            { "spawn", "omni tools smp spawn", "" }, { "back", "omni tools smp back", "" },
            { "landclaim", "omni tools smp land {args}", "pos1;pos2;create;delete [id];list;info;trust <player>;untrust <player>;flag pvp <value>" },
            { "chat", "omni tools smp chat {args}", "[channel]" }, { "nick", "omni tools smp nick {args}", "<name>;off" },
            { "rank", "omni tools smp rank", "" }, { "board", "omni tools board {args}", "toggle;on;off" },
            { "pvp", "omni games pvp {args}", "queue join <mode> [arena];queue leave;queue status;stats [player];top [mode];arenas;leave;spectate <arena>;bounty set <player> <amount>;bounty list;tier [mode]" },
            { "shards", "omni tools smp shards {args}", "[balance|pay <player> <amount>|top|shop]" },
            { "options", "omni tools smp options", "" },
            { "lang", "omni tools smp lang {args}", "[tr|en]" },
            { "hunter", "omni games hunter {args}", "[challenge <leader> <2v2|4v4|8v8>|accept|watch <player>|guide|settings]" },
            { "mg", "omni games {args}", "list;join <game>;leave;spectate <game>;team <color>" },
            { "tpaccept", "omni tools smp tpa accept", "" }, { "tpdeny", "omni tools smp tpa deny", "" } };

    private SmpCmd() {}

    /** /omni tools smp: everything a player does on the server (homes, teleports, claims, chat, money, shop). */
    static LiteralArgumentBuilder<CommandSourceStack> tree() {
        LiteralArgumentBuilder<CommandSourceStack> t = lit("smp").requires(OmniCommand::allowed)
                .executes(c -> help(c.getSource()))
                .then(lit("help").executes(c -> help(c.getSource())))
                .then(lit("sethome").executes(c -> setHome(c, Homes.DEFAULT))
                        .then(arg("name", StringArgumentType.word()).executes(c -> setHome(c, Store.norm(str(c, "name"))))))
                .then(lit("home").executes(c -> home(c, Homes.DEFAULT))
                        .then(arg("name", StringArgumentType.word()).suggests(homeNames()).executes(c -> home(c, Store.norm(str(c, "name"))))))
                .then(lit("delhome").then(arg("name", StringArgumentType.word()).suggests(homeNames()).executes(SmpCmd::delHome)))
                .then(lit("homes").executes(SmpCmd::homes))
                .then(lit("warp").then(arg("name", StringArgumentType.word()).suggests(warpNames()).executes(SmpCmd::warp)))
                .then(lit("warps").executes(SmpCmd::warps))
                .then(lit("spawn").executes(SmpCmd::spawn))
                .then(lit("back").executes(SmpCmd::back))
                .then(Land.tree())
                .then(TpaCmd.tree())
                .then(RtpCmd.tree())
                .then(ShopCmd.ecoTree("money", true, false))
                .then(ShopCmd.shopTree("shop", true, false))
                .then(Ranks.playerTree());
        for (LiteralArgumentBuilder<CommandSourceStack> n : Social.playerNodes()) t.then(n);
        for (LiteralArgumentBuilder<CommandSourceStack> n : SellChests.playerNodes()) t.then(n);
        t.then(Lang.playerNode()).then(HunterCmd.optionsNode()).then(Shards.playerNode()).then(ServerShop.playerNode()).then(Orders.playerNode()).then(Spawners.playerNode()).then(SellMult.playerNode()).then(Clans.playerNode()).then(Inflation.playerNode()).then(EChest.tree()).then(PriceTag.playerNode());
        return t;
    }

    /** Operator commands for warps, spawn and the player aliases (mounted under /omni admin). */
    static List<LiteralArgumentBuilder<CommandSourceStack>> adminNodes() {
        List<LiteralArgumentBuilder<CommandSourceStack>> l = new ArrayList<>();
        l.add(lit("setwarp").requires(OmniCommand::admin).then(arg("name", StringArgumentType.word()).executes(SmpCmd::setWarp)));
        l.add(lit("delwarp").requires(OmniCommand::admin).then(arg("name", StringArgumentType.word()).suggests(warpNames()).executes(SmpCmd::delWarp)));
        l.add(lit("setspawn").requires(OmniCommand::admin).executes(SmpCmd::setSpawn));
        l.add(lit("install").requires(OmniCommand::admin).executes(c -> install(c, null))
                .then(arg("category", StringArgumentType.word()).suggests(installCategories())
                        .executes(c -> install(c, str(c, "category").toLowerCase(java.util.Locale.ROOT)))));
        // uninstall: removes the aliases made by install that were not changed (force: also the changed ones)
        l.add(lit("uninstall").requires(OmniCommand::admin).executes(c -> uninstall(c, null, false))
                .then(arg("category", StringArgumentType.word()).suggests(installCategories())
                        .executes(c -> uninstall(c, str(c, "category").toLowerCase(java.util.Locale.ROOT), false))
                        .then(lit("force").executes(c -> uninstall(c, str(c, "category").toLowerCase(java.util.Locale.ROOT), true)))));
        // reinstall: delete the default aliases (also changed ones) and create them again from the built-in list
        l.add(lit("reinstall").requires(OmniCommand::admin).executes(c -> reinstall(c, null))
                .then(arg("category", StringArgumentType.word()).suggests(installCategories())
                        .executes(c -> reinstall(c, str(c, "category").toLowerCase(java.util.Locale.ROOT)))));
        return l;
    }

    private static SuggestionProvider<CommandSourceStack> homeNames() {
        return (c, b) -> {
            try {
                String r = b.getRemainingLowerCase();
                for (String n : Homes.names(Mc.uuid(c.getSource().getPlayerOrThrow()))) if (n.startsWith(r)) b.suggest(n);
            } catch (CommandSyntaxException ignored) {
                // console: nothing to suggest
            }
            return b.buildFuture();
        };
    }

    private static SuggestionProvider<CommandSourceStack> warpNames() {
        return (c, b) -> {
            String r = b.getRemainingLowerCase();
            for (String n : Warps.names()) if (n.startsWith(r)) b.suggest(n);
            return b.buildFuture();
        };
    }

    private static int help(CommandSourceStack s) {
        ok(s, "\u00a76SMP:");
        for (HelpIndex.Line l : HelpIndex.section("smp", OmniCommand.admin(s))) line(s, "\u00a7e" + l.usage + " \u00a77" + l.text);
        return 1;
    }

    private static int setHome(CommandContext<CommandSourceStack> c, String name) throws CommandSyntaxException {
        Store.ensure();
        CommandSourceStack src = c.getSource();
        ServerPlayer p = src.getPlayerOrThrow();
        int limit = OmniCommand.op(src) ? 100 : (int) Ranks.attr(Mc.uuid(p), "homes", Settings.smpMaxHomes);
        String err = Homes.set(Mc.uuid(p), name, SmpData.Pos.nullToEmpty(p), limit);
        if (err != null) return fail(src, err);
        ok(src, "Home \u00a7e" + name + "\u00a77 saved.");
        return 1;
    }

    private static int home(CommandContext<CommandSourceStack> c, String name) throws CommandSyntaxException {
        Store.ensure();
        CommandSourceStack src = c.getSource();
        ServerPlayer p = src.getPlayerOrThrow();
        SmpData.Pos t = Homes.getValue(Mc.uuid(p), name);
        if (t == null) return fail(src, "You have no home named " + name + ". Use /sethome " + name);
        String err = Tp.start(src.getServer(), p, t, "home " + name);
        return err == null ? 1 : fail(src, err);
    }

    private static int delHome(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        Store.ensure();
        CommandSourceStack src = c.getSource();
        String name = Store.norm(str(c, "name"));
        if (!Homes.delete(Mc.uuid(src.getPlayerOrThrow()), name)) return fail(src, "You have no home named " + name + ".");
        ok(src, "Home \u00a7e" + name + "\u00a77 deleted.");
        return 1;
    }

    private static int homes(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        Store.ensure();
        CommandSourceStack src = c.getSource();
        UUID id = Mc.uuid(src.getPlayerOrThrow());
        List<String> n = Homes.names(id);
        if (n.isEmpty()) return fail(src, "You have no homes. Use /sethome");
        ok(src, "Homes (" + n.size() + "/" + Settings.smpMaxHomes + "): \u00a7e" + String.join("\u00a77, \u00a7e", n));
        return n.size();
    }

    private static int warp(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        Store.ensure();
        CommandSourceStack src = c.getSource();
        String name = Store.norm(str(c, "name"));
        SmpData.Pos t = Warps.getValue(name);
        if (t == null) return fail(src, "No such warp: " + name);
        String err = Tp.start(src.getServer(), src.getPlayerOrThrow(), t, "warp " + name);
        return err == null ? 1 : fail(src, err);
    }

    private static int warps(CommandContext<CommandSourceStack> c) {
        Store.ensure();
        List<String> n = Warps.names();
        if (n.isEmpty()) return fail(c.getSource(), "There are no warps.");
        ok(c.getSource(), "Warps: \u00a7e" + String.join("\u00a77, \u00a7e", n));
        return n.size();
    }

    private static int setWarp(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        Store.ensure();
        CommandSourceStack src = c.getSource();
        String name = Store.norm(str(c, "name"));
        String err = Warps.set(name, SmpData.Pos.nullToEmpty(src.getPlayerOrThrow()));
        if (err != null) return fail(src, err);
        Audit.log("warp_set", OmniCommand.auditActor(src), null, null);
        ok(src, "Warp \u00a7e" + name + "\u00a77 saved here.");
        return 1;
    }

    private static int delWarp(CommandContext<CommandSourceStack> c) {
        Store.ensure();
        String name = Store.norm(str(c, "name"));
        if (!Warps.delete(name)) return fail(c.getSource(), "No such warp.");
        ok(c.getSource(), "Warp \u00a7e" + name + "\u00a77 deleted.");
        return 1;
    }

    private static int spawn(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        Store.ensure();
        CommandSourceStack src = c.getSource();
        if (SmpData.spawn == null) return fail(src, "The spawn is not set. An operator can use /omni admin setspawn");
        String err = Tp.start(src.getServer(), src.getPlayerOrThrow(), SmpData.spawn, "spawn");
        return err == null ? 1 : fail(src, err);
    }

    private static int setSpawn(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        Store.ensure();
        Warps.setSpawn(SmpData.Pos.nullToEmpty(c.getSource().getPlayerOrThrow()));
        ok(c.getSource(), "Spawn set here.");
        return 1;
    }

    private static int back(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        CommandSourceStack src = c.getSource();
        ServerPlayer p = src.getPlayerOrThrow();
        SmpData.Pos t = Back.target(Mc.uuid(p));
        if (t == null) return fail(src, "There is nowhere to go back to.");
        String err = Tp.start(src.getServer(), p, t, "your previous location");
        return err == null ? 1 : fail(src, err);
    }

    /** Every player command that /omni admin install can create: name, command, usage (no duplicates). */
    private static List<String[]> defaults() {
        List<String[]> l = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String[] a : ALIASES) if (seen.add(a[0])) l.add(a);
        for (String[] a : Store.SEEDS) if (seen.add(a[0])) l.add(a);
        String[][] extra = {
                { "echest", "omni tools smp echest {args}", "<player>;accept [player];view [player];deny [player];revoke [player];requests;search [text];block" },
                { "price", "omni tools smp price {args}", "on;off" },
                // premium / farm / staff systems: ONLY /omni admin install creates these (categories: premium, farm, staff)
                { "coins", "omni tools premium coin {args}", "balance;buy;top;pay <player> <amount>" },
                { "buycoins", "omni tools premium coin buy", "" },
                { "vip", "omni tools premium vip", "" },
                { "wheel", "omni tools premium wheel {args}", "spin;watch <player>" },
                { "kit", "omni tools premium kit {args}", "[name]" },
                { "farm", "omni tools farm", "" },
                { "event", "omni tools event {args}", "list;info <id>;join <id>;leave <id>;top [id];me" },
                { "invite", "omni tools growth invite", "" },
                { "redeem", "omni tools growth code {args}", "[code]" },
                { "goals", "omni tools growth goals", "" },
                { "welcome", "omni tools growth welcome", "" },
                { "creator", "omni tools growth creator", "" },
                { "staff", "omni staff", "" } };
        for (String[] a : extra) if (seen.add(a[0])) l.add(a);
        return l;
    }

    /** The category nullToEmpty a player command is the system it belongs to: "omni tools smp home {args}" -> smp, "omni games pvp {args}" -> pvp (OmniLayout.category). */
    private static String category(String cmd) {
        return OmniLayout.category(cmd);
    }

    private static List<String> categories() {
        List<String> l = new ArrayList<>();
        for (String[] a : defaults()) {
            String c = category(a[1]);
            if (!l.contains(c)) l.add(c);
        }
        return l;
    }

    /** The built-in player commands (for Redact and the alias manager). */
    static List<String[]> allDefaults() { return defaults(); }

    /** All category names, in the order nullToEmpty the built-in list. */
    static List<String> categoryNames() { return categories(); }

    /** True if the alias still is exactly what install made (one step, same command, same usage). */
    private static boolean unchanged(Store.Alias cur, String[] def) {
        return cur.steps.size() == 1 && def[1].equals(cur.steps.getValue(0).cmd) && def[2].equals(cur.usage) && !cur.opOnly;
    }

    /**
     * Removes built-in player aliases nullToEmpty a category (or nullToEmpty all). Without force an alias that an operator changed is kept.
     * Returns {removed, kept, missing}.
     */
    static int[] removeDefaults(String only, boolean force) {
        int removed = 0, kept = 0, missing = 0;
        for (String[] a : defaults()) {
            if (only != null && !category(a[1]).equals(only)) continue;
            String name = Settings.cmd(a[0]);
            Store.Alias cur = Store.aliases.getValue(name);
            if (cur == null) {
                missing++;
            } else if (!force && !unchanged(cur, a)) {
                kept++;
            } else {
                Store.aliases.remove(name);
                removed++;
            }
        }
        return new int[] { removed, kept, missing };
    }

    private static int uninstall(CommandContext<CommandSourceStack> c, String only0, boolean force) {
        String only = "all".equals(only0) ? null : only0;
        Store.ensure();
        CommandSourceStack src = c.getSource();
        if (only != null && !categories().contains(only)) return fail(src, "No category named " + only + ". Categories: " + String.join(", ", categories()));
        ResetCmd.backupFile(Store.ALIASES);
        int[] r = removeDefaults(only, force);
        Store.saveAliases();
        AliasCmd.resync(src.getServer());
        Audit.log("alias_uninstall", OmniCommand.auditActor(src), null, null);
        ok(src, "Removed \u00a7f" + r[0] + "\u00a77 alias(es)" + (only == null ? "" : " nullToEmpty the category \u00a7f" + only + "\u00a77") + ".");
        if (r[1] > 0) line(src, "\u00a7e" + r[1] + " alias(es) were changed by you and were kept. Use \u00a7funinstall " + (only == null ? "<category>" : only) + " force\u00a7e or reinstall to replace them.");
        return r[0];
    }

    private static int reinstall(CommandContext<CommandSourceStack> c, String only0) {
        String only = "all".equals(only0) ? null : only0;
        Store.ensure();
        CommandSourceStack src = c.getSource();
        if (only != null && !categories().contains(only)) return fail(src, "No category named " + only + ". Categories: " + String.join(", ", categories()));
        ResetCmd.backupFile(Store.ALIASES);
        int[] r = removeDefaults(only, true);
        int added = 0;
        for (String[] a : defaults()) {
            if (only != null && !category(a[1]).equals(only)) continue;
            if (Store.addAliasIfMissing(a[0], a[1], a[2])) added++;
        }
        Store.saveAliases();
        AliasCmd.resync(src.getServer());
        Audit.log("alias_reinstall", OmniCommand.auditActor(src), null, null);
        ok(src, "Reinstalled \u00a7f" + added + "\u00a77 alias(es)" + (only == null ? " (all categories)" : " nullToEmpty the category \u00a7f" + only + "\u00a77") + ". Removed before: \u00a7f" + r[0] + "\u00a77. A copy nullToEmpty the old file is in config/omnitools/reset-backups.");
        return added;
    }

    private static SuggestionProvider<CommandSourceStack> installCategories() {
        return (c, b) -> {
            String r = b.getRemainingLowerCase();
            for (String n : categories()) if (n.startsWith(r)) b.suggest(n);
            if ("all".startsWith(r)) b.suggest("all");
            return b.buildFuture();
        };
    }

    /**
     * /omni admin install [category]: adds the player aliases (/home, /tpa, /shop, /echest, /price ...) that do not exist yet.
     * Without a category all nullToEmpty them are added, with one (smp, pvp, games, board) only that group. Existing aliases are never changed.
     */
    private static int install(CommandContext<CommandSourceStack> c, String only) {
        Store.ensure();
        CommandSourceStack src = c.getSource();
        MinecraftServer sv = src.getServer();
        List<String[]> picked = new ArrayList<>();
        int added = 0;
        for (String[] a : defaults()) {
            if (only != null && !category(a[1]).equals(only)) continue;
            picked.add(a);
            if (Store.addAliasIfMissing(a[0], a[1], a[2])) added++;
        }
        if (picked.isEmpty()) return fail(src, "No category named " + only + ". Categories: " + String.join(", ", categories()));
        Store.saveAliases();
        AliasCmd.resync(sv);
        StringBuilder missing = new StringBuilder();
        for (String[] a : picked) {
            String name = Settings.cmd(a[0]);
            if (!AliasCmd.registered(name)) missing.append(" /").append(name);
        }
        ok(src, "Added \u00a7f" + added + "\u00a77 alias(es)" + (only == null ? "." : " in the category \u00a7f" + only + "\u00a77."));
        if (missing.length() > 0) line(src, "\u00a7cNot registered (name already used by another command):" + missing);
        return added;
    }
}
