package com.omnitools.ported;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.fail;
import static com.omnitools.ported.OmniCommand.lit;
import static com.omnitools.ported.OmniCommand.ok;
import static com.omnitools.ported.OmniCommand.admin;
import static com.omnitools.ported.OmniCommand.str;

/**
 * /omni duel: 1v1 duels in arenas.
 * Players fight with their own gear. The winner is healed and teleported back where they stood.
 * A background timer only asks the server thread to check duels once per second; all game state is touched on the server thread.
 */
final class DuelCmd {
    private static final long REQUEST_MS = 60_000L;
    private static final long MAX_DUEL_MS = 10 * 60_000L;

    private static final Map<UUID, Req> PENDING = new HashMap<>();
    private static final List<Duel> ACTIVE = new ArrayList<>();
    private static volatile MinecraftServer server;

    private static final class Req {
        UUID from;
        UUID to;
        String arena;
        long time;
    }

    private static final class Duel {
        UUID a;
        UUID b;
        Mc.Loc homeA;
        Mc.Loc homeB;
        long start;
        /** temporary copy of the arena world, deleted when the duel ends (null = the original world) */
        GameInstances.Inst inst;
    }

    private DuelCmd() {}

    static boolean inDuel(UUID id) {
        for (Duel d : ACTIVE) if (d.a.equals(id) || d.b.equals(id)) return true;
        return false;
    }

    private static Duel duelOf(UUID id) {
        for (Duel d : ACTIVE) if (d.a.equals(id) || d.b.equals(id)) return d;
        return null;
    }

    // ================= tree =================
    static LiteralArgumentBuilder<CommandSourceStack> tree() {
        return lit("duel")
                .executes(c -> help(c.getSource()))
                .then(lit("arena").requires(OmniCommand::admin)
                        .then(lit("set").then(arg("name", StringArgumentType.word()).suggests(arenaNames())
                                .then(arg("point", IntegerArgumentType.integer(1, 2)).executes(DuelCmd::arenaSet))))
                        .then(lit("remove").then(arg("name", StringArgumentType.word()).suggests(arenaNames())
                                .executes(DuelCmd::arenaRemove)))
                        .then(lit("list").executes(DuelCmd::arenaList)))
                .then(lit("request").then(arg("player", EntityArgument.method_9305())
                        .then(arg("arena", StringArgumentType.word()).suggests(arenaNames())
                                .executes(DuelCmd::request))))
                .then(lit("accept").executes(DuelCmd::accept))
                .then(lit("deny").executes(DuelCmd::deny))
                .then(lit("forfeit").executes(DuelCmd::forfeit));
    }

    private static SuggestionProvider<CommandSourceStack> arenaNames() {
        return (c, b) -> {
            Store.ensure();
            String r = b.getRemainingLowerCase();
            for (String n : Store.arenas.keySet()) if (n.startsWith(r)) b.suggest(n);
            return b.buildFuture();
        };
    }

    private static int help(CommandSourceStack s) {
        String d = Settings.cmd("duel");
        ok(s, "/" + d + " request <player> <arena> \u00a77| \u00a7f/" + d + " accept | deny | forfeit");
        if (admin(s)) ok(s, "/omni duel arena set <name> <1|2> \u00a77| \u00a7f/omni duel arena remove <name> | list");
        return 1;
    }

    // ================= arenas =================
    private static int arenaSet(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        ServerPlayer p = src.method_9207();
        String name = Store.norm(str(c, "name"));
        int point = IntegerArgumentType.getInteger(c, "point");
        Store.Arena a = Store.arenas.get(name);
        if (a == null) {
            a = new Store.Arena();
            Store.arenas.put(name, a);
        }
        String world = Mc.worldId(p.method_51469());
        if ((a.has1 || a.has2) && !a.world.equals(world)) {
            return fail(src, "Both points must be in the same world (" + a.world + ").");
        }
        a.world = world;
        if (point == 1) {
            a.has1 = true;
            a.x1 = p.method_23317();
            a.y1 = p.method_23318();
            a.z1 = p.method_23321();
            a.yaw1 = p.method_36454();
        } else {
            a.has2 = true;
            a.x2 = p.method_23317();
            a.y2 = p.method_23318();
            a.z2 = p.method_23321();
            a.yaw2 = p.method_36454();
        }
        Store.saveArenas();
        ok(src, "Arena \u00a7e" + name + "\u00a77 point \u00a7f" + point + "\u00a77 set." + (a.ready() ? " \u00a7aArena is ready." : " Set the other point too."));
        return 1;
    }

