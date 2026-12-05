package com.omnitools.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.omnitools.combat.Arenas;
import com.omnitools.combat.Duels;
import com.omnitools.combat.Kits;
import com.omnitools.combat.Koth;
import com.omnitools.combat.Tournaments;
import com.omnitools.core.Cfg;
import com.omnitools.core.Data;
import com.omnitools.core.Msg;
import com.omnitools.core.Num;
import com.omnitools.core.Perm;
import com.omnitools.economy.Auction;
import com.omnitools.economy.Bounties;
import com.omnitools.economy.Economy;
import com.omnitools.holiday.Holiday;
import com.omnitools.progression.BattlePass;
import com.omnitools.progression.Crates;
import com.omnitools.progression.Homes;
import com.omnitools.progression.Quests;
import com.omnitools.progression.Rtp;
import com.omnitools.progression.Skills;
import com.omnitools.progression.Warps;
import com.omnitools.progression.Wheel;
import com.omnitools.social.Claims;
import com.omnitools.social.Clans;
import com.omnitools.social.Social;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.server.level.ServerPlayer;

/** All player-facing commands: economy, social, combat, progression, holidays. */
public final class PlayerCommands {
    private PlayerCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        // ---- economy ----
        d.register(Commands.literal("bal").executes(c -> balance(c.getSource()))
                .then(Commands.argument("player", EntityArgument.player())
                        .executes(c -> balanceOf(c.getSource(), EntityArgument.getPlayer(c, "player")))));
        d.register(Commands.literal("balance").executes(c -> balance(c.getSource())));
        d.register(Commands.literal("pay")
                .then(Commands.argument("player", EntityArgument.player())
                        .then(Commands.argument("amount", DoubleArgumentType.doubleArg(0.01))
                                .executes(c -> pay(c.getSource(), EntityArgument.getPlayer(c, "player"),
                                        DoubleArgumentType.getDouble(c, "amount"))))));
        d.register(Commands.literal("baltop").executes(c -> {
            Economy.openBaltop(c.getSource().getPlayerOrException());
            return 1;
        }));
        d.register(Commands.literal("shop").executes(c -> {
            Economy.openShop(c.getSource().getPlayerOrException());
            return 1;
        }));
        d.register(Commands.literal("ah").executes(c -> {
            Auction.open(c.getSource().getPlayerOrException());
            return 1;
        }).then(Commands.literal("sell")
                .then(Commands.argument("price", DoubleArgumentType.doubleArg(1))
                        .executes(c -> ahSell(c.getSource(), DoubleArgumentType.getDouble(c, "price"))))));
        d.register(Commands.literal("bounty")
                .executes(c -> {
                    Bounties.open(c.getSource().getPlayerOrException(), 0);
                    return 1;
                })
                .then(Commands.argument("player", EntityArgument.player())
                        .then(Commands.argument("amount", DoubleArgumentType.doubleArg(1))
                                .executes(c -> {
                                    ServerPlayer from = c.getSource().getPlayerOrException();
                                    ServerPlayer target = EntityArgument.getPlayer(c, "player");
                                    boolean ok = Bounties.place(from, target.getName().getString(),
                                            DoubleArgumentType.getDouble(c, "amount"));
                                    PlayerCommands.send(c.getSource(), ok ? "&aBounty placed." : "&cCould not place bounty.");
                                    return 1;
                                }))));
        d.register(Commands.literal("bank")
                .then(Commands.literal("deposit").then(Commands.argument("amount", DoubleArgumentType.doubleArg(0.01))
                        .executes(c -> {
                            boolean ok = Economy.deposit(c.getSource().getPlayerOrException(),
                                    DoubleArgumentType.getDouble(c, "amount"));
                            send(c.getSource(), ok ? "&aDeposited." : "&cDeposit failed.");
                            return 1;
                        })))
                .then(Commands.literal("withdraw").then(Commands.argument("amount", DoubleArgumentType.doubleArg(0.01))
                        .executes(c -> {
                            boolean ok = Economy.withdraw(c.getSource().getPlayerOrException(),
                                    DoubleArgumentType.getDouble(c, "amount"));
                            send(c.getSource(), ok ? "&aWithdrew." : "&cWithdraw failed.");
                            return 1;
                        }))));

