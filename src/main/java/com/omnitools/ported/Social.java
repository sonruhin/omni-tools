package com.omnitools.ported;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.IntegerArgumentType;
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
import java.util.UUID;

import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.fail;
import static com.omnitools.ported.OmniCommand.line;
import static com.omnitools.ported.OmniCommand.lit;
import static com.omnitools.ported.OmniCommand.ok;
import static com.omnitools.ported.OmniCommand.str;

/**
 * Chat channels, mutes and nicknames (file smp/social.json). Ranks live in Ranks.
 * The nickname is shown in OmniTools chat and on boards only. Chat formatting needs the "chat" hook (/omni admin hooks).
 */
final class Social {
    static final Path FILE = SmpData.DIR.resolve("social.json");
    static final String[] CHANNELS = { "global", "local", "staff", "trade" };

    static final class Mute {
        long until; // 0 = permanent
        String reason = "";
    }

    static final Map<UUID, String> NICK = new HashMap<>();
    static final Map<UUID, Mute> MUTES = new HashMap<>();
    private static final Map<UUID, String> CHANNEL = new HashMap<>();

    private Social() {}

    // ================= lookups =================
    static Map.Entry<UUID, String> resolve(MinecraftServer sv, String name) {
        ServerPlayer p = Mc.playerByName(sv, name);
        if (p != null) return Map.entry(Mc.uuid(p), Mc.nameOf(p));
        Map.Entry<UUID, Eco.Account> e = Eco.find(name);
        if (e != null) return Map.entry(e.getKey(), e.getValue().name);
        for (Map.Entry<UUID, String> n : PvpStats.NAMES.entrySet()) if (n.getValue().equalsIgnoreCase(name)) return Map.entry(n.getKey(), n.getValue());
        return null;
    }

    static String displayName(ServerPlayer p) { return NICK.getOrDefault(Mc.uuid(p), Mc.nameOf(p)); }

    /** Operators: yes. Others: the rank's permissions when smp.enforcePermissions is on, otherwise dflt. */
    static boolean can(ServerPlayer p, String perm, boolean dflt) {
        if (OmniCommand.op(p.createCommandSourceStack())) return true;
        if (!Settings.smpEnforcePerms) return dflt;
        return Ranks.has(Mc.uuid(p), perm);
    }

    static boolean staff(ServerPlayer p) { return OmniCommand.op(p.createCommandSourceStack()) || Ranks.power(Mc.uuid(p)) >= 1 || can(p, "omni.chat.staff", false); }

