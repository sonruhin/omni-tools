package com.omnitools;

import com.omnitools.admin.Audit;
import com.omnitools.anticheat.AntiCheat;
import com.omnitools.audio.Acoustic;
import com.omnitools.combat.Arenas;
import com.omnitools.combat.Combat;
import com.omnitools.combat.Duels;
import com.omnitools.combat.Kits;
import com.omnitools.combat.Koth;
import com.omnitools.combat.SupplyDrops;
import com.omnitools.combat.Tournaments;
import com.omnitools.core.Cfg;
import com.omnitools.core.Data;
import com.omnitools.core.Log;
import com.omnitools.core.Sched;
import com.omnitools.economy.Auction;
import com.omnitools.economy.Bounties;
import com.omnitools.economy.Economy;
import com.omnitools.fonts.Fonts;
import com.omnitools.holiday.Holiday;
import com.omnitools.lobby.Lobby;
import com.omnitools.net.PackStatusBridge;
import com.omnitools.perf.Perf;
import com.omnitools.progression.BattlePass;
import com.omnitools.progression.Crates;
import com.omnitools.progression.Homes;
import com.omnitools.progression.Quests;
import com.omnitools.progression.Rtp;
import com.omnitools.progression.Skills;
import com.omnitools.progression.Warps;
import com.omnitools.progression.Wheel;
import com.omnitools.resources.PackDistributor;
import com.omnitools.resources.PackHttp;
import com.omnitools.social.Claims;
import com.omnitools.social.Clans;
import com.omnitools.social.Social;
import com.omnitools.world.Worlds;
import net.minecraft.network.protocol.common.ServerboundResourcePackPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.nio.file.Path;

/** Central wiring: every subsystem boots from here and can be disabled in config.json. */
public final class Modules {
    private Modules() {}

    public static void bootAll(MinecraftServer server) {
        Cfg cfg = Cfg.get();
        Path dir = OmniTools.data();
        PackStatusBridge.set(Modules::onPackStatus);

        // Persistent stores first so modules can read them during init.
        Data.init(dir);
        if (cfg.admin.auditLog) Audit.init(dir);

        if (cfg.modules.fonts) Fonts.init();

        if (cfg.modules.resources) PackDistributor.rebuild();

        if (cfg.modules.worlds) {
            Worlds.init(server);
        }

        if (cfg.modules.lobby) Lobby.init();

        if (cfg.modules.holiday) Holiday.init();

        if (cfg.modules.economy) {
            Economy.init(dir);
            Auction.init(dir);
            Bounties.init(dir);
        }

        if (cfg.modules.social) {
            Clans.init(dir);
            Claims.init(dir);
            Social.init();
        }

        if (cfg.modules.combat) {
            Combat.init();
            Kits.init();
            Arenas.init(dir);
            Duels.init();
            Koth.init();
            SupplyDrops.init();
            Tournaments.init();
        }

        if (cfg.modules.progression) {
            BattlePass.init();
            Quests.init();
            Crates.init();
            Wheel.init();
            Skills.init();
            Homes.init();
            Warps.init(dir);
            Rtp.init();
        }

        if (cfg.modules.anticheat) {
            AntiCheat.applyPreset(cfg.anticheat);
            AntiCheat.init();
        }

        if (cfg.modules.perf) Perf.init();

        // Flush player data and audited state on a slow cadence instead of per mutation.
        Sched.mainEvery(Data::saveIfDirty, 600, "data-save");
        Sched.mainEvery(() -> {
            if (cfg.modules.economy) {
                Auction.save();
                Bounties.save();
            }
            if (cfg.modules.social) {
                Clans.save();
                Claims.save();
            }
        }, 1200, "store-save");

        Log.info("Modules ready: " + cfg.modules.asMap());
    }

    public static void tick(MinecraftServer server) {
        // Per-module loops register with Sched; this is the once-a-second global hook.
        if (server.getTickCount() % 20 == 0) {
            if (Cfg.get().modules.progression) {
                // nothing periodic required; battle pass progress is event driven
            }
        }
    }

    public static void onJoin(ServerPlayer player) {
        if (Cfg.get().modules.resources) PackDistributor.push(player);
        Acoustic.join(player);
        if (Cfg.get().modules.lobby) Lobby.onJoin(player);
    }

    public static void onQuit(ServerPlayer player) {
        PackDistributor.forget(player.getUUID());
        com.omnitools.ui.UiService.forgot(player.getUUID());
        if (Cfg.get().modules.lobby) Lobby.onQuit(player);
        if (Cfg.get().modules.combat) {
            Duels.onQuit(player);
            Tournaments.onQuit(player);
        }
        Data.saveIfDirty();
    }

    public static void onPackStatus(ServerPlayer player, ServerboundResourcePackPacket.Action action) {
        if (Cfg.get().modules.resources) PackDistributor.onStatus(player, action);
    }

    public static void onStop(MinecraftServer server) {
        Cfg.save();
        Data.saveNow();
        if (Cfg.get().modules.economy) {
            Auction.save();
            Bounties.save();
        }
        if (Cfg.get().modules.social) {
            Clans.save();
            Claims.save();
        }
        if (Cfg.get().modules.worlds) com.omnitools.world.Worlds.onStop();
        if (Cfg.get().modules.holiday) Holiday.shutdown();
        if (Cfg.get().modules.economy) Economy.shutdown();
        PackHttp.stop();
    }
}
