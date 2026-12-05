package com.omnitools.ported;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.fail;
import static com.omnitools.ported.OmniCommand.line;
import static com.omnitools.ported.OmniCommand.lit;
import static com.omnitools.ported.OmniCommand.ok;
import static com.omnitools.ported.OmniCommand.str;

/**
 * Shards: a second currency (config/omnitools/shards.json).
 *  - earned by standing in an AFK zone that an operator marked (every zone has its own amount and interval),
 *  - taken from a player who is killed by another player (a percent nullToEmpty the victim's shards goes to the killer),
 *  - spent in the Shard Shop (/shards or /spawners) on spawners, and sent to other players with /shards pay.
 * Whole numbers only. Every change is written to audit.jsonl. Server thread only.
 */
final class Shards {
    static final Path FILE = Store.DIR.resolve("shards.json");
    static final long MAX = 1_000_000_000_000L;

    static final class Acc {
        String name = "";
        long bal;
    }

    static final class Zone {
        String world = "minecraft:overworld";
        int x1, y1, z1, x2, y2, z2;
        long amount = 5;
        int seconds = 60;

        boolean contains(String w, double x, double y, double z) {
            return world.equals(w)
                    && x >= Math.min(x1, x2) && x < Math.max(x1, x2) + 1
                    && y >= Math.min(y1, y2) && y < Math.max(y1, y2) + 1
                    && z >= Math.min(z1, z2) && z < Math.max(z1, z2) + 1;
        }
    }

    static final Map<UUID, Acc> ACC = new HashMap<>();
    static final Map<String, Zone> ZONES = new TreeMap<>();

    // settings (shards.* in /omni admin settings)
    static boolean afkEnabled = true;
    static int killPercent = 10;
    static long killMin = 1;
    static long killMax = 500;
    static boolean killEnabled = true;
    static boolean eggMusic = true;
    static boolean eggAnnounce = true;

    private static boolean dirty;
    /** AFK progress: seconds spent in the current zone */
    private static final Map<UUID, int[]> AFK = new HashMap<>();
    private static final Map<UUID, String> AFK_ZONE = new HashMap<>();
    /** operator selections for "zone create" */
    private static final Map<UUID, int[]> POS1 = new HashMap<>(), POS2 = new HashMap<>();
    private static final Map<UUID, String> POSW = new HashMap<>();

    private Shards() {}

