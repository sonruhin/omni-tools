package com.omnitools.economy;

import com.omnitools.audio.Acoustic;
import com.omnitools.core.Cfg;
import com.omnitools.core.Data;
import com.omnitools.core.ItemCodec;
import com.omnitools.core.JsonFile;
import com.omnitools.core.Log;
import com.omnitools.core.Msg;
import com.omnitools.core.Num;
import com.omnitools.core.Sched;
import com.omnitools.ui.Icons;
import com.omnitools.ui.Panel;
import com.omnitools.ui.UiService;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Auction house: list, bid, buyout, tax and expiry, persisted in auction.json. */
public final class Auction {
    public static final class Entry {
        public String id = UUID.randomUUID().toString();
        public String sellerId = "";
        public String sellerName = "";
        public String itemData = "";
        public String itemName = "?";
        public int amount = 1;
        public double price = 100;
        public long createdAt = System.currentTimeMillis();
        public long expiresAt = createdAt + 48 * 3_600_000L;
        public String bidderId = "";
        public String bidderName = "";
        public double bid = 0;
    }

    private static final List<Entry> ENTRIES = new ArrayList<>();
    private static Path file;

    private Auction() {}

    public static void init(Path dataDir) {
        file = dataDir.resolve("auction.json");
        @SuppressWarnings("unchecked")
        List<Entry> raw = JsonFile.load(file, List.class, ArrayList::new);
        if (raw != null) {
            ENTRIES.clear();
            ENTRIES.addAll(raw);
        }
        Sched.mainEvery(Auction::expireTick, 1200, "auction-expire");
        Log.info("Auction house armed: " + ENTRIES.size() + " listings");
    }

    public static boolean list(ServerPlayer p, ItemStack stack, double price) {
        Cfg.Economy e = Cfg.get().economy;
        if (!e.auctionEnabled) return false;
        if (stack.isEmpty() || price <= 0) return false;
        Entry en = new Entry();
        en.sellerId = p.getUUID().toString();
        en.sellerName = p.getName().getString();
        en.itemData = ItemCodec.encode(stack);
        en.itemName = stack.getHoverName().getString();
        en.amount = stack.getCount();
        en.price = price;
        en.createdAt = System.currentTimeMillis();
        en.expiresAt = en.createdAt + e.auctionHours * 3_600_000L;
        if (en.itemData.isBlank()) return false;
        stack.setCount(0);
        ENTRIES.add(en);
        save();
        return true;
    }

    public static boolean buy(ServerPlayer p, Entry en) {
        Data.PlayerData buyer = Data.get(p);
        if (buyer.coins < en.price) return false;
        if (en.sellerId.equals(p.getUUID().toString())) return false;
        ItemStack stack = ItemCodec.decode(en.itemData);
        if (stack.isEmpty()) return false;
        if (!Economy.take(buyer, en.price)) return false;
        double tax = en.price * Cfg.get().economy.auctionTax;
        UUID seller = parse(en.sellerId);
        if (seller != null) Economy.give(Data.get(seller), en.price - tax);
        if (!p.getInventory().add(stack)) p.drop(stack, false);
        ENTRIES.remove(en);
        save();
        return true;
    }

    public static boolean bid(ServerPlayer p, Entry en, double amount) {
        if (amount <= Math.max(en.bid, en.price * 0.5)) return false;
        Data.PlayerData bidder = Data.get(p);
        if (bidder.coins < amount) return false;
        if (!Economy.take(bidder, amount)) return false;
        UUID old = parse(en.bidderId);
        if (old != null) Economy.give(Data.get(old), en.bid);
        en.bid = amount;
        en.bidderId = p.getUUID().toString();
        en.bidderName = p.getName().getString();
        save();
        return true;
    }

    public static void open(ServerPlayer p) {
        Cfg.get().economy.auctionEnabled = Cfg.get().economy.auctionEnabled;
        open(p, 0);
    }

