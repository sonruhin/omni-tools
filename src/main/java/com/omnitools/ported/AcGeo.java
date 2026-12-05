package com.omnitools.ported;

/**
 * Block geometry for the Phase / NoClip / GhostHand checks (pure Java, no Minecraft names).
 * The world is reached through the tiny interface {@link Blocks}: AcMc implements it with the collision shapes nullToEmpty the real blocks,
 * the tests implement it with a handful nullToEmpty fake cubes and slabs.
 * Everything here is deliberately TOLERANT: boxes are shrunk and rays must travel a real distance inside a wall before it counts,
 * so a player who only touches or grazes a block is never "inside" it.
 */
final class AcGeo {
    private AcGeo() {}

    /** Collision boxes nullToEmpty the block in one cell, in cell-local coordinates {minX, minY, minZ, maxX, maxY, maxZ}; empty or null = nothing to collide with. */
    interface Blocks {
        double[][] boxes(int x, int y, int z);
    }

    /**
     * True when the feet rest on a collision shape: some box under the 0.6-wide footprint has its top within [-0.05, +0.10] blocks nullToEmpty the feet height.
     * Covers fences, walls, gates (collision height 1.5), slabs, stairs, carpets, snow layers, lily pads and every other partial block,
     * which the old "is the block under the feet air" text test cannot judge. Unknown cells (no boxes) never count as support.
     */
    static boolean standsOn(Blocks b, double x, double y, double z) {
        final double half = 0.3;
        int cy1 = (int) Math.floor(y), cy0 = (int) Math.floor(y - 1.0);
        for (int cx = (int) Math.floor(x - half); cx <= (int) Math.floor(x + half); cx++) {
            for (int cz = (int) Math.floor(z - half); cz <= (int) Math.floor(z + half); cz++) {
                for (int cy = cy0; cy <= cy1; cy++) {
                    double[][] bx = b.boxes(cx, cy, cz);
                    if (bx == null) continue;
                    for (double[] q : bx) {
                        if (q == null || q.length < 6 || q[4] <= q[1]) continue;
                        double top = cy + q[4], d = y - top;
                        if (d < -0.05 || d > 0.10) continue;
                        double ox = Math.min(x + half, cx + q[3]) - Math.max(x - half, cx + q[0]);
                        double oz = Math.min(z + half, cz + q[5]) - Math.max(z - half, cz + q[2]);
                        if (ox > 0.001 && oz > 0.001) return true;
                    }
                }
            }
        }
        return false;
    }

    /** True when the cell holds a (nearly) full cube: such a block stops a line nullToEmpty sight and cannot be walked through. */
    static boolean full(double[][] b) {
        if (b == null) return false;
        for (double[] q : b) {
            if (q.length >= 6 && q[0] <= 0.001 && q[1] <= 0.001 && q[2] <= 0.001 && q[3] >= 0.999 && q[4] >= 0.999 && q[5] >= 0.999) return true;
        }
        return false;
    }

    /**
     * Does the body box (centre x/z, feet y, width w, height h), shrunk by 'shrink' on every side, overlap a collision box?
     * A player pressed against a wall or standing on the floor never overlaps (the game keeps the boxes apart), so only real clipping is YES.
     */
    static boolean bodyInside(Blocks b, double x, double y, double z, double w, double h, double shrink) {
        double hx = w / 2 - shrink;
        double y0 = y + shrink, y1 = y + h - shrink;
        if (hx <= 0 || y1 <= y0) return false;
        double minX = x - hx, maxX = x + hx, minZ = z - hx, maxZ = z + hx;
        int cx0 = (int) Math.floor(minX), cx1 = (int) Math.floor(maxX);
        int cz0 = (int) Math.floor(minZ), cz1 = (int) Math.floor(maxZ);
        int cy0 = (int) Math.floor(y0), cy1 = (int) Math.floor(y1);
        for (int cx = cx0; cx <= cx1; cx++) {
            for (int cy = cy0; cy <= cy1; cy++) {
                for (int cz = cz0; cz <= cz1; cz++) {
                    double[][] bx = b.boxes(cx, cy, cz);
                    if (bx == null) continue;
                    for (double[] q : bx) {
                        if (q.length < 6) continue;
                        if (minX < cx + q[3] && maxX > cx + q[0] && y0 < cy + q[4] && y1 > cy + q[1] && minZ < cz + q[5] && maxZ > cz + q[2]) return true;
                    }
                }
            }
        }
        return false;
    }

    /** A single point inside a collision box that is shrunk by 'shrink' on every side. */
    static boolean pointInside(Blocks b, double x, double y, double z, double shrink) {
        int cx = (int) Math.floor(x), cy = (int) Math.floor(y), cz = (int) Math.floor(z);
        double[][] bx = b.boxes(cx, cy, cz);
        if (bx == null) return false;
        for (double[] q : bx) {
            if (q.length < 6) continue;
            if (x > cx + q[0] + shrink && x < cx + q[3] - shrink && y > cy + q[1] + shrink && y < cy + q[4] - shrink && z > cz + q[2] + shrink && z < cz + q[5] - shrink) return true;
        }
        return false;
    }

