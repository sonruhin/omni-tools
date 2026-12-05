package com.omnitools.ported;

import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

/**
 * One-second heartbeat on the shared Scheduler. The background thread only asks the server thread to run tick();
 * all game state is touched on the server thread.
 * Other systems (duels, pending reloads, later PvP/minigames) register a job with job(name, everySeconds, task).
 * Jobs run one after another on the server thread; a failing job is logged and does not stop the others.
 */
final class Ticker {
    private static final class Job {
        final String name;
        final int every;
        final Runnable task;

        Job(String name, int every, Runnable task) {
            this.name = name;
            this.every = Math.max(1, every);
            this.task = task;
        }
    }

    private static final List<Job> JOBS = new ArrayList<>();
    private static final List<Runnable> FAST = new ArrayList<>();
    /** Only one shop sweep may run at a time (belt and braces: everything is on the server thread already). */
    private static final ReentrantLock SHOP_LOCK = new ReentrantLock();
    private static volatile MinecraftServer server;
    private static boolean started;
    private static int sec;
    private static Set<UUID> online = new HashSet<>();

    private Ticker() {}

    static MinecraftServer server() { return server; }

    /** A job that runs every 100 ms on the server thread (arena snapshots, TNT-run floors). Keep it cheap. */
    static synchronized void fastJob(Runnable r) { FAST.add(r); }

    private static void fastTick() {
        if (server == null) return;
        List<Runnable> snap;
        synchronized (Ticker.class) {
            snap = new ArrayList<>(FAST);
        }
        for (Runnable r : snap) {
            try {
                r.run();
            } catch (Throwable t) {
                Mc.LOG.warn("Ticker fast job failed: {}", t.toString());
            }
        }
    }

    /** Registers (or replaces) a job. Call from onInitialize or from a subsystem's first use. */
    static synchronized void job(String name, int everySeconds, Runnable task) {
        JOBS.removeIf(j -> j.name.equals(name));
        JOBS.add(new Job(name, everySeconds, task));
    }

    static synchronized void touch(MinecraftServer sv) {
        if (sv == null) return;
        if (server != sv) {
            server = sv;
            online = new HashSet<>();
            sec = 0;
            started = false;
        }
        Scheduler.bind((java.util.concurrent.Executor) sv); // same cast Mc.runOnServer uses; TODO verify MinecraftServer is statically an Executor
        if (!started) {
            started = true;
            Scheduler.heartbeat(1000, Ticker::tick);
            Scheduler.heartbeat(100, Ticker::fastTick);
        }
    }

    static synchronized void stop() {
        Scheduler.stop();
        started = false;
        server = null;
        online = new HashSet<>();
    }

    /** Built-in jobs. Called once from OmniTools.onInitialize. */
    static void registerDefaults() {
        Triggers.start();
        LobbyItems.start();
        job("orders-sweep", 60, Orders::sweep);
        job("shards-afk", 1, Shards::tick);
        job("shards-save", 30, Shards::saveIfDirty);
        job("spawners", 1, Spawners::tick);
        job("spawners-save", 30, Spawners::saveBlocksIfDirty);
        job("chosen", 3, Chosen::scan);
        fastJob(Chosen::music);
        job("keys", 5, Keys::tick);
        job("hunterpro", 1, HProGame::tick);
        job("hunterpro-ores", 5, HProOres::tickRespawn);
        job("cmdlock", 5, MiniLock::tick);
        fastJob(Music::tick);
        fastJob(HunterPro::tick);
        job("quick-options", 1, HunterCmd::quickTick);
        job("sign-input", 2, SignInput::tick);
        job("echest", 5, EChest::housekeeping);
        job("price-drops", 2, PriceTag::dropTick);
        fastJob(PriceTag::holdTick);
        job("hunter-alias-fix", 30, HunterCmd::fixAliases);
        job("inflation", 60, Inflation::housekeeping);
        job("sellmult-clean", 60, SellMult::housekeeping);
        job("netguard-clean", 30, NetGuard::housekeeping);
        job("join-notices", 5, () -> {
            MinecraftServer s = server;
            if (s == null) return;
            Set<UUID> now = new HashSet<>();
            for (ServerPlayer p : Mc.online(s)) {
                UUID id = Mc.uuid(p);
                now.add(id);
                if (!online.contains(id)) Shop.onJoin(s, p);
            }
            online = now;
        });
        job("shop-sweep", 30, () -> {
            MinecraftServer s = server;
            if (s == null || !SHOP_LOCK.tryLock()) return;
            try {
                Shop.sweep(s);
            } finally {
                SHOP_LOCK.unlock();
            }
        });
        job("pending-reload", 1, OmniCommand::tickPendingReload);
        job("seq-housekeeping", 60, Seq::housekeeping);
        job("session", 1, Session::tickAll);
        job("board", 1, Board::tick);
        job("dims", 1, Dims::tick);
        job("ranks", 5, Ranks::tick);
        job("admin", 1, AdminCmd::tick);
        fastJob(AdminCmd::freezeTick);
        job("pvp-queue", 2, PvpCmd::queueTick);
        job("vault", 5, () -> {
            MinecraftServer s = server;
            if (s != null) Session.vaultPoll(s);
        });
        fastJob(Snapshot::tick);
        fastJob(GameModes::fastTick);
        fastJob(Npcs::fastTick);
        fastJob(Tp::tick); // teleportTo warmup: movement and hurt are checked every 100 ms
        job("smp-back", 1, Back::tick);
    }

    private static void tick() {
        if (server == null) return;
        sec++;
        List<Job> snapshot;
        synchronized (Ticker.class) {
            snapshot = new ArrayList<>(JOBS);
        }
        for (Job j : snapshot) {
            if (sec % j.every != 0) continue;
            try {
                j.task.run();
            } catch (Throwable t) {
                Mc.LOG.warn("Ticker job '{}' failed: {}", j.name, t.toString());
            }
        }
    }
}
