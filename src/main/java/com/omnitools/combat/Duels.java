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
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 1v1 duels with wagers, arenas, kits, inventory restore, Elo and a challenge GUI. */
public final class Duels {
    public static final class Duel {
        public UUID a;
        public UUID b;
        public String aName;
        public String bName;
        public double wager;
        public Arenas.Arena arena;
        public Loadout aLoadout;
        public Loadout bLoadout;
        public double ax, ay, az;
        public double bx, by, bz;
        public String aWorld;
        public String bWorld;
        public long startedAt;
        public boolean live;
    }

    public static final class Challenge {
        public UUID from;
        public UUID to;
        public String fromName;
        public String toName;
        public double wager;
        public long at = System.currentTimeMillis();
    }

    private static final Map<UUID, Duel> ACTIVE = new HashMap<>();
    private static final List<Challenge> PENDING = new ArrayList<>();

    private Duels() {}

    public static void init() {
        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
            if (!(entity instanceof ServerPlayer victim)) return true;
            Duel d = duelOf(victim.getUUID());
            if (d == null) return true;
            ServerPlayer killer = killer(source);
            finish(d, killer == null ? other(victim.getUUID()) : killer.getUUID(), true);
            return false;
        });
        Sched.mainEvery(Duels::prune, 1200, "duels-prune");
        Log.info("Duels armed");
    }

    public static String challenge(ServerPlayer from, ServerPlayer to, double wager) {
        if (!Cfg.get().combat.duels) return "Duels are disabled.";
        if (from == to) return "You cannot duel yourself.";
        if (duelOf(from.getUUID()) != null || duelOf(to.getUUID()) != null) return "One of you is already in a duel.";
        if (wager < 0) return "Wager cannot be negative.";
        if (wager > 0) {
            if (Data.get(from).coins < wager) return "You do not have that many coins.";
            if (Data.get(to).coins < wager) return "They do not have that many coins.";
        }
        for (Challenge c : PENDING) {
            if (c.from.equals(from.getUUID()) && c.to.equals(to.getUUID())) {
                c.wager = wager;
                c.at = System.currentTimeMillis();
                to.sendSystemMessage(Msg.c("&c" + from.getName().getString() + " &7challenged you to a duel! Wager: &6"
                        + Num.fmt(wager) + "\n&7Accept: &f/duel accept " + from.getName().getString()));
                return null;
            }
        }
        Challenge c = new Challenge();
        c.from = from.getUUID();
        c.to = to.getUUID();
        c.fromName = from.getName().getString();
        c.toName = to.getName().getString();
        c.wager = wager;
        PENDING.add(c);
        to.sendSystemMessage(Msg.c("&c" + from.getName().getString() + " &7challenged you to a duel! Wager: &6"
                + Num.fmt(wager) + "\n&7Accept: &f/duel accept " + from.getName().getString()));
        return null;
    }

    public static String accept(ServerPlayer to, String fromName) {
        Challenge found = null;
        for (Challenge c : PENDING) {
            if (c.to.equals(to.getUUID()) && c.fromName.equalsIgnoreCase(fromName)) {
                found = c;
                break;
            }
        }
        if (found == null) return "No challenge from that player.";
        PENDING.remove(found);
        MinecraftServer server = to.level().getServer();
        ServerPlayer from = server.getPlayerList().getPlayer(found.from);
        if (from == null) return "That player is offline.";
        if (duelOf(from.getUUID()) != null || duelOf(to.getUUID()) != null) return "One of you is already in a duel.";
        if (found.wager > 0) {
            if (!Economy.take(Data.get(from), found.wager) || !Economy.take(Data.get(to), found.wager)) {
                Economy.give(Data.get(from), found.wager);
                return "Wager could not be escrowed.";
            }
        }
        Arenas.Arena arena = Arenas.random();
        if (arena == null) return "No arenas configured.";
        ServerLevel level = Arenas.level(arena);
        if (level == null) return "Arena world is missing.";
        Duel d = new Duel();
        d.a = from.getUUID();
        d.b = to.getUUID();
        d.aName = from.getName().getString();
        d.bName = to.getName().getString();
        d.wager = found.wager;
        d.arena = arena;
        d.aLoadout = Loadout.capture(from);
        d.bLoadout = Loadout.capture(to);
        d.ax = from.getX(); d.ay = from.getY(); d.az = from.getZ(); d.aWorld = from.level().dimension().identifier().toString();
        d.bx = to.getX(); d.by = to.getY(); d.bz = to.getZ(); d.bWorld = to.level().dimension().identifier().toString();
        ACTIVE.put(d.a, d);
        ACTIVE.put(d.b, d);
        double[] s1 = Arenas.spawn(arena, true);
        double[] s2 = Arenas.spawn(arena, false);
        from.teleportTo(level, s1[0], s1[1], s1[2], java.util.Set.of(), 0f, 0f, false);
        to.teleportTo(level, s2[0], s2[1], s2[2], java.util.Set.of(), 180f, 0f, false);
        prepare(from);
        prepare(to);
        from.sendSystemMessage(Msg.c("&c&lDuel! &7You face &f" + d.bName + " &7in &f" + arena.name
                + " &7(wager &6" + Num.fmt(d.wager) + "&7)"));
        to.sendSystemMessage(Msg.c("&c&lDuel! &7You face &f" + d.aName + " &7in &f" + arena.name
                + " &7(wager &6" + Num.fmt(d.wager) + "&7)"));
        countdown(d, 5);
        return null;
    }

    private static void prepare(ServerPlayer p) {
        p.getInventory().clearContent();
        Kits.give(p, "pvp");
        p.setHealth(p.getMaxHealth());
        p.getFoodData().setFoodLevel(20);
        p.setRemainingFireTicks(0);
        p.removeAllEffects();
    }

    private static void countdown(Duel d, int seconds) {
        MinecraftServer server = com.omnitools.OmniTools.server();
        if (server == null) return;
        ServerPlayer a = server.getPlayerList().getPlayer(d.a);
        ServerPlayer b = server.getPlayerList().getPlayer(d.b);
        if (a == null || b == null) {
            finish(d, a == null ? d.b : d.a, false);
            return;
        }
        if (seconds > 0) {
            String msg = "&e&l" + seconds + "...";
            a.sendSystemMessage(Msg.c(msg));
            b.sendSystemMessage(Msg.c(msg));
            Acoustic.play(a, Acoustic.Cue.SLIDER_TICK);
            Acoustic.play(b, Acoustic.Cue.SLIDER_TICK);
            Sched.mainLater(() -> countdown(d, seconds - 1), 20);
        } else {
            d.live = true;
            d.startedAt = System.currentTimeMillis();
            a.sendSystemMessage(Msg.c("&a&lFight!"));
            b.sendSystemMessage(Msg.c("&a&lFight!"));
            Acoustic.play(a, Acoustic.Cue.ALERT);
            Acoustic.play(b, Acoustic.Cue.ALERT);
        }
    }

    public static void finish(Duel d, UUID winner, boolean byDeath) {
        ACTIVE.remove(d.a);
        ACTIVE.remove(d.b);
        MinecraftServer server = com.omnitools.OmniTools.server();
        if (server == null) return;
        ServerPlayer a = server.getPlayerList().getPlayer(d.a);
        ServerPlayer b = server.getPlayerList().getPlayer(d.b);
        ServerPlayer w = winner.equals(d.a) ? a : b;
        ServerPlayer l = winner.equals(d.a) ? b : a;
        if (d.wager > 0 && w != null) {
            Economy.give(Data.get(w), d.wager * 2);
            w.sendSystemMessage(Msg.c("&6&lVictory! &7You won &f" + Num.fmt(d.wager * 2) + " coins."));
        }
        if (l != null) l.sendSystemMessage(Msg.c("&c&lDefeat. &7Better luck next time."));
        if (w != null) {
            Data.PlayerData wd = Data.get(w);
            wd.kills++;
            wd.streak++;
            wd.bestStreak = Math.max(wd.bestStreak, wd.streak);
        }
        if (l != null) {
            Data.PlayerData ld = Data.get(l);
            ld.deaths++;
            ld.streak = 0;
        }
        if (Cfg.get().combat.elo && w != null && l != null && !byDeath) {
            int delta = 16;
            Data.get(w).elo += delta;
            Data.get(l).elo = Math.max(0, Data.get(l).elo - delta);
        }
        Data.markDirty();
        restore(a, d.aLoadout, d.ax, d.ay, d.az, d.aWorld);
        restore(b, d.bLoadout, d.bx, d.by, d.bz, d.bWorld);
        if (w != null) Acoustic.play(w, Acoustic.Cue.CHIME);
        if (l != null) Acoustic.play(l, Acoustic.Cue.ERROR);
    }

    private static void restore(ServerPlayer p, Loadout l, double x, double y, double z, String world) {
        if (p == null || l == null) return;
        l.restore(p);
        p.setHealth(p.getMaxHealth());
        p.getFoodData().setFoodLevel(20);
        p.removeAllEffects();
        MinecraftServer server = p.level().getServer();
        ServerLevel level = world == null ? null : com.omnitools.world.Worlds.level(server, world);
        if (level == null) level = server.overworld();
        p.teleportTo(level, x, y, z, java.util.Set.of(), p.getYRot(), p.getXRot(), false);
    }

    public static void onQuit(ServerPlayer p) {
        Duel d = duelOf(p.getUUID());
        if (d == null) return;
        finish(d, other(p.getUUID()), false);
    }

    public static void onDeath(ServerPlayer p) {
        Duel d = duelOf(p.getUUID());
        if (d != null) finish(d, other(p.getUUID()), true);
    }

    public static Duel duelOf(UUID id) {
        return ACTIVE.get(id);
    }

    public static boolean inDuel(UUID id) {
        return ACTIVE.containsKey(id);
    }

    private static UUID other(UUID id) {
        Duel d = ACTIVE.get(id);
        if (d == null) return id;
        return d.a.equals(id) ? d.b : d.a;
    }

    private static ServerPlayer killer(DamageSource source) {
        if (source.getEntity() instanceof ServerPlayer p) return p;
        if (source.getDirectEntity() instanceof net.minecraft.world.entity.projectile.Projectile proj
                && proj.getOwner() instanceof ServerPlayer p) return p;
        return null;
    }

    private static void prune() {
        long now = System.currentTimeMillis();
        PENDING.removeIf(c -> now - c.at > 120_000L);
    }

    public static void open(ServerPlayer p) {
        Panel panel = Panel.of("&f&lOMNITOOLS &8» &bDuels", 5);
        panel.fill(Icons.filler());
        panel.put(4, Icons.info("&c&lDuels",
                "&7Challenge: &f/duel <player> [wager]",
                "&7Accept: &f/duel accept <player>",
                "&7Arena: random configured arena",
                "&7Inventory and XP are restored after."));
        int slot = 10;
        for (Challenge c : PENDING) {
            if (!c.to.equals(p.getUUID())) continue;
            if (slot > 43) break;
            panel.put(slot++, Icons.of(Items.IRON_SWORD, "&c" + c.fromName,
                    "&7Wager: &6" + Num.fmt(c.wager),
                    "&aClick to accept"), p2 -> {
                        String err = accept(p2, c.fromName);
                        p2.sendSystemMessage(Msg.c(err == null ? "&aDuel starting..." : "&c" + err));
                    });
        }
        panel.put(36, Icons.back(), UiService::close);
        panel.put(44, Icons.close(), UiService::close);
        UiService.open(p, panel);
    }
}
