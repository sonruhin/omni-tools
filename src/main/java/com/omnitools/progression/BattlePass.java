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
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/** Seasonal battle pass: XP curve, 50 levels, free and premium tracks, claimable rewards. */
public final class BattlePass {
    private BattlePass() {}

    public static void init() {
        Log.info("Battle pass armed: " + Cfg.get().progression.battlePassLevels + " levels");
    }

    public static int xpForLevel(int level) {
        if (level <= 0) return 0;
        return 500 + level * 250;
    }

    public static int levelFor(int totalXp) {
        int level = 0;
        int remaining = totalXp;
        while (level < Cfg.get().progression.battlePassLevels && remaining >= xpForLevel(level + 1)) {
            remaining -= xpForLevel(level + 1);
            level++;
        }
        return level;
    }

    public static int progressXp(int totalXp) {
        int level = levelFor(totalXp);
        int used = 0;
        for (int i = 1; i <= level; i++) used += xpForLevel(i);
        return Math.max(0, totalXp - used);
    }

    public static void addXp(ServerPlayer p, int amount, String source) {
        if (!Cfg.get().progression.battlePass || amount <= 0) return;
        Data.PlayerData d = Data.get(p);
        int before = levelFor(d.battlePassXp);
        d.battlePassXp += amount;
        int after = levelFor(d.battlePassXp);
        d.battlePassLevel = after;
        Data.markDirty();
        if (after > before) {
            p.sendSystemMessage(Msg.c("&d&lBattle Pass &7level &f" + after + " &7reached! &8(" + source + ")"));
            Acoustic.play(p, Acoustic.Cue.CHIME);
        }
    }

    public static int freeRewardCoins(int level) {
        return 100 + level * 50;
    }

    public static int premiumRewardShards(int level) {
        return level % 5 == 0 ? 10 + level / 5 : 0;
    }

    public static void claim(ServerPlayer p, int level) {
        Data.PlayerData d = Data.get(p);
        if (level < 1 || level > levelFor(d.battlePassXp)) {
            p.sendSystemMessage(Msg.c("&cThat level is not unlocked yet."));
            return;
        }
        if (d.bpClaimed.contains(level)) {
            p.sendSystemMessage(Msg.c("&cAlready claimed."));
            return;
        }
        d.bpClaimed.add(level);
        Economy.give(d, freeRewardCoins(level));
        int shards = premiumRewardShards(level);
        if (d.premiumPass && shards > 0) {
            d.shards += shards;
            p.sendSystemMessage(Msg.c("&dLevel " + level + ": &6" + freeRewardCoins(level)
                    + " coins &7+ &b" + shards + " shards (premium)"));
        } else {
            p.sendSystemMessage(Msg.c("&dLevel " + level + ": &6" + freeRewardCoins(level) + " coins"));
        }
        Data.markDirty();
        Acoustic.play(p, Acoustic.Cue.ACTION_SUCCESS);
        open(p, Math.max(0, (level - 1) / 28));
    }

    public static void buyPremium(ServerPlayer p) {
        Data.PlayerData d = Data.get(p);
        if (d.premiumPass) {
            p.sendSystemMessage(Msg.c("&cYou already own the premium pass."));
            return;
        }
        if (!Economy.take(d, 5000)) {
            p.sendSystemMessage(Msg.c("&cThe premium pass costs 5000 coins."));
            return;
        }
        d.premiumPass = true;
        Data.markDirty();
        p.sendSystemMessage(Msg.c("&d&lPremium Pass unlocked!"));
        Acoustic.play(p, Acoustic.Cue.CHIME);
        open(p, 0);
    }

    public static void open(ServerPlayer p) {
        open(p, 0);
    }

    public static void open(ServerPlayer p, int page) {
        Data.PlayerData d = Data.get(p);
        int level = levelFor(d.battlePassXp);
        int perPage = 28;
        Panel panel = Panel.of("&8&lOmniTools &8» &dBattle Pass", 6);
        panel.fill(Icons.filler());
        panel.put(4, Icons.of(Items.NETHER_STAR, "&d&lBattle Pass",
                "&7Level: &f" + level + " &8/ &7" + Cfg.get().progression.battlePassLevels,
                "&7XP: &f" + Num.fmt(progressXp(d.battlePassXp)) + " &8/ &7" + Num.fmt(xpForLevel(level + 1)),
                "&7Premium: " + (d.premiumPass ? "&aowned" : "&cnot owned &7(buy: 5000 coins)")));
        panel.put(8, Icons.of(d.premiumPass ? Items.GOLDEN_CHESTPLATE : Items.GOLD_INGOT,
                d.premiumPass ? "&a&lPremium owned" : "&6&lBuy premium &75000 coins",
                "&7Unlocks shard rewards"), p2 -> {
                    if (!d.premiumPass) buyPremium(p2);
                });
        int start = page * perPage;
        int slot = 10;
        List<Integer> claimed = new ArrayList<>(d.bpClaimed);
        for (int lv = start + 1; lv <= Math.min(Cfg.get().progression.battlePassLevels, start + perPage); lv++) {
            final int lvNo = lv;
            boolean unlocked = level >= lv;
            boolean done = claimed.contains(lv);
            panel.put(slot, Icons.of(done ? Items.LIME_DYE : unlocked ? Items.CHEST : Items.GRAY_DYE,
                    "&dLevel " + lv,
                    "&7Coins: &6" + freeRewardCoins(lv),
                    "&7Premium shards: &b" + premiumRewardShards(lv),
                    done ? "&aClaimed" : unlocked ? "&eClick to claim" : "&cLocked"),
                    p2 -> claim(p2, lvNo));
            slot++;
            if ((slot - 10) % 7 == 0) slot += 2;
        }
        if (page > 0) panel.put(45, Icons.prev(), p2 -> open(p2, page - 1));
        if (start + perPage < Cfg.get().progression.battlePassLevels) {
            panel.put(53, Icons.next(), p2 -> open(p2, page + 1));
        }
        panel.put(49, Icons.close(), UiService::close);
        UiService.open(p, panel);
    }
}
