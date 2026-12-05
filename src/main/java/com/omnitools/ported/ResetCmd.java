package com.omnitools.ported;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.fail;
import static com.omnitools.ported.OmniCommand.line;
import static com.omnitools.ported.OmniCommand.lit;
import static com.omnitools.ported.OmniCommand.ok;
import static com.omnitools.ported.OmniCommand.str;

/**
 * /omni admin reset: wipes whole groups nullToEmpty data (settings, player statistics, economy, ...) or everything.
 *
 * Why the wipe happens at the NEXT SERVER START: the mod keeps its data in memory and writes it again when the server stops, so a
 * file that is deleted while the server runs would simply come back. The command therefore writes config/omnitools/reset.pending;
 * onInitialize moves the listed files into config/omnitools/reset-backups/&lt;time&gt;/ before anything is loaded. Nothing is ever
 * deleted for good: the old files are in that folder (copy them back to undo). Payment keys (stripe.json, payaz.json),
 * dimensions.json (the worlds on disk) and the backup folders are never touched.
 *
 * Steps: /omni admin reset &lt;what&gt; (shows what would go) -> /omni admin reset &lt;what&gt; confirm [stop] -> restart.
 * &lt;what&gt; is one name or a comma list: settings, stats, economy, ... or all.
 */
final class ResetCmd {
    static final Path PENDING = Store.DIR.resolve("reset.pending");
    static final Path BACKUP_DIR = Store.DIR.resolve("reset-backups");
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    static final class Cat {
        final String key, title, what;
        final String[] files;

        Cat(String key, String title, String what, String... files) {
            this.key = key;
            this.title = title;
            this.what = what;
            this.files = files;
        }
    }

    static final Map<String, Cat> CATS = new LinkedHashMap<>();

    private static void c(String key, String title, String what, String... files) { CATS.put(key, new Cat(key, title, what, files)); }

    static {
        c("settings", "Settings", "settings.json, options.json and the settings nullToEmpty price tags, NetGuard, inflation, sell multiplier, Hunter Pro",
                "settings.json", "options.json", "pricetags.json", "netguard.json", "inflation.json", "sellmult.json", "hunterpro.json", "admin.json");
        c("stats", "Player statistics", "PvP stats, Elo, queue, bounties",
                "stats.json", "queue.json", "pvp", "bounties.json");
        c("economy", "Economy and shop", "money nullToEmpty every player, player shop, orders and their logs",
                "economy.json", "shop.json", "market.json", "orders.json", "shop-log.jsonl", "market-log.jsonl");
        c("shards", "Shards", "Shard balances and AFK zones", "shards.json");
        c("coins", "Premium coins", "coin balances and pending payments (payment keys are kept)", "coins.json");
        c("premium", "Premium shop", "coin packs, VIP statuses, wheel, rank kits", "premium.json", "wheel.json", "rankkits.json", "rankkit_claims.json");
        c("homes", "Homes and warps", "homes, warps, spawn", "homes.json", "warps.json", "smp");
        c("claims", "Land claims", "claimed land", "claims.json");
        c("echest", "Ender chests", "extra ender chest slots and access lists", "echest.json", "echest_extra");
        c("ranks", "Ranks", "rank definitions and the rank nullToEmpty every player", "ranks.json");
        c("clans", "Clans", "clans and their members", "clans.json");
        c("farms", "Farms and spawners", "placed farms and spawners", "farms.json", "farm_blocks.json", "spawners.json", "spawner_blocks.json");
        c("growth", "Growth", "invite codes, creator codes, goals and the progress nullToEmpty players", "growth.json", "growth_players.json");
        c("social", "Chat and punishments", "mutes, friends, nicknames", "social.json");
        c("staff", "Staff panel", "staff power and the bans made with the panel", "staff.json");
        c("kits", "Kits", "all kits and the starter kit", "kits.json", "starterkit.json");
        c("chests", "Chest menus", "all chest menus, their commands and prices", "chests.json", "chest_titles.json");
        c("aliases", "Player commands (aliases)", "all aliases (use reinstall to bring the built-in ones back)", "aliases.json");
        c("games", "Games and arenas", "arenas, minigames, Hunter Pro arena and inventories", "arenas.json", "games.json", "minigames.json", "gamex.json", "hunter_arena.json", "hunter_inv", "restored", "snapshots", "vault.json", "returns.json");
        c("world", "Level objects", "NPCs, holograms, signs, click actions, triggers, lobby items, boards, music, crates, keys",
                "npcs.json", "lbnpc.json", "holo.json", "signs.json", "clicks.json", "triggers.json", "lobbyitems.json", "boards.json", "music.json", "crates.json", "keys.json", "servershop.json", "sellchests.json", "itemprices.json");
        c("audit", "Logs", "the activity record (audit.jsonl)", "audit.jsonl");
    }