    private static int arenaRemove(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        if (Store.arenas.remove(Store.norm(str(c, "name"))) == null) return fail(src, "No such arena.");
        Store.saveArenas();
        ok(src, "Arena removed.");
        return 1;
    }

    private static int arenaList(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        if (Store.arenas.isEmpty()) return fail(src, "There are no arenas. Use /omni duel arena set <name> <1|2>");
        for (Map.Entry<String, Store.Arena> e : Store.arenas.entrySet()) {
            Store.Arena a = e.getValue();
            OmniCommand.line(src, "\u00a7e" + e.getKey() + " \u00a77(" + a.world + ") " + (a.ready() ? "\u00a7aready" : "\u00a7cincomplete"));
        }
        return Store.arenas.size();
    }

    // ================= requests =================
    private static void ensureTimer(MinecraftServer s) {
        if (server != s) { // a different server (e.g. another singleplayer world)
            ACTIVE.clear();
            PENDING.clear();
            server = s;
        }
        Ticker.touch(s); // duels are checked once per second by the shared Ticker job registered in OmniTools
    }

    private static int request(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        MinecraftServer sv = src.method_9211();
        ensureTimer(sv);
        ServerPlayer from = src.method_9207();
        ServerPlayer to = EntityArgument.method_9315(c, "player");
        String arena = Store.norm(str(c, "arena"));
        Store.Arena a = Store.arenas.get(arena);
        if (a == null || !a.ready()) return fail(src, "That arena does not exist or is not ready.");
        if (Mc.uuid(from).equals(Mc.uuid(to))) return fail(src, "You cannot duel yourself.");
        if (inDuel(Mc.uuid(from))) return fail(src, "You are already in a duel.");
        if (inDuel(Mc.uuid(to))) return fail(src, Mc.nameOf(to) + " is already in a duel.");
        Req r = new Req();
        r.from = Mc.uuid(from);
        r.to = Mc.uuid(to);
        r.arena = arena;
        r.time = System.currentTimeMillis();
        PENDING.put(r.to, r);
        Mc.tell(to, OmniCommand.P + "\u00a7e" + Mc.nameOf(from) + "\u00a77 challenges you to a duel in \u00a7f" + arena
                + "\u00a77. You fight with your own gear, and normal death rules apply. Type \u00a7a/" + Settings.cmd("duel") + " accept\u00a77 or \u00a7c/"
                + Settings.cmd("duel") + " deny\u00a77 (expires in 60s).");
        ok(src, "Duel request sent to \u00a7e" + Mc.nameOf(to) + "\u00a77.");
        return 1;
    }

    private static Req take(CommandSourceStack src, ServerPlayer me) {
        Req r = PENDING.remove(Mc.uuid(me));
        if (r == null) {
            fail(src, "You have no pending duel request.");
            return null;
        }
        if (System.currentTimeMillis() - r.time > REQUEST_MS) {
            fail(src, "That duel request has expired.");
            return null;
        }
        return r;
    }

    private static int deny(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        CommandSourceStack src = c.getSource();
        ServerPlayer me = src.method_9207();
        Req r = take(src, me);
        if (r == null) return 0;
        ServerPlayer from = Mc.playerByUuid(src.method_9211(), r.from);
        if (from != null) Mc.tell(from, OmniCommand.P + "\u00a7e" + Mc.nameOf(me) + "\u00a77 denied your duel request.");
        ok(src, "Duel request denied.");
        return 1;
    }

