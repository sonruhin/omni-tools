package com.omnitools.combat;

import com.omnitools.audio.Acoustic;
import com.omnitools.core.Cfg;
import com.omnitools.core.Data;
import com.omnitools.core.Log;
import com.omnitools.core.Msg;
import com.omnitools.core.Num;
import com.omnitools.core.Sched;
import com.omnitools.economy.Economy;
import com.omnitools.ui.Icons;
import com.omnitools.ui.Panel;
import com.omnitools.ui.UiService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** King of the Hill: one player holds the zone to score, first to the target wins the pot. */
public final class Koth {
    private static final Map<UUID, Integer> SCORES = new LinkedHashMap<>();
    private static final Map<UUID, String> NAMES = new LinkedHashMap<>();
    private static UUID holder;
    private static int holdTicks;
    private static boolean running;
    private static String world = "minecraft:overworld";
    private static double x, y, z;
    private static int radius = 6;
    private static int targetScore = 300;

    private Koth() {}

    public static void init() {
        MinecraftServer server = com.omnitools.OmniTools.server();
        if (server != null) {
            ServerLevel level = server.overworld();
            BlockPos sp = level.getRespawnData().pos();
            world = level.dimension().identifier().toString();
            x = sp.getX() + 0.5;
            y = sp.getY() + 1;
            z = sp.getZ() + 0.5;
        }
        Sched.mainEvery(Koth::tick, 20, "koth");
        Log.info("King of the Hill armed");
    }

    public static void configure(ServerPlayer p) {
        world = p.level().dimension().identifier().toString();
        x = p.getX();
        y = p.getY();
        z = p.getZ();
        p.sendSystemMessage(Msg.c("&eKotH zone set to your position (radius " + radius + ")."));
    }

    public static void start(ServerPlayer p) {
        if (!Cfg.get().combat.koth) {
            p.sendSystemMessage(Msg.c("&cKotH is disabled."));
            return;
        }
        running = true;
        SCORES.clear();
        NAMES.clear();
        holder = null;
        holdTicks = 0;
        MinecraftServer server = p.level().getServer();
        for (ServerPlayer t : server.getPlayerList().getPlayers()) {
            t.sendSystemMessage(Msg.c("&6&lKing of the Hill &7started at &f" + (int) x + ", " + (int) y + ", " + (int) z
                    + "&7! Hold the zone for &f" + targetScore + " &7seconds."));
        }
    }

    public static void stop(ServerPlayer p) {
        running = false;
        holder = null;
        p.sendSystemMessage(Msg.c("&7KotH stopped."));
    }

    private static void tick() {
        if (!running || !Cfg.get().combat.koth) return;
        MinecraftServer server = com.omnitools.OmniTools.server();
        if (server == null) return;
        ServerLevel level = com.omnitools.world.Worlds.level(server, world);
        if (level == null) level = server.overworld();
        List<ServerPlayer> inside = new ArrayList<>();
        for (ServerPlayer p : level.players()) {
            if (p.level().dimension().identifier().toString().equals(world)
                    && p.distanceToSqr(x, y, z) <= radius * radius) {
                inside.add(p);
            }
        }
        if (inside.size() == 1) {
            ServerPlayer p = inside.get(0);
            if (!p.getUUID().equals(holder)) {
                holder = p.getUUID();
                holdTicks = 0;
                broadcast(server, "&e" + p.getName().getString() + " &7is now holding the hill!");
                level.playSound(null, x, y, z, SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.PLAYERS, 1f, 1.4f);
            }
            holdTicks++;
            if (holdTicks % 5 == 0) {
                level.sendParticles(ParticleTypes.END_ROD, x, y + 1, z, 8, 1.2, 1.2, 1.2, 0.02);
            }
            if (holdTicks % 20 == 0) {
                SCORES.merge(p.getUUID(), 1, Integer::sum);
                NAMES.put(p.getUUID(), p.getName().getString());
                int score = SCORES.get(p.getUUID());
                if (score % 30 == 0) broadcast(server, "&e" + p.getName().getString() + " &7has &f" + score + "s");
                if (score >= targetScore) win(server, p);
            }
        } else if (inside.isEmpty()) {
            holder = null;
            holdTicks = 0;
        } else {
            holder = null;
            holdTicks = 0;
        }
    }

    private static void win(MinecraftServer server, ServerPlayer p) {
        running = false;
        int reward = 1000 + targetScore * 2;
        Economy.give(Data.get(p), reward);
        broadcast(server, "&6&l" + p.getName().getString() + " &7won King of the Hill and &6" + Num.fmt(reward) + " coins!");
        Acoustic.play(p, Acoustic.Cue.CHIME);
    }

    private static void broadcast(MinecraftServer server, String msg) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) p.sendSystemMessage(Msg.c(msg));
    }

    public static void open(ServerPlayer p) {
        Panel panel = Panel.of("&8&lOmniTools &8» &6King of the Hill", 5);
        panel.fill(Icons.filler());
        panel.put(4, Icons.info("&6&lKotH",
                "&7State: " + (running ? "&aactive" : "&cnot running"),
                "&7Zone: &f" + (int) x + ", " + (int) y + ", " + (int) z + " &7(" + world + ")",
                "&7Radius: &f" + radius,
                "&7Target: &f" + targetScore + "s"));
        List<Map.Entry<UUID, Integer>> list = new ArrayList<>(SCORES.entrySet());
        list.sort(Comparator.comparingInt((Map.Entry<UUID, Integer> e) -> e.getValue()).reversed());
        int slot = 10;
        for (var e : list) {
            if (slot > 25) break;
            panel.put(slot++, Icons.of(Items.GOLDEN_HELMET, "&e" + NAMES.getOrDefault(e.getKey(), "?"),
                    "&7Score: &f" + e.getValue() + "s"));
        }
        panel.put(36, Icons.back(), UiService::close);
        panel.put(44, Icons.close(), UiService::close);
        UiService.open(p, panel);
    }
}
