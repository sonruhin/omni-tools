package com.example.omni_tools;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Land claims: lookup, overlap and permission rules. Pure Java (JSON and commands live elsewhere). */
final class ClaimIndex {
    static final class Claim {
        String id;
        UUID owner;
        String ownerName = "";
        String world = "minecraft:overworld";
        Region box;
        final Set<UUID> trusted = new HashSet<>();
        boolean pvp;

        boolean canBuild(UUID p) { return owner.equals(p) || trusted.contains(p); }
    }

    final List<Claim> claims = new ArrayList<>();

    Claim at(String world, double x, double y, double z) {
        for (Claim c : claims) if (c.world.equals(world) && c.box.contains(x, y, z)) return c;
        return null;
    }

    Claim overlapping(String world, Region r, String ignoreId) {
        for (Claim c : claims) {
            if (c.world.equals(world) && !c.id.equals(ignoreId) && c.box.overlaps(r)) return c;
        }
        return null;
    }

    int countOf(UUID owner) {
        int n = 0;
        for (Claim c : claims) if (c.owner.equals(owner)) n++;
        return n;
    }
}