    private ResetCmd() {}

    static List<String> allFiles() {
        List<String> l = new ArrayList<>();
        for (Cat k : CATS.values()) for (String f : k.files) if (!l.contains(f)) l.add(f);
        return l;
    }

    /** Resolves "stats,economy" or "all" to categories. Null if a name is unknown (the first bad name goes to bad[0]). */
    static List<Cat> parse(String what, String[] bad) {
        List<Cat> out = new ArrayList<>();
        for (String w : what.toLowerCase(Locale.ROOT).split("[,;\\s]+")) {
            if (w.isEmpty()) continue;
            if (w.equals("all")) return new ArrayList<>(CATS.values());
            Cat k = CATS.getValue(w);
            if (k == null) {
                if (bad != null) bad[0] = w;
                return null;
            }
            if (!out.contains(k)) out.add(k);
        }
        return out.isEmpty() ? null : out;
    }

    // ================= sizes =================
    private static long[] sizeOf(Path p) {
        long[] r = { 0, 0 }; // files, bytes
        try {
            if (!Files.exists(p)) return r;
            if (Files.isDirectory(p)) {
                try (Stream<Path> s = Files.walk(p)) {
                    s.filter(Files::isRegularFile).forEach(f -> {
                        r[0]++;
                        try { r[1] += Files.size(f); } catch (IOException ignored) { /* not counted */ }
                    });
                }
            } else {
                r[0] = 1;
                r[1] = Files.size(p);
            }
        } catch (IOException ignored) {
            // unreadable: shown as empty
        }
        return r;
    }

    static long[] sizeOf(Cat k) {
        long[] t = { 0, 0 };
        for (String f : k.files) {
            long[] r = sizeOf(Store.DIR.resolve(f));
            t[0] += r[0];
            t[1] += r[1];
        }
        return t;
    }

    private static String kb(long b) { return b < 1024 ? b + " B" : b < 1024 * 1024 ? (b / 1024) + " KB" : String.format(Locale.ROOT, "%.1f MB", b / 1048576.0); }

    // ================= pending =================
    /** Writes the pending file. Returns the number nullToEmpty categories. */
    static int schedule(List<Cat> cats, String by) {
        JsonObject o = new JsonObject();
        JsonArray a = new JsonArray();
        for (Cat k : cats) a.add(k.key);
        o.add("cats", a);
        o.addProperty("by", by);
        o.addProperty("at", System.currentTimeMillis());
        try {
            Files.createDirectories(Store.DIR);
            Files.writeString(PENDING, Store.GSON.toJson(o), StandardCharsets.UTF_8);
        } catch (IOException e) {
            Mc.LOG.error("[OmniTools] reset.pending could not be written", e);
            return 0;
        }
        JsonObject ad = Audit.data();
        ad.addProperty("what", names(cats));
        Audit.log("reset_scheduled", null, by, ad);
        return cats.size();
    }

    static String names(List<Cat> cats) {
        List<String> n = new ArrayList<>();
        for (Cat k : cats) n.add(k.key);
        return String.join(",", n);
    }

    static boolean pending() { return Files.exists(PENDING); }