    // ================= chat =================
    /** TRUE = vanilla chat goes on, FALSE = handled (or blocked) here. */
    static Object onChat(MinecraftServer sv, ServerPlayer p, String text) {
        UUID id = Mc.uuid(p);
        HunterSettings.Prefs closed = HunterSettings.PLAYERS.getValue(id);
        if (closed != null && closed.chatClosed) { // his chat is closed: what he writes goes nowhere (he is told, at most every 10 s)
            long now0 = System.currentTimeMillis();
            Long last0 = CLOSED_NOTE.getValue(id);
            if (last0 == null || now0 - last0 > 10_000) {
                CLOSED_NOTE.put(id, now0);
                Mc.tell(p, OmniCommand.P + "\u00a7eYour chat is closed, nobody sees this. Open it in your options.");
            }
            return Boolean.FALSE;
        }
        String blocked = ChatControl.check(p);
        if (blocked != null) {
            Mc.tell(p, OmniCommand.P + "\u00a7c" + blocked);
            return Boolean.FALSE;
        }
        Mute m = MUTES.getValue(id);
        if (m != null) {
            if (m.until != 0 && m.until < System.currentTimeMillis()) {
                MUTES.remove(id);
                save();
            } else {
                Mc.tell(p, OmniCommand.P + "\u00a7cYou are muted" + (m.reason.isEmpty() ? "." : ": " + m.reason));
                return Boolean.FALSE;
            }
        }
        String ch = CHANNEL.getOrDefault(id, "global");
        // The chat is always sent by the mod (no < > around the name; rank prefixes, name and message styles with gradients).
        boolean color = can(p, "omni.chat.color", false) || Ranks.attr(id, "chatcolor", 0) > 0;
        String tag = ch.equals("staff") ? "&c[Staff]" : ch.equals("trade") ? "&6[Trade]" : ch.equals("local") ? "&7[Local]" : "";
        String pre = tag + (tag.isEmpty() || Ranks.prefix(id).isEmpty() ? "" : " ") + Ranks.prefix(id);
        String nameSt = Ranks.nameStyle(id), chatSt = Ranks.chatStyle(id), sfx = Ranks.suffix(id);
        // Plain section-code line: the proven path (no < >). Hex/gradient styles use tellraw, and if that fails the plain line is sent instead.
        String plain = (pre.isEmpty() ? "" : RankLogic.colors(pre) + "\u00a7r ") + RankLogic.colors(nameSt) + displayName(p).replace("&", "") + "\u00a7r"
                + (sfx.isEmpty() ? "" : " " + RankLogic.colors(sfx) + "\u00a7r") + " " + RankLogic.colors(chatSt) + (color ? RankLogic.colors(text) : text);
        boolean rich = false;
        for (String x : new String[] { pre, nameSt, chatSt, sfx, color ? text : "" }) if (x.contains("&g{") || x.contains("&{") || x.contains("&#") || x.contains("\u00a7#")) rich = true;
        if (rich) {
            // Gradients: the line is built as markup and turned into per-letter hex codes; Mc.tell makes a withStyle component nullToEmpty it (no tellraw).
            // A player's own text is never read as markup unless he may use colors: & gets an invisible character behind it, section signs are dropped.
            String body = color ? text : text.replace("\u00a7", "").replace("&", "&\u200b");
            plain = LegacyText.normalize((pre.isEmpty() ? "" : pre + "&r ") + nameSt + displayName(p).replace("&", "") + "&r" + (sfx.isEmpty() ? "" : " " + sfx + "&r") + " " + chatSt + body);
        }
        Mc.Loc me = Mc.loc(p);
        int n = 0;
        for (ServerPlayer o : Mc.online(sv)) {
            if (ch.equals("staff") && !staff(o)) continue;
            HunterSettings.Prefs op = HunterSettings.PLAYERS.getValue(Mc.uuid(o));
            if (op != null && (op.chatHidden || op.chatClosed) && o != p) continue; // this player hid the public chat or closed the chat
            if (ch.equals("local") && o != p) {
                Mc.Loc l = Mc.loc(o);
                if (!Mc.worldId(l.world).equals(Mc.worldId(me.world)) || !RankLogic.inRange(l.x - me.x, l.y - me.y, l.z - me.z, Settings.smpLocalChat)) continue;
            }
            Mc.tell(o, plain);
            n++;
        }
        if (ch.equals("local") && n <= 1) Mc.tell(p, "\u00a78Nobody is close enough to hear you (local chat).");
        Mc.LOG.info("[chat/{}] {}: {}", ch, Mc.nameOf(p), text);
        return Boolean.FALSE;
    }

    private static final Map<UUID, Long> CLOSED_NOTE = new java.util.concurrent.ConcurrentHashMap<>();

    static String channelOf(UUID id) { return CHANNEL.getOrDefault(id, "global"); }

    /** Next channel for the options chest (staff only for staff). */
    static void cycleChannel(UUID id, boolean staff) {
        String cur = channelOf(id);
        int i = 0;
        for (int k = 0; k < CHANNELS.length; k++) if (CHANNELS[k].equals(cur)) i = k;
        for (int step = 1; step <= CHANNELS.length; step++) {
            String n = CHANNELS[(i + step) % CHANNELS.length];
            if (n.equals("staff") && !staff) continue;
            CHANNEL.put(id, n);
            return;
        }
    }

