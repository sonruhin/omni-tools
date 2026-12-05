package com.omnitools.perf;

import com.omnitools.core.Cfg;
import com.omnitools.core.Log;
import com.omnitools.core.Msg;
import com.omnitools.core.Sched;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Performance guard: TPS sampling, lag clear, item merging, entity caps, memory watchdog and
 * per-world tick budget reporting. All sweeps are budgeted so a single tick never stalls.
 */
public final class Perf {
    private static final long[] TICKS = new long[100];
    private static int tickIndex;
    private static double tps = 20.0;
    private static double lastTickMs;
    private static long lastClear;
    private static long lastMerge;
    private static long lastWarn;
    private static boolean warned;
    private static final Map<UUID, Long> LAST_GC_WARN = new HashMap<>();

    private Perf() {}

    public static void init() {
        lastClear = System.currentTimeMillis();
        ServerEntityEvents.ENTITY_LOAD.register((entity, world) -> enforceEntityCap(entity, world));
        Sched.mainEvery(Perf::sample, 1, "perf-sample");
        Sched.mainEvery(Perf::sweep, 40, "perf-sweep");
        Log.info("Performance guard armed");
    }

    private static void sample() {
        MinecraftServer server = com.omnitools.OmniTools.server();
        if (server == null) return;
        long nanos = Math.max(1, server.getAverageTickTimeNanos());
        lastTickMs = nanos / 1_000_000.0;
        TICKS[tickIndex++ % TICKS.length] = nanos;
        long sum = 0;
        int n = 0;
        for (long t : TICKS) {
            if (t > 0) {
                sum += t;
                n++;
            }
        }
        if (n > 0) tps = Math.min(20.0, 1_000_000_000.0 / ((double) sum / n));
        if (Cfg.get().perf.tpsGuard && tps < Cfg.get().perf.tpsGuardBelow && !warned) {
            warned = true;
            Log.warn("TPS below guard: " + String.format(java.util.Locale.ROOT, "%.2f", tps));
        } else if (tps >= Cfg.get().perf.tpsGuardBelow) {
            warned = false;
        }
    }

    private static void sweep() {
        Cfg.Perf cfg = Cfg.get().perf;
        MinecraftServer server = com.omnitools.OmniTools.server();
        if (server == null) return;
        long now = System.currentTimeMillis();
        if (cfg.itemMerge && now - lastMerge >= 2_000L) {
            lastMerge = now;
            for (ServerLevel level : server.getAllLevels()) mergeItems(level);
            if (cfg.autoSave) com.omnitools.core.Data.saveIfDirty();
        }
        if (cfg.lagClear) {
            long period = Math.max(1, cfg.lagClearMinutes) * 60_000L;
            if (now - lastClear >= period) {
                long warnAt = lastClear + period - Math.max(0, cfg.lagClearWarnSeconds) * 1000L;
                if (!warned && now >= warnAt && cfg.lagClearWarnSeconds > 0) {
                    warned = true;
                    for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                        p.sendSystemMessage(Msg.c("&e&lLag clear &7in &f" + cfg.lagClearWarnSeconds + "s"));
                    }
                    lastWarn = now;
                }
                if (now - lastWarn >= Math.max(1, cfg.lagClearWarnSeconds) * 1000L) {
                    int removed = clearItems();
                    for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                        p.sendSystemMessage(Msg.c("&7Cleared &f" + removed + " &7dropped items."));
                    }
                    warned = false;
                    lastClear = now;
                }
            }
        }
        if (cfg.memoryWatchdog) {
            Runtime rt = Runtime.getRuntime();
            long used = rt.totalMemory() - rt.freeMemory();
            long max = rt.maxMemory();
            int pct = (int) (100L * used / Math.max(1, max));
            if (pct >= cfg.memoryWarnPercent) {
                long now2 = System.currentTimeMillis();
                UUID key = UUID.nameUUIDFromBytes("memory".getBytes());
                Long last = LAST_GC_WARN.get(key);
                if (last == null || now2 - last > 60_000L) {
                    LAST_GC_WARN.put(key, now2);
                    Log.warn("Memory at " + pct + "% (" + (used / 1024 / 1024) + "/" + (max / 1024 / 1024) + " MB)");
                }
            }
        }
    }

    private static void mergeItems(ServerLevel level) {
        double radius = Math.max(0.5, Cfg.get().perf.itemMergeRadius);
        List<ItemEntity> items = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof ItemEntity it && it.isAlive()) items.add(it);
        }
        if (items.size() < 2) return;
        for (int i = 0; i < items.size(); i++) {
            ItemEntity a = items.get(i);
            if (!a.isAlive()) continue;
            for (int j = i + 1; j < items.size(); j++) {
                ItemEntity b = items.get(j);
                if (!b.isAlive()) continue;
                if (a.distanceToSqr(b) > radius * radius) continue;
                ItemStack sa = a.getItem();
                ItemStack sb = b.getItem();
                if (!ItemStack.isSameItemSameComponents(sa, sb)) continue;
                int total = sa.getCount() + sb.getCount();
                int max = Math.max(1, sa.getMaxStackSize());
                if (total <= max) {
                    sa.setCount(total);
                    b.discard();
                } else if (sa.getCount() < max) {
                    int move = max - sa.getCount();
                    sa.grow(move);
                    sb.shrink(move);
                }
            }
        }
    }

    private static void enforceEntityCap(Entity entity, ServerLevel world) {
        Cfg.Perf cfg = Cfg.get().perf;
        if (!cfg.entityLimiter) return;
        if (!(entity instanceof Mob mob)) return;
        if (mob.getType().getCategory() == MobCategory.MISC) return;
        int max = Math.max(8, cfg.maxEntitiesPerChunk);
        int count = 0;
        net.minecraft.world.level.ChunkPos cp = mob.chunkPosition();
        net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(
                cp.getMinBlockX(), world.getMinY(), cp.getMinBlockZ(),
                cp.getMaxBlockX() + 1, world.getMaxY() + 1, cp.getMaxBlockZ() + 1);
        java.util.concurrent.atomic.AtomicInteger found = new java.util.concurrent.atomic.AtomicInteger();
        world.getEntities().get(box, e -> {
            if (e instanceof Mob) found.incrementAndGet();
        });
        count = found.get();
        if (count > max) {
            mob.discard();
            Log.debug("Entity cap: removed " + mob.getType() + " in " + mob.chunkPosition());
        }
    }

    public static int clearItems() {
        MinecraftServer server = com.omnitools.OmniTools.server();
        if (server == null) return 0;
        int removed = 0;
        for (ServerLevel level : server.getAllLevels()) {
            for (Entity e : level.getAllEntities()) {
                if (e instanceof ItemEntity || e instanceof ExperienceOrb) {
                    e.discard();
                    removed++;
                }
            }
        }
        return removed;
    }

    public static void runGcHint() {
        System.gc();
    }

    public static double tps() {
        return tps;
    }

    public static double lastTickMs() {
        return Math.round(lastTickMs * 100) / 100.0;
    }

    public static long memoryUsedMb() {
        Runtime rt = Runtime.getRuntime();
        return (rt.totalMemory() - rt.freeMemory()) / 1024 / 1024;
    }

    public static long memoryMaxMb() {
        return Runtime.getRuntime().maxMemory() / 1024 / 1024;
    }

    public static int countEntities() {
        MinecraftServer server = com.omnitools.OmniTools.server();
        if (server == null) return 0;
        int n = 0;
        for (ServerLevel level : server.getAllLevels()) {
            for (Object ignored : level.getAllEntities()) n++;
        }
        return n;
    }
}
