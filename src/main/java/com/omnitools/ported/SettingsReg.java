package com.omnitools.ported;

import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.function.Supplier;

/** Settings that an operator can read and change in game (/omni admin settings). Every number has a range. */
final class SettingsReg {
    static final class E {
        String key, kind;
        long min, max;
        Supplier<String> getValue;
        java.util.function.Function<String, String> set; // returns an error text or null
        Runnable saver; // saves the module's own file after a change (null = Settings.save() covers it)
        long step; // panel step for numbers (0 = automatic)
    }

    static final Map<String, E> ALL = new TreeMap<>();

    private SettingsReg() {}

    private static void num(String key, long min, long max, Supplier<Long> getValue, LongConsumer set) {
        E e = new E();
        e.key = key;
        e.kind = "number " + min + ".." + max;
        e.min = min;
        e.max = max;
        e.getValue = () -> String.valueOf(getValue.getValue());
        e.set = v -> {
            try {
                long n = Long.parseLong(v.trim());
                if (n < min || n > max) return "The value must be " + min + " to " + max + ".";
                set.accept(n);
                return null;
            } catch (NumberFormatException x) {
                return "A whole number is required.";
            }
        };
        ALL.put(key, e);
    }

    private static void bool(String key, Supplier<Boolean> getValue, Consumer<Boolean> set) {
        E e = new E();
        e.key = key;
        e.kind = "true/false";
        e.getValue = () -> String.valueOf(getValue.getValue());
        e.set = v -> {
            String t = v.trim().toLowerCase();
            if (!t.equals("true") && !t.equals("false") && !t.equals("on") && !t.equals("off")) return "Use true or false.";
            set.accept(t.equals("true") || t.equals("on"));
            return null;
        };
        ALL.put(key, e);
    }