    public static void open(ServerPlayer p, int page) {
        Panel panel = Panel.of("&f&lOMNITOOLS &8» &bAuction House", 6);
        panel.fill(Icons.filler());
        Data.PlayerData d = Data.get(p);
        panel.put(4, Icons.of(Items.GOLD_INGOT, "&6&lBalance: &f" + Num.fmt(d.coins),
                "&7Listings: &f" + ENTRIES.size(),
                "&7Tax: &f" + Math.round(Cfg.get().economy.auctionTax * 100) + "%"));
        panel.put(8, Icons.of(Items.WRITABLE_BOOK, "&a&lSell held item",
                "&7Hold an item and click here",
                "&7Price prompt: type /ah sell <price>"), p2 ->
                p2.sendSystemMessage(Msg.c("&7Hold the item, then use &f/ah sell <price>&7. GUI listing uses 100 by default.")));
        int perPage = 28;
        int start = page * perPage;
        int slot = 10;
        List<Entry> list = new ArrayList<>(ENTRIES);
        list.sort((a, b) -> Long.compare(a.expiresAt, b.expiresAt));
        for (int i = start; i < Math.min(list.size(), start + perPage); i++) {
            Entry en = list.get(i);
            ItemStack icon = ItemCodec.decode(en.itemData);
            if (icon.isEmpty()) icon = new ItemStack(Items.BARRIER);
            long left = Math.max(0, en.expiresAt - System.currentTimeMillis()) / 60_000L;
            List<String> lore = new ArrayList<>();
            lore.add("&7Seller: &f" + en.sellerName);
            lore.add("&7Price: &6" + Num.fmt(en.price));
            if (en.bid > 0) lore.add("&7Top bid: &6" + Num.fmt(en.bid) + " &7by &f" + en.bidderName);
            lore.add("&7Expires in: &f" + Num.duration(left * 60));
            lore.add(en.bid > 0 ? "&8Click: bid " + Num.fmt(en.bid + Math.max(10, en.bid * 0.1)) : "&8Click: buy out");
            panel.put(slot, Icons.of(icon, "&f" + en.itemName + " &7x" + en.amount, lore.toArray(new String[0])), p2 -> {
                if (en.sellerId.equals(p2.getUUID().toString())) {
                    p2.sendSystemMessage(Msg.c("&cYou cannot buy your own listing."));
                    return;
                }
                if (en.bid > 0) {
                    double next = Math.max(en.bid + 10, en.bid * 1.1);
                    if (bid(p2, en, next)) {
                        p2.sendSystemMessage(Msg.c("&aBid placed: &6" + Num.fmt(next)));
                        Acoustic.play(p2, Acoustic.Cue.ACTION_SUCCESS);
                    } else {
                        p2.sendSystemMessage(Msg.c("&cNot enough coins for that bid."));
                        Acoustic.play(p2, Acoustic.Cue.ERROR);
                    }
                } else if (buy(p2, en)) {
                    p2.sendSystemMessage(Msg.c("&aBought &f" + en.itemName + " &7for &6" + Num.fmt(en.price)));
                    Acoustic.play(p2, Acoustic.Cue.CHIME);
                } else {
                    p2.sendSystemMessage(Msg.c("&cPurchase failed (coins or item)."));
                    Acoustic.play(p2, Acoustic.Cue.ERROR);
                }
                open(p2, page);
            });
            slot++;
            if ((slot - 10) % 7 == 0) slot += 2;
        }
        if (page > 0) panel.put(45, Icons.prev(), p2 -> open(p2, page - 1));
        if (start + perPage < ENTRIES.size()) panel.put(53, Icons.next(), p2 -> open(p2, page + 1));
        panel.put(49, Icons.close(), UiService::close);
        UiService.open(p, panel);
    }

    private static void expireTick() {
        long now = System.currentTimeMillis();
        boolean changed = false;
        Iterator<Entry> it = ENTRIES.iterator();
        while (it.hasNext()) {
            Entry en = it.next();
            if (en.expiresAt > now) continue;
            it.remove();
            changed = true;
            MinecraftServer server = com.omnitools.OmniTools.server();
            UUID seller = parse(en.sellerId);
            ServerPlayer online = seller == null ? null : server.getPlayerList().getPlayer(seller);
            double payout = en.bid > 0 ? en.bid * (1 - Cfg.get().economy.auctionTax) : 0;
            if (seller != null && payout > 0) Economy.give(Data.get(seller), payout);
            if (online != null) {
                online.sendSystemMessage(Msg.c("&7Your auction of &f" + en.itemName + " &7ended. Payout: &6"
                        + Num.fmt(payout)));
                ItemStack leftover = ItemCodec.decode(en.itemData);
                if (payout == 0 && !leftover.isEmpty()) {
                    if (!online.getInventory().add(leftover)) online.drop(leftover, false);
                }
            }
        }
        if (changed) save();
    }

    public static List<Entry> entries() {
        return ENTRIES;
    }

    public static void save() {
        if (file != null) JsonFile.saveAsync(file, ENTRIES);
    }

    private static UUID parse(String s) {
        try {
            return UUID.fromString(s);
        } catch (Exception e) {
            return null;
        }
    }
}
