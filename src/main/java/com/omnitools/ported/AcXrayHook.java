package com.omnitools.ported;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.UNMAPPED_class_2540;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.UNMAPPED_class_2826;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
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
 * Minecraft side of the anti-x-ray hiding (logic: AcXray). Called from the mixins XrayChunkMixin, XrayWorldMixin and XrayTrackMixin. Both parts are OFF by default.
 * Names (dump 2026-11-08, NOT verified in the game): class_6603.method_38591 writeSections, class_2826 (ChunkSection) method_12257 toPacket / method_61771 copy /
 * method_12254 getBlockState / method_12256 setBlockState / method_19523 hasAny, BlockState.method_26216 isOpaqueFullCube / method_26225 isOpaque,
 * ServerLevel.method_8413 updateListeners / method_14178 getChunkManager, class_3215.method_14128 markForUpdate and field_17254 chunkLoadingManager,
 * class_3898.field_18242 entityTrackers, class_3898$class_3208.method_18736 updateTrackedStatus(player) / method_18733 stopTracking(player).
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

    /** True while ores are being hidden: the client then predicts the break speed of the replacement block, so break-speed judgement of ores is off. */
    static boolean hidesOres() {
        return AcCfg.bool("antixray.chunk.enabled") && AcMain.enabled();
    }

    // ---------- chunk sections ----------
    /** Replaces toPacket of one section. Everything is prepared BEFORE writing, so a failure can never leave a half written packet. */
    public static void write(class_2826 section, class_2540 buf) {
        class_2826 out = section;
        try {
            if (hidesOres()) out = prepare(section);
        } catch (Throwable t) {
            sectionsFailed++;
            out = section;
        }
        out.method_12257(buf);
    }

    private static class_2826 prepare(class_2826 sec) {
        if (!sec.method_19523(AcXrayHook::isOre)) return sec;
        sectionsScanned++;
        final BlockState[] st = new BlockState[4096];
        for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) st[x | y << 4 | z << 8] = sec.method_12254(x, y, z);
        List<int[]> hide = AcXray.hide(new AcXray.Section() {
            public boolean ore(int x, int y, int z) { return isOre(st[x | y << 4 | z << 8]); }

            public boolean opaque(int x, int y, int z) { return st[x | y << 4 | z << 8].method_26216(); }
        });
        if (hide.isEmpty()) return sec;
        class_2826 copy = sec.method_61771();
        for (int[] h : hide) {
            int nx = h[0] + AcXray.DIRS[h[3]][0], ny = h[1] + AcXray.DIRS[h[3]][1], nz = h[2] + AcXray.DIRS[h[3]][2];
            copy.method_12256(h[0], h[1], h[2], st[nx | ny << 4 | nz << 8], false);
        }
        oresHidden += hide.size();
        return copy;
    }

    // ---------- a block changed: hidden ores next to it must be shown ----------
    public static void blockChanged(ServerLevel w, BlockPos pos, BlockState oldS, BlockState newS) {
        try {
            if (!hidesOres() || oldS == null || newS == null || !oldS.method_26216() || newS.method_26216()) return;
            for (Direction d : Direction.values()) {
                BlockPos np = pos.method_10093(d);
                BlockState n = w.method_8320(np);
                if (n != null && isOre(n)) {
                    w.method_14178().method_14128(np); // the real block state is sent to the players watching the chunk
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
            AcXray.EntityVis x = VIS.get(key(v.method_5628(), t.method_5628()));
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
                    if (t != v && t.method_51469() == v.method_51469()) judge(v, t, 1.2, 2.2, minDist, delay, budget, live, now);
                }
                if (!mobs) continue;
                Map<Integer, Object> trackers = trackerMaps.computeIfAbsent(v.method_51469(), w -> trackersOf(v));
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
        double dx = t.method_23317() - v.method_23317(), dz = t.method_23321() - v.method_23321(), dy = t.method_23318() - v.method_23318();
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dist > 128) return;
        long k = key(v.method_5628(), t.method_5628());
        live.add(k);
        AcXray.EntityVis x = VIS.computeIfAbsent(k, q -> new AcXray.EntityVis());
        boolean was = x.hidden;
        boolean visible = dist < minDist || budget[0]-- <= 0 || AcMc.entityVisibleOpaque(v, t.method_23317(), t.method_23318(), t.method_23321(), w, h);
        boolean is = x.update(visible, dist, minDist, now, delay);
        if (was != is) {
            if (is) entityHides++;
            else entityShows++;
            retrack(v, t.method_5628());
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
            for (ServerPlayer p : all) if (p.method_5628() == vi) retrack(p, ti);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<Integer, Object> trackersOf(ServerPlayer viewer) {
        try {
            Object cm = viewer.method_51469().method_14178();
            if (managerField == null) {
                managerField = cm.getClass().getDeclaredField("field_17254");
                managerField.setAccessible(true);
            }
            Object mgr = managerField.get(cm);
            if (trackersField == null) {
                trackersField = mgr.getClass().getDeclaredField("field_18242");
                trackersField.setAccessible(true);
            }
            return (Map<Integer, Object>) trackersField.get(mgr);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Field entityField;

    private static Entity trackedEntity(Object tracker) {
        try {
            if (entityField == null) {
                entityField = tracker.getClass().getDeclaredField("field_18247");
                entityField.setAccessible(true);
            }
            return (Entity) entityField.get(tracker);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Makes the game re-evaluate whether the viewer tracks the target (the tracker mixin then stops or restores tracking). */
    private static void retrack(ServerPlayer viewer, int targetId) {
        try {
            Map<Integer, Object> trackers = trackersOf(viewer);
            Object tracker = trackers == null ? null : trackers.get(targetId);
            if (tracker == null) return;
            if (updateMethod == null) {
                updateMethod = tracker.getClass().getDeclaredMethod("method_18736", ServerPlayer.class);
                updateMethod.setAccessible(true);
            }
            updateMethod.invoke(tracker, viewer);
        } catch (Throwable t) {
            // not available: the hiding only takes effect at the next normal tracker update
        }
    }
}