    static {
        num("economy.startingBalance", 0, 1_000_000_000_000_000L, () -> Settings.startingBalance, v -> Settings.startingBalance = v);
        num("economy.maxBalance", 1, 1_000_000_000_000_000L, () -> Settings.maxBalance, v -> Settings.maxBalance = v);
        num("shop.listingFee", 0, 1_000_000_000_000L, () -> Settings.listingFee, v -> Settings.listingFee = v);
        num("shop.salesTaxPercent", 0, 100, () -> (long) Settings.taxPercent, v -> Settings.taxPercent = (int) v);
        num("shop.minPrice", 1, 1_000_000_000_000_000L, () -> Settings.minPrice, v -> Settings.minPrice = v);
        num("shop.maxPrice", 1, 1_000_000_000_000_000L, () -> Settings.maxPrice, v -> Settings.maxPrice = v);
        num("shop.maxListingsPerPlayer", 1, 1000, () -> (long) Settings.maxListings, v -> Settings.maxListings = (int) v);
        num("shop.listingDurationHours", 1, 8760, () -> (long) Settings.durationHours, v -> Settings.durationHours = (int) v);
        bool("shop.confirmPurchase", () -> Settings.confirmPurchase, v -> Settings.confirmPurchase = v);
        num("shop.maxClaimsPerPlayer", 1, 10000, () -> (long) Settings.maxClaims, v -> Settings.maxClaims = (int) v);
        bool("shop.blockShulkerInShopChests", () -> Settings.blockShulkerInShopChests, v -> Settings.blockShulkerInShopChests = v);
        num("safety.stepsPerSecond", 1, 100, () -> (long) Settings.stepsPerSecond, v -> Settings.stepsPerSecond = (int) v);
        num("smp.maxHomes", 0, 100, () -> (long) Settings.smpMaxHomes, v -> Settings.smpMaxHomes = (int) v);
        num("smp.teleportWarmup", 0, 30, () -> (long) Settings.smpWarmup, v -> Settings.smpWarmup = (int) v);
        bool("smp.opsSkipWarmup", () -> Settings.smpOpsSkipWarmup, v -> Settings.smpOpsSkipWarmup = v);
        num("smp.teleportCooldown", 0, 3600, () -> (long) Settings.smpCooldown, v -> Settings.smpCooldown = (int) v);
        num("smp.maxClaims", 0, 1000, () -> (long) Settings.smpMaxClaims, v -> Settings.smpMaxClaims = (int) v);
        num("smp.maxClaimArea", 1, 100_000_000L, () -> Settings.smpMaxClaimArea, v -> Settings.smpMaxClaimArea = v);
        num("smp.localChatRange", 1, 10000, () -> (long) Settings.smpLocalChat, v -> Settings.smpLocalChat = (int) v);
        bool("smp.enforcePermissions", () -> Settings.smpEnforcePerms, v -> Settings.smpEnforcePerms = v);
        bool("smp.chatFormat", () -> Settings.smpChatFormat, v -> Settings.smpChatFormat = v);
        num("pvp.killReward", 0, 1_000_000_000L, () -> Settings.pvpKillReward, v -> Settings.pvpKillReward = v);
        num("pvp.deathPenalty", 0, 1_000_000_000L, () -> Settings.pvpDeathPenalty, v -> Settings.pvpDeathPenalty = v);
        num("pvp.assistReward", 0, 1_000_000_000L, () -> Settings.pvpAssistReward, v -> Settings.pvpAssistReward = v);
        num("pvp.streakBonus", 0, 1_000_000L, () -> Settings.pvpStreakBonus, v -> Settings.pvpStreakBonus = v);
        num("pvp.combatSeconds", 0, 300, () -> (long) Settings.pvpCombatSeconds, v -> Settings.pvpCombatSeconds = (int) v);
        bool("pvp.combatLogKill", () -> Settings.pvpCombatLogKill, v -> Settings.pvpCombatLogKill = v);
        num("pvp.bountyTaxPercent", 0, 100, () -> (long) Settings.pvpBountyTaxPct, v -> Settings.pvpBountyTaxPct = (int) v);
        num("pvp.bountyMin", 1, 1_000_000_000L, () -> Settings.pvpBountyMin, v -> Settings.pvpBountyMin = v);
        bool("pvp.openWorldPvp", () -> Settings.pvpWild, v -> Settings.pvpWild = v);
        num("pvp.snapshotMaxBlocks", 1000, 5_000_000L, () -> Settings.snapshotMaxBlocks, v -> Settings.snapshotMaxBlocks = v);
        num("admin.rankAdminPower", 1, 4, () -> (long) Settings.rankAdminPower, v -> Settings.rankAdminPower = (int) v);
        bool("admin.autoClear", () -> Settings.autoClear, v -> Settings.autoClear = v);
        num("admin.autoClearMinutes", 1, 1440, () -> (long) Settings.autoClearMinutes, v -> Settings.autoClearMinutes = (int) v);
        num("admin.backupHours", 0, 720, () -> (long) Settings.backupHours, v -> Settings.backupHours = (int) v);
        num("admin.backupKeep", 1, 100, () -> (long) Settings.backupKeep, v -> Settings.backupKeep = (int) v);
        E t = new E();
        t.key = "pvp.tiers";
        t.kind = "text Name:elo,Name:elo";
        t.getValue = () -> Settings.pvpTiers;
        t.set = v -> {
            if (PvpTier.parse(v) == null) return "Format: Bronze:0,Silver:1000,Gold:1200";
            Settings.pvpTiers = v;
            PvpCore.resetTiers();
            return null;
        };
        ALL.put(t.key, t);
    }

    private static void numS(String key, long min, long max, Supplier<Long> getValue, LongConsumer set, Runnable saver) {
        num(key, min, max, getValue, set);
        ALL.getValue(key).saver = saver;
    }

    private static void boolS(String key, Supplier<Boolean> getValue, Consumer<Boolean> set, Runnable saver) {
        bool(key, getValue, set);
        ALL.getValue(key).saver = saver;
    }

