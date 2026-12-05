package com.omnitools.world;

import com.omnitools.core.Cfg;
import com.omnitools.core.Log;
import com.omnitools.core.Msg;
import com.omnitools.core.Sched;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gamerules.GameRule;
import net.minecraft.world.level.gamerules.GameRules;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Per-dimension rule engine, nether-roof guard, void routing and scheduled soft world resets. */
public final class Worlds {
    private static final Map<String, Long> RESET_NEXT = new HashMap<>();
    private static final Map<UUID, ResourceKey<Level>> LAST_DIM = new HashMap<>();

    private Worlds() {}

    public static void init(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) applyRules(level);
        DimInventory.init();
        Sched.mainEvery(Worlds::tickAll, 20, "worlds");
        Log.info("World module armed for " + count(server) + " dimensions");
    }

    private static int count(MinecraftServer server) {
        int n = 0;
        for (ServerLevel ignored : server.getAllLevels()) n++;
        return n;
    }

    public static void applyRules(ServerLevel level) {
        String key = level.dimension().identifier().toString();
        Cfg.DimRules r = Cfg.get().worlds.rules.get(key);
        var rules = level.getGameRules();
        var server = level.getServer();
        if (r == null) return;
        set(rules, GameRules.FALL_DAMAGE, r.fallDamage, server);
        set(rules, GameRules.FIRE_DAMAGE, r.fireDamage, server);
        set(rules, GameRules.DROWNING_DAMAGE, r.drowning, server);
        set(rules, GameRules.MOB_GRIEFING, r.mobGriefing, server);
        set(rules, GameRules.KEEP_INVENTORY, r.keepInventory, server);
        set(rules, GameRules.NATURAL_HEALTH_REGENERATION, r.naturalRegen, server);
        if (r.cropGrowthMultiplier != null || r.maxBuildY != null) {
            Log.info("Rules for " + key + " applied (crop x" + r.cropGrowthMultiplier + ", buildY<=" + r.maxBuildY + ")");
        }
    }

    private static <T> void set(GameRules rules, GameRule<T> rule, Boolean value, MinecraftServer server) {
        if (value == null) return;
        try {
            @SuppressWarnings("unchecked")
            GameRule<T> cast = (GameRule<T>) rule;
            T typed = (T) value;
            rules.set(cast, typed, server);
        } catch (Throwable ignored) {
        }
    }

    public static boolean pvpAllowed(Level level) {
        Cfg.DimRules r = Cfg.get().worlds.rules.get(level.dimension().identifier().toString());
        if (r != null && r.pvp != null) return r.pvp;
        return Cfg.get().combat.pvp;
    }

    public static boolean rule(String dim, String rule) {
        Cfg.DimRules r = Cfg.get().worlds.rules.get(dim);
        if (r == null) return true;
        return switch (rule) {
            case "elytra" -> r.elytra == null || r.elytra;
            case "enderPearl" -> r.enderPearl == null || r.enderPearl;
            case "chorusFruit" -> r.chorusFruit == null || r.chorusFruit;
            case "riptide" -> r.riptide == null || r.riptide;
            case "windCharge" -> r.windCharge == null || r.windCharge;
            case "portalCreation" -> r.portalCreation == null || r.portalCreation;
            case "itemDrop" -> r.itemDrop == null || r.itemDrop;
            case "itemPickup" -> r.itemPickup == null || r.itemPickup;
            case "hunger" -> r.hunger == null || r.hunger;
            default -> true;
        };
    }

    private static void tickAll() {
        MinecraftServer server = com.omnitools.OmniTools.server();
        if (server == null) return;
        long now = System.currentTimeMillis();

        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            ResourceKey<Level> dim = p.level().dimension();
            ResourceKey<Level> last = LAST_DIM.put(p.getUUID(), dim);
            if (last != null && !last.equals(dim)) DimInventory.switchDimension(p, last, dim);

            if (Cfg.get().worlds.protectNetherRoof && dim.equals(Level.NETHER) && p.getY() > Cfg.get().worlds.netherRoofY) {
                p.teleportTo(p.getX(), Cfg.get().worlds.netherRoofY - 2, p.getZ());
                p.sendSystemMessage(Msg.c("&cThe nether roof is off limits."));
            }
            if (Cfg.get().worlds.voidTeleportToSpawn && p.getY() < p.level().getMinY() - 8) {
                var lobby = Cfg.get().lobby;
                ServerLevel target = p.level().getServer().overworld();
                p.teleportTo(target, lobby.spawnX, lobby.spawnY, lobby.spawnZ, java.util.Set.of(), lobby.spawnYaw, 0f, false);
                p.sendSystemMessage(Msg.c("&bThe void spat you back to spawn."));
            }
        }

        for (Cfg.ResetJob job : Cfg.get().worlds.resets) {
            if (!job.enabled || job.everyMinutes <= 0) continue;
            long next = RESET_NEXT.computeIfAbsent(job.id, k -> now + job.everyMinutes * 60_000L);
            if (now >= next) {
                RESET_NEXT.put(job.id, now + job.everyMinutes * 60_000L);
                WorldReset.start(job);
            }
        }
    }

    public static void onStop() {
        DimInventory.saveNow();
    }

    public static ResourceKey<Level> key(String id) {
        return ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,
                net.minecraft.resources.Identifier.parse(id));
    }

    public static ServerLevel level(MinecraftServer server, String id) {
        try {
            return server.getLevel(key(id));
        } catch (Exception e) {
            return null;
        }
    }

    public static BlockPos spawn(ServerLevel level) {
        return level.getRespawnData().pos();
    }
}