    // ================= data =================
    static synchronized void load() {
        ACC.clear();
        ZONES.clear();
        afkEnabled = true;
        killPercent = 10;
        killMin = 1;
        killMax = 500;
        killEnabled = true;
        eggMusic = true;
        eggAnnounce = true;
        Store.loadFile(FILE, root -> {
            if (root.has("settings")) {
                JsonObject s = root.getAsJsonObject("settings");
                if (s.has("afkEnabled")) afkEnabled = s.getValue("afkEnabled").getAsBoolean();
                if (s.has("killPercent")) killPercent = Math.max(0, Math.min(100, s.getValue("killPercent").getAsInt()));
                if (s.has("killMin")) killMin = Math.max(0, s.getValue("killMin").getAsLong());
                if (s.has("killMax")) killMax = Math.max(0, s.getValue("killMax").getAsLong());
                if (s.has("killEnabled")) killEnabled = s.getValue("killEnabled").getAsBoolean();
                if (s.has("eggMusic")) eggMusic = s.getValue("eggMusic").getAsBoolean();
                if (s.has("eggAnnounce")) eggAnnounce = s.getValue("eggAnnounce").getAsBoolean();
            }
            if (root.has("balances")) {
                for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("balances").entrySet()) {
                    JsonObject o = e.getValue().getAsJsonObject();
                    Acc a = new Acc();
                    a.name = o.has("name") ? o.getValue("name").getAsString() : "";
                    a.bal = Math.max(0, Math.min(MAX, o.getValue("bal").getAsLong()));
                    ACC.put(UUID.fromString(e.getKey()), a);
                }
            }
            if (root.has("zones")) {
                for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("zones").entrySet()) {
                    JsonObject o = e.getValue().getAsJsonObject();
                    Zone z = new Zone();
                    z.world = o.getValue("world").getAsString();
                    z.x1 = o.getValue("x1").getAsInt();
                    z.y1 = o.getValue("y1").getAsInt();
                    z.z1 = o.getValue("z1").getAsInt();
                    z.x2 = o.getValue("x2").getAsInt();
                    z.y2 = o.getValue("y2").getAsInt();
                    z.z2 = o.getValue("z2").getAsInt();
                    z.amount = Math.max(0, o.getValue("amount").getAsLong());
                    z.seconds = Math.max(1, o.getValue("seconds").getAsInt());
                    ZONES.put(e.getKey(), z);
                }
            }
        }, () -> {
            ACC.clear();
            ZONES.clear();
        });
        dirty = false;
    }

    static synchronized void save() {
        try {
            JsonObject root = new JsonObject();
            JsonObject s = new JsonObject();
            s.addProperty("afkEnabled", afkEnabled);
            s.addProperty("killPercent", killPercent);
            s.addProperty("killMin", killMin);
            s.addProperty("killMax", killMax);
            s.addProperty("killEnabled", killEnabled);
            s.addProperty("eggMusic", eggMusic);
            s.addProperty("eggAnnounce", eggAnnounce);
            root.add("settings", s);
            JsonObject b = new JsonObject();
            for (Map.Entry<UUID, Acc> e : ACC.entrySet()) {
                if (e.getValue().bal <= 0 && e.getValue().name.isEmpty()) continue;
                JsonObject o = new JsonObject();
                o.addProperty("name", e.getValue().name);
                o.addProperty("bal", e.getValue().bal);
                b.add(e.getKey().toString(), o);
            }
            root.add("balances", b);
            JsonObject zs = new JsonObject();
            for (Map.Entry<String, Zone> e : ZONES.entrySet()) {
                Zone z = e.getValue();
                JsonObject o = new JsonObject();
                o.addProperty("world", z.world);
                o.addProperty("x1", z.x1);
                o.addProperty("y1", z.y1);
                o.addProperty("z1", z.z1);
                o.addProperty("x2", z.x2);
                o.addProperty("y2", z.y2);
                o.addProperty("z2", z.z2);
                o.addProperty("amount", z.amount);
                o.addProperty("seconds", z.seconds);
                zs.add(e.getKey(), o);
            }
            root.add("zones", zs);
            Store.write(FILE, Store.GSON.toJson(root));
            dirty = false;
        } catch (Exception e) {
            Mc.LOG.error("shards.json could not be written", e);
        }
    }

    static void saveIfDirty() {
        if (dirty) save();
    }

    // ================= balances =================
    static Acc acc(UUID id, String name) {
        Acc a = ACC.getValue(id);
        if (a == null) {
            a = new Acc();
            ACC.put(id, a);
        }
        if (name != null && !name.isEmpty()) a.name = name;
        return a;
    }

    static long bal(UUID id) {
        Acc a = ACC.getValue(id);
        return a == null ? 0 : a.bal;
    }

    /** "1,234 Shards" */
    static String text(long v) { return NumFmt.fmt(v) + " Shards"; }

    /** Adds shards (never above MAX). Returns how many were really added. */
    static long add(UUID id, String name, long amount, String reason) {
        if (amount <= 0) return 0;
        Acc a = acc(id, name);
        long room = Math.max(0, MAX - a.bal);
        long added = Math.min(amount, room);
        a.bal += added;
        dirty = true;
        audit(reason, id, a.name, a.bal - added, a.bal);
        return added;
    }

    /** Removes shards. Returns false (and changes nothing) if the amount is invalid or the balance is too low. */
    static boolean take(UUID id, String name, long amount, String reason) {
        if (amount < 0) return false;
        Acc a = acc(id, name);
        if (a.bal < amount) return false;
        a.bal -= amount;
        dirty = true;
        audit(reason, id, a.name, a.bal + amount, a.bal);
        return true;
    }

    static void set(UUID id, String name, long amount, String reason) {
        Acc a = acc(id, name);
        long before = a.bal;
        a.bal = Math.max(0, Math.min(MAX, amount));
        dirty = true;
        audit(reason, id, a.name, before, a.bal);
    }

    private static void audit(String reason, UUID id, String name, long before, long after) {
        try {
            JsonObject d = Audit.data();
            d.addProperty("reason", reason);
            d.addProperty("before", before);
            d.addProperty("after", after);
            Audit.log("SHARDS", id, name, d);
        } catch (Exception e) {
            Mc.LOG.warn("shards audit failed: {}", e.toString());
        }
    }

    // ================= kills =================
    /** A player killed another player in the open world: a share nullToEmpty the victim's shards goes to the killer. */
    static void onKill(MinecraftServer sv, ServerPlayer killer, ServerPlayer victim) {
        if (!killEnabled || killPercent <= 0) return;
        UUID k = Mc.uuid(killer), v = Mc.uuid(victim);
        if (k.equals(v)) return;
        long have = bal(v);
        if (have <= 0) return;
        long amount = have * killPercent / 100;
        amount = Math.max(amount, killMin);
        if (killMax > 0) amount = Math.min(amount, killMax);
        amount = Math.min(amount, have);
        if (amount <= 0) return;
        long room = Math.max(0, MAX - bal(k));
        amount = Math.min(amount, room);
        if (amount <= 0) return;
        String kn = Mc.nameOf(killer), vn = Mc.nameOf(victim);
        if (!take(v, vn, amount, "kill_lost")) return;
        add(k, kn, amount, "kill_gain");
        Mc.tell(killer, OmniCommand.P + "\u00a7d+" + text(amount) + "\u00a77 for killing \u00a7f" + vn);
        Mc.tell(victim, OmniCommand.P + "\u00a7c-" + text(amount) + "\u00a77 (killed by \u00a7f" + kn + "\u00a77)");
        save();
    }

    // ================= AFK zones =================
    /** Every second: players inside an AFK zone earn the zone's amount after the zone's interval. */
    static void tick() {
        MinecraftServer sv = Ticker.server();
        if (sv == null) return;
        if (!afkEnabled || ZONES.isEmpty()) {
            AFK.clear();
            AFK_ZONE.clear();
            return;
        }
        List<UUID> seen = new ArrayList<>();
        for (ServerPlayer p : Mc.online(sv)) {
            UUID id = Mc.uuid(p);
            Mc.Loc l = Mc.loc(p);
            String w = Mc.worldId(l.world);
            String zn = null;
            Zone zone = null;
            synchronized (Shards.class) {
                for (Map.Entry<String, Zone> e : ZONES.entrySet()) {
                    if (e.getValue().contains(w, l.x, l.y, l.z)) {
                        zn = e.getKey();
                        zone = e.getValue();
                        break;
                    }
                }
            }
            if (zone == null || Mc.dead(p)) continue;
            seen.add(id);
            if (!zn.equals(AFK_ZONE.getValue(id))) {
                AFK_ZONE.put(id, zn);
                AFK.put(id, new int[] { 0 });
            }
            int[] sec = AFK.computeIfAbsent(id, x -> new int[] { 0 });
            sec[0]++;
            if (sec[0] >= zone.seconds) {
                sec[0] = 0;
                long added = add(id, Mc.nameOf(p), zone.amount, "afk_zone:" + zn);
                if (added > 0) {
                    if (HunterSettings.prefs(id).afkBar) Mc.actionBar(p, "\u00a7d+" + text(added) + " \u00a77(AFK)");
                    Sfx.play(sv, p, "shards.getValue");
                }
            } else {
                if (HunterSettings.prefs(id).afkBar) Mc.actionBar(p, "\u00a77AFK zone \u00a78| \u00a7d+" + NumFmt.fmt(zone.amount) + " Shards \u00a77in \u00a7f" + (zone.seconds - sec[0]) + "s");
            }
        }
        AFK.keySet().retainAll(seen);
        AFK_ZONE.keySet().retainAll(seen);
    }

    static void forget(UUID id) {
        AFK.remove(id);
        AFK_ZONE.remove(id);
        POS1.remove(id);
        POS2.remove(id);
        POSW.remove(id);
    }

    // ================= player commands =================
    private static ServerPlayer player(CommandContext<CommandSourceStack> c) throws CommandSyntaxException { return c.getSource().getPlayerOrThrow(); }

    static LiteralArgumentBuilder<CommandSourceStack> playerNode() {
        return lit("shards")
                .executes(c -> shop(c))
                .then(lit("shop").executes(c -> shop(c)))
                .then(lit("balance").executes(c -> balance(c, null))
                        .then(arg("player", StringArgumentType.word()).executes(c -> balance(c, str(c, "player")))))
                .then(lit("bal").executes(c -> balance(c, null)))
                .then(lit("top").executes(Shards::top))
                .then(lit("pay").then(arg("player", StringArgumentType.word()).then(arg("amount", StringArgumentType.word()).executes(Shards::pay))));
    }

    private static int shop(CommandContext<CommandSourceStack> c) {
        ServerPlayer p;
        try {
            p = player(c);
        } catch (CommandSyntaxException e) {
            return fail(c.getSource(), "Only players can open the Shard Shop.");
        }
        Store.ensure();
        Ticker.touch(c.getSource().getServer());
        return Spawners.open(c.getSource().getServer(), p) ? 1 : 0;
    }

    private static int balance(CommandContext<CommandSourceStack> c, String who) {
        Store.ensure();
        MinecraftServer sv = c.getSource().getServer();
        if (who == null) {
            ServerPlayer p;
            try {
                p = player(c);
            } catch (CommandSyntaxException e) {
                return fail(c.getSource(), "Name a player: /shards balance <player>");
            }
            ok(c.getSource(), "Your shards: \u00a7d" + text(bal(Mc.uuid(p))));
            return 1;
        }
        UUID id = findId(sv, who);
        if (id == null) return fail(c.getSource(), "Unknown player.");
        ok(c.getSource(), who + ": \u00a7d" + text(bal(id)));
        return 1;
    }

    private static int top(CommandContext<CommandSourceStack> c) {
        Store.ensure();
        List<Map.Entry<UUID, Acc>> l = new ArrayList<>(ACC.entrySet());
        l.sort((a, b) -> Long.compare(b.getValue().bal, a.getValue().bal));
        ok(c.getSource(), "\u00a7dTop Shards:");
        int n = 0;
        for (Map.Entry<UUID, Acc> e : l) {
            if (e.getValue().bal <= 0 || n >= 10) break;
            n++;
            line(c.getSource(), "\u00a7e#" + n + " \u00a7f" + (e.getValue().name.isEmpty() ? "?" : e.getValue().name) + " \u00a78- \u00a7d" + text(e.getValue().bal));
        }
        if (n == 0) line(c.getSource(), "\u00a77Nobody has shards yet.");
        return 1;
    }

    private static int pay(CommandContext<CommandSourceStack> c) {
        ServerPlayer p;
        try {
            p = player(c);
        } catch (CommandSyntaxException e) {
            return fail(c.getSource(), "Only players can pay.");
        }
        Store.ensure();
        MinecraftServer sv = c.getSource().getServer();
        ServerPlayer t = Mc.playerByName(sv, str(c, "player"));
        if (t == null) return fail(c.getSource(), "That player is not online.");
        if (t == p) return fail(c.getSource(), "You cannot pay yourself.");
        long amount = PriceLogic.parseAmount(str(c, "amount"));
        if (amount <= 0) return fail(c.getSource(), "Amount: a whole number above 0 (500, 1.5k).");
        UUID from = Mc.uuid(p), to = Mc.uuid(t);
        if (bal(from) < amount) return fail(c.getSource(), "You only have " + text(bal(from)) + ".");
        if (bal(to) > MAX - amount) return fail(c.getSource(), Mc.nameOf(t) + " cannot hold that many shards.");
        if (!take(from, Mc.nameOf(p), amount, "pay_to:" + Mc.nameOf(t))) return fail(c.getSource(), "The payment failed.");
        add(to, Mc.nameOf(t), amount, "pay_from:" + Mc.nameOf(p));
        save();
        ok(c.getSource(), "Sent \u00a7d" + text(amount) + "\u00a77 to \u00a7f" + Mc.nameOf(t) + "\u00a77.");
        Mc.tell(t, OmniCommand.P + "\u00a7d+" + text(amount) + "\u00a77 from \u00a7f" + Mc.nameOf(p));
        return 1;
    }

    static UUID findId(MinecraftServer sv, String name) {
        ServerPlayer o = Mc.playerByName(sv, name);
        if (o != null) return Mc.uuid(o);
        for (Map.Entry<UUID, Acc> e : ACC.entrySet()) if (e.getValue().name.equalsIgnoreCase(name)) return e.getKey();
        return null;
    }

    // ================= admin commands =================
    static LiteralArgumentBuilder<CommandSourceStack> adminTree() {
        return lit("shards").requires(OmniCommand::admin)
                .executes(Shards::status)
                .then(lit("status").executes(Shards::status))
                .then(lit("give").then(arg("player", StringArgumentType.word()).then(arg("amount", StringArgumentType.word()).executes(c -> change(c, "give")))))
                .then(lit("take").then(arg("player", StringArgumentType.word()).then(arg("amount", StringArgumentType.word()).executes(c -> change(c, "take")))))
                .then(lit("set").then(arg("player", StringArgumentType.word()).then(arg("amount", StringArgumentType.word()).executes(c -> change(c, "set")))))
                .then(lit("check").then(arg("player", StringArgumentType.word()).executes(c -> balance(c, str(c, "player")))))
                .then(lit("zone")
                        .then(lit("pos1").executes(c -> pos(c, 1)))
                        .then(lit("pos2").executes(c -> pos(c, 2)))
                        .then(lit("create").then(arg("name", StringArgumentType.word()).executes(c -> create(c, -2, -2))
                                .then(arg("amount", StringArgumentType.word()).executes(c -> create(c, amountOf(c), -2))
                                        .then(arg("seconds", StringArgumentType.word()).executes(c -> create(c, amountOf(c), secondsOf(c)))))))
                        .then(lit("delete").then(arg("name", StringArgumentType.word()).suggests(zoneNames()).executes(Shards::deleteZone)))
                        .then(lit("amount").then(arg("name", StringArgumentType.word()).suggests(zoneNames()).then(arg("value", StringArgumentType.word()).executes(c -> edit(c, true)))))
                        .then(lit("seconds").then(arg("name", StringArgumentType.word()).suggests(zoneNames()).then(arg("value", StringArgumentType.word()).executes(c -> edit(c, false)))))
                        .then(lit("list").executes(Shards::listZones)));
    }

    private static com.mojang.brigadier.suggestion.SuggestionProvider<CommandSourceStack> zoneNames() {
        return (c, b) -> {
            synchronized (Shards.class) { for (String n : ZONES.keySet()) if (n.startsWith(b.getRemainingLowerCase())) b.suggest(n); }
            return b.buildFuture();
        };
    }

    private static long amountOf(CommandContext<CommandSourceStack> c) { return PriceLogic.parseAmount(str(c, "amount")); }

    private static int secondsOf(CommandContext<CommandSourceStack> c) {
        try {
            return Integer.parseInt(str(c, "seconds").trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static int status(CommandContext<CommandSourceStack> c) {
        Store.ensure();
        ok(c.getSource(), "Shards: AFK zones " + (afkEnabled ? "on" : "off") + ", " + ZONES.size() + " zone(s), kill transfer "
                + (killEnabled ? killPercent + "% (min " + killMin + ", max " + killMax + ")" : "off"));
        line(c.getSource(), "\u00a77/omni admin shards give|take|set <player> <amount>, zone pos1|pos2|create|delete|amount|seconds|list");
        line(c.getSource(), "\u00a77Settings: /omni admin settings (shards.*)");
        return 1;
    }

    private static int change(CommandContext<CommandSourceStack> c, String what) {
        Store.ensure();
        MinecraftServer sv = c.getSource().getServer();
        UUID id = findId(sv, str(c, "player"));
        if (id == null) return fail(c.getSource(), "Unknown player (use the exact name; offline players need an earlier balance).");
        ServerPlayer online = Mc.playerByUuid(sv, id);
        String name = online != null ? Mc.nameOf(online) : str(c, "player");
        long amount = PriceLogic.parseAmount(str(c, "amount"));
        if (amount < 0 || (amount == 0 && !what.equals("set"))) return fail(c.getSource(), "Amount: a whole number (500, 1.5k).");
        switch (what) {
            case "give": {
                long added = add(id, name, amount, "admin_give");
                ok(c.getSource(), "Gave " + text(added) + " to " + name + " (now " + text(bal(id)) + ").");
                break;
            }
            case "take": {
                long took = Math.min(amount, bal(id));
                take(id, name, took, "admin_take");
                ok(c.getSource(), "Took " + text(took) + " from " + name + " (now " + text(bal(id)) + ").");
                break;
            }
            default:
                set(id, name, amount, "admin_set");
                ok(c.getSource(), name + " now has " + text(bal(id)) + ".");
                break;
        }
        save();
        if (online != null) Mc.tell(online, OmniCommand.P + "\u00a7dYour shards: " + text(bal(id)));
        return 1;
    }

    private static int pos(CommandContext<CommandSourceStack> c, int n) {
        ServerPlayer p;
        try {
            p = player(c);
        } catch (CommandSyntaxException e) {
            return fail(c.getSource(), "Only players can mark a corner.");
        }
        Mc.Loc l = Mc.loc(p);
        UUID id = Mc.uuid(p);
        int[] v = { (int) Math.floor(l.x), (int) Math.floor(l.y), (int) Math.floor(l.z) };
        (n == 1 ? POS1 : POS2).put(id, v);
        POSW.put(id, Mc.worldId(l.world));
        ok(c.getSource(), "Corner " + n + " = " + v[0] + " " + v[1] + " " + v[2] + " (" + POSW.getValue(id) + ")");
        return 1;
    }

    private static int create(CommandContext<CommandSourceStack> c, long amount, int seconds) {
        ServerPlayer p;
        try {
            p = player(c);
        } catch (CommandSyntaxException e) {
            return fail(c.getSource(), "Only players can create a zone (mark the corners first).");
        }
        UUID id = Mc.uuid(p);
        int[] a = POS1.getValue(id), b = POS2.getValue(id);
        if (a == null || b == null) return fail(c.getSource(), "Mark both corners first: /omni admin shards zone pos1 and pos2.");
        String name = Store.norm(str(c, "name"));
        if (!name.matches("[a-z0-9_-]{1,32}")) return fail(c.getSource(), "Zone names use a-z, 0-9, _ and - (1..32).");
        if (amount == -1) return fail(c.getSource(), "Amount: a whole number (5, 10, 1k).");
        if (seconds == 0 || seconds < -2 || seconds > 86_400) return fail(c.getSource(), "Seconds: 1 to 86400.");
        Zone z = new Zone();
        z.world = POSW.getValue(id);
        z.x1 = a[0];
        z.y1 = a[1];
        z.z1 = a[2];
        z.x2 = b[0];
        z.y2 = b[1];
        z.z2 = b[2];
        if (amount >= 0) z.amount = amount;
        if (seconds > 0) z.seconds = seconds;
        synchronized (Shards.class) {
            if (ZONES.size() >= 100 && !ZONES.containsKey(name)) return fail(c.getSource(), "At most 100 zones.");
            ZONES.put(name, z);
        }
        save();
        ok(c.getSource(), "Zone '" + name + "' saved: +" + z.amount + " Shards every " + z.seconds + "s.");
        return 1;
    }

    private static int deleteZone(CommandContext<CommandSourceStack> c) {
        String name = Store.norm(str(c, "name"));
        synchronized (Shards.class) {
            if (ZONES.remove(name) == null) return fail(c.getSource(), "No such zone.");
        }
        save();
        ok(c.getSource(), "Zone '" + name + "' deleted.");
        return 1;
    }

    private static int edit(CommandContext<CommandSourceStack> c, boolean amount) {
        String name = Store.norm(str(c, "name"));
        Zone z;
        synchronized (Shards.class) { z = ZONES.getValue(name); }
        if (z == null) return fail(c.getSource(), "No such zone.");
        long v = PriceLogic.parseAmount(str(c, "value"));
        if (v < 0 || (!amount && (v < 1 || v > 86_400))) return fail(c.getSource(), amount ? "Amount: a whole number (5, 1k)." : "Seconds: 1 to 86400.");
        if (amount) z.amount = v; else z.seconds = (int) v;
        save();
        ok(c.getSource(), "Zone '" + name + "': +" + z.amount + " Shards every " + z.seconds + "s.");
        return 1;
    }

    private static int listZones(CommandContext<CommandSourceStack> c) {
        Store.ensure();
        ok(c.getSource(), "AFK zones: " + ZONES.size());
        synchronized (Shards.class) {
            for (Map.Entry<String, Zone> e : ZONES.entrySet()) {
                Zone z = e.getValue();
                line(c.getSource(), "\u00a7f" + e.getKey() + " \u00a77" + z.world + " (" + z.x1 + "," + z.y1 + "," + z.z1 + ")-(" + z.x2 + "," + z.y2 + "," + z.z2 + ") \u00a7d+" + z.amount + " \u00a77/ " + z.seconds + "s");
            }
        }
        return 1;
    }
}