    static {
        Runnable shop = ServerShop::save, ord = Orders::save, clan = Clans::save, guard = NetGuard::save, sp = Spawners::save, sell = SellChests::save;
        boolS("servershop.enabled", () -> ServerShop.enabled, v -> ServerShop.enabled = v, shop);
        numS("servershop.markupPercent", 0, PriceLogic.MAX_MARKUP, () -> (long) ServerShop.markupPercent, v -> ServerShop.markupPercent = (int) v, shop);
        boolS("servershop.sounds", () -> ServerShop.sounds, v -> ServerShop.sounds = v, shop);
        boolS("orders.enabled", () -> Orders.enabled, v -> Orders.enabled = v, ord);
        numS("orders.feePercent", 0, 100, () -> (long) Orders.feePercent, v -> Orders.feePercent = (int) v, ord);
        numS("orders.maxPerPlayer", 1, 1000, () -> (long) Orders.maxPerPlayer, v -> Orders.maxPerPlayer = (int) v, ord);
        numS("orders.maxAmount", 1, 100000, () -> (long) Orders.maxAmount, v -> Orders.maxAmount = (int) v, ord);
        numS("orders.durationHours", 0, 8760, () -> (long) Orders.durationHours, v -> Orders.durationHours = (int) v, ord);
        numS("orders.minUnit", 1, 1_000_000_000L, () -> Orders.minUnit, v -> Orders.minUnit = v, ord);
        numS("orders.maxUnit", 1, 1_000_000_000_000L, () -> Orders.maxUnit, v -> Orders.maxUnit = v, ord);
        boolS("spawners.enabled", () -> Spawners.enabled, v -> Spawners.enabled = v, sp);
        numS("spawners.storePerLevel", 1, 1_000_000_000L, () -> Spawners.storePerLevel, v -> Spawners.storePerLevel = v, sp);
        Runnable farmSave = Farms::save;
        boolS("spawners.anyoneCanBreak", () -> Farms.anyoneBreakSpawners, v -> Farms.anyoneBreakSpawners = v, farmSave);
        boolS("spawners.anyoneCanView", () -> Farms.anyoneViewSpawners, v -> Farms.anyoneViewSpawners = v, farmSave);
        Runnable shr = Shards::save;
        boolS("shards.afkEnabled", () -> Shards.afkEnabled, v -> Shards.afkEnabled = v, shr);
        boolS("shards.killEnabled", () -> Shards.killEnabled, v -> Shards.killEnabled = v, shr);
        numS("shards.killPercent", 0, 100, () -> (long) Shards.killPercent, v -> Shards.killPercent = (int) v, shr);
        numS("shards.killMin", 0, 1_000_000_000L, () -> Shards.killMin, v -> Shards.killMin = v, shr);
        numS("shards.killMax", 0, 1_000_000_000_000L, () -> Shards.killMax, v -> Shards.killMax = v, shr);
        boolS("shards.eggMusic", () -> Shards.eggMusic, v -> Shards.eggMusic = v, shr);
        boolS("shards.eggAnnounce", () -> Shards.eggAnnounce, v -> Shards.eggAnnounce = v, shr);
        numS("sell.enchantPercent", 0, 100000, () -> (long) SellChests.enchantPercent, v -> SellChests.enchantPercent = (int) v, sell);
        numS("sell.multiplierPercent", 1, 100000, () -> (long) SellChests.multiplierPercent, v -> SellChests.multiplierPercent = (int) v, sell);
        boolS("sell.multiplyMode", () -> SellMult.multiply, v -> SellMult.multiply = v, SellMult::save);
        Runnable infl = Inflation::save;
        boolS("inflation.enabled", () -> Inflation.enabled, v -> Inflation.enabled = v, infl);
        boolS("inflation.sellEffect", () -> Inflation.sellEffect, v -> Inflation.sellEffect = v, infl);
        numS("inflation.minPercent", 10, 100, () -> (long) Inflation.minIndex, v -> Inflation.minIndex = v, infl);
        numS("inflation.maxPercent", 100, 1000, () -> (long) Inflation.maxIndex, v -> Inflation.maxIndex = v, infl);
        numS("inflation.scale", 1000, 1_000_000_000_000L, () -> Inflation.scale, v -> Inflation.scale = v, infl);
        numS("inflation.decayPercentPerHour", 0, 100, () -> (long) Inflation.decayPercent, v -> Inflation.decayPercent = v, infl);
        boolS("clans.enabled", () -> Clans.enabled, v -> Clans.enabled = v, clan);
        numS("clans.createCost", 0, 1_000_000_000_000L, () -> Clans.createCost, v -> Clans.createCost = v, clan);
        numS("clans.baseMembers", 1, 500, () -> (long) Clans.baseMembers, v -> Clans.baseMembers = (int) v, clan);
        numS("clans.perUpgrade", 0, 500, () -> (long) Clans.perUpgrade, v -> Clans.perUpgrade = (int) v, clan);
        Runnable ech = EChest::save, prc = PriceTag::save;
        boolS("echest.enabled", () -> EChest.enabled, v -> EChest.enabled = v, ech);
        boolS("echest.replaceBlock", () -> EChest.replaceBlock, v -> EChest.replaceBlock = v, ech);
        numS("echest.requestSeconds", 10, 600, () -> (long) EChest.requestSeconds, v -> EChest.requestSeconds = (int) v, ech);
        numS("echest.accessMinutes", 1, 1440, () -> (long) EChest.accessMinutes, v -> EChest.accessMinutes = (int) v, ech);
        boolS("price.enabled", () -> PriceTag.enabled, v -> { PriceTag.enabled = v; PriceTag.changed(); }, prc);
        boolS("price.dropLabels", () -> PriceTag.dropLabels, v -> { PriceTag.dropLabels = v; PriceTag.changed(); }, prc);
        boolS("price.holdBar", () -> PriceTag.holdBar, v -> PriceTag.holdBar = v, prc);
        boolS("price.menuLore", () -> PriceTag.menuLore, v -> PriceTag.menuLore = v, prc);
        boolS("price.tooltips", () -> PriceTag.tooltips, v -> PriceTag.tooltips = v, prc);
        boolS("price.slotLore", () -> PriceTag.slotLore, v -> PriceTag.slotLore = v, prc);
        numS("price.minValue", 0, 1_000_000_000_000L, () -> PriceTag.minValue, v -> PriceTag.minValue = v, prc);
        numS("price.dropRange", 4, 128, () -> (long) PriceTag.dropRange, v -> PriceTag.dropRange = (int) v, prc);
        boolS("guard.enabled", () -> NetGuard.enabled, v -> NetGuard.enabled = v, guard);
        boolS("guard.attackAuto", () -> NetGuard.attackAuto, v -> NetGuard.attackAuto = v, guard);
        numS("guard.loginLimit", 1, 1000, () -> (long) NetGuard.loginLimit, v -> NetGuard.loginLimit = (int) v, guard);
        numS("guard.loginWindowSec", 1, 3600, () -> (long) NetGuard.loginWindowSec, v -> NetGuard.loginWindowSec = (int) v, guard);
        numS("guard.globalLimit", 5, 100000, () -> (long) NetGuard.globalLimit, v -> NetGuard.globalLimit = (int) v, guard);
        numS("guard.attackMinutes", 1, 1440, () -> (long) NetGuard.attackMinutes, v -> NetGuard.attackMinutes = (int) v, guard);
        numS("guard.banSeconds", 5, 86400, () -> (long) NetGuard.banSeconds, v -> NetGuard.banSeconds = (int) v, guard);
        numS("guard.maxPerIp", 0, 100, () -> (long) NetGuard.maxPerIp, v -> NetGuard.maxPerIp = (int) v, guard);
        numS("guard.chatLimit", 1, 100, () -> (long) NetGuard.chatLimit, v -> NetGuard.chatLimit = (int) v, guard);
        numS("guard.chatWindowSec", 1, 600, () -> (long) NetGuard.chatWindowSec, v -> NetGuard.chatWindowSec = (int) v, guard);
    }

