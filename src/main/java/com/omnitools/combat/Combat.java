package com.omnitools.combat;

import com.omnitools.audio.Acoustic;
import com.omnitools.core.Cfg;
import com.omnitools.core.Data;
import com.omnitools.core.Log;
import com.omnitools.core.Msg;
import com.omnitools.core.Num;
import com.omnitools.core.Sched;
import com.omnitools.economy.Bounties;
import com.omnitools.world.Worlds;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Combat core: tags, killstreaks, Elo, bounty payouts and PvP rules. */
public final class Combat {
    private static final Map<UUID, Long> TAGS = new ConcurrentHashMap<>();

    private Combat() {}

    public static void init() {
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            if (!(entity instanceof ServerPlayer victim)) return true;
            if (!(source.getEntity() instanceof ServerPlayer attacker)) return true;
            if (attacker == victim) return true;
            if (!Worlds.pvpAllowed(victim.level())) return false;
            if (Duels.inDuel(victim.getUUID()) && Duels.inDuel(attacker.getUUID())) return true;
            if (Duels.inDuel(victim.getUUID()) != Duels.inDuel(attacker.getUUID())) return false;
            tag(attacker);
            tag(victim);
            return true;
        });

        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (!(entity instanceof ServerPlayer victim)) return;
            Data.PlayerData vd = Data.get(victim);
            vd.deaths++;
            vd.streak = 0;
            Duels.onDeath(victim);
            Tournaments.onDeath(victim);
            ServerPlayer killer = killerOf(source);
            if (killer != null && killer != victim) handleKill(killer, victim, source);
            Data.markDirty();
        });

        Sched.mainEvery(Combat::tick, 20, "combat");
        Log.info("Combat core armed");
    }

    private static ServerPlayer killerOf(DamageSource source) {
        if (source.getEntity() instanceof ServerPlayer p) return p;
        if (source.getDirectEntity() instanceof net.minecraft.world.entity.projectile.Projectile proj
                && proj.getOwner() instanceof ServerPlayer p) return p;
        return null;
    }

    private static void handleKill(ServerPlayer killer, ServerPlayer victim, DamageSource source) {
        Data.PlayerData kd = Data.get(killer);
        Data.PlayerData vd = Data.get(victim);
        kd.kills++;
        kd.streak++;
        kd.bestStreak = Math.max(kd.bestStreak, kd.streak);

        Cfg.Combat c = Cfg.get().combat;
        if (c.elo && !Duels.inDuel(killer.getUUID())) {
            int gain = eloGain(kd.elo, vd.elo);
            kd.elo += gain;
            vd.elo = Math.max(0, vd.elo - Math.max(1, gain / 2));
        }
        double reward = 25 + Math.min(250, kd.streak * 5);
        com.omnitools.economy.Economy.give(kd, reward);

        double bounty = Bounties.claim(killer, victim);
        if (bounty > 0) {
            killer.sendSystemMessage(Msg.c("&6&lBounty claimed! &7+" + Num.fmt(bounty) + " coins"));
            for (ServerPlayer p : killer.level().getServer().getPlayerList().getPlayers()) {
                p.sendSystemMessage(Msg.c("&8[&cBounty&8] &f" + killer.getName().getString()
                        + " &7claimed &6" + Num.fmt(bounty) + " &7on &f" + victim.getName().getString()));
            }
        }

        if (c.combatTag) {
            clear(killer.getUUID());
            clear(victim.getUUID());
        }

        String msg = c.killMessage
                .replace("%killer%", killer.getName().getString())
                .replace("%victim%", victim.getName().getString())
                .replace("%streak%", String.valueOf(kd.streak));
        killer.level().getServer().getPlayerList().broadcastSystemMessage(Msg.c(msg), false);
        Acoustic.play(killer, Acoustic.Cue.ACTION_SUCCESS);

        if (c.killstreaks && kd.streak % 5 == 0) {
            for (ServerPlayer p : killer.level().getServer().getPlayerList().getPlayers()) {
                p.sendSystemMessage(Msg.c("&c&l" + killer.getName().getString() + " &7is on a &f" + kd.streak
                        + " &7killstreak!"));
            }
        }
        Data.markDirty();
    }

    /** Pure Elo gain for the winner; used by the kill handler and covered by unit tests. */
    public static int eloGain(int winnerElo, int loserElo) {
        double expected = 1.0 / (1.0 + Math.pow(10, (loserElo - winnerElo) / 400.0));
        return Math.max(1, (int) Math.round((1.0 - expected) * 32));
    }

    public static void tag(ServerPlayer p) {
        if (!Cfg.get().combat.combatTag) return;
        TAGS.put(p.getUUID(), System.currentTimeMillis() + Cfg.get().combat.combatTagSeconds * 1000L);
    }

    public static boolean tagged(ServerPlayer p) {
        Long until = TAGS.get(p.getUUID());
        return until != null && until > System.currentTimeMillis();
    }

    public static long taggedSeconds(ServerPlayer p) {
        Long until = TAGS.get(p.getUUID());
        if (until == null) return 0;
        return Math.max(0, (until - System.currentTimeMillis()) / 1000);
    }

    public static void clear(UUID id) {
        TAGS.remove(id);
    }

    private static void tick() {
        long now = System.currentTimeMillis();
        TAGS.entrySet().removeIf(e -> e.getValue() <= now);
    }

    public static String stats(ServerPlayer p) {
        Data.PlayerData d = Data.get(p);
        double kdr = d.deaths == 0 ? d.kills : (double) d.kills / d.deaths;
        return "&7Kills &f" + d.kills + " &8| &7Deaths &f" + d.deaths + " &8| &7K/D &f"
                + String.format(java.util.Locale.ROOT, "%.2f", kdr) + " &8| &7Streak &f" + d.streak
                + " &8| &7Elo &f" + d.elo;
    }

    public static void openStats(ServerPlayer p) {
        com.omnitools.ui.Panel panel = com.omnitools.ui.Panel.of("&f&lOMNITOOLS &8» &bCombat stats", 3);
        panel.fill(com.omnitools.ui.Icons.filler());
        Data.PlayerData d = Data.get(p);
        panel.put(11, com.omnitools.ui.Icons.stat("Kills", String.valueOf(d.kills)));
        panel.put(12, com.omnitools.ui.Icons.stat("Deaths", String.valueOf(d.deaths)));
        panel.put(13, com.omnitools.ui.Icons.stat("Killstreak", d.streak + " (best " + d.bestStreak + ")"));
        panel.put(14, com.omnitools.ui.Icons.stat("Elo", String.valueOf(d.elo)));
        panel.put(15, com.omnitools.ui.Icons.stat("Bounty", Num.fmt(Bounties.amount(p.getUUID()))));
        panel.put(22, com.omnitools.ui.Icons.close(), com.omnitools.ui.UiService::close);
        com.omnitools.ui.UiService.open(p, panel);
    }
}
