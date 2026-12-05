package com.omnitools.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.omnitools.core.Cfg;
import com.omnitools.core.Msg;
import com.omnitools.core.Perm;
import com.omnitools.lobby.Lobby;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Basic player/admin commands missing from the minimal command set: spawn, back, tpa, msg, heal/feed/fly/gm. */
public final class Essentials {
    private static final Map<UUID, double[]> BACK = new ConcurrentHashMap<>(); // x,y,z,yaw,pitch + dim stored as string in BACK_DIM
    private static final Map<UUID, String> BACK_DIM = new ConcurrentHashMap<>();
    private static final Map<UUID, UUID> TPA_REQ = new ConcurrentHashMap<>(); // target -> requester
    private static final Map<UUID, Long> TPA_AT = new ConcurrentHashMap<>();
    private static final Map<UUID, UUID> LAST_MSG = new ConcurrentHashMap<>();

    private Essentials() {}

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("spawn").executes(c -> {
            ServerPlayer p = c.getSource().getPlayerOrException();
            rememberBack(p);
            if (Cfg.get().lobby.enabled && Cfg.get().lobby.spawnSet) Lobby.teleportSpawn(p);
            else {
                var ov = c.getSource().getServer().overworld();
                var pos = ov.getRespawnData().pos();
                p.teleportTo(ov, pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, java.util.Set.of(), p.getYRot(), p.getXRot(), false);
            }
            p.sendSystemMessage(Msg.c("&aTeleported to spawn."));
            return 1;
        }));

        d.register(Commands.literal("back").executes(c -> {
            ServerPlayer p = c.getSource().getPlayerOrException();
            double[] loc = BACK.get(p.getUUID());
            String dim = BACK_DIM.get(p.getUUID());
            if (loc == null || dim == null) { p.sendSystemMessage(Msg.c("&cNo back location.")); return 0; }
            var level = findLevel(c.getSource(), dim);
            if (level == null) level = c.getSource().getServer().overworld();
            p.teleportTo(level, loc[0], loc[1], loc[2], java.util.Set.of(), (float) loc[3], (float) loc[4], false);
            p.sendSystemMessage(Msg.c("&aTeleported back."));
            return 1;
        }));

        d.register(Commands.literal("tpa").then(Commands.argument("player", EntityArgument.player()).executes(c -> {
            ServerPlayer from = c.getSource().getPlayerOrException();
            ServerPlayer to = EntityArgument.getPlayer(c, "player");
            if (from.getUUID().equals(to.getUUID())) { from.sendSystemMessage(Msg.c("&cYou can't TPA to yourself.")); return 0; }
            TPA_REQ.put(to.getUUID(), from.getUUID());
            TPA_AT.put(to.getUUID(), System.currentTimeMillis());
            from.sendSystemMessage(Msg.c("&aTPA request sent to &f" + to.getName().getString() + "&a."));
            to.sendSystemMessage(Msg.c("&e" + from.getName().getString() + " &7wants to teleport to you. &a/tpaccept &7or &c/tpdeny"));
            return 1;
        })));

        d.register(Commands.literal("tpaccept").executes(c -> {
            ServerPlayer to = c.getSource().getPlayerOrException();
            UUID fromId = TPA_REQ.remove(to.getUUID());
            Long at = TPA_AT.remove(to.getUUID());
            if (fromId == null || at == null || System.currentTimeMillis() - at > 60_000) {
                to.sendSystemMessage(Msg.c("&cNo pending TPA request.")); return 0;
            }
            ServerPlayer from = c.getSource().getServer().getPlayerList().getPlayer(fromId);
            if (from == null) { to.sendSystemMessage(Msg.c("&cPlayer is offline.")); return 0; }
            rememberBack(from);
            from.teleportTo(to.level(), to.getX(), to.getY(), to.getZ(), java.util.Set.of(), to.getYRot(), to.getXRot(), false);
            from.sendSystemMessage(Msg.c("&aTeleported to &f" + to.getName().getString() + "&a."));
            to.sendSystemMessage(Msg.c("&aAccepted TPA request."));
            return 1;
        }));

        d.register(Commands.literal("tpdeny").executes(c -> {
            ServerPlayer to = c.getSource().getPlayerOrException();
            UUID fromId = TPA_REQ.remove(to.getUUID());
            TPA_AT.remove(to.getUUID());
            if (fromId == null) { to.sendSystemMessage(Msg.c("&cNo pending TPA request.")); return 0; }
            to.sendSystemMessage(Msg.c("&eTPA request denied."));
            ServerPlayer from = c.getSource().getServer().getPlayerList().getPlayer(fromId);
            if (from != null) from.sendSystemMessage(Msg.c("&cYour TPA request was denied."));
            return 1;
        }));

        d.register(Commands.literal("msg").then(Commands.argument("player", EntityArgument.player())
                .then(Commands.argument("text", StringArgumentType.greedyString()).executes(c -> {
                    ServerPlayer from = c.getSource().getPlayerOrException();
                    ServerPlayer to = EntityArgument.getPlayer(c, "player");
                    String text = StringArgumentType.getString(c, "text");
                    LAST_MSG.put(from.getUUID(), to.getUUID());
                    LAST_MSG.put(to.getUUID(), from.getUUID());
                    from.sendSystemMessage(Msg.c("&dTo " + to.getName().getString() + ": &f" + text));
                    to.sendSystemMessage(Msg.c("&dFrom " + from.getName().getString() + ": &f" + text));
                    return 1;
                }))));

        d.register(Commands.literal("r").then(Commands.argument("text", StringArgumentType.greedyString()).executes(c -> {
            ServerPlayer from = c.getSource().getPlayerOrException();
            UUID toId = LAST_MSG.get(from.getUUID());
            if (toId == null) { from.sendSystemMessage(Msg.c("&cNo one to reply to.")); return 0; }
            ServerPlayer to = c.getSource().getServer().getPlayerList().getPlayer(toId);
            if (to == null) { from.sendSystemMessage(Msg.c("&cPlayer is offline.")); return 0; }
            String text = StringArgumentType.getString(c, "text");
            from.sendSystemMessage(Msg.c("&dTo " + to.getName().getString() + ": &f" + text));
            to.sendSystemMessage(Msg.c("&dFrom " + from.getName().getString() + ": &f" + text));
            return 1;
        })));

        // admin/staff utilities
        d.register(Commands.literal("heal").requires(Perm::staff).executes(c -> {
            ServerPlayer p = c.getSource().getPlayerOrException();
            p.setHealth(p.getMaxHealth());
            p.getFoodData().setFoodLevel(20);
            p.getFoodData().setSaturation(20f);
            p.sendSystemMessage(Msg.c("&aHealed."));
            return 1;
        }).then(Commands.argument("player", EntityArgument.player()).executes(c -> {
            ServerPlayer p = EntityArgument.getPlayer(c, "player");
            p.setHealth(p.getMaxHealth());
            p.getFoodData().setFoodLevel(20);
            p.getFoodData().setSaturation(20f);
            c.getSource().sendSuccess(() -> Msg.c("&aHealed " + p.getName().getString()), true);
            return 1;
        })));

        d.register(Commands.literal("feed").requires(Perm::staff).executes(c -> {
            ServerPlayer p = c.getSource().getPlayerOrException();
            p.getFoodData().setFoodLevel(20);
            p.getFoodData().setSaturation(20f);
            p.sendSystemMessage(Msg.c("&aFed."));
            return 1;
        }));

        d.register(Commands.literal("fly").requires(Perm::staff).executes(c -> {
            ServerPlayer p = c.getSource().getPlayerOrException();
            boolean on = !p.getAbilities().mayfly;
            p.getAbilities().mayfly = on;
            p.getAbilities().flying = on && p.getAbilities().flying;
            p.onUpdateAbilities();
            p.sendSystemMessage(Msg.c("&aFly: " + (on ? "&aON" : "&cOFF")));
            return 1;
        }));

        d.register(Commands.literal("gm").requires(Perm::admin)
                .then(Commands.literal("0").executes(c -> setGm(c.getSource(), net.minecraft.world.level.GameType.SURVIVAL)))
                .then(Commands.literal("1").executes(c -> setGm(c.getSource(), net.minecraft.world.level.GameType.CREATIVE)))
                .then(Commands.literal("2").executes(c -> setGm(c.getSource(), net.minecraft.world.level.GameType.ADVENTURE)))
                .then(Commands.literal("3").executes(c -> setGm(c.getSource(), net.minecraft.world.level.GameType.SPECTATOR))));

        d.register(Commands.literal("day").requires(Perm::staff).executes(c -> {
            for (var l : c.getSource().getServer().getAllLevels()) l.setDayTime(1000);
            c.getSource().sendSuccess(() -> Msg.c("&eTime set to day."), true);
            return 1;
        }));
        d.register(Commands.literal("night").requires(Perm::staff).executes(c -> {
            for (var l : c.getSource().getServer().getAllLevels()) l.setDayTime(13000);
            c.getSource().sendSuccess(() -> Msg.c("&9Time set to night."), true);
            return 1;
        }));
        d.register(Commands.literal("sun").requires(Perm::staff).executes(c -> {
            var ov = c.getSource().getServer().overworld();
            ov.setWeatherParameters(6000, 0, false, false);
            c.getSource().sendSuccess(() -> Msg.c("&eWeather cleared."), true);
            return 1;
        }));
    }

    public static void rememberBack(ServerPlayer p) {
        if (p == null) return;
        BACK.put(p.getUUID(), new double[]{p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot()});
        BACK_DIM.put(p.getUUID(), p.level().dimension().identifier().toString());
    }

    private static net.minecraft.server.level.ServerLevel findLevel(CommandSourceStack src, String dim) {
        for (var l : src.getServer().getAllLevels()) {
            if (l.dimension().identifier().toString().equals(dim)) return l;
        }
        return null;
    }

    private static int setGm(CommandSourceStack src, net.minecraft.world.level.GameType type) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = src.getPlayerOrException();
        p.setGameMode(type);
        p.sendSystemMessage(Msg.c("&aGamemode: &f" + type.getName()));
        return 1;
    }
}