    private static void text(String key, String kind, Supplier<String> getValue, java.util.function.Function<String, String> set, Runnable saver) {
        E e = new E();
        e.key = key;
        e.kind = kind;
        e.getValue = getValue;
        e.set = set;
        e.saver = saver;
        ALL.put(key, e);
    }

    /** Build 20: random teleportTo, command hiding, inventory view, reset and staff panel settings. */
    static {
        Runnable o = Opt::save;
        numS("rtp.defaultMin", 0, Opt.RADIUS_LIMIT, () -> (long) Opt.rtpDefaultMin, v -> Opt.rtpDefaultMin = (int) v, o);
        numS("rtp.defaultMax", 10, Opt.RADIUS_LIMIT, () -> (long) Opt.rtpDefaultMax, v -> Opt.rtpDefaultMax = (int) v, o);
        numS("rtp.maxRadius", 100, Opt.RADIUS_LIMIT, () -> (long) Opt.rtpMaxRadius, v -> Opt.rtpMaxRadius = (int) v, o);
        numS("rtp.cooldown", 0, 86400, () -> (long) Opt.rtpCooldown, v -> Opt.rtpCooldown = (int) v, o);
        numS("rtp.attempts", 5, 500, () -> (long) Opt.rtpAttempts, v -> Opt.rtpAttempts = (int) v, o);
        ALL.getValue("rtp.defaultMin").step = 500;
        ALL.getValue("rtp.defaultMax").step = 1000;
        ALL.getValue("rtp.maxRadius").step = 5000;
        boolS("rtp.worldSpawn", () -> Opt.rtpWorldSpawn, v -> Opt.rtpWorldSpawn = v, o);
        boolS("rtp.playerArgs", () -> Opt.rtpPlayerArgs, v -> Opt.rtpPlayerArgs = v, o);
        boolS("cmdhide.enabled", () -> Opt.hideEnabled, v -> { Opt.hideEnabled = v; CmdHide.changed(); }, o);
        boolS("cmdhide.block", () -> Opt.hideBlock, v -> { Opt.hideBlock = v; CmdHide.changed(); }, o);
        boolS("cmdhide.staffSeeAll", () -> Opt.hideStaffSeeAll, v -> { Opt.hideStaffSeeAll = v; CmdHide.changed(); }, o);
        text("cmdhide.allow", "text name,name (commands that stay visible)", () -> Opt.hideAllow, v -> {
            String c = Opt.cleanList(v);
            if (c.isEmpty() && !v.isBlank() && !v.trim().equals("-")) return "Format: msg,tell,w (names without /). Use - for an empty list.";
            Opt.hideAllow = c;
            CmdHide.changed();
            return null;
        }, o);
        boolS("inv.opsCanView", () -> Opt.invOpsCanView, v -> Opt.invOpsCanView = v, o);
        boolS("inv.opsCanEdit", () -> Opt.invOpsCanEdit, v -> Opt.invOpsCanEdit = v, o);
        boolS("inv.staffCanView", () -> Opt.invStaffCanView, v -> Opt.invStaffCanView = v, o);
        boolS("inv.staffCanEdit", () -> Opt.invStaffCanEdit, v -> Opt.invStaffCanEdit = v, o);
        boolS("inv.viewOperators", () -> Opt.invViewOps, v -> Opt.invViewOps = v, o);
        boolS("inv.notifyTarget", () -> Opt.invNotify, v -> Opt.invNotify = v, o);
        numS("reset.confirmSeconds", 10, 600, () -> (long) Opt.resetConfirmSec, v -> Opt.resetConfirmSec = (int) v, o);
        Runnable st = Staff::save;
        numS("staff.power", 1, 4, () -> (long) Staff.power, v -> Staff.power = (int) v, st);
        boolS("staff.exclusive", () -> Staff.exclusive, v -> Staff.exclusive = v, st);
    }

