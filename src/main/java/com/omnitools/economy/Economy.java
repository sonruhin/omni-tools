package com.omnitools.economy;

import com.omnitools.OmniTools;
import com.omnitools.audio.Acoustic;
import com.omnitools.core.Cfg;
import com.omnitools.core.Data;
import com.omnitools.core.JsonFile;
import com.omnitools.core.Log;
import com.omnitools.core.Msg;
import com.omnitools.core.Num;
import com.omnitools.core.Sched;
import com.omnitools.ui.Icons;
import com.omnitools.ui.Panel;
import com.omnitools.ui.UiService;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Coins, bank with interest, pay, baltop, dynamic shop prices and the chest-GUI shop.
 * All money mutations go through {@link #give(Data.PlayerData, double)} / {@link #take}, so no
 * module can create negative balances by accident.
 */
public final class Economy {
    public static final class Market {
        public String item = "minecraft:stone";
        public double factor = 1.0;
        public long updated = System.currentTimeMillis();
    }

    public static final class ShopOffer {
        public final String id;
        public final String item;
        public final int amount;
        public final double basePrice;
        public final boolean sellable;

        public ShopOffer(String id, String item, int amount, double basePrice, boolean sellable) {
            this.id = id;
            this.item = item;
            this.amount = amount;
            this.basePrice = basePrice;
            this.sellable = sellable;
        }
    }

    private static final Map<String, Market> MARKET = new LinkedHashMap<>();
    private static final List<ShopOffer> OFFERS = new ArrayList<>();
    private static Path marketFile;

    private Economy() {}

    public static void init(Path dataDir) {
        marketFile = dataDir.resolve("market.json");
        @SuppressWarnings("unchecked")
        Map<String, Market> raw = JsonFile.load(marketFile, Map.class, LinkedHashMap::new);
        if (raw != null) MARKET.putAll(raw);
        registerOffers();
        Sched.mainEvery(Economy::interestTick, 1200, "economy-interest");
        Sched.mainEvery(() -> saveMarket(false), 6000, "economy-save");
        Log.info("Economy armed: " + OFFERS.size() + " shop offers");
    }

    private static void registerOffers() {
        OFFERS.clear();
        add("stone", Items.STONE, 64, 48, true);
        add("cobble", Items.COBBLESTONE, 64, 32, true);
        add("dirt", Items.DIRT, 64, 16, true);
        add("oak_log", Items.OAK_LOG, 32, 96, true);
        add("sand", Items.SAND, 64, 40, true);
        add("glass", Items.GLASS, 32, 120, true);
        add("coal", Items.COAL, 16, 80, true);
        add("iron", Items.IRON_INGOT, 16, 240, true);
        add("gold", Items.GOLD_INGOT, 8, 320, true);
        add("diamond", Items.DIAMOND, 4, 1600, true);
        add("emerald", Items.EMERALD, 4, 2000, true);
        add("ender_pearl", Items.ENDER_PEARL, 4, 640, true);
        add("bread", Items.BREAD, 16, 64, true);
        add("cooked_beef", Items.COOKED_BEEF, 16, 128, true);
        add("arrow", Items.ARROW, 32, 48, true);
        add("torch", Items.TORCH, 64, 32, true);
        add("bucket", Items.BUCKET, 1, 200, true);
        add("obsidian", Items.OBSIDIAN, 8, 480, true);
        add("glowstone", Items.GLOWSTONE, 8, 400, true);
        add("slime", Items.SLIME_BALL, 8, 260, true);
        add("redstone", Items.REDSTONE, 32, 120, true);
        add("lapis", Items.LAPIS_LAZULI, 16, 320, true);
        add("quartz", Items.QUARTZ, 16, 280, true);
        add("netherite_scrap", Items.NETHERITE_SCRAP, 1, 5000, true);
        add("xp_bottle", Items.EXPERIENCE_BOTTLE, 8, 480, true);
        add("golden_apple", Items.GOLDEN_APPLE, 1, 1200, true);
        add("diamond_sword", Items.DIAMOND_SWORD, 1, 3200, false);
        add("diamond_pickaxe", Items.DIAMOND_PICKAXE, 1, 3000, false);
        add("iron_kit", Items.IRON_CHESTPLATE, 1, 1600, false);
    }

    private static void add(String id, Item item, int amount, double price, boolean sellable) {
        OFFERS.add(new ShopOffer(id, BuiltInRegistries.ITEM.getKey(item).toString(), amount, price, sellable));
    }

    public static double price(String item, boolean buying) {
        double base = 0;
        for (ShopOffer o : OFFERS) if (o.item.equals(item)) base = o.basePrice;
        if (base == 0) return 0;
        Market m = MARKET.computeIfAbsent(item, k -> new Market());
        double f = Math.max(0.25, Math.min(6.0, m.factor));
        double p = base * f;
        return buying ? p * 1.10 : p * 0.85;
    }

    public static void recordTrade(String item, int amount, boolean bought) {
        Cfg.Economy e = Cfg.get().economy;
        if (!e.dynamicPrices) return;
        Market m = MARKET.computeIfAbsent(item, k -> new Market());
        double delta = e.inflationStrength * (amount / 256.0);
        m.factor = Math.max(0.25, Math.min(6.0, m.factor + (bought ? delta : -delta)));
        m.updated = System.currentTimeMillis();
    }

    private static void saveMarket(boolean async) {
        if (marketFile == null) return;
        if (async) JsonFile.saveAsync(marketFile, MARKET);
        else JsonFile.save(marketFile, MARKET);
    }

    public static void give(Data.PlayerData d, double amount) {
        if (amount == 0) return;
        d.coins = Math.max(0, d.coins + amount);
        Data.markDirty();
    }

    public static boolean take(Data.PlayerData d, double amount) {
        if (amount < 0) return false;
        if (d.coins < amount) return false;
        d.coins -= amount;
        Data.markDirty();
        return true;
    }

    public static boolean transfer(Data.PlayerData from, Data.PlayerData to, double amount) {
        if (!take(from, amount)) return false;
        give(to, amount);
        return true;
    }

    public static double balance(UUID id) {
        return Data.get(id).coins;
    }

    public static boolean deposit(ServerPlayer p, double amount) {
        Cfg.Economy e = Cfg.get().economy;
        Data.PlayerData d = Data.get(p);
        if (amount <= 0 || d.bank + amount > e.maxBank) return false;
        if (!take(d, amount)) return false;
        d.bank += amount;
        d.lastInterest = System.currentTimeMillis();
        Data.markDirty();
        return true;
    }

    public static boolean withdraw(ServerPlayer p, double amount) {
        Data.PlayerData d = Data.get(p);
        if (amount <= 0 || d.bank < amount) return false;
        d.bank -= amount;
        give(d, amount);
        Data.markDirty();
        return true;
    }

    private static void interestTick() {
        Cfg.Economy e = Cfg.get().economy;
        if (!e.enabled || !e.bankInterest) return;
        long now = System.currentTimeMillis();
        for (Data.PlayerData d : Data.all().values()) {
            if (d.bank <= 0) continue;
            long elapsed = now - d.lastInterest;
            if (elapsed < 60_000L) continue;
            double hours = elapsed / 3_600_000.0;
            double interest = Math.min(d.bank * 0.05, d.bank * e.interestRatePerHour * hours);
            if (interest > 0.01) {
                d.bank = Math.min(e.maxBank, d.bank + interest);
                d.lastInterest = now;
                Data.markDirty();
            }
        }
    }

    public static void openShop(ServerPlayer p) {
        openShop(p, 0);
    }

    public static void openShop(ServerPlayer p, int page) {
        Panel panel = Panel.of("&8&lOmniTools &8» &7Shop", 6);
        panel.fill(Icons.filler());
        Data.PlayerData d = Data.get(p);
        panel.put(4, Icons.of(Items.GOLD_INGOT, "&6&lYour balance: &f" + Cfg.get().economy.symbol + Num.fmt(d.coins),
                "&7Buy clicks: pay listed price", "&7Sell clicks (right side): 85% price"));
        int perPage = 28;
        int start = page * perPage;
        int slot = 10;
        for (int i = start; i < Math.min(OFFERS.size(), start + perPage); i++) {
            ShopOffer o = OFFERS.get(i);
            ItemStack icon = stackOf(o);
            double buy = price(o.item, true);
            double sell = price(o.item, false);
            List<String> lore = new ArrayList<>();
            lore.add("&7Buy: &6" + Cfg.get().economy.symbol + Num.fmt(buy));
            if (o.sellable) lore.add("&7Sell: &6" + Cfg.get().economy.symbol + Num.fmt(sell));
            lore.add("&8Click: buy " + o.amount);
            lore.add("&8Shift-click: sell " + o.amount);
            panel.put(slot, Icons.of(icon, "&f" + pretty(o.item), lore.toArray(new String[0])), p2 -> {
                Data.PlayerData pd = Data.get(p2);
                if (!take(pd, buy)) {
                    p2.sendSystemMessage(Msg.c("&cNot enough coins."));
                    Acoustic.play(p2, Acoustic.Cue.ERROR);
                    return;
                }
                ItemStack bought = stackOf(o);
                if (!p2.getInventory().add(bought)) p2.drop(bought, false);
                recordTrade(o.item, o.amount, true);
                Acoustic.play(p2, Acoustic.Cue.ACTION_SUCCESS);
                p2.sendSystemMessage(Msg.c("&aBought &f" + o.amount + "x " + pretty(o.item) + " &7for &6"
                        + Cfg.get().economy.symbol + Num.fmt(buy)));
                openShop(p2, page);
            });
            if (o.sellable) {
                int sellSlot = slot + 9;
                panel.put(sellSlot, Icons.of(Items.HOPPER, "&a&lSell &f" + o.amount + "x " + pretty(o.item),
                        "&7Price: &6" + Cfg.get().economy.symbol + Num.fmt(sell),
                        "&8Click to sell from your inventory"), p2 -> sell(p2, o, page));
            }
            slot++;
            if ((slot - 10) % 7 == 0) slot += 2;
        }
        if (page > 0) panel.put(45, Icons.prev(), p2 -> openShop(p2, page - 1));
        if (start + perPage < OFFERS.size()) panel.put(53, Icons.next(), p2 -> openShop(p2, page + 1));
        panel.put(49, Icons.close(), UiService::close);
        UiService.open(p, panel);
    }

    private static void sell(ServerPlayer p, ShopOffer o, int page) {
        Data.PlayerData d = Data.get(p);
        Item item = BuiltInRegistries.ITEM.getValue(Identifier.parse(o.item));
        int have = 0;
        for (ItemStack s : p.getInventory().getNonEquipmentItems()) if (s.is(item)) have += s.getCount();
        if (have < o.amount) {
            p.sendSystemMessage(Msg.c("&cYou need " + o.amount + "x " + pretty(o.item) + " to sell."));
            Acoustic.play(p, Acoustic.Cue.ERROR);
            return;
        }
        int left = o.amount;
        for (int i = 0; i < p.getInventory().getNonEquipmentItems().size() && left > 0; i++) {
            ItemStack s = p.getInventory().getNonEquipmentItems().get(i);
            if (!s.is(item)) continue;
            int take = Math.min(left, s.getCount());
            s.shrink(take);
            left -= take;
        }
        double gain = price(o.item, false);
        give(d, gain);
        recordTrade(o.item, o.amount, false);
        p.sendSystemMessage(Msg.c("&aSold &f" + o.amount + "x " + pretty(o.item) + " &7for &6"
                + Cfg.get().economy.symbol + Num.fmt(gain)));
        Acoustic.play(p, Acoustic.Cue.ACTION_SUCCESS);
        openShop(p, page);
    }

    private static ItemStack stackOf(ShopOffer o) {
        Item item = BuiltInRegistries.ITEM.getValue(Identifier.parse(o.item));
        return new ItemStack(item, Math.max(1, Math.min(64, o.amount)));
    }

    private static String pretty(String id) {
        String p = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
        return Character.toUpperCase(p.charAt(0)) + p.substring(1).replace('_', ' ');
    }

    public static void openBaltop(ServerPlayer p) {
        openBaltop(p, 0);
    }

    public static void openBaltop(ServerPlayer p, int page) {
        Panel panel = Panel.of("&8&lOmniTools &8» &7Richest players", 6);
        panel.fill(Icons.filler());
        List<Map.Entry<UUID, Data.PlayerData>> list = new ArrayList<>(Data.all().entrySet());
        list.sort(Comparator.comparingDouble((Map.Entry<UUID, Data.PlayerData> e) -> e.getValue().coins).reversed());
        int perPage = 28;
        int start = page * perPage;
        int slot = 10;
        for (int i = start; i < Math.min(list.size(), start + perPage); i++) {
            var e = list.get(i);
            String name = e.getValue().name.isBlank() ? e.getKey().toString().substring(0, 8) : e.getValue().name;
            panel.put(slot++, Icons.of(Items.PLAYER_HEAD, "&6#" + (i + 1) + " &f" + name,
                    "&7Coins: &6" + Cfg.get().economy.symbol + Num.fmt(e.getValue().coins),
                    "&7Bank: &6" + Cfg.get().economy.symbol + Num.fmt(e.getValue().bank)));
            if ((slot - 10) % 7 == 0) slot += 2;
        }
        if (page > 0) panel.put(45, Icons.prev(), p2 -> openBaltop(p2, page - 1));
        if (start + perPage < list.size()) panel.put(53, Icons.next(), p2 -> openBaltop(p2, page + 1));
        panel.put(49, Icons.close(), UiService::close);
        UiService.open(p, panel);
    }

    public static List<ShopOffer> offers() {
        return OFFERS;
    }

    public static void shutdown() {
        saveMarket(false);
    }
}
