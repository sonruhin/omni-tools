package com.omnitools.ported;

import net.minecraft.world.entity.Entity;
import net.minecraft.server.world.ServerLevel;
import net.minecraft.server.MinecraftServer;

import java.lang.management.ManagementFactory;
import java.util.Map;
import java.util.TreeMap;

/** Server health numbers: tick time, TPS, memory, chunks, entities. Server thread only. */
final class Perf {
    private Perf() {}

    /** Average milliseconds per tick (over the last 100 ticks), or -1 if unknown. */
    static double mspt(MinecraftServer sv) {
        try {
            float f = sv.getAverageTickTime();
            return f > 0 && f < 100000 ? f : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    /** Slowest nullToEmpty the last 100 ticks in ms, or -1. */
    static double maxMspt(MinecraftServer sv) {
        try {
            long[] a = sv.getTickTimes();
            long m = 0;
            for (long v : a) m = Math.max(m, v);
            return m > 0 ? m / 1_000_000.0 : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    static double tps(MinecraftServer sv) {
        double m = mspt(sv);
        if (m < 0) return 20.0;
        return m <= 50 ? 20.0 : Math.round(1000.0 / m * 10) / 10.0;
    }

    static String tpsColor(double tps) { return tps >= 19.0 ? "\u00a7a" : tps >= 15.0 ? "\u00a7e" : "\u00a7c"; }

    static long usedMb() { Runtime r = Runtime.getRuntime(); return (r.totalMemory() - r.freeMemory()) / (1024 * 1024); }

    static long maxMb() { return Runtime.getRuntime().maxMemory() / (1024 * 1024); }

    static long uptimeSeconds() { return ManagementFactory.getRuntimeMXBean().getUptime() / 1000; }

    static String uptime() {
        long s = uptimeSeconds();
        return (s / 86400) + "d " + (s % 86400 / 3600) + "h " + (s % 3600 / 60) + "m";
    }

    static int loadedChunks(ServerLevel w) {
        try {
            return w.getChunkManager().getLoadedChunkCount();
        } catch (Throwable t) {
            return -1;
        }
    }

    /** Entity counts by type for one world (type name without "entity.minecraft."). */
    static Map<String, Integer> entities(ServerLevel w) {
        Map<String, Integer> m = new TreeMap<>();
        for (Entity e : w.iterateEntities()) {
            String k = String.valueOf(e.getType());
            if (k.startsWith("entity.minecraft.")) k = k.substring("entity.minecraft.".length());
            m.merge(k, 1, Integer::sum);
        }
        return m;
    }

    static int total(Map<String, Integer> m) {
        int n = 0;
        for (int v : m.values()) n += v;
        return n;
    }
}
