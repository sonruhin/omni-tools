package com.omnitools.ported;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.world.item.ItemStack;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static com.omnitools.ported.OmniCommand.admin;
import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.fail;
import static com.omnitools.ported.OmniCommand.line;
import static com.omnitools.ported.OmniCommand.lit;
import static com.omnitools.ported.OmniCommand.ok;
import static com.omnitools.ported.OmniCommand.str;

/**
 * /omni shop ... and /omni eco ...
 * Player-facing commands always act as the player who ran the command (taken from the command source),
 * never from an argument, so nobody can act as another player.
 */
final class ShopCmd {
    private static final long MAX_MONEY = 1_000_000_000_000L;
    private static final String[] SET_KEYS = { "tax", "fee", "minprice", "maxprice", "maxlistings", "duration", "confirm", "currency" };

    private ShopCmd() {}

    // ================= shared helpers =================
    private static final class Who {
        final UUID id;
        final String name;

        Who(UUID id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    /** Online player first, else a player known to the economy (has joined before). */
    private static Who resolve(MinecraftServer sv, String name) {
        ServerPlayer p = Mc.playerByName(sv, name);
        if (p != null) return new Who(Mc.uuid(p), Mc.nameOf(p));
        Map.Entry<UUID, Eco.Account> e = Eco.find(name);
        if (e != null) return new Who(e.getKey(), e.getValue().name);
        return null;
    }

    private static SuggestionProvider<CommandSourceStack> playerNames() {
        return (c, b) -> {
            String r = b.getRemainingLowerCase();
            try {
                for (ServerPlayer p : Mc.online(c.getSource().getServer())) {
                    String n = Mc.nameOf(p);
                    if (n.toLowerCase(Locale.ROOT).startsWith(r)) b.suggest(n);
                }
            } catch (Exception ignored) { }
            for (Eco.Account a : Eco.accounts.values()) {
                if (!a.name.isEmpty() && a.name.toLowerCase(Locale.ROOT).startsWith(r)) b.suggest(a.name);
            }
            return b.buildFuture();
        };
    }

    private static SuggestionProvider<CommandSourceStack> shopNames() {
        return (c, b) -> {
            String r = b.getRemainingLowerCase();
            for (String m : Shop.shops) if (m.startsWith(r)) b.suggest(m);
            return b.buildFuture();
        };
    }

    private static SuggestionProvider<CommandSourceStack> listingIds(boolean onlyMine) {
        return (c, b) -> {
            String r = b.getRemainingLowerCase();
            try {
                UUID me = onlyMine ? Mc.uuid(c.getSource().getPlayerOrThrow()) : null;
                for (Shop.Listing l : Shop.listings.values()) {
                    if ((me == null || l.seller.equals(me)) && l.id.startsWith(r)) b.suggest(l.id);
                }
            } catch (Exception ignored) { }
            return b.buildFuture();
        };
    }

    private static SuggestionProvider<CommandSourceStack> setKeys() {
        return (c, b) -> {
            String r = b.getRemainingLowerCase();
            for (String k : SET_KEYS) if (k.startsWith(r)) b.suggest(k);
            return b.buildFuture();
        };
    }

    private static void touch(CommandSourceStack src) { Ticker.touch(src.getServer()); }

    /** Tells a player now, or leaves a notice that is shown when they join. */
    private static void tellOrNotice(MinecraftServer sv, Who to, String text) {
        ServerPlayer p = Mc.playerByUuid(sv, to.id);
        if (p != null) {
            Mc.tell(p, OmniCommand.P + text);
            return;
        }
        Shop.Notice n = new Shop.Notice();
        n.to = to.id;
        n.text = text;
        n.time = System.currentTimeMillis();
        Shop.notices.add(n);
        int count = 0;
        for (Shop.Notice x : Shop.notices) if (x.to.equals(to.id)) count++;
        if (count > 100) {
            for (java.util.Iterator<Shop.Notice> it = Shop.notices.iterator(); it.hasNext(); ) {
                if (it.next().to.equals(to.id)) {
                    it.remove();
                    break;
                }
            }
        }
        Shop.save();
    }

    private static String ago(long ms) {
        long s = Math.max(0, (System.currentTimeMillis() - ms) / 1000);
        if (s < 90) return s + "s ago";
        long m = s / 60;
        if (m < 90) return m + "m ago";
        long h = m / 60;
        if (h < 48) return h + "h ago";
        return (h / 24) + "d ago";
    }

    // ================= ECONOMY =================
    /** name = "money" (players: balance, pay, top) and/or "eco" (operators: give, take, set, reset). */
    static LiteralArgumentBuilder<CommandSourceStack> ecoTree(String name, boolean player, boolean admin) {
        LiteralArgumentBuilder<CommandSourceStack> t = lit(name);
        if (player) {
            t = t
.then(lit("balance").executes(c -> balance(c, null))
                        .then(arg("player", StringArgumentType.word()).suggests(playerNames())
                                .executes(c -> balance(c, str(c, "player")))))
                .then(lit("pay").then(arg("player", StringArgumentType.word()).suggests(playerNames())
                        .then(arg("amount", LongArgumentType.longArg(1, MAX_MONEY)).executes(ShopCmd::pay))))
                .then(lit("top").executes(c -> top(c, 1))
                        .then(arg("page", IntegerArgumentType.integer(1, 1000))
                                .executes(c -> top(c, IntegerArgumentType.getInteger(c, "page")))));
        }
        if (admin) {
            t = t
.then(lit("give").requires(OmniCommand::admin).then(arg("player", StringArgumentType.word()).suggests(playerNames())
                        .then(arg("amount", LongArgumentType.longArg(1, MAX_MONEY)).executes(c -> adminEco(c, "give")))))
                .then(lit("take").requires(OmniCommand::admin).then(arg("player", StringArgumentType.word()).suggests(playerNames())
                        .then(arg("amount", LongArgumentType.longArg(1, MAX_MONEY)).executes(c -> adminEco(c, "take")))))
                .then(lit("set").requires(OmniCommand::admin).then(arg("player", StringArgumentType.word()).suggests(playerNames())
                        .then(arg("amount", LongArgumentType.longArg(0, MAX_MONEY)).executes(c -> adminEco(c, "set")))))
                .then(lit("reset").requires(OmniCommand::admin).then(arg("player", StringArgumentType.word()).suggests(playerNames())
                        .executes(c -> adminEco(c, "reset"))));
        }
        return t;
    }

    private static int balance(CommandContext<CommandSourceStack> c, String name) {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        MinecraftServer sv = src.getServer();
        touch(src);
        if (name == null) {
            ServerPlayer me;
            try {
                me = src.getPlayerOrThrow();
            } catch (CommandSyntaxException e) {
                return fail(src, "The console has no balance. Use /omni eco balance <player>.");
            }
            ok(src, "Your balance: \u00a76" + Settings.money(Eco.account(Mc.uuid(me), Mc.nameOf(me)).bal));
            return 1;
        }
        Who w = resolve(sv, name);
        if (w == null) return fail(src, "Unknown player: " + name);
        ok(src, "\u00a7e" + w.name + "\u00a77 has \u00a76" + Settings.money(Eco.bal(w.id)));
        return 1;
    }

    private static int pay(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        MinecraftServer sv = src.getServer();
        touch(src);
        ServerPlayer me;
        try {
            me = src.getPlayerOrThrow();
        } catch (CommandSyntaxException e) {
            return fail(src, "Only players can pay. Operators can use /omni eco give.");
        }
        Who to = resolve(sv, str(c, "player"));
        if (to == null) return fail(src, "Unknown player: " + str(c, "player") + ". They must have joined the server before.");
        UUID mine = Mc.uuid(me);
        if (to.id.equals(mine)) return fail(src, "You cannot pay yourself.");
        long amount = LongArgumentType.getLong(c, "amount");
        if (amount < 1) return fail(src, "The amount must be at least 1.");
        String err = Eco.transfer(mine, Mc.nameOf(me), to.id, to.name, amount, "pay");
        if (err != null) return fail(src, err);
        Eco.save();
        Sfx.play(src, "money.pay");
        ok(src, "You paid \u00a7e" + to.name + " \u00a76" + Settings.money(amount) + "\u00a77. New balance: \u00a76" + Settings.money(Eco.bal(mine)));
        tellOrNotice(sv, to, "\u00a7e" + Mc.nameOf(me) + "\u00a77 paid you \u00a76" + Settings.money(amount) + "\u00a77.");
        return 1;
    }

    private static int top(CommandContext<CommandSourceStack> c, int page) {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        List<Map.Entry<UUID, Eco.Account>> all = Eco.top(page * 10);
        int from = (page - 1) * 10;
        if (from >= all.size()) return fail(src, "There is nothing on that page.");
        ok(src, "Richest players (page " + page + "):");
        for (int i = from; i < all.size(); i++) {
            Eco.Account a = all.getValue(i).getValue();
            line(src, "\u00a78" + (i + 1) + ". \u00a7e" + (a.name.isEmpty() ? "?" : a.name) + " \u00a77- \u00a76" + Settings.money(a.bal));
        }
        return all.size() - from;
    }

    private static int adminEco(CommandContext<CommandSourceStack> c, String what) {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        MinecraftServer sv = src.getServer();
        Who w = resolve(sv, str(c, "player"));
        if (w == null) return fail(src, "Unknown player: " + str(c, "player") + ". They must have joined the server before.");
        long amount = what.equals("reset") ? Settings.startingBalance : LongArgumentType.getLong(c, "amount");
        switch (what) {
            case "give":
                if (!Eco.canHold(w.id, amount)) return fail(src, "That would go over the maximum balance (" + Settings.money(Settings.maxBalance) + ").");
                Eco.add(w.id, w.name, amount, "admin_give");
                break;
            case "take":
                if (!Eco.take(w.id, w.name, amount, "admin_take")) return fail(src, w.name + " only has " + Settings.money(Eco.bal(w.id)) + ". Use set to go lower.");
                break;
            default:
                Eco.set(w.id, w.name, amount, "admin_" + what);
                break;
        }
        Eco.save();
        ok(src, "\u00a7e" + w.name + "\u00a77 now has \u00a76" + Settings.money(Eco.bal(w.id)) + "\u00a77.");
        ServerPlayer p = Mc.playerByUuid(sv, w.id);
        if (p != null) Mc.tell(p, OmniCommand.P + "Your balance is now \u00a76" + Settings.money(Eco.bal(w.id)) + "\u00a77.");
        return 1;
    }

    // ================= SHOP =================
    /** player = the shopping commands, admin = operator tools. */
    static LiteralArgumentBuilder<CommandSourceStack> shopTree(String name, boolean player, boolean admin) {
        LiteralArgumentBuilder<CommandSourceStack> t = lit(name);
        if (player) {
            t = t
                .executes(c -> open(c, Shop.MAIN))
                .then(lit("open").executes(c -> open(c, Shop.MAIN))
                        .then(arg("shop", StringArgumentType.word()).suggests(shopNames())
                                .executes(c -> open(c, Store.norm(str(c, "shop"))))))
                .then(lit("search").then(arg("text", StringArgumentType.greedyString()).executes(ShopCmd::search)))
                .then(lit("seller").then(arg("name", StringArgumentType.word()).suggests(playerNames()).executes(ShopCmd::seller)))
                .then(lit("sell").executes(ShopCmd::sellGui)
                        .then(arg("price", LongArgumentType.longArg(1, MAX_MONEY)).executes(c -> sellHand(c, false))
                                .then(arg("amount", IntegerArgumentType.integer(1, 99)).executes(c -> sellHand(c, true)))))
                .then(lit("list").executes(ShopCmd::sellGui) // same as sell: lists the item in your hand for a price
                        .then(arg("price", LongArgumentType.longArg(1, MAX_MONEY)).executes(c -> sellHand(c, false))
                                .then(arg("amount", IntegerArgumentType.integer(1, 99)).executes(c -> sellHand(c, true)))))
                .then(lit("mine").executes(ShopCmd::mine))
                .then(lit("claim").executes(ShopCmd::claim))
                .then(lit("history").executes(ShopCmd::history))
                .then(lit("price").then(arg("id", StringArgumentType.word()).suggests(listingIds(true))
                        .then(arg("price", LongArgumentType.longArg(1, MAX_MONEY)).executes(ShopCmd::price))))
                .then(lit("cancel").then(arg("id", StringArgumentType.word()).suggests(listingIds(true)).executes(ShopCmd::cancel)));
        }
        if (admin) {
            t = t
                .then(lit("list").requires(OmniCommand::admin).executes(c -> adminList(c, null))
                        .then(arg("player", StringArgumentType.word()).suggests(playerNames())
                                .executes(c -> adminList(c, str(c, "player")))))
                .then(lit("remove").requires(OmniCommand::admin)
                        .then(arg("id", StringArgumentType.word()).suggests(listingIds(false)).executes(ShopCmd::adminRemove)))
                .then(lit("log").requires(OmniCommand::admin).executes(c -> adminLog(c, 10))
                        .then(arg("n", IntegerArgumentType.integer(1, 50)).executes(c -> adminLog(c, IntegerArgumentType.getInteger(c, "n")))))
                .then(lit("create").requires(OmniCommand::admin)
                        .then(arg("name", StringArgumentType.word()).executes(ShopCmd::adminCreate)))
                .then(lit("delete").requires(OmniCommand::admin)
                        .then(arg("name", StringArgumentType.word()).suggests(shopNames()).executes(ShopCmd::adminDelete)))
                .then(lit("blacklist").requires(OmniCommand::admin)
                        .then(lit("add").then(arg("item", StringArgumentType.greedyString()).executes(c -> blacklist(c, "add"))))
                        .then(lit("remove").then(arg("item", StringArgumentType.greedyString()).executes(c -> blacklist(c, "remove"))))
                        .then(lit("list").executes(c -> blacklist(c, "list"))))
                .then(lit("set").requires(OmniCommand::admin)
                        .then(arg("key", StringArgumentType.word()).suggests(setKeys())
                                .then(arg("value", StringArgumentType.greedyString()).executes(ShopCmd::adminSet))))
                .then(lit("settings").requires(OmniCommand::admin).executes(ShopCmd::adminSettings))
                .then(lit("limit").requires(OmniCommand::admin)
                        .then(arg("player", StringArgumentType.word()).suggests(playerNames())
                                .then(arg("value", StringArgumentType.word()).executes(ShopCmd::adminLimit))))
                .then(lit("sweep").requires(OmniCommand::admin).executes(ShopCmd::adminSweep));
        }
        return t;
    }

    private static ServerPlayer player(CommandSourceStack src) {
        try {
            return src.getPlayerOrThrow();
        } catch (CommandSyntaxException e) {
            fail(src, "Only players can use this command.");
            return null;
        }
    }

    private static int open(CommandContext<CommandSourceStack> c, String shop) {
        if (Ext2.shopBlocked(c.getSource())) return 0;
        CommandSourceStack src = c.getSource();
        Store.ensure();
        ServerPlayer p = player(src);
        if (p == null) return 0;
        if (!Shop.shops.contains(shop)) return fail(src, "That shop does not exist.");
        touch(src);
        ShopGui.State st = new ShopGui.State();
        st.shop = shop;
        if (ShopGui.openBrowse(src.getServer(), p, st) == null) return fail(src, "Could not open the shop (see logs\\latest.log).");
        return 1;
    }

    private static int search(CommandContext<CommandSourceStack> c) {
        if (Ext2.shopBlocked(c.getSource())) return 0;
        CommandSourceStack src = c.getSource();
        Store.ensure();
        ServerPlayer p = player(src);
        if (p == null) return 0;
        touch(src);
        ShopGui.State st = new ShopGui.State();
        st.search = str(c, "text").trim().toLowerCase(Locale.ROOT);
        if (ShopGui.openBrowse(src.getServer(), p, st) == null) return fail(src, "Could not open the shop (see logs\\latest.log).");
        return 1;
    }

    private static int seller(CommandContext<CommandSourceStack> c) {
        if (Ext2.shopBlocked(c.getSource())) return 0;
        CommandSourceStack src = c.getSource();
        Store.ensure();
        ServerPlayer p = player(src);
        if (p == null) return 0;
        touch(src);
        ShopGui.State st = new ShopGui.State();
        st.sellerName = str(c, "name");
        if (ShopGui.openBrowse(src.getServer(), p, st) == null) return fail(src, "Could not open the shop (see logs\\latest.log).");
        return 1;
    }

    private static int sellGui(CommandContext<CommandSourceStack> c) {
        if (Ext2.shopBlocked(c.getSource())) return 0;
        CommandSourceStack src = c.getSource();
        Store.ensure();
        ServerPlayer p = player(src);
        if (p == null) return 0;
        touch(src);
        if (ShopGui.openSell(src.getServer(), p, new ShopGui.State()) == null) return fail(src, "Could not open the sell menu (see logs\\latest.log).");
        return 1;
    }

    private static int sellHand(CommandContext<CommandSourceStack> c, boolean withAmount) {
        if (Ext2.shopBlocked(c.getSource())) return 0;
        CommandSourceStack src = c.getSource();
        Store.ensure();
        ServerPlayer p = player(src);
        if (p == null) return 0;
        touch(src);
        MinecraftServer sv = src.getServer();
        ItemStack live = Mc.mainHand(p);
        if (Mc.empty(live)) return fail(src, "You are not holding anything to sell.");
        int amount = withAmount ? IntegerArgumentType.getInteger(c, "amount") : Mc.count(live);
        long price = LongArgumentType.getLong(c, "price");
        String label = Mc.itemName(live) + (amount > 1 ? " x" + amount : "");
        String err = Shop.sell(sv, p, live, amount, price, Shop.MAIN);
        if (err != null) return fail(src, err);
        long tax = price * Settings.taxPercent / 100;
        ok(src, "Listed \u00a7f" + label + "\u00a77 for \u00a76" + Settings.money(price) + "\u00a77. You will receive \u00a76"
                + Settings.money(price - tax) + "\u00a77 when it sells. Browse with \u00a7e/" + Settings.cmd("shop") + "\u00a77.");
        Mc.sound(sv, p, "minecraft:entity.experience_orb.pickup");
        return 1;
    }

    private static int mine(CommandContext<CommandSourceStack> c) {
        if (Ext2.shopBlocked(c.getSource())) return 0;
        CommandSourceStack src = c.getSource();
        Store.ensure();
        ServerPlayer p = player(src);
        if (p == null) return 0;
        touch(src);
        if (ShopGui.openMine(src.getServer(), p, new ShopGui.State()) == null) return fail(src, "Could not open the menu (see logs\\latest.log).");
        return 1;
    }

    private static int claim(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        ServerPlayer p = player(src);
        if (p == null) return 0;
        touch(src);
        if (ShopGui.openClaim(src.getServer(), p, new ShopGui.State()) == null) return fail(src, "Could not open the menu (see logs\\latest.log).");
        return 1;
    }

    private static int history(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        ServerPlayer p = player(src);
        if (p == null) return 0;
        UUID me = Mc.uuid(p);
        int shown = 0;
        for (int i = Shop.history.size() - 1; i >= 0 && shown < 10; i--) {
            Shop.Sale s = Shop.history.getValue(i);
            if (!s.seller.equals(me)) continue;
            if (shown == 0) ok(src, "Your last sales:");
            line(src, "\u00a78#" + s.id + " \u00a7f" + Shop.pretty(s.itemId) + (s.count > 1 ? " x" + s.count : "") + " \u00a77for \u00a76"
                    + Settings.money(s.price) + (s.tax > 0 ? " \u00a78(tax " + Settings.money(s.tax) + ")" : "") + " \u00a77to \u00a7e" + s.buyerName
                    + " \u00a78" + ago(s.time));
            shown++;
        }
        if (shown == 0) return fail(src, "You have not sold anything yet.");
        return shown;
    }

    private static int price(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        ServerPlayer p = player(src);
        if (p == null) return 0;
        String id = str(c, "id");
        long price = LongArgumentType.getLong(c, "price");
        String err = Shop.setPrice(p, id, price, admin(src));
        if (err != null) return fail(src, err);
        ok(src, "Listing \u00a7f#" + id + "\u00a77 now costs \u00a76" + Settings.money(price) + "\u00a77.");
        return 1;
    }

    private static int cancel(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        ServerPlayer p = player(src);
        if (p == null) return 0;
        String id = str(c, "id");
        String err = Shop.cancel(src.getServer(), p, id, admin(src));
        if (err != null) return fail(src, err);
        ok(src, "Listing \u00a7f#" + id + "\u00a77 cancelled. The item went back to you (or to your claim box).");
        return 1;
    }

    // ----- operators -----
    private static int adminList(CommandContext<CommandSourceStack> c, String player) {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        int n = 0;
        for (Shop.Listing l : Shop.listings.values()) {
            if (player != null && !l.sellerName.equalsIgnoreCase(player)) continue;
            if (n == 0) ok(src, "Active listings" + (player != null ? " nullToEmpty " + player : "") + ":");
            if (n++ >= 25) {
                line(src, "\u00a78...");
                break;
            }
            line(src, "\u00a78#" + l.id + " \u00a7f" + Shop.label(l.item) + " \u00a77for \u00a76" + Settings.money(l.price) + " \u00a77by \u00a7e" + l.sellerName
                    + " \u00a78[" + l.shop + ", " + Shop.timeLeft(l.expires) + "]");
        }
        if (n == 0) return fail(src, "No listings found.");
        return n;
    }

    private static int adminRemove(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        ServerPlayer actor = null;
        try {
            actor = src.getPlayerOrThrow();
        } catch (CommandSyntaxException ignored) { }
        String err = Shop.cancel(src.getServer(), actor, str(c, "id"), true);
        if (err != null) return fail(src, err);
        ok(src, "Listing \u00a7f#" + str(c, "id") + "\u00a77 removed. The item is in the owner's claim box.");
        return 1;
    }

    private static int adminLog(CommandContext<CommandSourceStack> c, int n) {
        CommandSourceStack src = c.getSource();
        List<String> lines = Shop.tailLog(n);
        if (lines.isEmpty()) return fail(src, "The shop log is empty.");
        for (String s : lines) line(src, "\u00a78" + s);
        return lines.size();
    }

    private static int adminCreate(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        String name = Store.norm(str(c, "name"));
        if (!name.matches("[a-z0-9_-]{1,24}")) return fail(src, "Shop names may only use letters, numbers, _ and - (max 24).");
        if (!Shop.shops.add(name)) return fail(src, "That shop already exists.");
        Shop.save();
        ok(src, "Shop \u00a7e" + name + "\u00a77 created. Open it with /omni shop open " + name + ".");
        return 1;
    }

    private static int adminDelete(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        String name = Store.norm(str(c, "name"));
        if (name.equals(Shop.MAIN)) return fail(src, "The main shop cannot be deleted.");
        if (!Shop.shops.contains(name)) return fail(src, "That shop does not exist.");
        for (Shop.Listing l : Shop.listings.values()) {
            if (l.shop.equals(name)) return fail(src, "That shop still has listings. Remove them first.");
        }
        Shop.shops.remove(name);
        Shop.save();
        ok(src, "Shop \u00a7e" + name + "\u00a77 deleted.");
        return 1;
    }

    private static int blacklist(CommandContext<CommandSourceStack> c, String what) {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        if (what.equals("list")) {
            if (Settings.blacklist.isEmpty()) return fail(src, "The blacklist is empty.");
            ok(src, "Blacklisted items (\u00a7f" + Settings.blacklist.size() + "\u00a77): \u00a7e" + String.join("\u00a77, \u00a7e", Settings.blacklist));
            return Settings.blacklist.size();
        }
        String item = str(c, "item").trim().toLowerCase(Locale.ROOT);
        if (item.isEmpty() || item.contains(" ")) return fail(src, "Give one item id, for example minecraft:bedrock (a * wildcard is allowed).");
        if (!item.contains(":")) item = "minecraft:" + item;
        if (what.equals("add")) {
            if (!Settings.blacklist.add(item)) return fail(src, item + " is already blacklisted.");
        } else {
            if (!Settings.blacklist.remove(item)) return fail(src, item + " is not on the blacklist.");
        }
        Settings.save();
        ok(src, "\u00a7e" + item + "\u00a77 " + (what.equals("add") ? "added to" : "removed from") + " the blacklist.");
        return 1;
    }

    private static int adminSet(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        String key = str(c, "key").toLowerCase(Locale.ROOT);
        String val = str(c, "value").trim();
        try {
            switch (key) {
                case "tax": {
                    int v = Integer.parseInt(val);
                    if (v < 0 || v > 100) return fail(src, "Tax must be between 0 and 100.");
                    Settings.taxPercent = v;
                    break;
                }
                case "fee": {
                    long v = Long.parseLong(val);
                    if (v < 0) return fail(src, "The fee cannot be negative.");
                    Settings.listingFee = v;
                    break;
                }
                case "minprice": {
                    long v = Long.parseLong(val);
                    if (v < 1 || v > Settings.maxPrice) return fail(src, "The minimum price must be between 1 and the maximum price.");
                    Settings.minPrice = v;
                    break;
                }
                case "maxprice": {
                    long v = Long.parseLong(val);
                    if (v < Settings.minPrice || v > MAX_MONEY) return fail(src, "The maximum price must be at least the minimum price.");
                    Settings.maxPrice = v;
                    break;
                }
                case "maxlistings": {
                    int v = Integer.parseInt(val);
                    if (v < 1 || v > 1000) return fail(src, "Max listings must be between 1 and 1000.");
                    Settings.maxListings = v;
                    break;
                }
                case "duration": {
                    int v = Integer.parseInt(val);
                    if (v < 1 || v > 24 * 365) return fail(src, "Duration is in hours (1 to 8760).");
                    Settings.durationHours = v;
                    break;
                }
                case "confirm": {
                    if (!val.equalsIgnoreCase("true") && !val.equalsIgnoreCase("false")) return fail(src, "Use true or false.");
                    Settings.confirmPurchase = Boolean.parseBoolean(val);
                    break;
                }
                case "currency": {
                    if (val.isEmpty() || val.length() > 4) return fail(src, "The currency symbol must be 1 to 4 characters.");
                    Settings.symbol = val;
                    break;
                }
                default:
                    return fail(src, "Unknown key. Use: " + String.join(", ", SET_KEYS));
            }
        } catch (NumberFormatException e) {
            return fail(src, "\"" + val + "\" is not a valid number.");
        }
        Settings.save();
        ok(src, "\u00a7e" + key + "\u00a77 set to \u00a7f" + val + "\u00a77.");
        return 1;
    }

    private static int adminSettings(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        ok(src, "Shop settings:");
        line(src, "\u00a77tax: \u00a7f" + Settings.taxPercent + "%  \u00a77fee: \u00a7f" + Settings.money(Settings.listingFee)
                + "  \u00a77minprice: \u00a7f" + Settings.money(Settings.minPrice) + "  \u00a77maxprice: \u00a7f" + Settings.money(Settings.maxPrice));
        line(src, "\u00a77maxlistings: \u00a7f" + Settings.maxListings + "  \u00a77duration: \u00a7f" + Settings.durationHours + "h  \u00a77confirm: \u00a7f"
                + Settings.confirmPurchase + "  \u00a77currency: \u00a7f" + Settings.symbol);
        line(src, "\u00a77shops: \u00a7e" + String.join("\u00a77, \u00a7e", Shop.shops) + "  \u00a77blacklisted items: \u00a7f" + Settings.blacklist.size());
        return 1;
    }

    private static int adminLimit(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        Who w = resolve(src.getServer(), str(c, "player"));
        if (w == null) return fail(src, "Unknown player: " + str(c, "player"));
        String val = str(c, "value").toLowerCase(Locale.ROOT);
        if (val.equals("reset")) {
            Shop.limits.remove(w.id);
            Shop.save();
            ok(src, "\u00a7e" + w.name + "\u00a77 uses the default limit (\u00a7f" + Settings.maxListings + "\u00a77).");
            return 1;
        }
        int n;
        try {
            n = Integer.parseInt(val);
        } catch (NumberFormatException e) {
            return fail(src, "Use a number or \"reset\".");
        }
        if (n < 0 || n > 1000) return fail(src, "The limit must be between 0 and 1000.");
        Shop.limits.put(w.id, n);
        Shop.save();
        ok(src, "\u00a7e" + w.name + "\u00a77 may now have \u00a7f" + n + "\u00a77 active listings.");
        return 1;
    }

    private static int adminSweep(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        int n = Shop.sweep(src.getServer());
        ok(src, n + " expired listing(s) moved to claim boxes.");
        return n;
    }
}
