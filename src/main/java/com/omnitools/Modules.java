package com.omnitools;

import com.omnitools.audio.Acoustic;
import com.omnitools.core.Cfg;
import com.omnitools.core.Log;
import com.omnitools.fonts.Fonts;
import com.omnitools.net.PackStatusBridge;
import com.omnitools.resources.PackDistributor;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.protocol.common.ServerboundResourcePackPacket;

/** Central wiring: every subsystem boots from here and can be disabled in config.json. */
public final class Modules {
    private Modules() {}

    public static void bootAll(MinecraftServer server) {
        Cfg cfg = Cfg.get();
        PackStatusBridge.set(Modules::onPackStatus);
        Fonts.init();

        if (cfg.modules.resources) {
            PackDistributor.rebuild();
        }
        Log.info("Modules ready: " + cfg.modules.asMap());
    }

    public static void tick(MinecraftServer server) {
    }

    public static void onJoin(ServerPlayer player) {
        if (Cfg.get().modules.resources) PackDistributor.push(player);
        Acoustic.join(player);
    }

    public static void onQuit(ServerPlayer player) {
        PackDistributor.forget(player.getUUID());
        com.omnitools.ui.UiService.forgot(player.getUUID());
    }

    public static void onPackStatus(ServerPlayer player, ServerboundResourcePackPacket.Action action) {
        if (Cfg.get().modules.resources) PackDistributor.onStatus(player, action);
    }

    public static void onStop(MinecraftServer server) {
        Cfg.save();
        com.omnitools.resources.PackHttp.stop();
    }
}
