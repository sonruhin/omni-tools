package com.omnitools.ui;

import com.omnitools.OmniTools;
import com.omnitools.audio.Acoustic;
import com.omnitools.combat.Arenas;
import com.omnitools.combat.Combat;
import com.omnitools.combat.Duels;
import com.omnitools.combat.Kits;
import com.omnitools.combat.Koth;
import com.omnitools.core.Cfg;
import com.omnitools.core.Num;
import com.omnitools.economy.Auction;
import com.omnitools.economy.Bounties;
import com.omnitools.economy.Economy;
import com.omnitools.holiday.Holiday;
import com.omnitools.progression.BattlePass;
import com.omnitools.progression.Crates;
import com.omnitools.progression.Homes;
import com.omnitools.progression.Quests;
import com.omnitools.progression.Skills;
import com.omnitools.progression.Warps;
import com.omnitools.progression.Wheel;
import com.omnitools.resources.PackDistributor;
import com.omnitools.resources.PackHttp;
import com.omnitools.social.Claims;
import com.omnitools.social.Clans;
import com.omnitools.social.Social;
import net.minecraft.server.level.ServerPlayer;

/**
 * The player-facing hub: one clean menu that reaches every feature of the server, built from the
 * OmniTools icon set so it looks the same for every player on every client.
 */
public final class PlayerUi {
    private PlayerUi() {}

    public static void open(ServerPlayer p) {
        if (p == null) return;
        Acoustic.play(p, Acoustic.Cue.MENU_OPEN);
        UiService.open(p, home(p));
    }

    public static Panel home(ServerPlayer p) {
        Panel panel = Panel.of("&f&lOMNITOOLS &8» &bMain Menu");
        panel.fill(Icons.filler());

        panel.put(4, Icons.icon("sparkle", "&b&lOmniTools &f" + OmniTools.VERSION,
                "&7Everything in one place.",
                "&8'" + p.getName().getString() + "' &7online"),
                p2 -> UiService.open(p2, info(p2)));

        panel.put(10, Icons.icon("cart", "&a&lShop", "&7Buy gear with coins"), Economy::openShop);
        panel.put(11, Icons.icon("tag", "&6&lAuction House", "&7Trade with other players"), Auction::open);
        panel.put(12, Icons.icon("skull", "&c&lBounties", "&7Put a price on a head"), p2 -> Bounties.open(p2, 0));
        panel.put(13, Icons.icon("economy", "&e&lBaltop", "&7Richest players"), Economy::openBaltop);
        panel.put(14, Icons.icon("mail", "&b&lMailbox", "&7Items and messages"), p2 -> Social.openMail(p2, 0));
        panel.put(15, Icons.icon("players", "&d&lFriends", "&7Your friend list"), Social::openFriends);
        panel.put(16, Icons.icon("combat", "&c&lPvP Stats", "&7Kills, deaths, Elo"), Combat::openStats);

        panel.put(19, Icons.icon("map", "&a&lWarps", "&7Fast travel points"), Warps::open);
        panel.put(20, Icons.icon("home", "&a&lHomes", "&7Your saved homes"), Homes::open);
        panel.put(21, Icons.icon("pickaxe", "&b&lSkills", "&7Level up professions"), Skills::open);
        panel.put(22, Icons.icon("scroll", "&e&lQuests", "&7Daily objectives"), Quests::open);
        panel.put(23, Icons.icon("crown", "&6&lBattle Pass", "&7Season rewards"), BattlePass::open);
        panel.put(24, Icons.icon("chest", "&d&lCrates", "&7Open your keys"), Crates::openMenu);
        panel.put(25, Icons.icon("gift", "&a&lLucky Wheel", "&7Spin for prizes"), Wheel::open);

        panel.put(28, Icons.icon("tag", "&9&lClans", "&7Team up and claim land"), p2 -> Clans.open(p2, 0));
        panel.put(29, Icons.icon("lock", "&2&lClaims", "&7Protect your builds"), Claims::open);
        panel.put(30, Icons.icon("combat", "&c&lDuels", "&7Challenge a player 1v1"), Duels::open);
        panel.put(31, Icons.icon("bag", "&e&lKits", "&7Claim your loadout"), Kits::open);
        panel.put(32, Icons.icon("trophy", "&6&lArenas", "&7Ranked arenas"), Arenas::open);
        panel.put(33, Icons.icon("fire", "&4&lKing of the Hill", "&7Hold the zone"), Koth::open);
        panel.put(34, Icons.icon("star", "&d&lAdvent Calendar", "&7Seasonal gifts"), Holiday::openAdvent);

        panel.put(45, Icons.icon("info", "&f&lServer Info",
                "&7Version: &f" + OmniTools.VERSION,
                "&7Online: &f" + online(p),
                "&7Pack: " + (PackHttp.running() ? "&arunning" : "&cstopped")),
                p2 -> UiService.open(p2, info(p2)));
        panel.put(46, Icons.icon("pack", "&b&lServer Textures",
                "&7Load the OmniTools UI pack",
                "&7State: &f" + PackDistributor.stateName(p)),
                p2 -> {
                    PackDistributor.push(p2);
                    p2.sendSystemMessage(com.omnitools.core.Msg.c(
                            "&bOmniTools &8» &7resource pack sent, accept it to finish the UI."));
                });
        panel.put(53, Icons.close(), UiService::close);
        return panel;
    }

    public static Panel info(ServerPlayer p) {
        Panel panel = Panel.of("&f&lOMNITOOLS &8» &bServer Info", 4);
        panel.fill(Icons.filler());
        panel.put(10, Icons.icon("sparkle", "&b&lOmniTools",
                "&7Build: &f" + OmniTools.VERSION,
                "&7Uptime: &f" + Num.duration(OmniTools.uptimeMs() / 1000),
                "&7Online: &f" + online(p)), p2 -> UiService.open(p2, info(p2)));
        panel.put(12, Icons.icon("players", "&a&lPlayers",
                "&7Online: &f" + online(p),
                "&7Max: &f" + maxPlayers(p)), p2 -> UiService.open(p2, info(p2)));
        panel.put(14, Icons.icon("pack", "&b&lResource Pack",
                "&7Forced: " + (Cfg.get().pack.force ? "&ayes" : "&cno"),
                "&7Files: &f" + PackDistributor.fileCount(),
                "&7URL: &f" + PackHttp.publicUrl()), p2 -> {
                    PackDistributor.push(p2);
                    UiService.open(p2, info(p2));
                });
        panel.put(27, Icons.back(), p2 -> UiService.open(p2, home(p2)));
        panel.put(35, Icons.close(), UiService::close);
        return panel;
    }

    private static net.minecraft.server.MinecraftServer server(ServerPlayer p) {
        return p.level().getServer();
    }

    private static String online(ServerPlayer p) {
        var s = server(p);
        return s == null ? "?" : s.getPlayerList().getPlayerCount() + "/" + s.getMaxPlayers();
    }

    private static String maxPlayers(ServerPlayer p) {
        var s = server(p);
        return s == null ? "?" : String.valueOf(s.getMaxPlayers());
    }
}
