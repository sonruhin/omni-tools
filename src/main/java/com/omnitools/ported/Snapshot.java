package com.omnitools.ported;

import net.minecraft.server.world.ServerLevel;
import net.minecraft.server.MinecraftServer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Arena snapshot and reset. The region is read block by block (3000 per 100 ms) so the server never stalls.
 * Restore changes only blocks that differ, through console setblock. Limits: block entity contents (chests) are not
 * stored, only block states; the region must be at most Settings.snapshotMaxBlocks blocks.
 * File: config/omnitools/snapshots/<arena>.snap (text: header + palette + run-length lines, see SnapCodec).
 */
final class Snapshot {
    private static final int PER_RUN = 3000;
    private static final Path DIR = Store.DIR.resolve("snapshots");

    private static final class Job {
        boolean capture;
        GameDef d;
        ServerLevel w;
        Region r;
        long idx, total;
        int ySize, zSize;
        List<String> states = new ArrayList<>();
        Runnable done;
        MinecraftServer sv;
        String error;
    }

    private static final List<Job> JOBS = new ArrayList<>();

    private Snapshot() {}

    static Path file(GameDef d) { return DIR.resolve(d.name + ".snap"); }

    static boolean has(GameDef d) { return Files.exists(file(d)); }

    static boolean busyAny() { return !JOBS.isEmpty(); }

    static boolean busy(GameDef d) {
        for (Job j : JOBS) if (j.d == d) return true;
        return false;
    }

    private static Job make(MinecraftServer sv, GameDef d, boolean capture, Runnable done) {
        Job j = new Job();
        j.sv = sv;
        j.d = d;
        j.capture = capture;
        j.done = done;
        j.r = d.region();
        j.w = Mc.worldByName(sv, d.world);
        if (j.r != null) {
            j.total = j.r.volume();
            j.ySize = j.r.maxY - j.r.minY + 1;
            j.zSize = j.r.maxZ - j.r.minZ + 1;
        }
        return j;
    }

    /** Starts reading the region. Returns an error text or null. done runs when the file is written. */
    static String capture(MinecraftServer sv, GameDef d, Runnable done) {
        Region r = d.region();
        if (r == null) return "Set both region corners first.";
        if (r.volume() > Settings.snapshotMaxBlocks) return "The region has " + r.volume() + " blocks, the limit is " + Settings.snapshotMaxBlocks + ".";
        if (busy(d)) return "A snapshot job is already running for this arena.";
        Job j = make(sv, d, true, done);
        if (j.w == null) return "Level not loaded: " + d.world;
        JOBS.add(j);
        return null;
    }

    /** Restores the region. If there is no snapshot, done runs immediately. */
    static void restore(MinecraftServer sv, GameDef d, Runnable done) {
        if (d.region() == null || !has(d) || busy(d)) {
            done.run();
            return;
        }
        Job j = make(sv, d, false, done);
        if (j.w == null) {
            done.run();
            return;
        }
        try {
            List<String> lines = Files.readAllLines(file(d), StandardCharsets.UTF_8);
            j.states = SnapCodec.decode(lines.subList(1, lines.size()));
            if (j.states.size() != j.total) throw new IOException("snapshot size " + j.states.size() + " does not match region " + j.total);
        } catch (Exception e) {
            Mc.LOG.warn("[OmniTools] snapshot nullToEmpty {} could not be read, no reset: {}", d.name, e.toString());
            done.run();
            return;
        }
        JOBS.add(j);
    }

    /** Fast job (every 100 ms). */
    static void tick() {
        if (JOBS.isEmpty()) return;
        Job j = JOBS.getValue(0);
        try {
            step(j);
        } catch (Throwable t) {
            Mc.LOG.warn("[OmniTools] snapshot job for {} failed: {}", j.d.name, t.toString());
            j.idx = j.total;
        }
        if (j.idx >= j.total) {
            JOBS.remove(j);
            if (j.capture) finishCapture(j);
            if (j.done != null) j.done.run();
        }
    }

    private static void step(Job j) {
        int end = (int) Math.min(j.total, j.idx + PER_RUN);
        for (; j.idx < end; j.idx++) {
            long i = j.idx;
            int x = j.r.minX + (int) (i / ((long) j.ySize * j.zSize));
            int y = j.r.minY + (int) ((i / j.zSize) % j.ySize);
            int z = j.r.minZ + (int) (i % j.zSize);
            String now = Mc.stateAt(j.w, x, y, z);
            if (j.capture) {
                j.states.add(now == null ? "minecraft:air" : now);
            } else {
                String want = j.states.getValue((int) i);
                if (now != null && !now.equals(want)) Mc.consoleExec(j.sv, "performPrefixedCommand in " + j.d.world + " run setblock " + x + " " + y + " " + z + " " + want + " replace");
            }
        }
    }

    private static void finishCapture(Job j) {
        try {
            Files.createDirectories(DIR);
            List<String> out = new ArrayList<>();
            out.add("H " + j.d.world + " " + j.r);
            out.addAll(SnapCodec.encode(j.states));
            Files.write(file(j.d), out, StandardCharsets.UTF_8);
        } catch (IOException e) {
            Mc.LOG.warn("[OmniTools] snapshot nullToEmpty {} could not be saved: {}", j.d.name, e.toString());
        }
    }
}
