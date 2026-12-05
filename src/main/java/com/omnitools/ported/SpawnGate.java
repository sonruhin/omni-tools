package com.omnitools.ported;

import net.minecraft.world.entity.Entity;
import net.minecraft.UNMAPPED_class_1308;
import net.minecraft.UNMAPPED_class_1588;
import net.minecraft.world.level.Level;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/** Public door for the spawn / farmland mixins (they live in another package; the rest of the mod is package-private). */
public final class SpawnGate {
    private SpawnGate() {}

    /** Counters for /omni admin mobspawn: how often each hook was reached ("reached": the mixin is applied) and how often it blocked. */
    static final AtomicLong[] CALLS = new AtomicLong[5];
    static final AtomicLong[] BLOCKS = new AtomicLong[5];
    static final String[] LAYERS = { "chunk spawn round", "spawn of a group in a chunk", "spawn position", "special spawners (phantom / patrol / cat)", "every new monster" };

    static {
        for (int i = 0; i < 5; i++) {
            CALLS[i] = new AtomicLong();
            BLOCKS[i] = new AtomicLong();
        }
    }

    private static boolean count(int layer, boolean blocked) {
        CALLS[layer].incrementAndGet();
        if (blocked) BLOCKS[layer].incrementAndGet();
        return blocked;
    }

    /** the spawn round of a chunk, a whole world / everywhere (layer 0) */
    public static boolean blocked(ServerLevel world) { return count(0, DimRules.mobSpawnBlocked(world)); }

    /** the spawn of one mob group in a chunk (layer 1) */
    public static boolean blockedGroup(ServerLevel world) { return count(1, DimRules.mobSpawnBlocked(world)); }

    /** one spawn attempt at this block: regions and players with "No mob spawning around me" are checked here (layer 2) */
    public static boolean blockedAt(ServerLevel world, int x, int y, int z) { return count(2, DimRules.mobSpawnBlockedAt(world, x, y, z)); }

    /** the spawners of phantoms, patrols and cats (layer 3) */
    public static boolean blockedSpecial(ServerLevel world) { return count(3, DimRules.mobSpawnBlocked(world)); }

    private static final String[] NATURAL_CALLERS = { "net.minecraft.UNMAPPED_class_1948", "net.minecraft.UNMAPPED_class_2910", "net.minecraft.UNMAPPED_class_3769", "net.minecraft.UNMAPPED_class_4274",
            "net.minecraft.UNMAPPED_class_1642", "net.minecraft.world.SpawnHelper", "net.minecraft.world.spawner." };

    /**
     * Layer 4, independent of the others: a NEW monster is about to be added to a world (ServerWorld.addEntity). It is refused when the place is closed
     * (whole world, region, mobspawn.blockAll or a player with "No mob spawning around me" near) and the call comes from a natural spawner:
     * the spawn round, phantoms, patrols, cats or zombie reinforcements. Spawn eggs, commands, spawner blocks, breeding and everything already
     * in the world are never touched. Only monsters (hostile mobs, phantoms, slimes ...) are refused here.
     */
    public static boolean blockFresh(ServerLevel world, Entity entity) {
        try {
            if (!(entity instanceof class_1308)) return false;
            if (!isMonster(entity)) return false;
            boolean closed = DimRules.mobSpawnBlockedAt(world, (int) Math.floor(entity.method_23317()), (int) Math.floor(entity.method_23318()), (int) Math.floor(entity.method_23321()))
                    || DimRules.mobSpawnBlocked(world);
            if (!closed) {
                CALLS[4].incrementAndGet();
                return false;
            }
            boolean natural = StackWalker.getInstance().walk(s -> s.limit(40).anyMatch(f -> {
                String n = f.getClassName();
                for (String c : NATURAL_CALLERS) if (n.startsWith(c)) return true;
                return false;
            }));
            return count(4, natural);
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean isMonster(Entity e) {
        if (e instanceof class_1588) return true; // HostileEntity: zombie, skeleton, creeper, enderman, spider, witch, pillager ...
        String t = String.valueOf(e.method_5864()); // the translation key, e.g. entity.minecraft.phantom
        return t.contains("phantom") || t.contains("slime") || t.contains("magma_cube") || t.contains("ghast") || t.contains("shulker") || t.contains("hoglin")
                || t.contains("drowned") || t.contains("zoglin") || t.contains("warden") || t.contains("bogged") || t.contains("breeze");
    }

    /**
     * true = the farmland block must NOT turn to dirt under this entity (trampling): the place is protected against building for him.
     * A player who may build there still tramples as in vanilla.
     */
    public static boolean protectFarmland(Level world, BlockPos pos, Entity entity) {
        try {
            UUID who = entity instanceof ServerPlayer p ? Mc.uuid(p) : null;
            return !DimProtect.allows(Mc.worldIdOf(world), pos.method_10263() + 0.5, pos.method_10264() + 0.5, pos.method_10260() + 0.5, "build", who);
        } catch (Throwable t) {
            return false;
        }
    }
}
