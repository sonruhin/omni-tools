package com.omnitools.combat;

import com.omnitools.audio.Acoustic;
import com.omnitools.core.Cfg;
import com.omnitools.core.Data;
import com.omnitools.core.Log;
import com.omnitools.core.Msg;
import com.omnitools.core.Num;
import com.omnitools.core.Sched;
import com.omnitools.economy.Economy;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Free-for-all elimination tournament: entry fee pot, arena teleport, last player standing wins. */
public final class Tournaments {
    private static final Set<UUID> ENTRANTS = new LinkedHashSet<>();
    private static final Set<UUID> ALIVE = new LinkedHashSet<>();
    private static boolean running;
    private static double pot;
    private static Arenas.Arena arena;

    private Tournaments() {}

    public static void init() {
        Sched.mainEvery(Tournaments::tick, 40, "tournaments");
        Log.info("Tournaments armed");
    }

    public static String join(ServerPlayer p, double fee) {
        if (!Cfg.get().combat.tournaments) return "Tournaments are disabled.";
        if (running) return "A tournament is already running.";
        if (ENTRANTS.contains(p.getUUID())) return "You are already registered.";
        if (fee < 0 || !Economy.take(Data.get(p), fee)) return "You cannot pay the entry fee.";
        ENTRANTS.add(p.getUUID());
        pot += fee;
        p.sendSystemMessage(Msg.c("&6Registered for the tournament. Pot: &f" + Num.fmt(pot)
                + " &7(" + ENTRANTS.size() + " players)"));
        return null;
    }

    public static String leave(ServerPlayer p) {
        if (!ENTRANTS.remove(p.getUUID())) return "You are not registered.";
        Economy.give(Data.get(p), 0);
        p.sendSystemMessage(Msg.c("&7Left the tournament."));
        return null;
    }

    public static String start(ServerPlayer admin) {
        if (!Cfg.get().combat.tournaments) return "Tournaments are disabled.";
        if (running) return "Already running.";
        if (ENTRANTS.size() < 2) return "Need at least 2 players.";
        arena = Arenas.random();
        if (arena == null) return "No arena configured.";
        ServerLevel level = Arenas.level(arena);
        if (level == null) return "Arena world missing.";
        running = true;
        ALIVE.clear();
        ALIVE.addAll(ENTRANTS);
        var players = admin.level().getServer().getPlayerList();
        int i = 0;
        for (UUID id : new ArrayList<>(ALIVE)) {
            ServerPlayer p = players.getPlayer(id);
            if (p == null) {
                ALIVE.remove(id);
                continue;
            }
            double[] sp = Arenas.spawn(arena, i++ % 2 == 0);
            p.teleportTo(level, sp[0] + (i % 4 - 2) * 2, sp[1], sp[2], java.util.Set.of(), 0f, 0f, false);
            p.getInventory().clearContent();
            Kits.give(p, "pvp");
            p.setHealth(p.getMaxHealth());
            p.sendSystemMessage(Msg.c("&6&lTournament! &7Last one standing wins &f" + Num.fmt(pot) + " coins."));
        }
        for (ServerPlayer p : players.getPlayers()) {
            p.sendSystemMessage(Msg.c("&6&lTournament started &7with &f" + ALIVE.size() + " &7players! Pot: &f" + Num.fmt(pot)));
        }
        return null;
    }

    public static void onDeath(ServerPlayer victim) {
        if (!running) return;
        if (!ALIVE.remove(victim.getUUID())) return;
        victim.sendSystemMessage(Msg.c("&cYou are eliminated. &7Spectate the rest."));
        if (ALIVE.size() <= 1) {
            finish(ALIVE.isEmpty() ? null : ALIVE.iterator().next());
        }
    }

    public static void onQuit(ServerPlayer p) {
        if (!running) return;
        if (ALIVE.remove(p.getUUID()) && ALIVE.size() <= 1) {
            finish(ALIVE.isEmpty() ? null : ALIVE.iterator().next());
        }
    }

    private static void finish(UUID winner) {
        if (!running) return;
        running = false;
        MinecraftServer server = com.omnitools.OmniTools.server();
        if (server == null) return;
        ServerPlayer w = winner == null ? null : server.getPlayerList().getPlayer(winner);
        if (w != null) {
            Economy.give(Data.get(w), pot);
            Data.get(w).kills++;
            Data.get(w).streak++;
            Data.markDirty();
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                p.sendSystemMessage(Msg.c("&6&l" + w.getName().getString() + " &7won the tournament and &6"
                        + Num.fmt(pot) + " coins!"));
            }
            Acoustic.play(w, Acoustic.Cue.CHIME);
        } else {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                p.sendSystemMessage(Msg.c("&7Tournament ended with no winner; entries refunded."));
                if (ENTRANTS.contains(p.getUUID())) Economy.give(Data.get(p), pot / Math.max(1, ENTRANTS.size()));
            }
        }
        pot = 0;
        ENTRANTS.clear();
        ALIVE.clear();
    }

    private static void tick() {
        if (!running) return;
        MinecraftServer server = com.omnitools.OmniTools.server();
        if (server == null) return;
        ALIVE.removeIf(id -> server.getPlayerList().getPlayer(id) == null);
        if (ALIVE.size() <= 1) finish(ALIVE.isEmpty() ? null : ALIVE.iterator().next());
    }

    public static boolean running() {
        return running;
    }

    public static int entrants() {
        return ENTRANTS.size();
    }

    public static double pot() {
        return pot;
    }

    public static List<UUID> alive() {
        return new ArrayList<>(ALIVE);
    }
}
