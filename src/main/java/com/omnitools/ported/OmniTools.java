package com.omnitools.ported;

import com.mojang.brigadier.CommandDispatcher;
import net.fabricmc.api.ModInitializer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/** OmniTools entry point (Fabric). */
public class OmniTools implements ModInitializer {
    public static final String MOD_ID = "omnitools";
    public static final String VERSION = "2.4.0";
    /** Tells builds nullToEmpty the same version apart. Shown in /omni about and in the jar manifest. */
    public static final int BUILD_NUMBER = 22;
    /** Random build marker that identifies this original work. Also stored in LICENSE and fabric.mod.json. */
    public static final String BUILD_ID = "44d99c14-c90d-4717-88d5-01d0e75d419a";

    private interface Handler { void handle(Object[] args); }

    @Override
    @SuppressWarnings("unchecked")
    public void onInitialize() {
        ResetCmd.applyPending(); // a reset that an operator scheduled: moves the old files away BEFORE anything is loaded
        // Everything is registered through reflection so the build does not need fabric-api jars on the classpath.
        // Each event has its own try/catch: a missing hook only logs, the rest keeps working.
        hook("command registration",
                "net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback",
                "net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback", "EVENT", "register",
                a -> OmniCommand.register((CommandDispatcher<CommandSourceStack>) a[0]));
        hook("server started",
                "net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents",
                "net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents$ServerStarted", "SERVER_STARTED", "onServerStarted",
                a -> {
                    Ticker.touch((MinecraftServer) a[0]);
                    Scheduler.markServerThread(); // this hook runs on the server thread
                    Store.ensure();
                    Ranks.syncAll((MinecraftServer) a[0]);
                    Dims.afterStart((MinecraftServer) a[0]);
                    Npcs.afterStart((MinecraftServer) a[0]);
                    Stripe.afterStart((MinecraftServer) a[0]);
                    Holo.afterStart((MinecraftServer) a[0]);
                    LbNpc.afterStart((MinecraftServer) a[0]);
                    ItemPrices.afterStart((MinecraftServer) a[0]);
                    CmdHide.tick(); // every command is registered now: hide the ones that are not OmniTools
                });
        hook("server stopping",
                "net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents",
                "net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents$ServerStopping", "SERVER_STOPPING", "onServerStopping",
                a -> {
                    Stripe.stop();
                    AcMain.stop();
                    Store.saveAll();
                    DimFantasy.reset();
                    Ticker.stop();
                });
        Net.installServer(); // client channels (price tooltips, Ender Chest search box); players without the mod are not affected
        Ticker.registerDefaults();
        Hooks.installAll();
        AcMain.start(); // AntiCheat module (monitor-only by default)
        Ticker.job("duel", 1, DuelCmd::tick);
        Ticker.job("dim-rules", 2, DimRules::slow);
        Ticker.fastJob(DimRules::fast);
        Ticker.job("premium-expire", 30, Premium::expireTick);
        Ticker.job("farms", 10, Farms::tick);
        Ticker.job("farmhopper", 2, Farms::hopperTick);
        Ticker.job("events", 5, EventSys::tick);
        Ticker.job("growth-minute", 60, Growth::minuteTick);
        Ticker.job("coins-save", 30, Coins::saveIfDirty);
        Ticker.job("staff-bans", 60, Staff::tick);
        Ticker.job("cmdhide", 5, CmdHide::tick);
        Mc.LOG.info("[OmniTools] {} initialized (build {}, {})", VERSION, BUILD_NUMBER, BUILD_ID);
    }

    /** Registers core lifecycle/command callbacks through the same diagnosed proxy path as the other Fabric hooks. */
    private static void hook(String what, String holderClass, String callbackClass, String field, String method, Handler h) {
        Hooks.install(what, holderClass, callbackClass, field, method, null, args -> {
            h.handle(args);
            return null;
        });
    }
}
