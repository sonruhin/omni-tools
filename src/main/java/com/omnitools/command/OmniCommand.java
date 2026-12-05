package com.omnitools.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.omnitools.OmniTools;
import com.omnitools.core.Cfg;
import com.omnitools.core.Msg;
import com.omnitools.core.Perm;
import com.omnitools.fonts.Fonts;
import com.omnitools.resources.PackDistributor;
import com.omnitools.resources.PackHttp;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.Locale;

/** Root command tree: /omni ... plus a couple of short aliases players expect. */
public final class OmniCommand {
    private OmniCommand() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher, CommandBuildContext ctx) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("omni")
                .executes(c -> help(c.getSource()))
                .then(Commands.literal("help").executes(c -> help(c.getSource())))
                .then(Commands.literal("version").executes(c -> {
                    send(c.getSource(), "&bOmniTools &f" + OmniTools.VERSION + " &7(Minecraft 1.21.11 / Fabric)");
                    return 1;
                }))
                .then(Commands.literal("reload").requires(Perm::admin).executes(c -> {
                    Cfg.reload();
                    send(c.getSource(), "&aConfiguration reloaded.");
                    return 1;
                }))
                .then(Commands.literal("pack")
                        .executes(c -> packStatus(c.getSource()))
                        .then(Commands.literal("status").executes(c -> packStatus(c.getSource())))
                        .then(Commands.literal("rebuild").requires(Perm::admin).executes(c -> {
                            PackDistributor.rebuild();
                            send(c.getSource(), "&aPack rebuilt: &f" + PackDistributor.fileCount() + " files, "
                                    + PackDistributor.bytes() + " bytes\n&7SHA-1: &f" + PackDistributor.sha1());
                            return 1;
                        }))
                        .then(Commands.literal("push").requires(Perm::admin).executes(c -> {
                            ServerPlayer p = c.getSource().getPlayerOrException();
                            PackDistributor.push(p);
                            send(c.getSource(), "&aPack pushed to you.");
                            return 1;
                        }))
                        .then(Commands.literal("pushall").requires(Perm::admin).executes(c -> {
                            int n = 0;
                            for (ServerPlayer p : c.getSource().getServer().getPlayerList().getPlayers()) {
                                PackDistributor.push(p);
                                n++;
                            }
                            send(c.getSource(), "&aPack pushed to &f" + n + " &aplayer(s).");
                            return 1;
                        }))
                        .then(Commands.literal("url").requires(Perm::admin)
                                .then(Commands.argument("address", StringArgumentType.greedyString()).executes(c -> {
                                    Cfg.get().pack.publicUrl = StringArgumentType.getString(c, "address");
                                    Cfg.save();
                                    PackDistributor.rebuild();
                                    send(c.getSource(), "&aPack address set to &f" + PackHttp.publicUrl());
                                    return 1;
                                })))
                        .then(Commands.literal("force").requires(Perm::admin)
                                .then(Commands.literal("on").executes(c -> {
                                    Cfg.get().pack.force = true;
                                    Cfg.save();
                                    send(c.getSource(), "&aResource pack is now &lrequired&r&a for every player.");
                                    return 1;
                                }))
                                .then(Commands.literal("off").executes(c -> {
                                    Cfg.get().pack.force = false;
                                    Cfg.save();
                                    send(c.getSource(), "&eResource pack is now optional.");
                                    return 1;
                                })))
                        .then(Commands.literal("test").executes(c -> {
                            send(c.getSource(), "&bPack URL: &f" + PackHttp.publicUrl() + "/pack/" + PackDistributor.sha1() + ".zip");
                            send(c.getSource(), "&bServer running: &f" + PackHttp.running());
                            return 1;
                        })))
                .then(Commands.literal("menu").executes(c -> {
                    com.omnitools.ui.PlayerUi.open(c.getSource().getPlayerOrException());
                    return 1;
                }))
                .then(Commands.literal("admin").requires(Perm::admin).executes(c -> {
                    com.omnitools.admin.AdminUi.open(c.getSource().getPlayerOrException());
                    return 1;
                }))
                .then(Commands.literal("lobby").executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    if (Cfg.get().lobby.enabled) com.omnitools.lobby.Lobby.teleportSpawn(p);
                    else send(c.getSource(), "&cLobby module is disabled.");
                    return 1;
                }))
                .then(Commands.literal("econ").executes(c -> {
                    com.omnitools.economy.Economy.openShop(c.getSource().getPlayerOrException());
                    return 1;
                }))
                .then(Commands.literal("social").executes(c -> {
                    com.omnitools.social.Clans.open(c.getSource().getPlayerOrException(), 0);
                    return 1;
                }))
                .then(Commands.literal("duel").executes(c -> {
                    com.omnitools.combat.Duels.open(c.getSource().getPlayerOrException());
                    return 1;
                }))
                .then(Commands.literal("ac").requires(Perm::staff).executes(c -> {
                    send(c.getSource(), "&4Anti-cheat &7enabled: &f" + Cfg.get().anticheat.enabled
                            + " &8| preset: &f" + Cfg.get().anticheat.preset);
                    return 1;
                }))
                .then(Commands.literal("font")
                        .executes(c -> {
                            ServerPlayer p = c.getSource().getPlayerOrException();
                            Fonts.preview(p);
                            return 1;
                        })
                        .then(Commands.literal("preview").executes(c -> {
                            ServerPlayer p = c.getSource().getPlayerOrException();
                            Fonts.preview(p);
                            return 1;
                        }))
                        .then(Commands.literal("surfaces").executes(c -> {
                            send(c.getSource(), "&bFont surfaces:");
                            for (String s : Fonts.SURFACES) {
                                send(c.getSource(), " &8- &f" + s + " &8» &b" + Cfg.get().fonts.forSurface(s));
                            }
                            return 1;
                        })));

        dispatcher.register(root);
        dispatcher.register(Commands.literal("menu").executes(c -> {
            com.omnitools.ui.PlayerUi.open(c.getSource().getPlayerOrException());
            return 1;
        }));
        dispatcher.register(Commands.literal("hub").executes(c -> {
            com.omnitools.ui.PlayerUi.open(c.getSource().getPlayerOrException());
            return 1;
        }));
        PlayerCommands.register(dispatcher);
        AdminCommands.register(dispatcher);
        Essentials.register(dispatcher);
    }

    private static int packStatus(CommandSourceStack src) {
        send(src, "&b&lOmniTools resource pack");
        send(src, " &8- &7enabled: &f" + Cfg.get().pack.enabled);
        send(src, " &8- &7files: &f" + PackDistributor.fileCount() + " &7bytes: &f" + PackDistributor.bytes());
        send(src, " &8- &7sha1: &f" + PackDistributor.sha1());
        send(src, " &8- &7url: &f" + PackHttp.publicUrl());
        if (src.getEntity() instanceof ServerPlayer p) {
            send(src, " &8- &7your state: &f" + PackDistributor.stateName(p)
                    + " &7hasResources: &f" + PackDistributor.hasResources(p));
        }
        return 1;
    }

    private static int help(CommandSourceStack src) {
        send(src, "&b&lOmniTools &f" + OmniTools.VERSION);
        send(src, "&b/menu &8- &fopen the OmniTools player menu");
        send(src, "&7/omni pack &8- &fresource pack status, rebuild, push");
        send(src, "&7/omni font &8- &ffont studio preview");
        send(src, "&7/omni reload &8- &freload config");
        send(src, "&8More: /omni admin, /omni lobby, /omni world, /omni econ, /omni social, /omni duel, /omni ac");
        return 1;
    }

    public static void send(CommandSourceStack src, String raw) {
        src.sendSuccess(() -> Msg.c(raw), false);
    }

    public static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }

    public static Component comp(String raw) {
        return Msg.c(raw);
    }
}
