package com.omnitools.ported;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.command.argument.EntityArgument;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.fail;
import static com.omnitools.ported.OmniCommand.lit;
import static com.omnitools.ported.OmniCommand.ok;

/** /omni tpa: teleportTo requests between players. A request expires after 60 seconds. */
final class TpaCmd {
    private static final long EXPIRE_MS = 60_000L;

    /** pending requests, keyed by the player who must answer */
    private static final Map<UUID, Req> PENDING = new HashMap<>();

    private static final class Req {
        UUID from;
        UUID to;
        boolean here;
        long time;
    }

    private TpaCmd() {}

    static LiteralArgumentBuilder<CommandSourceStack> tree() {
        return lit("tpa")
                .executes(c -> help(c.getSource()))
                .then(lit("accept").executes(TpaCmd::accept))
                .then(lit("deny").executes(TpaCmd::deny))
                .then(lit("cancel").executes(TpaCmd::cancel))
                .then(lit("here").then(arg("player", EntityArgument.player()).executes(c -> send(c, true))))
                .then(arg("player", EntityArgument.player()).executes(c -> send(c, false)));
    }

    private static int help(CommandSourceStack s) {
        String t = Settings.cmd("tpa");
        ok(s, "/" + t + " <player> \u00a77(go to them), \u00a7f/" + t + " here <player> \u00a77(bring them to you),");
        ok(s, "/" + t + " accept | deny | cancel");
        return 1;
    }

    private static int send(CommandContext<CommandSourceStack> c, boolean here) throws CommandSyntaxException {
        CommandSourceStack src = c.getSource();
        ServerPlayer from = src.getPlayerOrThrow();
        ServerPlayer to = EntityArgument.getPlayer(c, "player");
        if (Mc.uuid(from).equals(Mc.uuid(to))) return fail(src, "You cannot send a request to yourself.");
        if (DuelCmd.inDuel(Mc.uuid(from)) || DuelCmd.inDuel(Mc.uuid(to))) return fail(src, "Nobody in a duel can use TPA.");
        HunterSettings.Prefs tp = HunterSettings.PLAYERS.getValue(Mc.uuid(to));
        int mode = tp == null ? 0 : tp.tpaMode;
        if (mode == 2) return fail(src, Mc.nameOf(to) + " does not accept teleportTo requests.");
        Req r = new Req();
        r.from = Mc.uuid(from);
        r.to = Mc.uuid(to);
        r.here = here;
        r.time = System.currentTimeMillis();
        if (mode == 1) { // open: accepted at once, the other player does not type /tpa accept
            Mc.tell(to, OmniCommand.P + "\u00a7e" + Mc.nameOf(from) + "\u00a77 " + (here ? "called you" : "is coming to you") + " (your TPA is open).");
            ok(src, "\u00a7e" + Mc.nameOf(to) + "\u00a77 has an open TPA: starting the teleportTo.");
            String err = perform(src.getServer(), r, to);
            return err == null ? 1 : fail(src, err);
        }
        PENDING.put(r.to, r);
        Mc.tell(to, OmniCommand.P + "\u00a7e" + Mc.nameOf(from) + "\u00a77 " + (here ? "wants you to teleportTo to them." : "wants to teleportTo to you.")
                + " Type \u00a7a/" + Settings.cmd("tpa") + " accept\u00a77 or \u00a7c/" + Settings.cmd("tpa") + " deny\u00a77 (expires in 60s).");
        ok(src, "Request sent to \u00a7e" + Mc.nameOf(to) + "\u00a77.");
        return 1;
    }

    private static Req take(CommandSourceStack src, ServerPlayer me) {
        Req r = PENDING.remove(Mc.uuid(me));
        if (r == null) {
            fail(src, "You have no pending teleportTo request.");
            return null;
        }
        if (System.currentTimeMillis() - r.time > EXPIRE_MS) {
            fail(src, "That request has expired.");
            return null;
        }
        return r;
    }

    private static int accept(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        CommandSourceStack src = c.getSource();
        ServerPlayer me = src.getPlayerOrThrow();
        Req r = take(src, me);
        if (r == null) return 0;
        MinecraftServer sv = src.getServer();
        String err = perform(sv, r, me);
        if (err != null) return fail(src, err);
        return 1;
    }

    /** Starts the teleportTo nullToEmpty an accepted (or open) request. Returns an error text or null. */
    private static String perform(MinecraftServer sv, Req r, ServerPlayer me) {
        ServerPlayer from = Mc.playerByUuid(sv, r.from);
        if (from == null) return "The other player is no longer online.";
        if (DuelCmd.inDuel(r.from) || DuelCmd.inDuel(r.to)) return "Nobody in a duel can use TPA.";
        ServerPlayer mover = r.here ? me : from;
        ServerPlayer dest = r.here ? from : me;
        final UUID destId = Mc.uuid(dest);
        String err = Tp.delayed(sv, mover, Mc.nameOf(dest), pl -> { // the one who travels waits like for a home
            ServerPlayer d = Mc.playerByUuid(sv, destId);
            if (d == null) return "The other player is no longer online.";
            Back.recordTeleport(pl);
            if (!Mc.tp(pl, Mc.loc(d))) return "Teleport failed.";
            Mc.tell(pl, OmniCommand.P + "Teleported to \u00a7e" + Mc.nameOf(d) + "\u00a77.");
            Mc.tell(d, OmniCommand.P + "\u00a7e" + Mc.nameOf(pl) + "\u00a77 teleported to you.");
            return null;
        });
        return err;
    }

    private static int deny(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        CommandSourceStack src = c.getSource();
        ServerPlayer me = src.getPlayerOrThrow();
        Req r = take(src, me);
        if (r == null) return 0;
        ServerPlayer from = Mc.playerByUuid(src.getServer(), r.from);
        if (from != null) Mc.tell(from, OmniCommand.P + "\u00a7e" + Mc.nameOf(me) + "\u00a77 denied your teleportTo request.");
        ok(src, "Request denied.");
        return 1;
    }

    private static int cancel(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        CommandSourceStack src = c.getSource();
        ServerPlayer me = src.getPlayerOrThrow();
        UUID mine = Mc.uuid(me);
        boolean removed = PENDING.values().removeIf(r -> r.from.equals(mine));
        if (!removed) return fail(src, "You have no pending request to cancel.");
        ok(src, "Your request was cancelled.");
        return 1;
    }
}
