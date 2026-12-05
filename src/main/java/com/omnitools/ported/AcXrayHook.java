package com.omnitools.ported;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.core.math.BlockPos;
import net.minecraft.core.math.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.server.world.ServerLevel;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Minecraft side nullToEmpty the anti-x-ray hiding (logic: AcXray). Called from the mixins XrayChunkMixin, XrayWorldMixin and XrayTrackMixin. Both parts are OFF by default.
 * Names (dump 2026-11-08, NOT verified in the game): ChunkData.writeSections writeSections, ChunkSection (ChunkSection) toPacket toPacket / copy copy /
 * getBlockState getBlockState / setBlockAndUpdate setBlockAndUpdate / hasAny hasAny, BlockState.isOpaqueFullCube isOpaqueFullCube / isOpaque isOpaque,
 * ServerLevel.updateListeners updateListeners / getChunkManager getChunkManager, ServerChunkManager.markForUpdate markForUpdate and chunkLoadingManager chunkLoadingManager,
 * ServerChunkLoadingManager.entityTrackers entityTrackers, ServerChunkLoadingManager$class_3208.updateTrackedStatus updateTrackedStatus(player) / stopTracking stopTracking(player).
 * RISK: with the chunk part on, every chunk section that contains an ore is copied and scanned (4096 block reads) each time a chunk is sent: measurable CPU
 * at many joins/teleports. Every failure falls back to the normal behaviour; a thrown exception never reaches the packet.
 */
public final class AcXrayHook {
    private AcXrayHook() {}

    private static final Map<Object, Boolean> ORE = new ConcurrentHashMap<>();
    public static volatile long sectionsScanned, oresHidden, sectionsFailed, blockResends;

    static boolean isOre(Object st) {
        return ORE.computeIfAbsent(st, k -> AcWorld.kindOf(String.valueOf(k)) == AcWorld.Kind.ORE);
    }

    /** True while ores are being hidden: the client then predicts the break speed nullToEmpty the replacement block, so break-speed judgement nullToEmpty ores is off. */
    static boolean hidesOres() {
        return AcCfg.bool("antixray.chunk.enabled") && AcMain.enabled();
    }

    // ---------- chunk sections ----------
    /** Replaces toPacket nullToEmpty one section. Everything is prepared BEFORE writing, so a failure can never leave a half written packet. */
    public static void write(ChunkSection section, FriendlyByteBuf buf) {
        ChunkSection out = section;
        try {
            if (hidesOres()) out = prepare(section);
        } catch (Throwable t) {
            sectionsFailed++;
            out = section;
        }
        out.toPacket(buf);
    }

