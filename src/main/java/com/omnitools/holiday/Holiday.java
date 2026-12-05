package com.omnitools.holiday;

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
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.item.Items;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Seasonal content: countdown boss bar, snowfall, aurora, midnight fireworks, advent calendar, snowball arena. */
public final class Holiday {
    private static ServerBossEvent bar;
    private static LocalDate lastFirework = LocalDate.MIN;
    private static final Random RNG = new Random();

    private Holiday() {}

    public static void init() {
        bar = new ServerBossEvent(Msg.c("&b&lWinter Festival"), BossEvent.BossBarColor.BLUE, BossEvent.BossBarOverlay.PROGRESS);
        bar.setVisible(false);
        Sched.mainEvery(Holiday::tick, 40, "holiday");
        Log.info("Holiday module armed (window " + Cfg.get().holiday.startDate + " -> " + Cfg.get().holiday.endDate + ")");
    }

    public static boolean active() {
        return active(LocalDate.now(zone()));
    }

    public static boolean active(LocalDate date) {
        Cfg.Holiday h = Cfg.get().holiday;
        if (!h.enabled) return false;
        int[] start = parse(h.startDate, 12, 15);
        int[] end = parse(h.endDate, 1, 15);
        int now = date.getMonthValue() * 100 + date.getDayOfMonth();
        int s = start[0] * 100 + start[1];
        int e = end[0] * 100 + end[1];
        if (s <= e) return now >= s && now <= e;
        return now >= s || now <= e;
    }

    private static ZoneId zone() {
        String tz = Cfg.get().holiday.timezone;
        if (tz == null || tz.isBlank()) return ZoneId.systemDefault();
        try {
            return ZoneId.of(tz);
        } catch (Exception e) {
            return ZoneId.systemDefault();
        }
    }

    private static int[] parse(String s, int dm, int dd) {
        try {
            String[] p = s.split("-");
            return new int[]{Integer.parseInt(p[0]), Integer.parseInt(p[1])};
        } catch (Exception e) {
            return new int[]{dm, dd};
        }
    }

