package com.omnitools.ported;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.fail;
import static com.omnitools.ported.OmniCommand.lit;
import static com.omnitools.ported.OmniCommand.ok;
import static com.omnitools.ported.OmniCommand.str;

/**
 * /omni rtp [world] [minRadius] [maxRadius]: random teleport to a safe spot.
 * The centre is the spawn point of the world the player lands in (setting rtp.worldSpawn), so the same command works in every world.
 * Default radii, the largest allowed radius, the cooldown and the number of tries are settings (rtp.*, /omni admin settings).
 */
final class RtpCmd {
    private static final Map<UUID, Long> LAST = new HashMap<>();
    private static final Random RND = new Random();

    private RtpCmd() {}

    static LiteralArgumentBuilder<CommandSourceStack> tree() {
        return lit("rtp")
                .executes(c -> run(c, null, -1, -1))
                .then(arg("world", StringArgumentType.word()).suggests(worlds())
                        .executes(c -> run(c, str(c, "world"), -1, -1))
                        .then(arg("min", IntegerArgumentType.integer(0, Opt.RADIUS_LIMIT))
                                .executes(c -> run(c, str(c, "world"), IntegerArgumentType.getInteger(c, "min"), -1))
                                .then(arg("max", IntegerArgumentType.integer(1, Opt.RADIUS_LIMIT))
                                        .executes(c -> run(c, str(c, "world"),
                                                IntegerArgumentType.getInteger(c, "min"),
                                                IntegerArgumentType.getInteger(c, "max"))))));
    }

    private static SuggestionProvider<CommandSourceStack> worlds() {
        return (c, b) -> {
            String r = b.getRemainingLowerCase();
            for (ServerLevel w : c.getSource().method_9211().method_3738()) {
                String id = Mc.worldId(w);
                String shortName = id.substring(id.indexOf(':') + 1);
                if (shortName.startsWith(r)) b.suggest(shortName);
            }
            return b.buildFuture();
        };
    }

    private static int run(CommandContext<CommandSourceStack> c, String worldName, int minArg, int maxArg) throws CommandSyntaxException {
        CommandSourceStack src = c.getSource();
        ServerPlayer p = src.method_9207();
        MinecraftServer sv = src.method_9211();
        UUID id = Mc.uuid(p);
        boolean op = OmniCommand.op(src);

        if (DuelCmd.inDuel(id)) return fail(src, "You cannot use RTP during a duel.");

        int[] def = Opt.rtpDefaults();
        boolean typed = minArg >= 0 || maxArg >= 0 || worldName != null;
        if (typed && !op && !Opt.rtpPlayerArgs) return fail(src, "RTP has fixed settings on this server: just use the command without words.");
        int cap = Opt.rtpMaxRadius;
        int min = minArg >= 0 ? minArg : def[0];
        int max = maxArg >= 0 ? maxArg : Math.max(def[1], min + 1);
        if (!op && max > cap) return fail(src, "The largest RTP radius is " + cap + " blocks.");
        if (min >= max) return fail(src, "Min radius must be smaller than max radius.");

        long now = System.currentTimeMillis();
        Long last = LAST.get(id);
        long cooldown = op ? 0L : Opt.rtpCooldown * 1000L;
        if (last != null && now - last < cooldown) {
            long left = (cooldown - (now - last) + 999) / 1000;
            return fail(src, "RTP is on cooldown for " + left + "s.");
        }

        ServerLevel world = p.method_51469();
        if (worldName != null) {
            world = Mc.worldByName(sv, worldName);
            if (world == null) return fail(src, "Unknown world: " + worldName);
        }
        boolean sameWorld = Mc.worldId(world).equals(Mc.worldId(p.method_51469()));
        int cx;
        int cz;
        if (Opt.rtpWorldSpawn) {
            int[] sp = WorldSpawn.of(world); // the spawn of the world the player lands in
            cx = sp[0];
            cz = sp[1];
        } else {
            cx = sameWorld ? (int) Math.floor(p.method_23317()) : 0;
            cz = sameWorld ? (int) Math.floor(p.method_23321()) : 0;
        }

        ok(src, "Searching for a safe spot...");
        double[] spot = null;
        int tries = Opt.rtpAttempts;
        for (int i = 0; i < tries && spot == null; i++) {
            int dx = RND.nextInt(max * 2 + 1) - max;
            int dz = RND.nextInt(max * 2 + 1) - max;
            if (Math.abs(dx) < min && Math.abs(dz) < min) continue;
            spot = Mc.safeSpot(world, cx + dx, cz + dz);
        }
        if (spot == null) return fail(src, "Could not find a safe spot. Try again.");

        final ServerLevel tw = world;
        final double[] sp = spot;
        String err = Tp.delayed(sv, p, "a random place", pl -> { // the same warmup as homes: do not move, do not take damage
            if (!Mc.tp(pl, tw, sp[0], sp[1], sp[2], pl.method_36454(), 0f)) return "Teleport failed.";
            LAST.put(id, System.currentTimeMillis());
            Mc.tell(pl, OmniCommand.P + "Teleported to \u00a7f" + (int) sp[0] + " " + (int) sp[1] + " " + (int) sp[2] + "\u00a77 in \u00a7e" + Mc.worldId(tw) + "\u00a77.");
            return null;
        });
        if (err != null) return fail(src, err);
        return 1;
    }
}
