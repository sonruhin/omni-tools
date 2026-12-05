package com.example.omni_tools;

/** Axis-aligned box in block coordinates (inclusive). Pure Java. */
final class Region {
    final int minX, minY, minZ, maxX, maxY, maxZ;

    Region(int x1, int y1, int z1, int x2, int y2, int z2) {
        minX = Math.min(x1, x2); maxX = Math.max(x1, x2);
        minY = Math.min(y1, y2); maxY = Math.max(y1, y2);
        minZ = Math.min(z1, z2); maxZ = Math.max(z1, z2);
    }

    boolean contains(double x, double y, double z) {
        int bx = (int) Math.floor(x), by = (int) Math.floor(y), bz = (int) Math.floor(z);
        return bx >= minX && bx <= maxX && by >= minY && by <= maxY && bz >= minZ && bz <= maxZ;
    }

    boolean overlaps(Region o) {
        return minX <= o.maxX && maxX >= o.minX && minY <= o.maxY && maxY >= o.minY && minZ <= o.maxZ && maxZ >= o.minZ;
    }

    long volume() { return (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1); }

    long areaXZ() { return (long) (maxX - minX + 1) * (maxZ - minZ + 1); }

    @Override
    public String toString() { return minX + "," + minY + "," + minZ + " .. " + maxX + "," + maxY + "," + maxZ; }
}
