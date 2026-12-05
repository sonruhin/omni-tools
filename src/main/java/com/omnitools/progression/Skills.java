package com.omnitools.progression;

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
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Items;

import java.util.LinkedHashMap;
import java.util.Map;

/** Five skills with per-action XP, levels, passive coin rewards and a stats GUI. */
public final class Skills {
    public static final String[] IDS = {"mining", "combat", "farming", "fishing", "crafting"};

    private Skills() {}

    public static void init() {
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, be) -> {
            if (!(player instanceof ServerPlayer p)) return;
            String id = state.getBlock().getDescriptionId();
            String skill = id.contains("ore") ? "mining" : id.contains("wheat") || id.contains("carrot")
                    || id.contains("potato") || id.contains("beetroot") || id.contains("melon")
                    || id.contains("pumpkin") ? "farming" : "mining";
            addXp(p, skill, skill.equals("farming") ? 3 : 1);
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (!(entity instanceof Mob)) return;
            if (source.getEntity() instanceof ServerPlayer p) addXp(p, "combat", 4);
        });
        Sched.mainEvery(Skills::tick, 1200, "skills");
        Log.info("Skills armed: mining, combat, farming, fishing, crafting");
    }

    public static int levelFor(int xp) {
        int level = 0;
        int need = 100;
        int total = 0;
        while (xp >= total + need && level < 100) {
            total += need;
            need = (int) Math.round(need * 1.15);
            level++;
        }
        return level;
    }

    public static int xpForLevel(int level) {
        int need = 100;
        int total = 0;
        for (int i = 0; i < level; i++) {
            total += need;
            need = (int) Math.round(need * 1.15);
        }
        return total;
    }

    public static void addXp(ServerPlayer p, String skill, int amount) {
        if (!Cfg.get().progression.skills) return;
        Data.PlayerData d = Data.get(p);
        if (!d.cooldownReady("skill:" + skill, 250)) return;
        d.markCooldown("skill:" + skill);
        int oldXp = d.skill(skill);
        int oldLevel = levelFor(oldXp);
        int newXp = oldXp + amount;
        d.skills.put(skill, newXp);
        Data.markDirty();
        int newLevel = levelFor(newXp);
        if (newLevel > oldLevel) {
            int reward = 100 * newLevel;
            Economy.give(d, reward);
            p.sendSystemMessage(Msg.c("&b&l" + capitalize(skill) + " &7reached level &f" + newLevel
                    + " &7(+&6" + Num.fmt(reward) + " coins)"));
            Acoustic.play(p, Acoustic.Cue.CHIME);
            BattlePass.addXp(p, 25, "skill level");
        }
    }

    private static void tick() {
        // Passive fishing XP is granted through cast/retrieve events in Fishing; nothing periodic needed.
    }

    public static int xp(ServerPlayer p, String skill) {
        return Data.get(p).skill(skill);
    }

    public static void open(ServerPlayer p) {
        Panel panel = Panel.of("&8&lOmniTools &8» &7Skills", 5);
        panel.fill(Icons.filler());
        int slot = 10;
        for (String id : IDS) {
            int xp = xp(p, id);
            int level = levelFor(xp);
            int next = xpForLevel(level + 1);
            panel.put(slot++, Icons.of(icon(id), "&b&l" + capitalize(id),
                    "&7Level: &f" + level,
                    "&7XP: &f" + Num.fmt(xp) + " &8/ &7" + Num.fmt(next),
                    "&7Progress: &f" + Math.min(100, (int) (100.0 * (xp - xpForLevel(level))
                            / Math.max(1, next - xpForLevel(level)))) + "%",
                    "&8Earn coins and battle pass XP"));
            if ((slot - 10) % 7 == 0) slot += 2;
        }
        panel.put(36, Icons.back(), UiService::close);
        panel.put(44, Icons.close(), UiService::close);
        UiService.open(p, panel);
    }

    private static net.minecraft.world.item.Item icon(String id) {
        return switch (id) {
            case "combat" -> Items.IRON_SWORD;
            case "farming" -> Items.WHEAT;
            case "fishing" -> Items.FISHING_ROD;
            case "crafting" -> Items.CRAFTING_TABLE;
            default -> Items.DIAMOND_PICKAXE;
        };
    }

    private static String capitalize(String s) {
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    public static Map<String, Integer> snapshot(ServerPlayer p) {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (String id : IDS) m.put(id, xp(p, id));
        return m;
    }
}
