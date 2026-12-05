package com.omnitools.world;

import com.omnitools.core.Cfg;
import com.omnitools.core.Log;
import com.omnitools.core.Msg;
import com.omnitools.core.Sched;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/**
 * Incremental soft reset: broadcasts warnings, moves players to spawn, removes dropped items and
 * then clears a configurable cylinder of blocks a few thousand per tick, so the tick never stalls.
 */
public final class WorldReset {
    public static final class Job {
        final String id;
        final ServerLevel level;
        final BlockPos center;
        final int radius;
        final int floorY;
        final ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        long tick = 0;
        String task;

        Job(String id, ServerLevel level, BlockPos center, int radius, int floorY) {
            this.id = id;
            this.level = level;
            this.center = center;
            this.radius = radius;
            this.floorY = floorY;
        }
    }

    private static final Map<String, Job> ACTIVE = new HashMap<>();

    private WorldReset() {}

    public static void start(Cfg.ResetJob cfg) {
        MinecraftServer server = com.omnitools.OmniTools.server();
        if (server == null) return;
        ServerLevel level = Worlds.level(server, cfg.world);
        if (level == null) {
            Log.warn("Reset " + cfg.id + ": unknown world " + cfg.world);
            return;
        }
        BlockPos center = level.getRespawnData().pos();
        int radius = Math.max(8, Math.min(256, Cfg.get().perf.entityLimiter ? 96 : 64));
        Job job = new Job(cfg.id, level, center, radius, level.getMinY() + 2);
        ACTIVE.put(cfg.id, job);
        broadcast(level, "&e&lReset &7(&f" + cfg.id + "&7) starting in &f" + cfg.warnSeconds + "s");
        int delay = Math.max(1, cfg.warnSeconds);
        Sched.mainLater(() -> begin(job), delay * 20);
    }

    private static void begin(Job job) {
        try {
            for (ServerPlayer p : job.level.players()) {
                BlockPos spawn = job.level.getRespawnData().pos();
                p.teleportTo(job.level, spawn.getX() + 0.5, spawn.getY() + 1, spawn.getZ() + 0.5,
                        java.util.Set.of(), 0f, 0f, false);
            }
            int removed = 0;
            for (Entity e : job.level.getAllEntities()) {
                if (e instanceof ServerPlayer) continue;
                if (e instanceof ItemEntity || e.getType().getCategory() == net.minecraft.world.entity.MobCategory.MONSTER) {
                    e.discard();
                    removed++;
                }
            }
            broadcast(job.level, "&7Cleared &f" + removed + " &7entities. Regenerating terrain...");
            buildQueue(job);
            job.task = "reset:" + job.id + ":" + System.nanoTime();
            Sched.mainEvery(() -> step(job), 1, job.task);
        } catch (Throwable t) {
            Log.error("Reset " + job.id + " failed", t);
            ACTIVE.remove(job.id);
        }
    }

    private static void buildQueue(Job job) {
        int minY = job.level.getMinY();
        int maxY = Math.min(job.level.getMaxY(), job.floorY + 96);
        for (int x = -job.radius; x <= job.radius; x++) {
            for (int z = -job.radius; z <= job.radius; z++) {
                if (x * x + z * z > job.radius * job.radius) continue;
                for (int y = minY; y < maxY; y++) {
                    job.queue.add(new BlockPos(job.center.getX() + x, y, job.center.getZ() + z));
                }
            }
        }
    }

    private static void step(Job job) {
        if (job.queue.isEmpty()) {
            finish(job);
            return;
        }
        int budget = 3000;
        while (budget-- > 0 && !job.queue.isEmpty()) {
            BlockPos pos = job.queue.poll();
            BlockState state = job.level.getBlockState(pos);
            if (pos.getY() == job.floorY) {
                job.level.setBlock(pos, Blocks.STONE.defaultBlockState(), 2);
            } else if (!state.isAir()) {
                job.level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
            }
        }
        job.tick++;
        if (job.tick % 10 == 0) {
            int total = (2 * job.radius + 1) * (2 * job.radius + 1);
            int done = total - job.queue.size();
            int pct = (int) (100L * done / Math.max(1, total));
            for (ServerPlayer p : job.level.players()) {
                p.sendSystemMessage(Msg.c("&7Resetting &f" + job.id + "&7: &f" + Math.min(100, pct) + "%"));
            }
        }
    }

    private static void finish(Job job) {
        broadcast(job.level, "&a&lReset complete &7(&f" + job.id + "&7). Good luck!");
        if (job.task != null) Sched.remove(job.task);
        ACTIVE.remove(job.id);
        Log.info("Reset " + job.id + " finished");
    }

    private static void broadcast(ServerLevel level, String msg) {
        for (ServerPlayer p : level.players()) p.sendSystemMessage(Msg.c(msg));
    }

    public static int active() {
        return ACTIVE.size();
    }

    public static boolean running(String id) {
        return ACTIVE.containsKey(id);
    }
}
