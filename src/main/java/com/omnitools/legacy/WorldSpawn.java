package com.example.omni_tools;

import net.minecraft.class_2338;
import net.minecraft.class_3218;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * The spawn point of a world, as {x, z}: the spawn that OmniTools knows (dim setspawn / server spawn), otherwise the spawn that the
 * world itself stores (read from its level data by return type, no Minecraft method name is needed), otherwise 0 0.
 * Used by RTP so that /rtp always centres on the spawn of the world the player lands in.
 */
final class WorldSpawn {
    private static boolean warned;

    private WorldSpawn() {}

    static int[] of(class_3218 w) {
        SmpData.Pos p = DimSpawns.of(Mc.worldId(w));
        if (p != null) return new int[] { (int) Math.floor(p.x), (int) Math.floor(p.z) };
        class_2338 bp = vanilla(w);
        if (bp != null) return new int[] { bp.method_10263(), bp.method_10260() };
        return new int[] { 0, 0 };
    }

    /** The BlockPos that the level data holds as spawn: a getter that returns a BlockPos, or a record (spawn data) that contains one. */
    private static class_2338 vanilla(class_3218 w) {
        try {
            Object data = DimSettings.levelData(w);
            if (data == null) return null;
            class_2338 direct = find(data, 0);
            if (direct != null) return direct;
        } catch (Throwable t) {
            if (!warned) {
                warned = true;
                Mc.LOG.warn("[OmniTools] the spawn of a world could not be read, RTP uses 0 0: {}", t.toString());
            }
        }
        return null;
    }

    private static class_2338 find(Object o, int depth) {
        if (o == null) return null;
        if (o instanceof class_2338 b) return b;
        if (depth > 2) return null;
        for (Method m : o.getClass().getMethods()) {
            if (m.getParameterCount() != 0 || Modifier.isStatic(m.getModifiers()) || m.getDeclaringClass() == Object.class) continue;
            Class<?> rt = m.getReturnType();
            boolean pos = rt == class_2338.class;
            // follow only into records of the game (spawn data, global position): plain getters, no side effects
            boolean rec = rt.isRecord() && rt.getName().startsWith("net.minecraft");
            if (!pos && !(rec && depth < 2)) continue;
            try {
                class_2338 r = find(m.invoke(o), depth + 1);
                if (r != null) return r;
            } catch (Throwable ignored) {
                // try the next getter
            }
        }
        return null;
    }
}