    private static void tick() {
        MinecraftServer server = com.omnitools.OmniTools.server();
        if (server == null) return;
        Cfg.Holiday h = Cfg.get().holiday;
        boolean on = active();
        if (bar != null) {
            bar.setVisible(on && h.countdownBossBar);
            if (on && h.countdownBossBar) {
                LocalDateTime now = LocalDateTime.now(zone());
                LocalDateTime end = nextMidnight(now.toLocalDate());
                long secs = Math.max(0, ChronoUnit.SECONDS.between(now, end));
                bar.setName(Msg.c("&b&l" + (end.getMonthValue() == 1 && end.getDayOfMonth() <= 2 ? "New Year" : "Winter Festival")
                        + " &8» &f" + Num.duration(secs)));
                bar.setProgress(Math.max(0.0f, Math.min(1.0f, 1.0f - (secs % 86400L) / 86400.0f)));
            }
        }
        if (!on) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (bar != null && h.countdownBossBar) bar.addPlayer(p);
            if (h.snowfall && RNG.nextInt(4) == 0) snowfall(p);
            if (h.aurora && RNG.nextInt(8) == 0) aurora(p);
        }
        LocalDateTime now = LocalDateTime.now(zone());
        if (h.fireworksAtMidnight && now.getHour() == 0 && now.getMinute() < 2) {
            LocalDate today = now.toLocalDate();
            if (!today.equals(lastFirework)) {
                lastFirework = today;
                for (ServerPlayer p : server.getPlayerList().getPlayers()) midnight(p);
            }
        }
    }

    private static LocalDateTime nextMidnight(LocalDate date) {
        return LocalDateTime.of(date.plusDays(1), LocalTime.MIDNIGHT);
    }

    private static void snowfall(ServerPlayer p) {
        ServerLevel level = p.level();
        double angle = RNG.nextDouble() * Math.PI * 2;
        double radius = 4 + RNG.nextDouble() * 10;
        double x = p.getX() + Math.cos(angle) * radius;
        double z = p.getZ() + Math.sin(angle) * radius;
        double y = p.getY() + 6 + RNG.nextDouble() * 6;
        level.sendParticles(ParticleTypes.SNOWFLAKE, x, y, z, 3, 0.4, 0.4, 0.4, 0.01);
    }

    private static void aurora(ServerPlayer p) {
        ServerLevel level = p.level();
        for (int i = 0; i < 6; i++) {
            double x = p.getX() + (RNG.nextDouble() - 0.5) * 40;
            double z = p.getZ() + (RNG.nextDouble() - 0.5) * 40;
            double y = p.getY() + 18 + RNG.nextDouble() * 10;
            level.sendParticles(RNG.nextBoolean() ? ParticleTypes.END_ROD : ParticleTypes.GLOW,
                    x, y, z, 1, 0.6, 0.2, 0.6, 0.0);
        }
    }

    private static void midnight(ServerPlayer p) {
        ServerLevel level = p.level();
        for (int i = 0; i < 8; i++) {
            double x = p.getX() + (RNG.nextDouble() - 0.5) * 12;
            double z = p.getZ() + (RNG.nextDouble() - 0.5) * 12;
            level.sendParticles(ParticleTypes.FIREWORK, x, p.getY() + 8 + RNG.nextDouble() * 6, z,
                    40, 0.3, 0.3, 0.3, 0.35);
        }
        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.PLAYERS, 1f, 1f);
        p.sendSystemMessage(Msg.c("&b&lHappy New Year! &7May your blocks be many and your deaths few."));
        Acoustic.play(p, Acoustic.Cue.CHIME);
    }

    public static void openAdvent(ServerPlayer p) {
        Cfg.Holiday h = Cfg.get().holiday;
        Panel panel = Panel.of("&8&lOmniTools &8» &bAdvent Calendar", 6);
        panel.fill(Icons.filler());
        LocalDate now = LocalDate.now(zone());
        int today = now.getMonthValue() == 12 ? now.getDayOfMonth() : 0;
        Data.PlayerData d = Data.get(p);
        int max = Math.max(1, Math.min(25, h.adventDays));
        for (int day = 1; day <= max; day++) {
            int slot = 10 + (day - 1) / 7 * 9 + (day - 1) % 7;
            if (slot > 43) break;
            boolean claimed = d.adventDay >= day;
            boolean unlocked = today >= day && today <= max;
            List<String> lore = new ArrayList<>();
            lore.add("&7Reward: &6" + rewardCoins(day) + " coins");
            if (rewardShards(day) > 0) lore.add("&7Bonus: &b" + rewardShards(day) + " shards");
            lore.add(claimed ? "&aClaimed" : unlocked ? "&eClick to claim" : "&cLocked until December " + day);
            final int dayNo = day;
            panel.put(slot, Icons.of(claimed ? Items.LIGHT_BLUE_DYE : unlocked ? Items.SNOWBALL : Items.GRAY_DYE,
                    "&bDay " + day, lore.toArray(new String[0])), p2 -> claimAdvent(p2, dayNo));
        }
        panel.put(45, Icons.back(), p2 -> UiService.close(p2));
        panel.put(49, Icons.close(), UiService::close);
        UiService.open(p, panel);
    }

    public static boolean claimAdvent(ServerPlayer p, int day) {
        if (!active()) {
            p.sendSystemMessage(Msg.c("&cThe Advent calendar is closed."));
            return false;
        }
        LocalDate now = LocalDate.now(zone());
        if (now.getMonthValue() != 12 || day > now.getDayOfMonth()) {
            p.sendSystemMessage(Msg.c("&cThat day is still locked."));
            return false;
        }
        Data.PlayerData d = Data.get(p);
        if (d.adventDay >= day) {
            p.sendSystemMessage(Msg.c("&cAlready claimed."));
            return false;
        }
        d.adventDay = day;
        d.adventClaimedAt = System.currentTimeMillis();
        Economy.give(d, rewardCoins(day));
        d.shards += rewardShards(day);
        Data.markDirty();
        p.sendSystemMessage(Msg.c("&bDay " + day + " claimed: &6" + rewardCoins(day) + " coins"
                + (rewardShards(day) > 0 ? " &7+ &b" + rewardShards(day) + " shards" : "")));
        Acoustic.play(p, Acoustic.Cue.CHIME);
        openAdvent(p);
        return true;
    }

    private static long rewardCoins(int day) {
        long base = Cfg.get().holiday.adventRewards.getOrDefault("coins", 500L);
        return base + (day - 1) * base / 5;
    }

    private static long rewardShards(int day) {
        long base = Cfg.get().holiday.adventRewards.getOrDefault("shards", 5L);
        return (day % 5 == 0) ? base : 0;
    }

    public static void snowballArena(ServerPlayer p) {
        Cfg.Holiday h = Cfg.get().holiday;
        if (!h.snowballArena) {
            p.sendSystemMessage(Msg.c("&cThe snowball arena is disabled."));
            return;
        }
        if (h.arenaWorld != null && !h.arenaWorld.isBlank()) {
            ServerLevel level = com.omnitools.world.Worlds.level(p.level().getServer(), h.arenaWorld);
            if (level != null) {
                p.teleportTo(level, h.arenaX, h.arenaY, h.arenaZ, java.util.Set.of(), p.getYRot(), 0f, false);
            }
        }
        p.getInventory().add(new net.minecraft.world.item.ItemStack(Items.SNOWBALL, 16));
        p.sendSystemMessage(Msg.c("&bSnowball arena! &7Hit your friends with snow, no damage."));
        Acoustic.play(p, Acoustic.Cue.CHIME);
    }

    public static Component countdown() {
        LocalDateTime now = LocalDateTime.now(zone());
        LocalDateTime end = nextMidnight(now.toLocalDate());
        return Msg.c("&b&lWinter Festival &8» &f" + Num.duration(Math.max(0, ChronoUnit.SECONDS.between(now, end))));
    }

    public static void shutdown() {
        if (bar != null) bar.removeAllPlayers();
    }
}