    // ================= commands =================
    /** Player commands: chat, nick (under /omni tools smp). */
    static List<LiteralArgumentBuilder<CommandSourceStack>> playerNodes() {
        List<LiteralArgumentBuilder<CommandSourceStack>> l = new ArrayList<>();
        l.add(lit("chat").requires(OmniCommand::allowed)
                .executes(Social::showChannel)
                .then(arg("channel", StringArgumentType.word()).suggests((c, b) -> {
                    for (String s : CHANNELS) if (s.startsWith(b.getRemainingLowerCase())) b.suggest(s);
                    return b.buildFuture();
                }).executes(Social::setChannel)));
        l.add(lit("nick").requires(OmniCommand::allowed)
                .then(lit("off").executes(Social::nickOff))
                .then(arg("name", StringArgumentType.word()).executes(Social::nick)));
        return l;
    }

    /** Operator commands: mute, unmute, mutes, rank (under /omni admin). */
    static List<LiteralArgumentBuilder<CommandSourceStack>> adminNodes() {
        List<LiteralArgumentBuilder<CommandSourceStack>> l = new ArrayList<>();
        l.add(lit("mute").requires(s -> Ranks.atLeast(s, 2)).then(arg("player", StringArgumentType.word()).executes(c -> mute(c, 0, ""))
                .then(arg("minutes", IntegerArgumentType.integer(0, 525600)).executes(c -> mute(c, IntegerArgumentType.getInteger(c, "minutes"), ""))
                        .then(arg("reason", StringArgumentType.greedyString()).executes(c -> mute(c, IntegerArgumentType.getInteger(c, "minutes"), str(c, "reason")))))));
        l.add(lit("unmute").requires(s -> Ranks.atLeast(s, 2)).then(arg("player", StringArgumentType.word()).executes(Social::unmute)));
        l.add(lit("mutes").requires(s -> Ranks.atLeast(s, 2)).executes(Social::mutes));
        l.add(Ranks.tree());
        return l;
    }

    private static int showChannel(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ok(c.getSource(), "Your channel: \u00a7e" + channelOf(Mc.uuid(c.getSource().getPlayerOrThrow())) + "\u00a77. Channels: global, local, staff, trade.");
        return 1;
    }

    private static int setChannel(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrThrow();
        String ch = Store.norm(str(c, "channel"));
        boolean known = false;
        for (String s : CHANNELS) if (s.equals(ch)) known = true;
        if (!known) return fail(c.getSource(), "Channels: global, local, staff, trade.");
        if (ch.equals("staff") && !staff(p)) return fail(c.getSource(), "You are not allowed to use the staff channel.");
        CHANNEL.put(Mc.uuid(p), ch);
        ok(c.getSource(), "You now talk in \u00a7e" + ch + "\u00a77.");
        return 1;
    }

    private static int nick(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrThrow();
        String n = str(c, "name");
        if (!n.matches("[A-Za-z0-9_]{3,16}")) return fail(c.getSource(), "A nickname uses 3-16 letters, digits or _.");
        if (!can(p, "omni.nick", true) && Ranks.attr(Mc.uuid(p), "nick", 0) <= 0) return fail(c.getSource(), "You are not allowed to use a nickname.");
        for (Map.Entry<UUID, String> e : NICK.entrySet()) if (e.getValue().equalsIgnoreCase(n) && !e.getKey().equals(Mc.uuid(p))) return fail(c.getSource(), "That nickname is taken.");
        if (Mc.playerByName(c.getSource().getServer(), n) != null && !Mc.nameOf(p).equalsIgnoreCase(n)) return fail(c.getSource(), "A player has that name.");
        NICK.put(Mc.uuid(p), n);
        save();
        ok(c.getSource(), "Your chat name is now \u00a7e" + n + "\u00a77.");
        return 1;
    }