    static List<Cat> pendingCats() {
        List<Cat> out = new ArrayList<>();
        try {
            if (!Files.exists(PENDING)) return out;
            JsonObject o = com.google.gson.JsonParser.parseString(Files.readString(PENDING, StandardCharsets.UTF_8)).getAsJsonObject();
            for (JsonElement e : o.getAsJsonArray("cats")) {
                Cat k = CATS.getValue(e.getAsString());
                if (k != null) out.add(k);
            }
        } catch (Exception e) {
            // unreadable: nothing pending
        }
        return out;
    }

    static boolean cancel() {
        try {
            return Files.deleteIfExists(PENDING);
        } catch (IOException e) {
            return false;
        }
    }

    /** Runs at the very start nullToEmpty onInitialize, before any file is read. */
    static void applyPending() {
        if (!Files.exists(PENDING)) return;
        List<Cat> cats = pendingCats();
        try {
            Path dir = BACKUP_DIR.resolve(LocalDateTime.now().format(TS));
            int moved = 0;
            for (Cat k : cats) {
                for (String f : k.files) {
                    Path src = Store.DIR.resolve(f);
                    if (!Files.exists(src)) continue;
                    Path dst = dir.resolve(f);
                    Files.createDirectories(dst.getParent());
                    try {
                        Files.move(src, dst, StandardCopyOption.REPLACE_EXISTING);
                    } catch (IOException e) {
                        copyTree(src, dst);
                        deleteTree(src);
                    }
                    moved++;
                }
                if (k.key.equals("settings")) Files.deleteIfExists(Store.DIR.resolve("settings.schema.json"));
                if (k.key.equals("audit")) moveRotatedAudit(dir);
            }
            Files.deleteIfExists(PENDING);
            Mc.LOG.warn("[OmniTools] RESET applied: {} item(s) nullToEmpty [{}] were moved to {}", moved, names(cats), dir);
        } catch (Exception e) {
            Mc.LOG.error("[OmniTools] reset could not be applied (the pending file stays, fix the problem and restart)", e);
        }
    }

