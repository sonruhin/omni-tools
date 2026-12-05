package com.omnitools;

import com.omnitools.command.OmniCommand;
import com.omnitools.core.Cfg;
import com.omnitools.core.Log;
import com.omnitools.core.Sched;
import com.omnitools.ui.UiService;
import com.omnitools.net.Net;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.nio.file.Path;
import java.util.UUID;

/**
 * OmniTools v3 bootstrap. Modules are wired from {@link Modules} so the server can start with any
 * subset enabled; nothing is static-initialised that needs a running server.
 */
public final class OmniTools implements ModInitializer {
    public static final String ID = "omnitools";
    public static final String VERSION = "3.0.1";

    private static MinecraftServer server;
    private static Path dataDir;
    private static long startedAt = System.currentTimeMillis();

    public static MinecraftServer server() { return server; }
    public static Path data() { return dataDir; }
    public static long uptimeMs() { return System.currentTimeMillis() - startedAt; }

    @Override
    public void onInitialize() {
        Log.info("OmniTools " + VERSION + " booting");

        ServerLifecycleEvents.SERVER_STARTING.register(s -> {
            server = s;
            dataDir = Path.of("config", ID);
            Cfg.init(dataDir);
            Log.info("Configuration loaded from " + dataDir.resolve("config.json"));
        });

        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s;
            startedAt = System.currentTimeMillis();
            Modules.bootAll(s);
        });

        ServerTickEvents.END_SERVER_TICK.register(s -> {
            if (s.getTickCount() % 20 == 0) server = s;
            Sched.drain();
            Modules.tick(s);
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, srv) -> {
            ServerPlayer p = handler.getPlayer();
            UUID id = p.getUUID();
            Sched.mainLater(() -> Modules.onJoin(p), 5);
            Log.debug("join " + id);
        });

        ServerPlayConnectionEvents.DISCONNECT.register((handler, srv) -> {
            ServerPlayer p = handler.getPlayer();
            Modules.onQuit(p);
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                OmniCommand.register(dispatcher, registryAccess));

        Net.init();
        UiService.registerMenuType();

        ServerLifecycleEvents.SERVER_STOPPING.register(s -> {
            Modules.onStop(s);
            Sched.shutdown();
        });

        Log.info("OmniTools " + VERSION + " initialised");
    }
}
