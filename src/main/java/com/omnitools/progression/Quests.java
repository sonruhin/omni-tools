package com.omnitools.progression;

import com.omnitools.audio.Acoustic;
import com.omnitools.core.Cfg;
import com.omnitools.core.Data;
import com.omnitools.core.Log;
import com.omnitools.core.Msg;
import com.omnitools.core.Num;
import com.omnitools.economy.Economy;
import com.omnitools.ui.Icons;
import com.omnitools.ui.Panel;
import com.omnitools.ui.UiService;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Items;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Daily quests: three per player per day, progress tracked from real gameplay, claimable rewards. */
public final class Quests {
    public static final class Def {
        public final String id;
        public final String type;
        public final int target;
        public final int coins;
        public final int bpXp;
        public final String name;

        Def(String id, String type, int target, int coins, int bpXp, String name) {
            this.id = id;
            this.type = type;
            this.target = target;
            this.coins = coins;
            this.bpXp = bpXp;
            this.name = name;
        }
    }

    private static final List<Def> POOL = new ArrayList<>();

    private Quests() {}

    public static void init() {
        POOL.clear();
        POOL.add(new Def("mine_ore", "mine", 32, 300, 50, "Mine 32 ores"));
        POOL.add(new Def("mine_stone", "mine", 128, 200, 40, "Mine 128 blocks"));
        POOL.add(new Def("kill_mobs", "kill", 15, 350, 60, "Kill 15 mobs"));
        POOL.add(new Def("kill_players", "kill_player", 2, 600, 100, "Kill 2 players"));
        POOL.add(new Def("buy", "buy", 5, 150, 30, "Buy 5 shop items"));
        POOL.add(new Def("sell", "sell", 5, 150, 30, "Sell 5 shop items"));
        POOL.add(new Def("duel", "duel", 1, 500, 80, "Win a duel"));

        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, be) -> {
            if (!(player instanceof ServerPlayer p)) return;
            add(p, "mine", 1);
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (!(source.getEntity() instanceof ServerPlayer p)) return;
            if (entity instanceof ServerPlayer) add(p, "kill_player", 1);
            else if (entity instanceof Mob) add(p, "kill", 1);
        });
        Log.info("Quests armed: " + POOL.size() + " definitions");
    }

    public static void add(ServerPlayer p, String type, int amount) {
        if (!Cfg.get().progression.quests) return;
        Data.PlayerData d = Data.get(p);
        resetIfNeeded(d);
        for (Def def : active(d)) {
            if (!def.type.equals(type)) continue;
            int current = d.quests.getOrDefault(def.id, 0);
            if (current >= def.target) continue;
            d.quests.put(def.id, Math.min(def.target, current + amount));
        }
        Data.markDirty();
    }

    public static List<Def> active(Data.PlayerData d) {
        int day = LocalDate.now().getDayOfYear();
        List<Def> out = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            out.add(POOL.get(Math.floorMod(day * 31 + i * 7 + d.name.hashCode(), POOL.size())));
        }
        return out;
    }

    private static void resetIfNeeded(Data.PlayerData d) {
        String today = LocalDate.now().toString();
        if (!today.equals(d.questDay)) {
            d.questDay = today;
            d.quests.clear();
            Data.markDirty();
        }
    }

    public static void open(ServerPlayer p) {
        Data.PlayerData d = Data.get(p);
        resetIfNeeded(d);
        Panel panel = Panel.of("&f&lOMNITOOLS &8» &bDaily Quests", 5);
        panel.fill(Icons.filler());
        int slot = 10;
        for (Def def : active(d)) {
            int progress = d.quests.getOrDefault(def.id, 0);
            boolean done = progress >= def.target;
            String key = "quest:" + d.questDay + ":" + def.id;
            boolean claimed = !d.cooldownReady(key, Long.MAX_VALUE / 4);
            panel.put(slot++, Icons.of(done ? Items.LIME_DYE : Items.PAPER,
                    "&b" + def.name,
                    "&7Progress: &f" + Math.min(progress, def.target) + " &8/ &7" + def.target,
                    "&7Reward: &6" + Num.fmt(def.coins) + " coins &7+ &d" + def.bpXp + " BP XP",
                    claimed ? "&aClaimed" : done ? "&eClick to claim" : "&cIn progress"), p2 -> claim(p2, def, key));
            if ((slot - 10) % 7 == 0) slot += 2;
        }
        panel.put(36, Icons.back(), UiService::close);
        panel.put(44, Icons.close(), UiService::close);
        UiService.open(p, panel);
    }

    private static void claim(ServerPlayer p, Def def, String key) {
        Data.PlayerData d = Data.get(p);
        int progress = d.quests.getOrDefault(def.id, 0);
        if (progress < def.target) {
            p.sendSystemMessage(Msg.c("&cNot finished yet."));
            return;
        }
        if (!d.cooldownReady(key, Long.MAX_VALUE / 4)) {
            p.sendSystemMessage(Msg.c("&cAlready claimed."));
            return;
        }
        d.markCooldown(key);
        Economy.give(d, def.coins);
        d.crates.merge("common", 1L, Long::sum);
        BattlePass.addXp(p, def.bpXp, "daily quest");
        Data.markDirty();
        p.sendSystemMessage(Msg.c("&aQuest complete: &f" + def.name + " &7(+&6" + Num.fmt(def.coins) + " coins)"));
        Acoustic.play(p, Acoustic.Cue.ACTION_SUCCESS);
        open(p);
    }

    public static int completed(ServerPlayer p) {
        Data.PlayerData d = Data.get(p);
        int n = 0;
        for (Def def : active(d)) if (d.quests.getOrDefault(def.id, 0) >= def.target) n++;
        return n;
    }

    public static List<Def> pool() {
        return POOL;
    }
}