        // ---- social ----
        d.register(Commands.literal("clan")
                .executes(c -> {
                    Clans.open(c.getSource().getPlayerOrException(), 0);
                    return 1;
                })
                .then(Commands.literal("create")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .then(Commands.argument("tag", StringArgumentType.word())
                                        .executes(c -> {
                                            String err = Clans.create(c.getSource().getPlayerOrException(),
                                                    StringArgumentType.getString(c, "name"),
                                                    StringArgumentType.getString(c, "tag"));
                                            send(c.getSource(), err == null ? "&aClan created." : "&c" + err);
                                            return 1;
                                        }))))
                .then(Commands.literal("invite").then(Commands.argument("player", EntityArgument.player())
                        .executes(c -> {
                            String err = Clans.invite(c.getSource().getPlayerOrException(),
                                    EntityArgument.getPlayer(c, "player"));
                            send(c.getSource(), err == null ? "&aInvited." : "&c" + err);
                            return 1;
                        })))
                .then(Commands.literal("join").then(Commands.argument("clan", StringArgumentType.word())
                        .executes(c -> {
                            String err = Clans.join(c.getSource().getPlayerOrException(),
                                    StringArgumentType.getString(c, "clan"));
                            send(c.getSource(), err == null ? "&aJoined." : "&c" + err);
                            return 1;
                        })))
                .then(Commands.literal("leave").executes(c -> {
                    String err = Clans.leave(c.getSource().getPlayerOrException());
                    send(c.getSource(), err == null ? "&7Left the clan." : "&c" + err);
                    return 1;
                }))
                .then(Commands.literal("deposit").then(Commands.argument("amount", DoubleArgumentType.doubleArg(1))
                        .executes(c -> {
                            String err = Clans.deposit(c.getSource().getPlayerOrException(),
                                    DoubleArgumentType.getDouble(c, "amount"));
                            send(c.getSource(), err == null ? "&aDeposited to clan bank." : "&c" + err);
                            return 1;
                        }))));
        d.register(Commands.literal("claim")
                .executes(c -> {
                    Claims.open(c.getSource().getPlayerOrException());
                    return 1;
                })
                .then(Commands.literal("trust").then(Commands.argument("player", StringArgumentType.word())
                        .executes(c -> {
                            String err = Claims.trust(c.getSource().getPlayerOrException(),
                                    StringArgumentType.getString(c, "player"));
                            send(c.getSource(), err == null ? "&aTrusted." : "&c" + err);
                            return 1;
                        })))
                .then(Commands.literal("unclaim").executes(c -> {
                    String err = Claims.unclaim(c.getSource().getPlayerOrException());
                    send(c.getSource(), err == null ? "&7Unclaimed." : "&c" + err);
                    return 1;
                })));
        d.register(Commands.literal("friend")
                .then(Commands.literal("add").then(Commands.argument("player", StringArgumentType.word())
                        .executes(c -> {
                            String err = Social.friend(c.getSource().getPlayerOrException(),
                                    StringArgumentType.getString(c, "player"));
                            send(c.getSource(), err == null ? "&aFriend added." : "&c" + err);
                            return 1;
                        })))
                .then(Commands.literal("remove").then(Commands.argument("player", StringArgumentType.word())
                        .executes(c -> {
                            String err = Social.unfriend(c.getSource().getPlayerOrException(),
                                    StringArgumentType.getString(c, "player"));
                            send(c.getSource(), err == null ? "&7Removed." : "&c" + err);
                            return 1;
                        })))
                .executes(c -> {
                    Social.openFriends(c.getSource().getPlayerOrException());
                    return 1;
                }));
        d.register(Commands.literal("mail")
                .executes(c -> {
                    Social.openMail(c.getSource().getPlayerOrException(), 0);
                    return 1;
                })
                .then(Commands.literal("send")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .then(Commands.argument("text", StringArgumentType.greedyString())
                                        .executes(c -> {
                                            String err = Social.mail(c.getSource().getPlayerOrException(),
                                                    StringArgumentType.getString(c, "player"),
                                                    StringArgumentType.getString(c, "text"));
                                            send(c.getSource(), err == null ? "&aMail sent." : "&c" + err);
                                            return 1;
                                        }))))
                .then(Commands.literal("clear").executes(c -> {
                    Social.clearMail(c.getSource().getPlayerOrException());
                    send(c.getSource(), "&7Mailbox cleared.");
                    return 1;
                })));
        d.register(Commands.literal("party")
                .then(Commands.literal("invite").then(Commands.argument("player", EntityArgument.player())
                        .executes(c -> {
                            String err = Social.partyInvite(c.getSource().getPlayerOrException(),
                                    EntityArgument.getPlayer(c, "player"));
                            send(c.getSource(), err == null ? "&aInvited to party." : "&c" + err);
                            return 1;
                        })))
                .then(Commands.literal("join").then(Commands.argument("leader", StringArgumentType.word())
                        .executes(c -> {
                            String err = Social.partyJoin(c.getSource().getPlayerOrException(),
                                    StringArgumentType.getString(c, "leader"));
                            send(c.getSource(), err == null ? "&aJoined party." : "&c" + err);
                            return 1;
                        })))
                .then(Commands.literal("leave").executes(c -> {
                    String err = Social.partyLeave(c.getSource().getPlayerOrException());
                    send(c.getSource(), err == null ? "&7Left party." : "&c" + err);
                    return 1;
                }))
                .then(Commands.literal("chat").then(Commands.argument("text", StringArgumentType.greedyString())
                        .executes(c -> {
                            Social.partyChat(c.getSource().getPlayerOrException(),
                                    StringArgumentType.getString(c, "text"));
                            return 1;
                        }))));

        // ---- combat ----
        d.register(Commands.literal("duel")
                .executes(c -> {
                    Duels.open(c.getSource().getPlayerOrException());
                    return 1;
                })
                .then(Commands.literal("accept").then(Commands.argument("player", StringArgumentType.word())
                        .executes(c -> {
                            String err = Duels.accept(c.getSource().getPlayerOrException(),
                                    StringArgumentType.getString(c, "player"));
                            send(c.getSource(), err == null ? "&aDuel accepted." : "&c" + err);
                            return 1;
                        })))
                .then(Commands.argument("player", EntityArgument.player())
                        .executes(c -> challenge(c.getSource(), EntityArgument.getPlayer(c, "player"), 0))
                        .then(Commands.argument("wager", DoubleArgumentType.doubleArg(0))
                                .executes(c -> challenge(c.getSource(), EntityArgument.getPlayer(c, "player"),
                                        DoubleArgumentType.getDouble(c, "wager"))))));
        d.register(Commands.literal("kit")
                .executes(c -> {
                    Kits.open(c.getSource().getPlayerOrException());
                    return 1;
                })
                .then(Commands.argument("name", StringArgumentType.word()).executes(c -> {
                    String err = Kits.give(c.getSource().getPlayerOrException(), StringArgumentType.getString(c, "name"));
                    send(c.getSource(), err == null ? "&aKit equipped." : "&c" + err);
                    return 1;
                })));
        d.register(Commands.literal("arena").executes(c -> {
            Arenas.open(c.getSource().getPlayerOrException());
            return 1;
        }));
        d.register(Commands.literal("koth")
                .executes(c -> {
                    Koth.open(c.getSource().getPlayerOrException());
                    return 1;
                })
                .then(Commands.literal("start").requires(Perm::admin).executes(c -> {
                    Koth.start(c.getSource().getPlayerOrException());
                    return 1;
                }))
                .then(Commands.literal("stop").requires(Perm::admin).executes(c -> {
                    Koth.stop(c.getSource().getPlayerOrException());
                    return 1;
                }))
                .then(Commands.literal("set").requires(Perm::admin).executes(c -> {
                    Koth.configure(c.getSource().getPlayerOrException());
                    return 1;
                })));
        d.register(Commands.literal("tournament")
                .then(Commands.literal("join").executes(c -> {
                    String err = Tournaments.join(c.getSource().getPlayerOrException(), 500);
                    send(c.getSource(), err == null ? "&aJoined tournament." : "&c" + err);
                    return 1;
                }))
                .then(Commands.literal("leave").executes(c -> {
                    String err = Tournaments.leave(c.getSource().getPlayerOrException());
                    send(c.getSource(), err == null ? "&7Left." : "&c" + err);
                    return 1;
                }))
                .then(Commands.literal("start").requires(Perm::admin).executes(c -> {
                    String err = Tournaments.start(c.getSource().getPlayerOrException());
                    send(c.getSource(), err == null ? "&aTournament started." : "&c" + err);
                    return 1;
                })));
        d.register(Commands.literal("stats").executes(c -> {
            com.omnitools.combat.Combat.openStats(c.getSource().getPlayerOrException());
            return 1;
        }));

        // ---- progression ----
        d.register(Commands.literal("battlepass").executes(c -> {
            BattlePass.open(c.getSource().getPlayerOrException());
            return 1;
        }));
        d.register(Commands.literal("quests").executes(c -> {
            Quests.open(c.getSource().getPlayerOrException());
            return 1;
        }));
        d.register(Commands.literal("crates").executes(c -> {
            Crates.openMenu(c.getSource().getPlayerOrException());
            return 1;
        }));
        d.register(Commands.literal("wheel").executes(c -> {
            Wheel.open(c.getSource().getPlayerOrException());
            return 1;
        }));
        d.register(Commands.literal("skills").executes(c -> {
            Skills.open(c.getSource().getPlayerOrException());
            return 1;
        }));
        d.register(Commands.literal("sethome").then(Commands.argument("name", StringArgumentType.word())
                .executes(c -> {
                    String err = Homes.set(c.getSource().getPlayerOrException(),
                            StringArgumentType.getString(c, "name"));
                    send(c.getSource(), err == null ? "&aHome set." : "&c" + err);
                    return 1;
                })));
        d.register(Commands.literal("home")
                .executes(c -> {
                    Homes.open(c.getSource().getPlayerOrException());
                    return 1;
                })
                .then(Commands.argument("name", StringArgumentType.word()).executes(c -> {
                    String err = Homes.teleport(c.getSource().getPlayerOrException(),
                            StringArgumentType.getString(c, "name"));
                    send(c.getSource(), err == null ? "&7Teleporting..." : "&c" + err);
                    return 1;
                })));
        d.register(Commands.literal("delhome").then(Commands.argument("name", StringArgumentType.word())
                .executes(c -> {
                    String err = Homes.delete(c.getSource().getPlayerOrException(),
                            StringArgumentType.getString(c, "name"));
                    send(c.getSource(), err == null ? "&7Home removed." : "&c" + err);
                    return 1;
                })));
        d.register(Commands.literal("homes").executes(c -> {
            send(c.getSource(), Homes.list(c.getSource().getPlayerOrException()));
            return 1;
        }));
        d.register(Commands.literal("warp")
                .executes(c -> {
                    Warps.open(c.getSource().getPlayerOrException());
                    return 1;
                })
                .then(Commands.argument("name", StringArgumentType.word()).executes(c -> {
                    String err = Warps.teleport(c.getSource().getPlayerOrException(),
                            StringArgumentType.getString(c, "name"));
                    send(c.getSource(), err == null ? "&7Teleporting..." : "&c" + err);
                    return 1;
                })));
        d.register(Commands.literal("warps").executes(c -> {
            Warps.open(c.getSource().getPlayerOrException());
            return 1;
        }));
        d.register(Commands.literal("rtp").executes(c -> {
            String err = Rtp.random(c.getSource().getPlayerOrException());
            if (err != null) send(c.getSource(), "&c" + err);
            return 1;
        }));

        // ---- holidays ----
        d.register(Commands.literal("advent").executes(c -> {
            Holiday.openAdvent(c.getSource().getPlayerOrException());
            return 1;
        }));
        d.register(Commands.literal("snowball").executes(c -> {
            Holiday.snowballArena(c.getSource().getPlayerOrException());
            return 1;
        }));
    }

    private static int challenge(CommandSourceStack src, ServerPlayer target, double wager)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer from = src.getPlayerOrException();
        String err = Duels.challenge(from, target, wager);
        send(src, err == null ? "&aChallenge sent." : "&c" + err);
        return 1;
    }

    private static int balance(CommandSourceStack src) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = src.getPlayerOrException();
        Data.PlayerData d = Data.get(p);
        send(src, "&6Coins: &f" + Num.fmt(d.coins) + " &8| &6Bank: &f" + Num.fmt(d.bank)
                + " &8| &bShards: &f" + Num.fmt(d.shards));
        return 1;
    }

    private static int balanceOf(CommandSourceStack src, ServerPlayer p) {
        Data.PlayerData d = Data.get(p);
        send(src, "&f" + p.getName().getString() + " &8» &6" + Num.fmt(d.coins) + " &7coins, bank &6"
                + Num.fmt(d.bank));
        return 1;
    }

    private static int pay(CommandSourceStack src, ServerPlayer target, double amount) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer from = src.getPlayerOrException();
        Data.PlayerData a = Data.get(from);
        Data.PlayerData b = Data.get(target);
        if (amount < Cfg.get().economy.payMin) {
            send(src, "&cMinimum payment is " + Cfg.get().economy.payMin + ".");
            return 0;
        }
        if (!a.payEnabled) {
            send(src, "&cPayments are disabled for you.");
            return 0;
        }
        if (!Economy.transfer(a, b, amount)) {
            send(src, "&cNot enough coins.");
            return 0;
        }
        send(src, "&aPaid &f" + Num.fmt(amount) + " &ato &f" + target.getName().getString());
        target.sendSystemMessage(Msg.c("&aReceived &f" + Num.fmt(amount) + " &acoins from &f" + from.getName().getString()));
        return 1;
    }

    private static int ahSell(CommandSourceStack src, double price) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = src.getPlayerOrException();
        var held = p.getMainHandItem();
        if (held.isEmpty()) {
            send(src, "&cHold the item you want to sell.");
            return 0;
        }
        boolean ok = Auction.list(p, held, price);
        send(src, ok ? "&aListed on the auction house." : "&cCould not list that item.");
        return 1;
    }

    static void send(CommandSourceStack src, String raw) {
        src.sendSuccess(() -> Msg.c(raw), false);
    }
}