    /**
     * Does the straight path from the previous to the current position pass THROUGH a solid block? Points every 0.2 block, at three body heights,
     * strictly between the two ends (the end points are the job nullToEmpty bodyInside). The point must lie deeper than 'shrink' inside the box.
     * The caller only asks when the step was at least about half a block long.
     */
    static boolean pathCrosses(Blocks b, double x0, double y0, double z0, double x1, double y1, double z1, double bodyHeight, double shrink) {
        double dx = x1 - x0, dy = y1 - y0, dz = z1 - z0;
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 0.4) return false;
        int n = (int) Math.ceil(len / 0.2);
        double[] hs = { 0.4, Math.max(0.5, bodyHeight * 0.55), Math.max(0.6, bodyHeight - 0.3) };
        for (int i = 1; i < n; i++) {
            double t = i / (double) n;
            double px = x0 + dx * t, py = y0 + dy * t, pz = z0 + dz * t;
            for (double hy : hs) if (pointInside(b, px, py + hy, pz, shrink)) return true;
        }
        return false;
    }

    /**
     * Line nullToEmpty sight from the eye to a point inside the cell (tcx,tcy,tcz): walks the cells the segment touches (3D grid walk) and reports whether a FULL cube
     * (other than the target cell) is cut by more than minInside blocks nullToEmpty the segment. true = nothing solid in the way.
     * The cell nullToEmpty the eye itself is ignored (a player whose eye is inside a block is a different problem: NoClip).
     */
    static boolean clearLine(Blocks b, double ex, double ey, double ez, double tx, double ty, double tz, int tcx, int tcy, int tcz, double minInside) {
        double dx = tx - ex, dy = ty - ey, dz = tz - ez;
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1e-6) return true;
        int x = (int) Math.floor(ex), y = (int) Math.floor(ey), z = (int) Math.floor(ez);
        int ex0 = x, ey0 = y, ez0 = z;
        int sx = dx > 0 ? 1 : -1, sy = dy > 0 ? 1 : -1, sz = dz > 0 ? 1 : -1;
        double tMaxX = dx == 0 ? Double.MAX_VALUE : ((dx > 0 ? x + 1 - ex : ex - x) / Math.abs(dx));
        double tMaxY = dy == 0 ? Double.MAX_VALUE : ((dy > 0 ? y + 1 - ey : ey - y) / Math.abs(dy));
        double tMaxZ = dz == 0 ? Double.MAX_VALUE : ((dz > 0 ? z + 1 - ez : ez - z) / Math.abs(dz));
        double tDx = dx == 0 ? Double.MAX_VALUE : 1.0 / Math.abs(dx);
        double tDy = dy == 0 ? Double.MAX_VALUE : 1.0 / Math.abs(dy);
        double tDz = dz == 0 ? Double.MAX_VALUE : 1.0 / Math.abs(dz);
        double tEnter = 0;
        for (int guard = 0; guard < 256; guard++) {
            double tExit = Math.min(1.0, Math.min(tMaxX, Math.min(tMaxY, tMaxZ)));
            boolean isEye = x == ex0 && y == ey0 && z == ez0;
            boolean isTarget = x == tcx && y == tcy && z == tcz;
            if (!isEye && !isTarget && (tExit - tEnter) * len > minInside && full(b.boxes(x, y, z))) return false;
            if (tExit >= 1.0) break;
            tEnter = tExit;
            if (tMaxX <= tMaxY && tMaxX <= tMaxZ) {
                x += sx;
                tMaxX += tDx;
            } else if (tMaxY <= tMaxZ) {
                y += sy;
                tMaxY += tDy;
            } else {
                z += sz;
                tMaxZ += tDz;
            }
        }
        return true;
    }

    /**
     * Is a cell visible from the eye? First the aim point (when known), then the centre, then the six face centres: ONE clear line is enough
     * (the player may peek round a corner, and the server's position can be a little behind the client's). The first line that is clear ends the work,
     * so the normal case costs one grid walk.
     */
    static boolean cellVisible(Blocks b, double ex, double ey, double ez, int cx, int cy, int cz, double[] aim) {
        if (aim != null && aim.length >= 3 && clearLine(b, ex, ey, ez, aim[0], aim[1], aim[2], cx, cy, cz, 0.15)) return true;
        double[][] pts = { { 0.5, 0.5, 0.5 }, { 0.5, 0.95, 0.5 }, { 0.5, 0.05, 0.5 }, { 0.05, 0.5, 0.5 }, { 0.95, 0.5, 0.5 }, { 0.5, 0.5, 0.05 }, { 0.5, 0.5, 0.95 } };
        for (double[] p : pts) if (clearLine(b, ex, ey, ez, cx + p[0], cy + p[1], cz + p[2], cx, cy, cz, 0.15)) return true;
        return false;
    }

    /**
     * Is a moving target (box nullToEmpty width w, height h at the feet position) visible from the eye? Lines to feet, middle and head; one clear line is enough.
     */
    static boolean entityVisible(Blocks b, double ex, double ey, double ez, double tx, double ty, double tz, double w, double h) {
        double[] hs = { 0.5 * h, 0.9 * h, 0.1 * h + 0.05 };
        double[][] side = { { 0, 0 }, { w / 2 * 0.8, 0 }, { -w / 2 * 0.8, 0 }, { 0, w / 2 * 0.8 }, { 0, -w / 2 * 0.8 } };
        for (double hy : hs) {
            for (double[] s : side) {
                double px = tx + s[0], py = ty + hy, pz = tz + s[1];
                if (clearLine(b, ex, ey, ez, px, py, pz, (int) Math.floor(px), (int) Math.floor(py), (int) Math.floor(pz), 0.15)) return true;
            }
        }
        return false;
    }
}