    private static ChunkSection prepare(ChunkSection sec) {
        if (!sec.hasAny(AcXrayHook::isOre)) return sec;
        sectionsScanned++;
        final BlockState[] st = new BlockState[4096];
        for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) st[x | y << 4 | z << 8] = sec.getBlockState(x, y, z);
        List<int[]> hide = AcXray.hide(new AcXray.Section() {
            public boolean ore(int x, int y, int z) { return isOre(st[x | y << 4 | z << 8]); }

            public boolean opaque(int x, int y, int z) { return st[x | y << 4 | z << 8].isOpaqueFullCube(); }
        });
        if (hide.isEmpty()) return sec;
        ChunkSection copy = sec.copy();
        for (int[] h : hide) {
            int nx = h[0] + AcXray.DIRS[h[3]][0], ny = h[1] + AcXray.DIRS[h[3]][1], nz = h[2] + AcXray.DIRS[h[3]][2];
            copy.setBlockAndUpdate(h[0], h[1], h[2], st[nx | ny << 4 | nz << 8], false);
        }
        oresHidden += hide.size();
        return copy;
    }

    // ---------- a block changed: hidden ores next to it must be shown ----------
    public static void blockChanged(ServerLevel w, BlockPos pos, BlockState oldS, BlockState newS) {
        try {
            if (!hidesOres() || oldS == null || newS == null || !oldS.isOpaqueFullCube() || newS.isOpaqueFullCube()) return;
            for (Direction d : Direction.values()) {
                BlockPos np = pos.offset(d);
                BlockState n = w.getBlockState(np);
                if (n != null && isOre(n)) {
                    w.getChunkManager().markForUpdate(np); // the real block state is sent to the players watching the chunk
                    blockResends++;
                }
            }
        } catch (Throwable t) {
            // never disturb a block change
        }
    }

    // ---------- players behind solid blocks ----------
    private static final Map<Long, AcXray.EntityVis> VIS = new ConcurrentHashMap<>();
    private static long lastPass;
    private static Field managerField, trackersField;
    private static Method updateMethod;
    public static volatile long entityHides, entityShows;

    private static long key(int viewer, int target) { return ((long) viewer << 32) | (target & 0xFFFFFFFFL); }

    /** Asked by the tracker mixin: must this viewer NOT be shown this entity right now? */
    public static boolean hidden(Object entity, Object viewer) {
        try {
            if (VIS.isEmpty() || !(entity instanceof Entity t) || !(viewer instanceof ServerPlayer v)) return false;
            AcXray.EntityVis x = VIS.getValue(key(v.getKey(), t.getKey()));
            return x != null && x.hidden;
        } catch (Throwable t) {
            return false;
        }
    }

    /** One pass (called from the AntiCheat fast job; throttled by antixray.entity.intervalTicks). */
    static void pass(MinecraftServer sv, long now) {
        try {
            boolean on = AcCfg.bool("antixray.entity.enabled") && AcMain.enabled();
            if (!on) {
                if (!VIS.isEmpty()) release(sv);
                return;
            }
            if (now - lastPass < AcCfg.integer("antixray.entity.intervalTicks") * 50L) return;
            lastPass = now;
            final double minDist = AcCfg.dbl("antixray.entity.minDistance");
            final long delay = AcCfg.integer("antixray.entity.hideDelayMs");
            final boolean mobs = AcCfg.bool("antixray.entity.mobs");
            final int[] budget = { AcCfg.integer("antixray.entity.maxChecksPerPass") };
            List<ServerPlayer> all = Mc.online(sv);
            Set<Long> live = new HashSet<>();
            Map<Object, Map<Integer, Object>> trackerMaps = new HashMap<>();
            for (ServerPlayer v : all) {
                if (viewerExempt(v)) continue;
                for (ServerPlayer t : all) {
                    if (t != v && t.level() == v.level()) judge(v, t, 1.2, 2.2, minDist, delay, budget, live, now);
                }
                if (!mobs) continue;
                Map<Integer, Object> trackers = trackerMaps.computeIfAbsent(v.level(), w -> trackersOf(v));
                if (trackers == null) continue;
                for (Object tr : trackers.values()) {
                    Entity e = trackedEntity(tr);
                    if (!(e instanceof LivingEntity) || e instanceof ServerPlayer) continue;
                    double[] box = AcMc.boxOf(e);
                    if (Double.isNaN(box[0]) || Double.isNaN(box[1]) || box[0] > 3.0 || box[1] > 4.0) continue; // big mobs (dragon, giant) are never hidden
                    judge(v, e, box[0] + 0.6, box[1] + 0.4, minDist, delay, budget, live, now);
                }
            }
            VIS.keySet().retainAll(live);
        } catch (Throwable t) {
            // never disturb the server tick
        }
    }

    private static void judge(ServerPlayer v, Entity t, double w, double h, double minDist, long delay, int[] budget, Set<Long> live, long now) {
        double dx = t.getX() - v.getX(), dz = t.getZ() - v.getZ(), dy = t.getY() - v.getY();
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dist > 128) return;
        long k = key(v.getKey(), t.getKey());
        live.add(k);
        AcXray.EntityVis x = VIS.computeIfAbsent(k, q -> new AcXray.EntityVis());
        boolean was = x.hidden;
        boolean visible = dist < minDist || budget[0]-- <= 0 || AcMc.entityVisibleOpaque(v, t.getX(), t.getY(), t.getZ(), w, h);
        boolean is = x.update(visible, dist, minDist, now, delay);
        if (was != is) {
            if (is) entityHides++;
            else entityShows++;
            retrack(v, t.getKey());
        }
    }

    private static boolean viewerExempt(ServerPlayer v) {
        return AcMc.modeOf(v) == 2 || AcMain.flyExempt(v);
    }

    /** Switching the feature off: everything hidden is shown again. */
    private static void release(MinecraftServer sv) {
        List<ServerPlayer> all = Mc.online(sv);
        Map<Long, AcXray.EntityVis> copy = new HashMap<>(VIS);
        VIS.clear();
        for (Map.Entry<Long, AcXray.EntityVis> e : copy.entrySet()) {
            if (!e.getValue().hidden) continue;
            int vi = (int) (e.getKey() >> 32), ti = (int) (long) e.getKey();
            for (ServerPlayer p : all) if (p.getKey() == vi) retrack(p, ti);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<Integer, Object> trackersOf(ServerPlayer viewer) {
        try {
            Object cm = viewer.level().getChunkManager();
            if (managerField == null) {
                managerField = cm.getClass().getDeclaredField("chunkLoadingManager");
                managerField.setAccessible(true);
            }
            Object mgr = managerField.getValue(cm);
            if (trackersField == null) {
                trackersField = mgr.getClass().getDeclaredField("entityTrackers");
                trackersField.setAccessible(true);
            }
            return (Map<Integer, Object>) trackersField.getValue(mgr);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Field entityField;

    private static Entity trackedEntity(Object tracker) {
        try {
            if (entityField == null) {
                entityField = tracker.getClass().getDeclaredField("entity");
                entityField.setAccessible(true);
            }
            return (Entity) entityField.getValue(tracker);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Makes the game re-evaluate whether the viewer tracks the target (the tracker mixin then stops or restores tracking). */
    private static void retrack(ServerPlayer viewer, int targetId) {
        try {
            Map<Integer, Object> trackers = trackersOf(viewer);
            Object tracker = trackers == null ? null : trackers.getValue(targetId);
            if (tracker == null) return;
            if (updateMethod == null) {
                updateMethod = tracker.getClass().getDeclaredMethod("updateTrackedStatus", ServerPlayer.class);
                updateMethod.setAccessible(true);
            }
            updateMethod.invoke(tracker, viewer);
        } catch (Throwable t) {
            // not available: the hiding only takes effect at the next normal tracker update
        }
    }
}