    private static int accept(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        MinecraftServer sv = src.method_9211();
        ensureTimer(sv);
        ServerPlayer me = src.method_9207();
        Req r = take(src, me);
        if (r == null) return 0;
        ServerPlayer from = Mc.playerByUuid(sv, r.from);
        if (from == null) return fail(src, "The challenger is no longer online.");
        if (inDuel(r.from) || inDuel(r.to)) return fail(src, "Someone is already in a duel.");
        Store.Arena a = Store.arenas.get(r.arena);
        if (a == null || !a.ready()) return fail(src, "The arena is no longer available.");
        ServerLevel w = Mc.worldByName(sv, a.world);
        if (w == null) return fail(src, "The arena world is not loaded: " + a.world);

        Duel d = new Duel();
        d.a = r.from;
        d.b = r.to;
        d.homeA = Mc.loc(from);
        d.homeB = Mc.loc(me);
        Returns.set(r.from, SmpData.Pos.of(from));
        Returns.set(Mc.uuid(me), SmpData.Pos.of(me));
        d.start = System.currentTimeMillis();

        MinecraftServer sv0 = src.method_9211();
        if (GameInstances.duels) {
            String[] err = new String[1];
            GameInstances.Inst in = GameInstances.open(sv0, "duel", a.world, null, err);
            ServerLevel cw = in == null ? null : Mc.worldByName(sv0, in.id);
            if (cw != null) {
                d.inst = in;
                w = cw;
            } else {
                if (in != null) GameInstances.close(sv0, in);
                Mc.LOG.warn("[OmniTools] the duel runs in the arena world itself, without a copy: {}", err[0]);
            }
        }
        if (!Mc.tp(from, w, a.x1, a.y1, a.z1, a.yaw1, 0f) || !Mc.tp(me, w, a.x2, a.y2, a.z2, a.yaw2, 0f)) {
            Mc.tp(from, d.homeA);
            Mc.tp(me, d.homeB);
            GameInstances.close(sv0, d.inst);
            Returns.clear(r.from);
            Returns.clear(Mc.uuid(me));
            return fail(src, "Could not teleport both players to the arena.");
        }
        ACTIVE.add(d);
        Mc.tell(from, OmniCommand.P + "\u00a7aDuel started against \u00a7e" + Mc.nameOf(me) + "\u00a7a! Fight! (/" + Settings.cmd("duel") + " forfeit to give up)");
        Mc.tell(me, OmniCommand.P + "\u00a7aDuel started against \u00a7e" + Mc.nameOf(from) + "\u00a7a! Fight! (/" + Settings.cmd("duel") + " forfeit to give up)");
        return 1;
    }

    private static int forfeit(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        CommandSourceStack src = c.getSource();
        ServerPlayer me = src.method_9207();
        Duel d = duelOf(Mc.uuid(me));
        if (d == null) return fail(src, "You are not in a duel.");
        ACTIVE.remove(d);
        MinecraftServer sv = src.method_9211();
        boolean iAmA = d.a.equals(Mc.uuid(me));
        ServerPlayer other = Mc.playerByUuid(sv, iAmA ? d.b : d.a);
        Mc.tp(me, iAmA ? d.homeA : d.homeB);
        Returns.clear(Mc.uuid(me));
        Mc.tell(me, OmniCommand.P + "You forfeited the duel.");
        if (other != null && !Mc.dead(other)) {
            Mc.healFull(other);
            Mc.tp(other, iAmA ? d.homeB : d.homeA);
            Returns.clear(Mc.uuid(other));
            Mc.tell(other, OmniCommand.P + "\u00a7e" + Mc.nameOf(me) + "\u00a77 forfeited. \u00a7aYou win!");
        }
        GameInstances.close(sv, d.inst);
        return 1;
    }

    // ================= timer =================
    /** Ticker job (once per second, server thread). */
    static void tick() {
        MinecraftServer s = server;
        if (s == null || ACTIVE.isEmpty()) return;
        long now = System.currentTimeMillis();
        for (Duel d : new ArrayList<>(ACTIVE)) {
            ServerPlayer a = Mc.playerByUuid(s, d.a);
            ServerPlayer b = Mc.playerByUuid(s, d.b);
            boolean aOut = a == null || Mc.dead(a);
            boolean bOut = b == null || Mc.dead(b);
            if (aOut || bOut) {
                ACTIVE.remove(d);
                if (aOut && bOut) {
                    GameInstances.close(s, d.inst);
                    continue;
                }
                ServerPlayer winner = aOut ? b : a;
                ServerPlayer loser = aOut ? a : b;
                Mc.healFull(winner);
                Mc.tp(winner, aOut ? d.homeB : d.homeA);
                Returns.clear(Mc.uuid(winner));
                if (loser != null) Returns.clear(Mc.uuid(loser));
                Mc.tell(winner, OmniCommand.P + "\u00a7aYou won the duel!");
                if (loser != null) Mc.tell(loser, OmniCommand.P + "\u00a7cYou lost the duel.");
                GameInstances.close(s, d.inst);
            } else if (now - d.start > MAX_DUEL_MS) {
                ACTIVE.remove(d);
                Mc.tp(a, d.homeA);
                Mc.tp(b, d.homeB);
                Returns.clear(Mc.uuid(a));
                Returns.clear(Mc.uuid(b));
                Mc.tell(a, OmniCommand.P + "The duel timed out (draw).");
                Mc.tell(b, OmniCommand.P + "The duel timed out (draw).");
                GameInstances.close(s, d.inst);
            }
        }
    }
}
