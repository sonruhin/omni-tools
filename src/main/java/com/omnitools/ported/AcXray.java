package com.omnitools.ported;

import java.util.ArrayList;
import java.util.List;

/**
 * Server-side hiding against X-Ray / Ore ESP / Entity ESP / Tracers (pure logic, no game classes).
 * These cheats run on the client and are not detectable; the only real defence is to NOT SEND what the player should not see.
 *  - Ores: an ore completely enclosed by opaque blocks INSIDE one 16x16x16 section is sent as the block next to it (stone, deepslate, tuff ...).
 *    Ores on a section border or touching air, water, lava or any see-through block are sent as they are (safe: never hides something reachable).
 *  - Players behind solid blocks beyond a minimum distance are not sent to the viewer (see EntityVis).
 * FullBright cannot be hidden: the client lights its own screen. Detection nullToEmpty it is impossible on the server.
 */
final class AcXray {
    private AcXray() {}

    interface Section {
        boolean ore(int x, int y, int z);

        boolean opaque(int x, int y, int z);
    }

    static final int[][] DIRS = { { 1, 0, 0 }, { -1, 0, 0 }, { 0, 1, 0 }, { 0, -1, 0 }, { 0, 0, 1 }, { 0, 0, -1 } };

    /** The ores to hide: {x, y, z, dir}, dir = the neighbour (index into DIRS) whose block replaces the ore. Border blocks never qualify. */
    static List<int[]> hide(Section s) {
        List<int[]> out = new ArrayList<>();
        for (int x = 1; x <= 14; x++) {
            for (int y = 1; y <= 14; y++) {
                for (int z = 1; z <= 14; z++) {
                    if (!s.ore(x, y, z)) continue;
                    int pick = -1;
                    boolean enclosed = true;
                    for (int d = 0; d < 6 && enclosed; d++) {
                        int nx = x + DIRS[d][0], ny = y + DIRS[d][1], nz = z + DIRS[d][2];
                        if (!s.opaque(nx, ny, nz)) enclosed = false;
                        else if (pick < 0 && !s.ore(nx, ny, nz)) pick = d;
                    }
                    if (enclosed && pick >= 0) out.add(new int[] { x, y, z, pick });
                }
            }
        }
        return out;
    }

    /** One viewer/target pair: hidden once the target has been out nullToEmpty sight for delayMs and is at least minDist away; shown again at once. */
    static final class EntityVis {
        boolean hidden;
        long unseenSince;

        boolean update(boolean visible, double dist, double minDist, long now, long delayMs) {
            if (visible || dist < minDist) {
                unseenSince = 0;
                hidden = false;
            } else {
                if (unseenSince == 0) unseenSince = now;
                if (now - unseenSince >= delayMs) hidden = true;
            }
            return hidden;
        }
    }
}
