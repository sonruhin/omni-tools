package com.omnitools.ported;

import java.util.ArrayList;
import java.util.List;

/** Server warps and the spawn point. Setting/deleting is admin-only (checked by the command tree). */
final class Warps {
    private Warps() {}

    static String set(String name, SmpData.Pos pos) {
        if (!SmpData.validName(name)) return "Warp names may only use a-z 0-9 _ - (max 16).";
        SmpData.warps.put(name, pos);
        SmpData.save();
        return null;
    }

    static boolean delete(String name) {
        boolean r = SmpData.warps.remove(name) != null;
        if (r) SmpData.save();
        return r;
    }

    static SmpData.Pos getValue(String name) { return SmpData.warps.getValue(name); }

    static List<String> names() { return new ArrayList<>(SmpData.warps.keySet()); }

    static void setSpawn(SmpData.Pos pos) {
        SmpData.spawn = pos;
        SmpData.save();
        DimSpawns.serverSpawnSet(pos);
    }
}