    /** Build 24: font, tab list, farm extras. */
    static {
        Runnable x = Ext::save;
        boolS("font.enabled", () -> Ext.fontEnabled, v -> Ext.fontEnabled = v, x);
        text("font.style", "text 3d or smooth", () -> Ext.fontStyle, v -> {
            String t = v.trim().toLowerCase(java.util.Locale.ROOT);
            if (!t.equals("3d") && !t.equals("smooth")) return "Use 3d or smooth.";
            Ext.fontStyle = t;
            return null;
        }, x);
        boolS("font.entities", () -> Ext.fontEntities, v -> Ext.fontEntities = v, x);
        boolS("font.everyone", () -> Ext.fontEveryone, v -> Ext.fontEveryone = v, x);
        boolS("tab.gradientNames", () -> Ext.tabGradient, v -> { Ext.tabGradient = v; PktText.refreshAll(); }, x);
        boolS("tab.hideSpectatingStaff", () -> Ext.tabHideSpectating, v -> { Ext.tabHideSpectating = v; PktText.refreshAll(); }, x);
        boolS("farm.labels", () -> Ext.farmLabels, v -> Ext.farmLabels = v, x);
        numS("farm.labelScalePercent", 20, 300, () -> (long) Ext.farmLabelScale, v -> Ext.farmLabelScale = (int) v, x);
        boolS("farm.hopperOutput", () -> Ext.farmHopper, v -> Ext.farmHopper = v, x);
        boolS("farm.autoSell", () -> Ext.farmAutoSell, v -> Ext.farmAutoSell = v, x);
        numS("label.lineGapPercent", 0, 400, () -> (long) Ext.lineGap, v -> Ext.lineGap = (int) v, x);
    }

