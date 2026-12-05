package com.omnitools.anticheat;

import com.omnitools.core.Cfg;
import com.omnitools.core.Log;
import com.omnitools.core.Sched;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Server-side movement and combat checks with violation decay. Deliberately conservative:
 * creative, spectator, vehicles, elytra, water, ladders and lag spikes are exempt.
 */
public final class AntiCheat {
    private static final class State {
        Vec3 last = Vec3.ZERO;
        boolean lastGround;
        int flyTicks;
        int speedTicks;
        int jesusTicks;
        int stepTicks;
        int blinkTicks;
        int breakCount;
        int oreCount;
        int blockCount;
        int vl;
        long lastAttack;
        int attacks;
        long lastDecay = System.currentTimeMillis();
        long joined = System.currentTimeMillis();
    }

    private static final Map<UUID, State> STATES = new HashMap<>();

    private AntiCheat() {}

    public static void init() {
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (!(player instanceof ServerPlayer p) || !Cfg.get().anticheat.enabled) return InteractionResult.PASS;
            State st = state(p);
            long now = System.currentTimeMillis();
            if (now - st.lastAttack < 1000) st.attacks++;
            else st.attacks = 1;
            st.lastAttack = now;
            Cfg.AntiCheat ac = Cfg.get().anticheat;
            double reach = p.distanceTo(entity);
            if (ac.reach && reach > ac.reachMax + 0.6) {
                flag(p, "reach", ac.reachMax, reach + " blocks");
            }
            if (ac.autoClicker && st.attacks > 22) {
                flag(p, "auto-clicker", 22, st.attacks + " cps");
            }
            if (ac.killAura) {
                Vec3 dir = p.getViewVector(1f);
                Vec3 to = entity.position().subtract(p.getEyePosition()).normalize();
                double dot = dir.dot(to);
                if (dot < 0.55 && reach < 4.5) {
                    flag(p, "kill-aura", 0.55, String.format(java.util.Locale.ROOT, "%.2f", dot));
                }
            }
            if (ac.velocity && st.attacks > 12) {
                flag(p, "velocity", 12, st.attacks + " hits/s");
            }
            return InteractionResult.PASS;
        });
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, be) -> {
            if (!(player instanceof ServerPlayer p) || !Cfg.get().anticheat.enabled) return true;
            State st = state(p);
            st.breakCount++;
            st.blockCount++;
            String id = state.getBlock().getDescriptionId();
            if (id.contains("ore")) st.oreCount++;
            if (Cfg.get().anticheat.nuker && st.breakCount > 18) {
                flag(p, "nuker", 18, st.breakCount + " blocks/s");
            }
            if (Cfg.get().anticheat.antiXray && st.blockCount >= 120) {
                double ratio = (double) st.oreCount / st.blockCount;
                if (ratio > 0.55) flag(p, "anti-xray", 0.55, String.format(java.util.Locale.ROOT, "%.2f", ratio));
                st.blockCount = 0;
                st.oreCount = 0;
            }
            return true;
        });
        Sched.mainEvery(AntiCheat::tickMovement, 5, "anticheat-move");
        Sched.mainEvery(AntiCheat::decay, 200, "anticheat-decay");
        Log.info("Anti-cheat armed (preset " + Cfg.get().anticheat.preset + ")");
    }

    private static State state(ServerPlayer p) {
        return STATES.computeIfAbsent(p.getUUID(), k -> new State());
    }

    private static void tickMovement() {
        if (!Cfg.get().anticheat.enabled) return;
        MinecraftServer server = com.omnitools.OmniTools.server();
        if (server == null) return;
        Cfg.AntiCheat ac = Cfg.get().anticheat;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            State st = state(p);
            if (System.currentTimeMillis() - st.joined < 5000) continue;
            if (p.isCreative() || p.isSpectator() || p.isDeadOrDying() || p.isPassenger()) continue;
            Vec3 pos = p.position();
            Vec3 delta = pos.subtract(st.last);
            double dist = delta.horizontalDistance();
            if (st.last == Vec3.ZERO) {
                st.last = pos;
                st.lastGround = p.onGround();
                continue;
            }
            if (dist > 30) {
                st.last = pos;
                continue;
            }
            boolean exempt = p.isFallFlying() || p.isInWater() || p.onClimbable()
                    || p.getAbilities().flying || p.isSleeping()
                    || p.hasEffect(MobEffects.LEVITATION) || p.hasEffect(MobEffects.SLOW_FALLING);
            if (!exempt) {
                if (ac.fly && !p.onGround() && delta.y > -0.01 && delta.y < 0.12) {
                    st.flyTicks++;
                    if (st.flyTicks > ac.flyMaxTicks) {
                        flag(p, "fly", ac.flyMaxTicks, st.flyTicks + " airborne ticks");
                        st.flyTicks = 0;
                    }
                } else {
                    st.flyTicks = Math.max(0, st.flyTicks - 1);
                }
                if (ac.speed && p.onGround() && delta.horizontalDistanceSqr() > ac.speedMax * ac.speedMax) {
                    st.speedTicks++;
                    if (st.speedTicks > 4) {
                        flag(p, "speed", ac.speedMax, String.format(java.util.Locale.ROOT, "%.3f", dist * 20));
                        st.speedTicks = 0;
                    }
                } else {
                    st.speedTicks = Math.max(0, st.speedTicks - 1);
                }
                if (ac.jesus && p.onGround() && !p.isInWater()) {
                    BlockPos below = p.blockPosition().below();
                    var bs = p.level().getBlockState(below);
                    if ((bs.is(Blocks.WATER) || bs.is(Blocks.LAVA)) && dist > 0.05) {
                        st.jesusTicks++;
                        if (st.jesusTicks > 5) {
                            flag(p, "jesus", 5, "walking on liquid");
                            st.jesusTicks = 0;
                        }
                    } else {
                        st.jesusTicks = 0;
                    }
                }
                if (ac.step && p.onGround() && delta.y > 1.05) {
                    st.stepTicks++;
                    if (st.stepTicks > 1) {
                        flag(p, "step", 1.05, String.format(java.util.Locale.ROOT, "%.2f", delta.y));
                        st.stepTicks = 0;
                    }
                }
                if (ac.blink && dist > 8.0) {
                    st.blinkTicks++;
                    if (st.blinkTicks > 2) {
                        flag(p, "blink", 8, String.format(java.util.Locale.ROOT, "%.1f", dist));
                        st.blinkTicks = 0;
                    }
                }
                if (ac.noSlow && p.isUsingItem() && p.isSprinting()) {
                    flag(p, "no-slow", 1, "using item while sprinting");
                }
            }
            st.last = pos;
            st.lastGround = p.onGround();
        }
    }

    private static void decay() {
        long now = System.currentTimeMillis();
        for (State st : STATES.values()) {
            if (now - st.lastDecay > 6000) {
                st.lastDecay = now;
                st.breakCount = 0;
                st.attacks = 0;
            }
        }
    }

    private static void flag(ServerPlayer p, String check, double threshold, String detail) {
        State st = state(p);
        st.vl++;
        Log.debug("AC " + p.getName().getString() + " " + check + " (" + detail + ") VL=" + st.vl);
        if (st.vl % 2 == 0) Punish.apply(p, check, st.vl);
    }

    public static int vl(ServerPlayer p) {
        State st = STATES.get(p.getUUID());
        return st == null ? 0 : st.vl;
    }

    public static void applyPreset(Cfg.AntiCheat ac) {
        switch (ac.preset) {
            case "lenient" -> {
                ac.fly = true;
                ac.speed = true;
                ac.reach = true;
                ac.killAura = true;
                ac.autoClicker = true;
                ac.nuker = false;
                ac.antiXray = false;
                ac.jesus = false;
                ac.step = false;
                ac.blink = false;
            }
            case "strict" -> {
                ac.fly = true;
                ac.speed = true;
                ac.bhop = true;
                ac.noSlow = true;
                ac.jesus = true;
                ac.step = true;
                ac.blink = true;
                ac.timer = true;
                ac.reach = true;
                ac.killAura = true;
                ac.aimAssist = true;
                ac.autoClicker = true;
                ac.velocity = true;
                ac.nuker = true;
                ac.badPackets = true;
                ac.inventory = true;
                ac.antiXray = true;
            }
            default -> {
                ac.fly = true;
                ac.speed = true;
                ac.bhop = true;
                ac.noSlow = true;
                ac.jesus = true;
                ac.step = true;
                ac.blink = true;
                ac.timer = true;
                ac.reach = true;
                ac.killAura = true;
                ac.aimAssist = true;
                ac.autoClicker = true;
                ac.velocity = true;
                ac.nuker = true;
                ac.badPackets = true;
                ac.inventory = true;
                ac.antiXray = false;
            }
        }
    }
}