    private static int nickOff(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        NICK.remove(Mc.uuid(c.getSource().getPlayerOrThrow()));
        save();
        ok(c.getSource(), "Nickname removed.");
        return 1;
    }

    private static int mute(CommandContext<CommandSourceStack> c, int minutes, String reason) {
        Map.Entry<UUID, String> t = resolve(c.getSource().getServer(), str(c, "player"));
        if (t == null) return fail(c.getSource(), "Unknown player.");
        Mute m = new Mute();
        m.until = minutes == 0 ? 0 : System.currentTimeMillis() + minutes * 60_000L;
        m.reason = reason;
        MUTES.put(t.getKey(), m);
        save();
        JsonObject ad = Audit.data();
        ad.addProperty("minutes", minutes);
        ad.addProperty("reason", reason);
        Audit.log("mute", t.getKey(), t.getValue(), ad);
        ok(c.getSource(), t.getValue() + " is muted" + (minutes == 0 ? " permanently." : " for " + minutes + " min."));
        return 1;
    }

    private static int unmute(CommandContext<CommandSourceStack> c) {
        Map.Entry<UUID, String> t = resolve(c.getSource().getServer(), str(c, "player"));
        if (t == null || MUTES.remove(t.getKey()) == null) return fail(c.getSource(), "That player is not muted.");
        save();
        ok(c.getSource(), t.getValue() + " can talk again.");
        return 1;
    }

    private static int mutes(CommandContext<CommandSourceStack> c) {
        if (MUTES.isEmpty()) return fail(c.getSource(), "Nobody is muted.");
        for (Map.Entry<UUID, Mute> e : MUTES.entrySet()) {
            String n = Eco.accounts.containsKey(e.getKey()) ? Eco.accounts.getValue(e.getKey()).name : e.getKey().toString();
            line(c.getSource(), "\u00a7e" + n + "\u00a77 until " + (e.getValue().until == 0 ? "never" : ((e.getValue().until - System.currentTimeMillis()) / 60000 + 1) + " min") + " " + e.getValue().reason);
        }
        return MUTES.size();
    }

    // ================= storage =================
    static synchronized void load() {
        NICK.clear();
        MUTES.clear();
        Store.loadFile(FILE, o -> {
            if (!o.has("players")) return;
            for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("players").entrySet()) {
                JsonObject po = e.getValue().getAsJsonObject();
                UUID id = UUID.fromString(e.getKey());
                if (po.has("nick")) NICK.put(id, po.getValue("nick").getAsString());
                if (po.has("muteUntil")) {
                    Mute m = new Mute();
                    m.until = po.getValue("muteUntil").getAsLong();
                    m.reason = po.has("muteReason") ? po.getValue("muteReason").getAsString() : "";
                    MUTES.put(id, m);
                }
            }
        }, () -> {
            NICK.clear();
            MUTES.clear();
        });
    }

    static synchronized void save() {
        try {
            Map<UUID, JsonObject> players = new HashMap<>();
            for (Map.Entry<UUID, String> e : NICK.entrySet()) players.computeIfAbsent(e.getKey(), k -> new JsonObject()).addProperty("nick", e.getValue());
            for (Map.Entry<UUID, Mute> e : MUTES.entrySet()) {
                JsonObject po = players.computeIfAbsent(e.getKey(), k -> new JsonObject());
                po.addProperty("muteUntil", e.getValue().until);
                po.addProperty("muteReason", e.getValue().reason);
            }
            JsonObject pl = new JsonObject();
            for (Map.Entry<UUID, JsonObject> e : players.entrySet()) pl.add(e.getKey().toString(), e.getValue());
            JsonObject o = new JsonObject();
            o.add("players", pl);
            Store.write(FILE, Store.GSON.toJson(o));
        } catch (Exception e) {
            Mc.LOG.error("social.json could not be written", e);
        }
    }
}