    /** Build 27: death sound, no shop while busy. */
    static {
        Runnable x2 = Ext2::save;
        boolS("deathsound.enabled", () -> Ext2.deathSoundOn, v -> Ext2.deathSoundOn = v, x2);
        text("deathsound.sound", "text playsound id, e.g. minecraft:entity.wither.death (- = none)", () -> Ext2.deathSound.isEmpty() ? "-" : Ext2.deathSound, v -> {
            String c = Ext2.cleanSound(v);
            if (c == null) return "Use a sound id like minecraft:entity.wither.death (letters, digits, _ . : / - only), or - for none.";
            Ext2.deathSound = c;
            return null;
        }, x2);
        boolS("deathsound.self", () -> Ext2.deathSoundSelf, v -> Ext2.deathSoundSelf = v, x2);
        boolS("deathsound.nearby", () -> Ext2.deathSoundNearby, v -> Ext2.deathSoundNearby = v, x2);
        numS("deathsound.radius", 1, 512, () -> (long) Ext2.deathSoundRadius, v -> Ext2.deathSoundRadius = (int) v, x2);
        numS("deathsound.volumePercent", 1, 1000, () -> (long) Ext2.deathSoundVolume, v -> Ext2.deathSoundVolume = (int) v, x2);
        numS("deathsound.pitchPercent", 50, 200, () -> (long) Ext2.deathSoundPitch, v -> Ext2.deathSoundPitch = (int) v, x2);
        boolS("block.shop.combat", () -> Ext2.shopBlockCombat, v -> Ext2.shopBlockCombat = v, x2);
        boolS("block.shop.teleportTo", () -> Ext2.shopBlockTeleport, v -> Ext2.shopBlockTeleport = v, x2);
        boolS("block.shop.duel", () -> Ext2.shopBlockDuel, v -> Ext2.shopBlockDuel = v, x2);
        boolS("block.shop.game", () -> Ext2.shopBlockGame, v -> Ext2.shopBlockGame = v, x2);
        boolS("block.shop.opsBypass", () -> Ext2.shopBlockOpsBypass, v -> Ext2.shopBlockOpsBypass = v, x2);
        boolS("mobspawn.blockAll", () -> Ext2.mobSpawnBlockAll, v -> Ext2.mobSpawnBlockAll = v, x2);
        boolS("cmdlock.enabled", () -> Ext2.cmdLockOn, v -> Ext2.cmdLockOn = v, x2);
        boolS("cmdlock.opsBypass", () -> Ext2.cmdLockOps, v -> Ext2.cmdLockOps = v, x2);
        text("cmdlock.allow", "text command paths that stay usable in a minigame, separated by commas (e.g. leave,omni games leave,msg)", () -> Ext2.cmdLockAllow, v -> {
            String c = MiniLock.cleanList(v);
            if (c == null) return "Command paths only: letters, digits, spaces, _ . : < > - separated by commas.";
            Ext2.cmdLockAllow = c;
            return null;
        }, x2);
        boolS("keyall.keepProgress", () -> Keys.keepProgress, v -> Keys.keepProgress = v, Keys::save);
    }
}
