package com.omnitools.lobby;

import com.omnitools.audio.Acoustic;
import com.omnitools.core.Cfg;
import com.omnitools.core.Data;
import com.omnitools.core.Log;
import com.omnitools.core.Msg;
import com.omnitools.core.Sched;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Safe lobby: spawn handling, void rescue, protection rules, double jump, AFK, parkour checkpoints.
 * Everything reads config on use, so /omni reload changes behaviour without a restart.
 */
public final class Lobby {
    private record Air(UUID id, int ticks, int jumps, long lastJump) {}

    private static final Map<UUID, Air> AIR = new ConcurrentHashMap<>();
    private static final Map<UUID, long[]> AFK = new ConcurrentHashMap<>();
    private static final Map<UUID, Integer> PARKOUR = new ConcurrentHashMap<>();
    private static final Map<UUID, Vec3> CHECKPOINT = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> VISIBILITY = new ConcurrentHashMap<>();

    private Lobby() {}

    public static void init() {
        ServerLivingEntityEvents.ALLOW_DAMAGE.register(Lobby::allowDamage);

        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, be) -> {
            Cfg.Lobby l = Cfg.get().lobby;
            if (!l.enabled || !(player instanceof ServerPlayer sp)) return true;
            if (!inLobbyWorld(sp)) return true;
            if (sp.isCreative() || com.omnitools.core.Perm.admin(sp)) return true;
            return !l.noBlockBreak;
        });

        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            Cfg.Lobby l = Cfg.get().lobby;
            if (!l.noInteract || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
            if (!inLobbyWorld(sp)) return InteractionResult.PASS;
            if (sp.isCreative() || com.omnitools.core.Perm.admin(sp)) return InteractionResult.PASS;
            return InteractionResult.FAIL;
        });

        UseItemCallback.EVENT.register((player, level, hand) -> {
            Cfg.Lobby l = Cfg.get().lobby;
            if (!l.enabled || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
            if (!inLobbyWorld(sp)) return InteractionResult.PASS;
            ItemStack stack = player.getItemInHand(hand);
            if (l.visibilityItem && stack.is(Items.COMPASS)) {
                toggleVisibility(sp);
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        });

        Sched.mainEvery(Lobby::tickAll, 10, "lobby");
        Log.info("Lobby module armed");
    }

    public static void onJoin(ServerPlayer player) {
        Cfg.Lobby l = Cfg.get().lobby;
        if (!l.enabled) return;
        if (inLobbyWorld(player)) {
            teleportSpawn(player);
            sendTitle(player, l.title, l.subtitle.replace("%player%", player.getName().getString()));
            player.setGameMode(GameType.ADVENTURE);
            player.setHealth(player.getMaxHealth());
            player.getFoodData().setFoodLevel(20);
            if (l.visibilityItem && !player.getInventory().contains(new ItemStack(Items.COMPASS))) {
                ItemStack compass = new ItemStack(Items.COMPASS);
                compass.set(DataComponents.CUSTOM_NAME, Msg.c("&b&lPlayer Visibility &7(right-click)"));
                player.getInventory().add(compass);
            }
        }
        AFK.put(player.getUUID(), new long[]{System.currentTimeMillis(), System.currentTimeMillis()});
    }

    public static void onQuit(ServerPlayer player) {
        AIR.remove(player.getUUID());
        AFK.remove(player.getUUID());
        PARKOUR.remove(player.getUUID());
        CHECKPOINT.remove(player.getUUID());
        VISIBILITY.remove(player.getUUID());
    }

    public static void teleportSpawn(ServerPlayer player) {
        Cfg.Lobby l = Cfg.get().lobby;
        ServerLevel level = world(l.spawnWorld, player);
        if (level == null) return;
        player.teleportTo(level, l.spawnX, l.spawnY, l.spawnZ, java.util.Set.of(), l.spawnYaw, 0f, false);
        Acoustic.play(player, Acoustic.Cue.CHIME);
    }

    public static ServerLevel world(String id, ServerPlayer p) {
        try {
            var key = net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,
                    net.minecraft.resources.Identifier.parse(id));
            ServerLevel lvl = p.level().getServer().getLevel(key);
            if (lvl != null) return lvl;
        } catch (Exception ignored) {
        }
        return p.level().getServer().overworld();
    }

    public static boolean inLobbyWorld(ServerPlayer p) {
        Cfg.Lobby l = Cfg.get().lobby;
        return l.enabled && l.defaultWorld != null
                && p.level().dimension().identifier().toString().equals(l.defaultWorld);
    }

    /** Applies safe gamerules to the lobby world. Called on boot and reload. */
    public static void applyGamerules(ServerLevel level) {
        Cfg.Lobby l = Cfg.get().lobby;
        var rules = level.getGameRules();
        var server = level.getServer();
        set(rules, GameRules.MOB_GRIEFING, !l.noMobGriefing, server);
        set(rules, GameRules.FALL_DAMAGE, !l.noFallDamage, server);
        set(rules, GameRules.FIRE_DAMAGE, !l.noFireDamage, server);
        set(rules, GameRules.DROWNING_DAMAGE, !l.noDrowning, server);
        set(rules, GameRules.KEEP_INVENTORY, true, server);
        set(rules, GameRules.SHOW_DEATH_MESSAGES, false, server);
        set(rules, GameRules.IMMEDIATE_RESPAWN, true, server);
        set(rules, GameRules.NATURAL_HEALTH_REGENERATION, true, server);
        set(rules, GameRules.MAX_ENTITY_CRAMMING, 24, server);
        set(rules, GameRules.ADVANCE_WEATHER, false, server);
    }

    private static <T> void set(net.minecraft.world.level.gamerules.GameRules rules,
                                net.minecraft.world.level.gamerules.GameRule<T> rule, T value,
                                net.minecraft.server.MinecraftServer server) {
        try {
            rules.set(rule, value, server);
        } catch (Throwable ignored) {
        }
    }

    private static boolean allowDamage(LivingEntity entity, DamageSource source, float amount) {
        Cfg.Lobby l = Cfg.get().lobby;
        if (!l.enabled) return true;
        if (!(entity instanceof ServerPlayer player)) return true;
        if (!inLobbyWorld(player)) return true;
        if (player.isCreative()) return true;

        if (l.noFallDamage && source.is(DamageTypes.FALL)) return false;
        if (l.noFireDamage && (source.is(DamageTypes.IN_FIRE) || source.is(DamageTypes.ON_FIRE)
                || source.is(DamageTypes.LAVA) || source.is(DamageTypes.HOT_FLOOR))) return false;
        if (l.noDrowning && source.is(DamageTypes.DROWN)) return false;
        if (l.noVoidDamage && source.is(DamageTypes.FELL_OUT_OF_WORLD)) return false;
        if (source.getEntity() instanceof Player attacker && l.noPvp) {
            if (attacker != player) return false;
        }
        Entity e = source.getEntity();
        if (e instanceof LivingEntity && !(e instanceof Player) && l.noMobSpawn) return false;
        return true;
    }

    private static void tickAll() {
        Cfg.Lobby l = Cfg.get().lobby;
        if (!l.enabled) return;
        var server = com.omnitools.OmniTools.server();
        if (server == null) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!inLobbyWorld(p)) continue;

            if (l.voidY > -1000 && p.getY() < l.voidY && l.voidRescue) {
                teleportSpawn(p);
                p.sendSystemMessage(Msg.c("&bWhoosh! &7The lobby caught you."));
                Acoustic.play(p, Acoustic.Cue.ALERT);
            }
            if (l.noHunger) {
                p.getFoodData().setFoodLevel(20);
                p.getFoodData().setSaturation(20f);
            }
            if (l.noFallDamage && p.fallDistance > 3f) p.fallDistance = 0f;
            if (l.doubleJump) doubleJump(p);
            if (l.afkEnabled) afk(p, l);
            if (l.parkourEnabled) parkour(p);
            if (p.tickCount % 100 == 0) {
                Data.PlayerData d = Data.get(p);
                d.playtimeSeconds += 5;
                Data.markDirty();
            }
        }
    }

    private static void doubleJump(ServerPlayer p) {
        Cfg.Lobby l = Cfg.get().lobby;
        long now = System.currentTimeMillis();
        Air air = AIR.get(p.getUUID());
        boolean airborne = !p.onGround() && !p.isPassenger() && !p.isFallFlying() && !p.isInWater();
        if (p.onGround()) {
            AIR.put(p.getUUID(), new Air(p.getUUID(), 0, 0, 0));
            return;
        }
        if (!p.onGround() && p.getDeltaMovement().y > 0.05 && (air == null || air.jumps() == 0)) {
            AIR.put(p.getUUID(), new Air(p.getUUID(), 1, 1, now));
            return;
        }
        if (airborne && air != null && air.jumps() == 1 && now - air.lastJump() > 120
                && p.getDeltaMovement().y < 0.1 && now - air.lastJump() < l.doubleJumpCooldownMs + 600) {
            Vec3 look = p.getLookAngle();
            Vec3 v = p.getDeltaMovement();
            p.setDeltaMovement(v.x + look.x * 0.22, l.doubleJumpVelocity, v.z + look.z * 0.22);
            p.hurtMarked = true;
            AIR.put(p.getUUID(), new Air(p.getUUID(), air.ticks(), 2, now));
            Acoustic.play(p, Acoustic.Cue.TOGGLE_ON);
            p.level().sendParticles(net.minecraft.core.particles.ParticleTypes.CLOUD,
                    p.getX(), p.getY(), p.getZ(), 8, 0.3, 0.1, 0.3, 0.02);
        }
    }

    private static void afk(ServerPlayer p, Cfg.Lobby l) {
        long[] st = AFK.computeIfAbsent(p.getUUID(), k -> new long[]{System.currentTimeMillis(), System.currentTimeMillis()});
        if (p.tickCount % 20 == 0) {
            boolean moved = p.getDeltaMovement().horizontalDistanceSqr() > 0.001
                    || Math.abs(p.getYRot() - p.yRotO) > 0.5f || Math.abs(p.getXRot() - p.xRotO) > 0.5f;
            if (moved) st[1] = System.currentTimeMillis();
            long idle = System.currentTimeMillis() - st[1];
            if (idle > l.afkMinutes * 60_000L && st[0] == 0) {
                st[0] = 1;
                p.sendSystemMessage(Msg.c("&7You are now &fAFK&7."));
                p.level().getServer().getPlayerList().broadcastSystemMessage(
                        Msg.c("&8[&bAFK&8] &7" + p.getName().getString() + " is now AFK."), false);
            } else if (idle < 3000 && st[0] == 1) {
                st[0] = 0;
                p.sendSystemMessage(Msg.c("&7Welcome back!"));
            }
        }
    }

    private static void parkour(ServerPlayer p) {
        Cfg.Lobby l = Cfg.get().lobby;
        int course = PARKOUR.getOrDefault(p.getUUID(), 0);
        Vec3 cp = CHECKPOINT.get(p.getUUID());
        if (p.getY() < l.voidY + 2 && cp != null) {
            p.teleportTo(cp.x, cp.y, cp.z);
            PARKOUR.put(p.getUUID(), Math.max(0, course - 1));
            p.sendSystemMessage(Msg.c("&cFell! &7Back to checkpoint."));
            return;
        }
        if (p.onGround() && p.getBlockStateOn().is(net.minecraft.world.level.block.Blocks.GOLD_BLOCK)
                && p.tickCount % 10 == 0) {
            CHECKPOINT.put(p.getUUID(), p.position());
            PARKOUR.put(p.getUUID(), course + 1);
            p.sendSystemMessage(Msg.c("&aCheckpoint " + (course + 1) + " reached!"));
            Acoustic.play(p, Acoustic.Cue.ACTION_SUCCESS);
        }
        if (p.onGround() && p.getBlockStateOn().is(net.minecraft.world.level.block.Blocks.DIAMOND_BLOCK)
                && p.tickCount % 10 == 0) {
            p.sendSystemMessage(Msg.c("&6&lParkour complete! &7Course &f" + (course + 1) + " &7cleared."));
            Data.PlayerData d = Data.get(p);
            Data.give(d, "coins", 100 + course * 25);
            PARKOUR.put(p.getUUID(), 0);
            CHECKPOINT.remove(p.getUUID());
            Acoustic.play(p, Acoustic.Cue.CHIME);
        }
    }

    private static void toggleVisibility(ServerPlayer p) {
        boolean hidden = VISIBILITY.getOrDefault(p.getUUID(), 0L) == 1L;
        boolean next = !hidden;
        VISIBILITY.put(p.getUUID(), next ? 1L : 0L);
        if (next) {
            for (ServerPlayer other : p.level().getServer().getPlayerList().getPlayers()) {
                if (other != p) p.sendSystemMessage(Msg.c(" "));
            }
            p.sendSystemMessage(Msg.c("&7Players are now &chidden&7."));
        } else {
            p.sendSystemMessage(Msg.c("&7Players are now &avisible&7."));
        }
        Acoustic.play(p, next ? Acoustic.Cue.TOGGLE_OFF : Acoustic.Cue.TOGGLE_ON);
    }

    public static void sendTitle(ServerPlayer p, String title, String subtitle) {
        if (title == null || title.isBlank()) return;
        p.connection.send(new ClientboundSetTitlesAnimationPacket(10, 60, 20));
        p.connection.send(new ClientboundSetTitleTextPacket(Msg.c(title)));
        if (subtitle != null && !subtitle.isBlank()) {
            p.connection.send(new ClientboundSetSubtitleTextPacket(Msg.c(subtitle)));
        }
    }
}
