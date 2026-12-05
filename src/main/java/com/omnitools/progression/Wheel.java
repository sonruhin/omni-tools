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

import java.util.List;
import java.util.Random;

/** Daily lucky wheel: weighted slices, spinning animation and a persisted 24h cooldown. */
public final class Wheel {
    public static final class Slice {
        public final String label;
        public final int weight;
        public final int coins;
        public final int shards;
        public final ItemStack item;

        Slice(String label, int weight, int coins, int shards, ItemStack item) {
            this.label = label;
            this.weight = weight;
            this.coins = coins;
            this.shards = shards;
            this.item = item;
        }
    }

    private static final List<Slice> SLICES = List.of(
            new Slice("250 coins", 30, 250, 0, null),
            new Slice("500 coins", 22, 500, 0, null),
            new Slice("1000 coins", 14, 1000, 0, null),
            new Slice("2 shards", 14, 0, 2, null),
            new Slice("8 diamonds", 8, 0, 0, new ItemStack(Items.DIAMOND, 8)),
            new Slice("5 shards", 6, 0, 5, null),
            new Slice("5000 coins", 4, 5000, 0, null),
            new Slice("1 netherite scrap", 2, 0, 0, new ItemStack(Items.NETHERITE_SCRAP)));

    private static final Random RNG = new Random();

    private Wheel() {}

    public static void init() {
        Log.info("Lucky wheel armed: " + SLICES.size() + " slices");
    }

    public static void open(ServerPlayer p) {
        open(p, false, 0);
    }

    private static void open(ServerPlayer p, boolean spinning, int frame) {
        Panel panel = Panel.of("&8&lOmniTools &8» &6Lucky Wheel", 5);
        panel.fill(Icons.filler());
        Data.PlayerData d = Data.get(p);
        Slice center = spinning ? SLICES.get(frame % SLICES.size()) : null;
        panel.put(13, center == null
                        ? Icons.of(Items.GOLD_BLOCK, "&6&lDaily Wheel", "&7One spin every 24 hours", "&eClick SPIN")
                        : Icons.of(center.item == null ? new ItemStack(Items.GOLD_INGOT) : center.item,
                        "&6&l" + center.label, "&8Spinning..."),
                p2 -> {
                    if (!spinning) spin(p2);
                });
        int slot = 10;
        for (Slice s : SLICES) {
            if (slot == 13) slot++;
            if (slot > 16) break;
            panel.put(slot++, Icons.of(s.item == null ? new ItemStack(Items.GOLD_NUGGET) : s.item, "&7" + s.label,
                    "&8Chance: " + s.weight + "/100"));
        }
        if (!spinning) {
            boolean ready = d.cooldownReady("wheel", 24 * 3_600_000L);
            panel.put(31, Icons.of(ready ? Items.LIME_DYE : Items.GRAY_DYE,
                    ready ? "&aReady to spin" : "&cAlready spun today",
                    ready ? "&7Good luck!" : "&7Come back tomorrow"));
        }
        panel.put(36, Icons.back(), UiService::close);
        panel.put(44, Icons.close(), UiService::close);
        UiService.open(p, panel);
    }

    private static void spin(ServerPlayer p) {
        if (!Cfg.get().progression.wheel) {
            p.sendSystemMessage(Msg.c("&cThe wheel is disabled."));
            return;
        }
        Data.PlayerData d = Data.get(p);
        if (!d.cooldownReady("wheel", 24 * 3_600_000L)) {
            p.sendSystemMessage(Msg.c("&cYou already spun today."));
            return;
        }
        d.markCooldown("wheel");
        Data.markDirty();
        animate(p, 0);
    }

    private static void animate(ServerPlayer p, int frame) {
        if (frame < 24) {
            open(p, true, frame);
            Acoustic.play(p, Acoustic.Cue.SLIDER_TICK);
            Sched.mainLater(() -> animate(p, frame + 1), 2);
            return;
        }
        Slice win = roll();
        Data.PlayerData d = Data.get(p);
        Economy.give(d, win.coins);
        d.shards += win.shards;
        if (win.item != null && !p.getInventory().add(win.item.copy())) p.drop(win.item.copy(), false);
        BattlePass.addXp(p, 25, "lucky wheel");
        Data.markDirty();
        Panel panel = Panel.of("&8&lOmniTools &8» &aYou won!", 3);
        panel.fill(Icons.filler());
        panel.put(13, Icons.of(win.item == null ? new ItemStack(Items.GOLD_INGOT) : win.item,
                "&a&l" + win.label,
                win.coins > 0 ? "&7Coins: &6" + Num.fmt(win.coins) : "&7Shards: &b" + win.shards));
        panel.put(22, Icons.close(), UiService::close);
        UiService.open(p, panel);
        p.sendSystemMessage(Msg.c("&6Wheel &7» &f" + win.label));
        Acoustic.play(p, Acoustic.Cue.CHIME);
    }

    private static Slice roll() {
        int total = 0;
        for (Slice s : SLICES) total += s.weight;
        int r = RNG.nextInt(total);
        for (Slice s : SLICES) {
            r -= s.weight;
            if (r < 0) return s;
        }
        return SLICES.get(0);
    }
}
