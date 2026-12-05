package com.omnitools.ported;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;

import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.fail;
import static com.omnitools.ported.OmniCommand.line;
import static com.omnitools.ported.OmniCommand.lit;
import static com.omnitools.ported.OmniCommand.ok;
import static com.omnitools.ported.OmniCommand.str;

/** /omni games: list, join, leave, spectate, team; operators set games up with /omni mg game .... */
final class MinigameCmd {
    private MinigameCmd() {}

    static LiteralArgumentBuilder<CommandSourceStack> tree() {
        return lit("games").requires(OmniCommand::allowed)
                .executes(c -> help(c.getSource()))
                .then(lit("help").executes(c -> help(c.getSource())))
                .then(lit("list").executes(MinigameCmd::list))
                .then(lit("join").then(arg("game", StringArgumentType.word()).suggests(GameAdmin.names("mg")).executes(MinigameCmd::join)))
                .then(lit("leave").executes(MinigameCmd::leave))
                .then(lit("checkpoint").executes(c -> comeBack(c, false)))
                .then(lit("restart").executes(c -> comeBack(c, true)))
                .then(lit("spectate").then(arg("game", StringArgumentType.word()).suggests(GameAdmin.names("mg")).executes(MinigameCmd::spectate)))
                .then(lit("team").then(arg("color", StringArgumentType.word()).executes(MinigameCmd::team)))
                .then(HunterCmd.playerNode())
                .then(GameAdmin.tree("mg", "game"));
    }

    private static int help(CommandSourceStack s) {
        ok(s, "\u00a76Minigames:");
        for (HelpIndex.Line l : HelpIndex.section("games", OmniCommand.admin(s))) line(s, "\u00a7e" + l.usage + " \u00a77" + l.text);
        for (String sys : OmniLayout.systemsOf("games")) { // pvp lives inside games (/omni games pvp ...)
            java.util.List<HelpIndex.Line> more = HelpIndex.section(sys, OmniCommand.admin(s));
            if (more.isEmpty()) continue;
            line(s, "\u00a78-- /omni " + OmniLayout.path(sys) + " --");
            for (HelpIndex.Line l : more) line(s, "\u00a7e" + l.usage + " \u00a77" + l.text);
        }
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> c) {
        int n = 0;
        for (GameDef d : GameDef.ALL.values()) {
            if (!d.kind.equals("mg") || d.problem(c.getSource().getServer()) != null) continue;
            n++;
            Session s = Session.BY_GAME.getValue(d.name);
            line(c.getSource(), "\u00a7e" + d.name + "\u00a77 " + d.type + " " + d.min + "-" + d.max + " players, " + (s == null ? "open" : s.status()));
        }
        return n == 0 ? fail(c.getSource(), "There are no games yet.") : n;
    }

    private static int join(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        Store.ensure();
        GameDef d = GameDef.getValue(str(c, "game"), "mg");
        if (d == null) return fail(c.getSource(), "No such game.");
        String err = Session.join(c.getSource().getServer(), d, c.getSource().getPlayerOrThrow());
        if (err != null) return fail(c.getSource(), err);
        Sfx.play(c.getSource(), "game.join");
        ok(c.getSource(), "You joined \u00a7e" + d.name + "\u00a77. Leave with /mg leave.");
        return 1;
    }

    private static int leave(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        if (!Session.leave(Mc.uuid(c.getSource().getPlayerOrThrow()))) return fail(c.getSource(), "You are not in a game.");
        Sfx.play(c.getSource(), "game.leave");
        ok(c.getSource(), "You left the game.");
        return 1;
    }

    private static int comeBack(CommandContext<CommandSourceStack> c, boolean restart) throws CommandSyntaxException {
        String err = GameModes.comeBack(c.getSource().getServer(), c.getSource().getPlayerOrThrow(), restart);
        if (err != null) return fail(c.getSource(), err);
        ok(c.getSource(), restart ? "Back at the start." : "Back at your checkpoint.");
        return 1;
    }

    private static int spectate(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        GameDef d = GameDef.getValue(str(c, "game"), "mg");
        if (d == null) return fail(c.getSource(), "No such game.");
        String err = Session.spectate(c.getSource().getServer(), d, c.getSource().getPlayerOrThrow());
        if (err != null) return fail(c.getSource(), err);
        ok(c.getSource(), "You are watching.");
        return 1;
    }

    private static int team(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        java.util.UUID id = Mc.uuid(c.getSource().getPlayerOrThrow());
        Session s = Session.nullToEmpty(id);
        if (s == null) return fail(c.getSource(), "Join a game first.");
        String err = s.chooseTeam(id, Store.norm(str(c, "color")));
        if (err != null) return fail(c.getSource(), err);
        ok(c.getSource(), "You are in team " + s.teamColor(Store.norm(str(c, "color"))) + "\u00a77.");
        return 1;
    }
}