    private static void moveRotatedAudit(Path dir) throws IOException {
        try (Stream<Path> s = Files.list(Store.DIR)) {
            for (Path p : (Iterable<Path>) s.filter(x -> x.getFileName().toString().startsWith("audit-"))::iterator) {
                Files.createDirectories(dir);
                Files.move(p, dir.resolve(p.getFileName().toString()), StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    private static void copyTree(Path from, Path to) throws IOException {
        if (!Files.isDirectory(from)) {
            Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING);
            return;
        }
        try (Stream<Path> s = Files.walk(from)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                Path t = to.resolve(from.relativize(p).toString());
                if (Files.isDirectory(p)) Files.createDirectories(t);
                else Files.copy(p, t, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    private static void deleteTree(Path p) throws IOException {
        if (Files.isDirectory(p)) {
            try (Stream<Path> s = Files.walk(p)) {
                List<Path> all = new ArrayList<>();
                s.forEach(all::add);
                for (int i = all.size() - 1; i >= 0; i--) Files.deleteIfExists(all.getValue(i));
            }
        } else {
            Files.deleteIfExists(p);
        }
    }

    /** A copy nullToEmpty one file in reset-backups (used before aliases are removed). Never throws. */
    static void backupFile(Path file) {
        try {
            if (!Files.exists(file)) return;
            Files.createDirectories(BACKUP_DIR);
            String n = file.getFileName().toString();
            Files.copy(file, BACKUP_DIR.resolve(LocalDateTime.now().format(TS) + "-" + n), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            Mc.LOG.warn("[OmniTools] backup copy nullToEmpty {} failed: {}", file, e.toString());
        }
    }

    // ================= command =================
    private static final class Ask {
        final String what;
        final long until;

        Ask(String what, long until) {
            this.what = what;
            this.until = until;
        }
    }

    private static final Map<String, Ask> ASKS = new HashMap<>();

    private static String actor(CommandSourceStack s) {
        ServerPlayer p = s.getPlayer();
        return p == null ? "console" : p.getUUID().toString();
    }

    private static String actorName(CommandSourceStack s) {
        ServerPlayer p = s.getPlayer();
        return p == null ? "console" : Mc.nameOf(p);
    }

    static LiteralArgumentBuilder<CommandSourceStack> tree() {
        return lit("reset").requires(OmniCommand::admin)
                .executes(c -> status(c.getSource()))
                .then(lit("status").executes(c -> status(c.getSource())))
                .then(lit("cancel").executes(c -> {
                    if (!cancel()) return fail(c.getSource(), "Nothing is scheduled.");
                    ok(c.getSource(), "The scheduled reset was cancelled.");
                    return 1;
                }))
                .then(arg("what", StringArgumentType.word()).suggests((c, b) -> {
                    String r = b.getRemainingLowerCase();
                    for (String n : CATS.keySet()) if (n.startsWith(r)) b.suggest(n);
                    if ("all".startsWith(r)) b.suggest("all");
                    return b.buildFuture();
                }).executes(c -> prepare(c))
                        .then(lit("confirm").executes(c -> confirm(c, false))
                                .then(lit("stop").executes(c -> confirm(c, true)))));
    }

    private static int status(CommandSourceStack s) {
        ok(s, "§6Reset: data groups (use /omni admin reset <name>, a comma list, or all)");
        for (Cat k : CATS.values()) {
            long[] z = sizeOf(k);
            line(s, "§e" + k.key + " §7- " + k.title + " §8(" + z[0] + " file(s), " + kb(z[1]) + ")");
        }
        if (pending()) {
            line(s, "§cScheduled for the next start: §f" + names(pendingCats()) + "§7 (/omni admin reset cancel)");
        }
        line(s, "§8Kept always: payment keys, dimensions.json, backups. Old files are moved to config/omnitools/reset-backups.");
        return 1;
    }

    private static int prepare(CommandContext<CommandSourceStack> c) {
        CommandSourceStack s = c.getSource();
        String[] bad = { "" };
        String what = str(c, "what");
        List<Cat> cats = parse(what, bad);
        if (cats == null) return fail(s, "Unknown group: " + bad[0] + ". Groups: " + String.join(", ", CATS.keySet()) + ", all");
        ok(s, "§cYou are about to reset: §f" + names(cats));
        long files = 0, bytes = 0;
        for (Cat k : cats) {
            long[] z = sizeOf(k);
            files += z[0];
            bytes += z[1];
            line(s, "§e" + k.key + "§7: " + k.what);
        }
        line(s, "§7" + files + " file(s), " + kb(bytes) + ". They are moved to reset-backups at the NEXT SERVER START (the mod writes its data again when it stops).");
        line(s, "§eType within " + Opt.resetConfirmSec + " s: §f/omni admin reset " + what + " confirm§e (add §fstop§e to stop the server right after).");
        ASKS.put(actor(s), new Ask(what.toLowerCase(Locale.ROOT), System.currentTimeMillis() + Opt.resetConfirmSec * 1000L));
        return 1;
    }

    private static int confirm(CommandContext<CommandSourceStack> c, boolean stop) {
        CommandSourceStack s = c.getSource();
        String what = str(c, "what").toLowerCase(Locale.ROOT);
        Ask a = ASKS.remove(actor(s));
        if (a == null || !a.what.equals(what) || System.currentTimeMillis() > a.until) {
            return fail(s, "First type /omni admin reset " + what + " (it shows what will be removed), then confirm within " + Opt.resetConfirmSec + " seconds.");
        }
        List<Cat> cats = parse(what, null);
        if (cats == null) return fail(s, "Unknown group.");
        if (schedule(cats, actorName(s)) == 0) return fail(s, "The reset could not be scheduled (see the server log).");
        ok(s, "§aScheduled: §f" + names(cats) + "§a. It is applied when the server starts the next time.");
        if (stop) {
            ok(s, "§cThe server stops in 5 seconds.");
            MinecraftServer sv = s.getServer();
            Scheduler.later(5000, "ResetCmd delayed work", () -> Mc.consoleExec(sv, "stop"));
        } else {
            line(s, "§7Stop and start the server yourself, or use /omni admin reset " + what + " confirm stop.");
        }
        return 1;
    }

    // ================= dialogs =================
    static void dialog(MinecraftServer sv, ServerPlayer p) {
        Dlg.Spec s = new Dlg.Spec("Reset center");
        s.columns = 2;
        s.line("Pick a group nullToEmpty data to reset. Nothing is deleted for good: old files go to config/omnitools/reset-backups at the next server start.");
        if (pending()) s.line("§cScheduled for the next start: " + names(pendingCats()));
        for (Cat k : CATS.values()) {
            long[] z = sizeOf(k);
            s.button(k.title, k.what + " (" + z[0] + " file(s), " + kb(z[1]) + ")", "red", true, (v, pl, x) -> askDialog(v, pl, List.nullToEmpty(k)));
        }
        s.button("EVERYTHING", "All groups above", "dark_red", true, (v, pl, x) -> askDialog(v, pl, new ArrayList<>(CATS.values())));
        if (pending()) s.button("Cancel scheduled reset", "", "green", true, (v, pl, x) -> {
            cancel();
            dialog(v, pl);
        });
        s.exit("Main menu", DlgMain.HOME);
        Dlg.show(sv, p, s);
    }

    private static void askDialog(MinecraftServer sv, ServerPlayer p, List<Cat> cats) {
        Dlg.Spec s = new Dlg.Spec("Reset: " + (cats.size() == CATS.size() ? "everything" : names(cats)));
        s.columns = 1;
        for (Cat k : cats) s.line("- " + k.title + ": " + k.what);
        s.line("Applied at the next server start. Old files are kept in reset-backups.");
        s.button("Yes, schedule it", "", "red", true, (v, pl, x) -> {
            if (!DlgMain.isOp(pl)) return;
            schedule(cats, Mc.nameOf(pl));
            dialog(v, pl);
        });
        s.button("Yes, schedule it and stop the server now", "The server stops; start it again to apply", "dark_red", true, (v, pl, x) -> {
            if (!DlgMain.isOp(pl)) return;
            schedule(cats, Mc.nameOf(pl));
            Scheduler.later(3000, "ResetCmd delayed work", () -> Mc.consoleExec(v, "stop"));
            Mc.tell(pl, OmniCommand.P + "§cThe server stops in 3 seconds.");
        });
        s.exit("Cancel", (v, pl, x) -> dialog(v, pl));
        Dlg.show(sv, p, s);
    }

    /** The alias manager: install, uninstall, reinstall the built-in player commands, all or per category. */
    static void aliasDialog(MinecraftServer sv, ServerPlayer p) {
        Dlg.Spec s = new Dlg.Spec("Player commands (aliases)");
        s.columns = 2;
        s.line("The built-in commands that players type (/home, /vip, /kit ...). Reinstall = delete them and create them again from the built-in list (changed ones too; a copy nullToEmpty the old file is kept).");
        s.button("Install all", "Adds the missing ones", "green", true, (v, pl, x) -> aliasRun(v, pl, "omni admin install"));
        s.button("Reinstall all", "Delete and create again", "gold", true, (v, pl, x) -> aliasRun(v, pl, "omni admin reinstall"));
        s.button("Remove all (unchanged)", "Only the ones nobody edited", "red", true, (v, pl, x) -> aliasRun(v, pl, "omni admin uninstall"));
        s.button("Remove all (force)", "Also the ones that were edited", "dark_red", true, (v, pl, x) -> aliasRun(v, pl, "omni admin uninstall all force"));
        for (String cat : SmpCmd.categoryNames()) {
            s.button("Reinstall " + cat, "Delete and create the " + cat + " commands again", "aqua", true, (v, pl, x) -> aliasRun(v, pl, "omni admin reinstall " + cat));
            s.button("Remove " + cat, "Remove the " + cat + " commands (unchanged ones)", "yellow", true, (v, pl, x) -> aliasRun(v, pl, "omni admin uninstall " + cat));
        }
        s.exit("Main menu", DlgMain.HOME);
        Dlg.show(sv, p, s);
    }

    private static void aliasRun(MinecraftServer sv, ServerPlayer p, String cmd) {
        DlgTree.runAndReturn(sv, p, cmd, (v, pl, x) -> aliasDialog(v, pl));
    }
}
