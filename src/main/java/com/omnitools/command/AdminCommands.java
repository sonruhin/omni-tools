package com.omnitools.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.omnitools.admin.AdminUi;
import com.omnitools.admin.Audit;
import com.omnitools.anticheat.AntiCheat;
import com.omnitools.combat.Arenas;
import com.omnitools.combat.SupplyDrops;
import com.omnitools.core.Cfg;
import com.omnitools.core.Data;
import com.omnitools.core.Msg;
import com.omnitools.core.Num;
import com.omnitools.core.Perm;
import com.omnitools.progression.Crates;
import com.omnitools.progression.Warps;
import com.omnitools.world.WorldReset;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.server.level.ServerPlayer;

/** Staff commands: economy, anti-cheat, performance, warps, arenas, crates, resets. */
public final class AdminCommands {
    private AdminCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("omni-admin").requires(Perm::admin).executes(c -> {
            AdminUi.open(c.getSource().getPlayerOrException());
            return 1;
        }));
        d.register(Commands.literal("eco").requires(Perm::admin)
                .then(Commands.literal("give")
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.argument("amount", DoubleArgumentType.doubleArg(1))
                                        .executes(c -> {
                                            ServerPlayer p = EntityArgument.getPlayer(c, "player");
                                            double amount = DoubleArgumentType.getDouble(c, "amount");
                                            Data.PlayerData data = Data.get(p);
                                            com.omnitools.economy.Economy.give(data, amount);
                                            Audit.log(c.getSource().getTextName(), "eco-give", p.getName().getString() + " " + amount);
                                            PlayerCommands.send(c.getSource(), "&aGave " + Num.fmt(amount) + " to " + p.getName().getString());
                                            return 1;
                                        }))))
                .then(Commands.literal("take")
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.argument("amount", DoubleArgumentType.doubleArg(1))
                                        .executes(c -> {
                                            ServerPlayer p = EntityArgument.getPlayer(c, "player");
                                            boolean ok = com.omnitools.economy.Economy.take(Data.get(p),
                                                    DoubleArgumentType.getDouble(c, "amount"));
                                            PlayerCommands.send(c.getSource(), ok ? "&aTaken." : "&cNot enough coins.");
                                            return 1;
                                        }))))
                .then(Commands.literal("set")
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.argument("amount", DoubleArgumentType.doubleArg(0))
                                        .executes(c -> {
                                            ServerPlayer p = EntityArgument.getPlayer(c, "player");
                                            Data.get(p).coins = DoubleArgumentType.getDouble(c, "amount");
                                            Data.markDirty();
                                            PlayerCommands.send(c.getSource(), "&aBalance set.");
                                            return 1;
                                        })))));
        d.register(Commands.literal("ac").requires(Perm::staff)
                .executes(c -> {
                    PlayerCommands.send(c.getSource(), "&4Anti-cheat &7enabled: &f" + Cfg.get().anticheat.enabled
                            + " &8| preset: &f" + Cfg.get().anticheat.preset
                            + " &8| ladder: &f" + Cfg.get().anticheat.punishLadder);
                    return 1;
                })
                .then(Commands.literal("preset").then(Commands.argument("name", StringArgumentType.word())
                        .executes(c -> {
                            Cfg.get().anticheat.preset = StringArgumentType.getString(c, "name");
                            AntiCheat.applyPreset(Cfg.get().anticheat);
                            Cfg.save();
                            PlayerCommands.send(c.getSource(), "&aPreset applied.");
                            return 1;
                        })))
                .then(Commands.literal("vl").then(Commands.argument("player", EntityArgument.player())
                        .executes(c -> {
                            ServerPlayer p = EntityArgument.getPlayer(c, "player");
                            PlayerCommands.send(c.getSource(), "&f" + p.getName().getString() + " &7VL: &f" + AntiCheat.vl(p));
                            return 1;
                        }))));
        d.register(Commands.literal("perf").requires(Perm::staff).executes(c -> {
            PlayerCommands.send(c.getSource(), "&bTPS: &f" + String.format(java.util.Locale.ROOT, "%.2f",
                    com.omnitools.perf.Perf.tps()) + " &8| &bTick: &f" + com.omnitools.perf.Perf.lastTickMs()
                    + "ms &8| &bMem: &f" + com.omnitools.perf.Perf.memoryUsedMb() + "/"
                    + com.omnitools.perf.Perf.memoryMaxMb() + " MB &8| &bEntities: &f"
                    + com.omnitools.perf.Perf.countEntities());
            return 1;
        }));
        d.register(Commands.literal("audit").requires(Perm::admin).executes(c -> {
            var recent = Audit.recent(10);
            PlayerCommands.send(c.getSource(), "&bLast " + recent.size() + " audit entries:");
            for (var m : recent) {
                PlayerCommands.send(c.getSource(), " &8- &f" + m.getOrDefault("action", "?") + " &7by &f"
                        + m.getOrDefault("actor", "?") + " &8" + m.getOrDefault("detail", ""));
            }
            return 1;
        }));
        d.register(Commands.literal("warpadmin").requires(Perm::admin)
                .then(Commands.literal("set").then(Commands.argument("name", StringArgumentType.word())
                        .executes(c -> {
                            Warps.set(c.getSource().getPlayerOrException(), StringArgumentType.getString(c, "name"));
                            PlayerCommands.send(c.getSource(), "&aWarp set.");
                            return 1;
                        })))
                .then(Commands.literal("remove").then(Commands.argument("name", StringArgumentType.word())
                        .executes(c -> {
                            String err = Warps.remove(StringArgumentType.getString(c, "name"));
                            PlayerCommands.send(c.getSource(), err == null ? "&7Warp removed." : "&c" + err);
                            return 1;
                        }))));
        d.register(Commands.literal("arenaadmin").requires(Perm::admin)
                .then(Commands.literal("create").then(Commands.argument("name", StringArgumentType.word())
                        .executes(c -> {
                            Arenas.create(c.getSource().getPlayerOrException(), StringArgumentType.getString(c, "name"));
                            PlayerCommands.send(c.getSource(), "&aArena created here.");
                            return 1;
                        }))));
        d.register(Commands.literal("supplydrop").requires(Perm::admin).executes(c -> {
            SupplyDrops.force();
            PlayerCommands.send(c.getSource(), "&aSupply drop triggered.");
            return 1;
        }));
        d.register(Commands.literal("crate").requires(Perm::admin)
                .then(Commands.literal("give")
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.argument("crate", StringArgumentType.word())
                                        .then(Commands.argument("amount", IntegerArgumentType.integer(1))
                                                .executes(c -> {
                                                    ServerPlayer p = EntityArgument.getPlayer(c, "player");
                                                    Crates.giveKey(p, StringArgumentType.getString(c, "crate"),
                                                            IntegerArgumentType.getInteger(c, "amount"));
                                                    PlayerCommands.send(c.getSource(), "&aKeys granted.");
                                                    return 1;
                                                })))))
                .then(Commands.literal("open").then(Commands.argument("crate", StringArgumentType.word())
                        .executes(c -> {
                            Crates.openMenu(c.getSource().getPlayerOrException());
                            return 1;
                        }))));
        d.register(Commands.literal("worldreset").requires(Perm::admin)
                .then(Commands.argument("id", StringArgumentType.word()).executes(c -> {
                    String id = StringArgumentType.getString(c, "id");
                    for (Cfg.ResetJob job : Cfg.get().worlds.resets) {
                        if (job.id.equalsIgnoreCase(id)) {
                            WorldReset.start(job);
                            PlayerCommands.send(c.getSource(), "&aReset " + id + " scheduled.");
                            return 1;
                        }
                    }
                    PlayerCommands.send(c.getSource(), "&cNo reset job named " + id + " in config.");
                    return 0;
                })));
        d.register(Commands.literal("maintenance").requires(Perm::admin).executes(c -> {
            Cfg.get().admin.maintenance = !Cfg.get().admin.maintenance;
            Cfg.save();
            PlayerCommands.send(c.getSource(), "&eMaintenance: &f" + Cfg.get().admin.maintenance);
            return 1;
        }));
    }
}
