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
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Crate system with weighted loot, key balances, opening animation and admin key grants. */
public final class Crates {
    public static final class Loot {
        public final String label;
        public final int weight;
        public final int coins;
        public final int shards;
        public final ItemStack item;

        Loot(String label, int weight, int coins, int shards, ItemStack item) {
            this.label = label;
            this.weight = weight;
            this.coins = coins;
            this.shards = shards;
            this.item = item;
        }
    }

    private static final Map<String, List<Loot>> TABLES = new LinkedHashMap<>();
    private static final Random RNG = new Random();

    private Crates() {}

    public static void init() {
        TABLES.clear();
        TABLES.put("common", List.of(
                new Loot("500 coins", 40, 500, 0, null),
                new Loot("2 shards", 20, 0, 2, null),
                new Loot("16 bread", 20, 0, 0, new ItemStack(Items.BREAD, 16)),
                new Loot("8 iron", 12, 0, 0, new ItemStack(Items.IRON_INGOT, 8)),
                new Loot("1 diamond", 8, 0, 0, new ItemStack(Items.DIAMOND))));
        TABLES.put("rare", List.of(
                new Loot("2000 coins", 30, 2000, 0, null),
                new Loot("10 shards", 20, 0, 10, null),
                new Loot("32 diamonds", 20, 0, 0, new ItemStack(Items.DIAMOND, 32)),
                new Loot("1 netherite scrap", 15, 0, 0, new ItemStack(Items.NETHERITE_SCRAP)),
                new Loot("1 golden apple", 15, 0, 0, new ItemStack(Items.GOLDEN_APPLE))));
        TABLES.put("legendary", List.of(
                new Loot("10000 coins", 25, 10000, 0, null),
                new Loot("50 shards", 20, 0, 50, null),
                new Loot("1 netherite ingot", 20, 0, 0, new ItemStack(Items.NETHERITE_INGOT)),
                new Loot("1 enchanted golden apple", 15, 0, 0, new ItemStack(Items.ENCHANTED_GOLDEN_APPLE)),
                new Loot("32 emeralds", 20, 0, 0, new ItemStack(Items.EMERALD, 32))));
        Log.info("Crates armed: " + TABLES.size() + " tables");
    }

    public static long keys(ServerPlayer p, String crate) {
        return Data.get(p).crates.getOrDefault(crate, 0L);
    }

    public static void giveKey(ServerPlayer p, String crate, long amount) {
        Data.PlayerData d = Data.get(p);
        d.crates.merge(crate, amount, Long::sum);
        Data.markDirty();
    }

    public static void open(ServerPlayer p, String crate) {
        if (!Cfg.get().progression.crates) {
            p.sendSystemMessage(Msg.c("&cCrates are disabled."));
            return;
        }
        List<Loot> table = TABLES.get(crate);
        if (table == null) {
            p.sendSystemMessage(Msg.c("&cUnknown crate."));
            return;
        }
        Data.PlayerData d = Data.get(p);
        long have = d.crates.getOrDefault(crate, 0L);
        if (have <= 0) {
            p.sendSystemMessage(Msg.c("&cYou need a " + crate + " key."));
            return;
        }
        d.crates.put(crate, have - 1);
        Data.markDirty();
        Acoustic.play(p, Acoustic.Cue.MENU_OPEN);
        animate(p, crate, table, 0);
    }

    private static void animate(ServerPlayer p, String crate, List<Loot> table, int step) {
        if (step < 12) {
            Loot fake = table.get(RNG.nextInt(table.size()));
            Panel panel = Panel.of("&f&lOMNITOOLS &8» &bOpening " + crate + " crate...", 3);
            panel.fill(Icons.filler());
            panel.put(13, Icons.of(Items.CHEST, "&6&l" + crate.toUpperCase() + " &7crate",
                    "&7Rolling...", "&8" + fake.label));
            UiService.open(p, panel);
            Acoustic.play(p, Acoustic.Cue.SLIDER_TICK);
            Sched.mainLater(() -> animate(p, crate, table, step + 1), 3);
        } else {
            Loot win = roll(table);
            Data.PlayerData d = Data.get(p);
            Economy.give(d, win.coins);
            d.shards += win.shards;
            if (win.item != null) {
                if (!p.getInventory().add(win.item.copy())) p.drop(win.item.copy(), false);
            }
            BattlePass.addXp(p, 50, crate + " crate");
            Data.markDirty();
            Panel panel = Panel.of("&8&lOmniTools &8» &a" + crate + " reward", 3);
            panel.fill(Icons.filler());
            panel.put(13, Icons.of(win.item == null ? new ItemStack(Items.GOLD_INGOT) : win.item,
                    "&a&lYou won &f" + win.label,
                    win.coins > 0 ? "&7Coins: &6" + Num.fmt(win.coins) : "&7Coins: &8-",
                    win.shards > 0 ? "&7Shards: &b" + win.shards : "&7Shards: &8-",
                    "&8Click to continue"));
            panel.put(22, Icons.close(), p2 -> {
                UiService.close(p2);
                openMenu(p2);
            });
            UiService.open(p, panel);
            p.sendSystemMessage(Msg.c("&6&lCrate &7» &f" + win.label));
            Acoustic.play(p, Acoustic.Cue.CHIME);
        }
    }

    private static Loot roll(List<Loot> table) {
        int total = 0;
        for (Loot l : table) total += l.weight;
        int r = RNG.nextInt(Math.max(1, total));
        for (Loot l : table) {
            r -= l.weight;
            if (r < 0) return l;
        }
        return table.get(0);
    }

    public static void openMenu(ServerPlayer p) {
        openMenu(p, 0);
    }

    public static void openMenu(ServerPlayer p, int page) {
        Panel panel = Panel.of("&8&lOmniTools &8» &6Crates", 5);
        panel.fill(Icons.filler());
        int slot = 10;
        for (var e : TABLES.entrySet()) {
            if (slot > 43) break;
            long keys = keys(p, e.getKey());
            panel.put(slot++, Icons.of(e.getKey().equals("legendary") ? Items.NETHERITE_INGOT
                            : e.getKey().equals("rare") ? Items.DIAMOND : Items.CHEST,
                    "&6&l" + capitalize(e.getKey()) + " crate",
                    "&7Keys: &f" + keys,
                    keys > 0 ? "&eClick to open" : "&cNo keys",
                    "&8Loot: " + e.getValue().size() + " possible rewards"), p2 -> {
                        if (keys(p2, e.getKey()) > 0) open(p2, e.getKey());
                        else p2.sendSystemMessage(Msg.c("&cYou need a " + e.getKey() + " key."));
                    });
        }
        panel.put(36, Icons.back(), UiService::close);
        panel.put(44, Icons.close(), UiService::close);
        UiService.open(p, panel);
    }

    private static String capitalize(String s) {
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    public static List<String> tables() {
        return new ArrayList<>(TABLES.keySet());
    }
}
