package com.omnitools.ported;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/** config/omnitools/settings.json: command names used in messages, economy and shop rules. */
final class Settings {
    static final Path FILE = Store.DIR.resolve("settings.json");

    static final String[] CMD_KEYS = { "tpa", "rtp", "duel", "shop", "sell", "mylistings", "claim", "balance", "pay", "baltop" };
    static final Map<String, String> names = new LinkedHashMap<>();

    static String symbol = "$";
    static long startingBalance = 100;
    static long maxBalance = 1_000_000_000_000L;

    static long listingFee = 0;
    static int taxPercent = 5;
    static long minPrice = 1;
    static long maxPrice = 1_000_000_000L;
    static int maxListings = 10;
    static int durationHours = 168;
    static boolean confirmPurchase = true;
    /** max items waiting in one player's claim box before purchases that would need it are refused */
    static int maxClaims = 200;
    /** if true, a shulker box WITH contents cannot be saved into a chest that has shop prices */
    static boolean blockShulkerInShopChests = false;
    /** max alias/chest steps one player can trigger per second (operators are exempt) */
    static int stepsPerSecond = 10;
    /** SMP: homes per player, teleportTo warmup and cooldown in seconds */
    static int smpMaxHomes = 3;
    static int smpWarmup = 3;
    static int smpCooldown = 10;
    /** operators wait for the teleportTo warmup too (false); true = operators teleportTo at once */
    static boolean smpOpsSkipWarmup = false;
    static int smpBaseHomes = 3;
    static int smpMaxClaims = 3;
    static long smpMaxClaimArea = 10000;
    static int smpLocalChat = 100;
    static boolean smpEnforcePerms = false;
    static boolean smpChatFormat = true;
    static long pvpKillReward = 10;
    static long pvpDeathPenalty = 5;
    static long snapshotMaxBlocks = 250000;
    static int rankAdminPower = 3;
    static int layoutVersion = 3;
    static int pvpCombatSeconds = 15;
    static boolean pvpCombatLogKill = true;
    static long pvpAssistReward = 3;
    static long pvpStreakBonus = 5;
    static int pvpBountyTaxPct = 10;
    static long pvpBountyMin = 50;
    static boolean pvpWild = true;
    static String pvpTiers = PvpTier.DEFAULT;
    static boolean autoClear;
    static int autoClearMinutes = 15;
    static int backupHours = 24;
    static int backupKeep = 10;
    static final Set<String> blacklist = new TreeSet<>();

    private Settings() {}

    private static void defaults() {
        names.clear();
        for (String k : CMD_KEYS) names.put(k, k);
        symbol = "$";
        startingBalance = 100;
        maxBalance = 1_000_000_000_000L;
        listingFee = 0;
        taxPercent = 5;
        minPrice = 1;
        maxPrice = 1_000_000_000L;
        maxListings = 10;
        durationHours = 168;
        confirmPurchase = true;
        maxClaims = 200;
        blockShulkerInShopChests = false;
        stepsPerSecond = 10;
        smpMaxHomes = 3;
        smpWarmup = 3;
        smpCooldown = 10;
        smpOpsSkipWarmup = false;
        smpBaseHomes = 3;
        smpMaxClaims = 3;
        smpMaxClaimArea = 10000;
        smpLocalChat = 100;
        smpEnforcePerms = false;
        smpChatFormat = true;
        pvpKillReward = 10;
        pvpDeathPenalty = 5;
        snapshotMaxBlocks = 250000;
        rankAdminPower = 3;
        layoutVersion = 3;
        pvpCombatSeconds = 15;
        pvpCombatLogKill = true;
        pvpAssistReward = 3;
        pvpStreakBonus = 5;
        pvpBountyTaxPct = 10;
        pvpBountyMin = 50;
        pvpWild = true;
        pvpTiers = PvpTier.DEFAULT;
        autoClear = false;
        autoClearMinutes = 15;
        backupHours = 24;
        backupKeep = 10;
        blacklist.clear();
        for (String s : new String[] {
                "minecraft:bedrock", "minecraft:barrier", "minecraft:command_block", "minecraft:chain_command_block",
                "minecraft:repeating_command_block", "minecraft:command_block_minecart", "minecraft:structure_block",
                "minecraft:structure_void", "minecraft:jigsaw", "minecraft:light", "minecraft:debug_stick",
                "minecraft:knowledge_book", "minecraft:spawner", "minecraft:trial_spawner", "minecraft:vault",
                "minecraft:end_portal_frame" }) {
            blacklist.add(s);
        }
    }

    /** Command name for a key. Never returns anything outside [a-z0-9_-] (falls back to the key itself). */
    static String cmd(String key) {
        String v = names.getOrDefault(key, key);
        return Guard.validCommandName(v) ? v : key;
    }

    /** The names nullToEmpty the mod's own public commands (used so aliases may have these names but not reserved ones). */
    static Set<String> builtinNames() {
        Set<String> out = new TreeSet<>();
        for (String k : CMD_KEYS) out.add(cmd(k));
        return out;
    }

    /** Money as it is shown: symbol + short number (1.2K, 5M ...). The stored value is never shortened. */
    static String money(long v) { return symbol + NumFmt.fmt(v); }

    /** The same amount with every digit (for logs and exact answers). */
    static String moneyRaw(long v) { return symbol + String.format(Locale.ROOT, "%,d", v); }

    static boolean blacklisted(String id) {
        String low = id.toLowerCase(Locale.ROOT);
        for (String pat : blacklist) {
            String p = pat.toLowerCase(Locale.ROOT);
            if (p.contains("*")) {
                String[] parts = p.split("\\*", -1);
                StringBuilder rx = new StringBuilder();
                for (int i = 0; i < parts.length; i++) {
                    if (i > 0) rx.append(".*");
                    rx.append(Pattern.quote(parts[i]));
                }
                if (low.matches(rx.toString())) return true;
            } else if (low.equals(p)) {
                return true;
            }
        }
        return false;
    }

    private static long l(JsonObject o, String k, long d) {
        try { return o.has(k) ? o.getValue(k).getAsLong() : d; } catch (Exception e) { return d; }
    }

    private static boolean b(JsonObject o, String k, boolean d) {
        try { return o.has(k) ? o.getValue(k).getAsBoolean() : d; } catch (Exception e) { return d; }
    }

    private static String s(JsonObject o, String k, String d) {
        try { return o.has(k) ? o.getValue(k).getAsString() : d; } catch (Exception e) { return d; }
    }

    /** Clamps v into [lo, hi]; warns once per key when the file had a value outside the range. */
    private static long rng(long v, long lo, long hi, String key) {
        if (v >= lo && v <= hi) return v;
        long c = Math.max(lo, Math.min(hi, v));
        Mc.LOG.warn("[OmniTools] settings.json: {} = {} is outside {}..{}, using {}", key, v, lo, hi, c);
        return c;
    }

    static final String SCHEMA = """
{
  "$schema": "http://json-schema.org/draft-07/schema#",
  "title": "OmniTools settings.json",
  "type": "object",
  "additionalProperties": false,
  "properties": {
    "commands": {
      "type": "object",
      "description": "Public command names. Only a-z 0-9 _ - (max 32).",
      "properties": {
        "tpa": {"type": "string", "pattern": "^[a-z0-9_-]{1,32}$"},
        "rtp": {"type": "string", "pattern": "^[a-z0-9_-]{1,32}$"},
        "duel": {"type": "string", "pattern": "^[a-z0-9_-]{1,32}$"},
        "shop": {"type": "string", "pattern": "^[a-z0-9_-]{1,32}$"},
        "sell": {"type": "string", "pattern": "^[a-z0-9_-]{1,32}$"},
        "mylistings": {"type": "string", "pattern": "^[a-z0-9_-]{1,32}$"},
        "claim": {"type": "string", "pattern": "^[a-z0-9_-]{1,32}$"},
        "balance": {"type": "string", "pattern": "^[a-z0-9_-]{1,32}$"},
        "pay": {"type": "string", "pattern": "^[a-z0-9_-]{1,32}$"},
        "baltop": {"type": "string", "pattern": "^[a-z0-9_-]{1,32}$"}
      }
    },
    "economy": {
      "type": "object",
      "properties": {
        "currencySymbol": {"type": "string", "pattern": "^.{0,8}$"},
        "startingBalance": {"type": "integer", "minimum": 0, "maximum": 1000000000000000},
        "maxBalance": {"type": "integer", "minimum": 1, "maximum": 1000000000000000}
      }
    },
    "shop": {
      "type": "object",
      "properties": {
        "listingFee": {"type": "integer", "minimum": 0, "maximum": 1000000000000},
        "salesTaxPercent": {"type": "integer", "minimum": 0, "maximum": 100},
        "minPrice": {"type": "integer", "minimum": 1, "maximum": 1000000000000000},
        "maxPrice": {"type": "integer", "minimum": 1, "maximum": 1000000000000000},
        "maxListingsPerPlayer": {"type": "integer", "minimum": 1, "maximum": 1000},
        "listingDurationHours": {"type": "integer", "minimum": 1, "maximum": 8760},
        "confirmPurchase": {"type": "boolean"},
        "maxClaimsPerPlayer": {"type": "integer", "minimum": 1, "maximum": 10000},
        "blockShulkerInShopChests": {"type": "boolean"},
        "blacklist": {"type": "array", "items": {"type": "string"}}
      }
    },
    "smp": {
      "type": "object",
      "properties": {
        "maxHomes": {"type": "integer", "minimum": 0, "maximum": 100},
        "teleportWarmup": {"type": "integer", "minimum": 0, "maximum": 30},
        "teleportCooldown": {"type": "integer", "minimum": 0, "maximum": 3600},
        "baseHomes": {"type": "integer", "minimum": 0, "maximum": 100},
        "maxClaims": {"type": "integer", "minimum": 0, "maximum": 1000},
        "maxClaimArea": {"type": "integer", "minimum": 1, "maximum": 100000000},
        "localChatRange": {"type": "integer", "minimum": 1, "maximum": 10000},
        "enforcePermissions": {"type": "boolean"},
        "chatFormat": {"type": "boolean"}
      }
    },
    "pvp": {
      "type": "object",
      "properties": {
        "killReward": {"type": "integer", "minimum": 0, "maximum": 1000000000},
        "deathPenalty": {"type": "integer", "minimum": 0, "maximum": 1000000000},
        "snapshotMaxBlocks": {"type": "integer", "minimum": 1000, "maximum": 5000000},
        "combatSeconds": {"type": "integer", "minimum": 0, "maximum": 300},
        "combatLogKill": {"type": "boolean"},
        "assistReward": {"type": "integer", "minimum": 0, "maximum": 1000000000},
        "streakBonus": {"type": "integer", "minimum": 0, "maximum": 1000000},
        "bountyTaxPercent": {"type": "integer", "minimum": 0, "maximum": 100},
        "bountyMin": {"type": "integer", "minimum": 1, "maximum": 1000000000},
        "openWorldPvp": {"type": "boolean"},
        "tiers": {"type": "string"}
      }
    },
    "admin": {
      "type": "object",
      "properties": {
        "rankAdminPower": {"type": "integer", "minimum": 1, "maximum": 4},
        "layoutVersion": {"type": "integer", "minimum": 1, "maximum": 99},
        "autoClear": {"type": "boolean"},
        "autoClearMinutes": {"type": "integer", "minimum": 1, "maximum": 1440},
        "backupHours": {"type": "integer", "minimum": 0, "maximum": 720},
        "backupKeep": {"type": "integer", "minimum": 1, "maximum": 100}
      }
    },
    "safety": {
      "type": "object",
      "properties": {
        "stepsPerSecond": {"type": "integer", "minimum": 1, "maximum": 100}
      }
    }
  }
}
""";

    private static void writeSchema() {
        try {
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE.resolveSibling("settings.schema.json"), SCHEMA, StandardCharsets.UTF_8);
        } catch (Exception e) {
            Mc.LOG.warn("settings.schema.json could not be written: {}", e.toString());
        }
    }

    static synchronized void load() {
        defaults();
        writeSchema();
        if (Files.exists(FILE)) Store.loadFile(FILE, Settings::apply, Settings::defaults);
        if (!Files.exists(FILE)) save(); // first start, or the broken file was moved aside
    }

    private static void apply(JsonObject root) {
        List<String> issues = MiniSchema.validate(root, MiniSchema.parse(SCHEMA));
        for (int i = 0; i < issues.size() && i < 20; i++) Mc.LOG.warn("[OmniTools] settings.json: {}", issues.getValue(i));
        if (issues.size() > 20) Mc.LOG.warn("[OmniTools] settings.json: ... and {} more problems", issues.size() - 20);

        if (root.has("commands")) {
            JsonObject c = root.getAsJsonObject("commands");
            Set<String> used = new TreeSet<>();
            for (String k : CMD_KEYS) {
                String v = s(c, k, k.equals("shop") && !c.has("shop") && c.has("market") ? s(c, "market", k) : k).toLowerCase(Locale.ROOT);
                if (!Guard.validCommandName(v)) {
                    Mc.LOG.warn("[OmniTools] settings.json: command name '{}' for {} is not allowed (a-z 0-9 _ - only); using '{}'", v, k, k);
                    v = k;
                }
                if (!used.add(v)) {
                    Mc.LOG.warn("[OmniTools] settings.json: command name '{}' is used twice; {} falls back to '{}'", v, k, k);
                    v = k;
                    used.add(v);
                }
                names.put(k, v);
            }
        }
        if (root.has("economy")) {
            JsonObject e = root.getAsJsonObject("economy");
            symbol = s(e, "currencySymbol", symbol);
            if (symbol.length() > 8) symbol = symbol.substring(0, 8);
            maxBalance = rng(l(e, "maxBalance", maxBalance), 1, 1_000_000_000_000_000L, "economy.maxBalance");
            startingBalance = rng(l(e, "startingBalance", startingBalance), 0, maxBalance, "economy.startingBalance");
        }
        if (root.has("shop") || root.has("market")) { // "market" = settings.json written before the rename
            JsonObject m = root.getAsJsonObject(root.has("shop") ? "shop" : "market");
            listingFee = rng(l(m, "listingFee", listingFee), 0, 1_000_000_000_000L, "shop.listingFee");
            taxPercent = (int) rng(l(m, "salesTaxPercent", taxPercent), 0, 100, "shop.salesTaxPercent");
            minPrice = rng(l(m, "minPrice", minPrice), 1, 1_000_000_000_000_000L, "shop.minPrice");
            maxPrice = rng(l(m, "maxPrice", maxPrice), minPrice, 1_000_000_000_000_000L, "shop.maxPrice");
            maxListings = (int) rng(l(m, "maxListingsPerPlayer", maxListings), 1, 1000, "shop.maxListingsPerPlayer");
            durationHours = (int) rng(l(m, "listingDurationHours", durationHours), 1, 8760, "shop.listingDurationHours");
            confirmPurchase = b(m, "confirmPurchase", confirmPurchase);
            maxClaims = (int) rng(l(m, "maxClaimsPerPlayer", maxClaims), 1, 10_000, "shop.maxClaimsPerPlayer");
            blockShulkerInShopChests = b(m, "blockShulkerInShopChests", blockShulkerInShopChests);
            if (m.has("blacklist")) {
                blacklist.clear();
                for (JsonElement el : m.getAsJsonArray("blacklist")) blacklist.add(el.getAsString().toLowerCase(Locale.ROOT));
            }
        }
        if (root.has("smp")) {
            JsonObject sm = root.getAsJsonObject("smp");
            smpMaxHomes = (int) rng(l(sm, "maxHomes", smpMaxHomes), 0, 100, "smp.maxHomes");
            smpWarmup = (int) rng(l(sm, "teleportWarmup", smpWarmup), 0, 30, "smp.teleportWarmup");
            smpCooldown = (int) rng(l(sm, "teleportCooldown", smpCooldown), 0, 3600, "smp.teleportCooldown");
            smpOpsSkipWarmup = sm.has("opsSkipWarmup") && sm.getValue("opsSkipWarmup").getAsBoolean();
            smpBaseHomes = (int) rng(l(sm, "baseHomes", smpBaseHomes), 0, 100, "smp.baseHomes");
            smpMaxClaims = (int) rng(l(sm, "maxClaims", smpMaxClaims), 0, 1000, "smp.maxClaims");
            smpMaxClaimArea = rng(l(sm, "maxClaimArea", smpMaxClaimArea), 1, 100_000_000L, "smp.maxClaimArea");
            smpLocalChat = (int) rng(l(sm, "localChatRange", smpLocalChat), 1, 10000, "smp.localChatRange");
            smpEnforcePerms = b(sm, "enforcePermissions", smpEnforcePerms);
            smpChatFormat = b(sm, "chatFormat", smpChatFormat);
        }
        if (root.has("pvp")) {
            JsonObject pv = root.getAsJsonObject("pvp");
            pvpKillReward = rng(l(pv, "killReward", pvpKillReward), 0, 1_000_000_000L, "pvp.killReward");
            pvpDeathPenalty = rng(l(pv, "deathPenalty", pvpDeathPenalty), 0, 1_000_000_000L, "pvp.deathPenalty");
            snapshotMaxBlocks = rng(l(pv, "snapshotMaxBlocks", snapshotMaxBlocks), 1000, 5_000_000L, "pvp.snapshotMaxBlocks");
            pvpCombatSeconds = (int) rng(l(pv, "combatSeconds", pvpCombatSeconds), 0, 300, "pvp.combatSeconds");
            pvpCombatLogKill = b(pv, "combatLogKill", pvpCombatLogKill);
            pvpAssistReward = rng(l(pv, "assistReward", pvpAssistReward), 0, 1_000_000_000L, "pvp.assistReward");
            pvpStreakBonus = rng(l(pv, "streakBonus", pvpStreakBonus), 0, 1_000_000L, "pvp.streakBonus");
            pvpBountyTaxPct = (int) rng(l(pv, "bountyTaxPercent", pvpBountyTaxPct), 0, 100, "pvp.bountyTaxPercent");
            pvpBountyMin = rng(l(pv, "bountyMin", pvpBountyMin), 1, 1_000_000_000L, "pvp.bountyMin");
            pvpWild = b(pv, "openWorldPvp", pvpWild);
            String tiers = s(pv, "tiers", pvpTiers);
            if (PvpTier.parse(tiers) != null) pvpTiers = tiers;
            else Mc.LOG.warn("[OmniTools] settings.json: pvp.tiers is not valid (Name:elo,Name:elo), using the default");
        }
        layoutVersion = 1; // a file without the admin section was written by 1.x / build 4
        if (root.has("admin")) {
            JsonObject ad = root.getAsJsonObject("admin");
            rankAdminPower = (int) rng(l(ad, "rankAdminPower", rankAdminPower), 1, 4, "admin.rankAdminPower");
            layoutVersion = (int) rng(l(ad, "layoutVersion", 3), 1, 99, "admin.layoutVersion");
            autoClear = b(ad, "autoClear", autoClear);
            autoClearMinutes = (int) rng(l(ad, "autoClearMinutes", autoClearMinutes), 1, 1440, "admin.autoClearMinutes");
            backupHours = (int) rng(l(ad, "backupHours", backupHours), 0, 720, "admin.backupHours");
            backupKeep = (int) rng(l(ad, "backupKeep", backupKeep), 1, 100, "admin.backupKeep");
        }
        if (root.has("safety")) {
            JsonObject sf = root.getAsJsonObject("safety");
            stepsPerSecond = (int) rng(l(sf, "stepsPerSecond", stepsPerSecond), 1, 100, "safety.stepsPerSecond");
        }
    }

    static synchronized void save() {
        try {
            JsonObject root = new JsonObject();
            JsonObject c = new JsonObject();
            for (String k : CMD_KEYS) c.addProperty(k, cmd(k));
            root.add("commands", c);
            JsonObject e = new JsonObject();
            e.addProperty("currencySymbol", symbol);
            e.addProperty("startingBalance", startingBalance);
            e.addProperty("maxBalance", maxBalance);
            root.add("economy", e);
            JsonObject m = new JsonObject();
            m.addProperty("listingFee", listingFee);
            m.addProperty("salesTaxPercent", taxPercent);
            m.addProperty("minPrice", minPrice);
            m.addProperty("maxPrice", maxPrice);
            m.addProperty("maxListingsPerPlayer", maxListings);
            m.addProperty("listingDurationHours", durationHours);
            m.addProperty("confirmPurchase", confirmPurchase);
            m.addProperty("maxClaimsPerPlayer", maxClaims);
            m.addProperty("blockShulkerInShopChests", blockShulkerInShopChests);
            JsonArray bl = new JsonArray();
            for (String s : blacklist) bl.add(s);
            m.add("blacklist", bl);
            root.add("shop", m);
            JsonObject sf = new JsonObject();
            sf.addProperty("stepsPerSecond", stepsPerSecond);
            root.add("safety", sf);
            JsonObject sm = new JsonObject();
            sm.addProperty("maxHomes", smpMaxHomes);
            sm.addProperty("teleportWarmup", smpWarmup);
            sm.addProperty("teleportCooldown", smpCooldown);
            sm.addProperty("opsSkipWarmup", smpOpsSkipWarmup);
            sm.addProperty("baseHomes", smpBaseHomes);
            sm.addProperty("maxClaims", smpMaxClaims);
            sm.addProperty("maxClaimArea", smpMaxClaimArea);
            sm.addProperty("localChatRange", smpLocalChat);
            sm.addProperty("enforcePermissions", smpEnforcePerms);
            sm.addProperty("chatFormat", smpChatFormat);
            root.add("smp", sm);
            JsonObject pv = new JsonObject();
            pv.addProperty("killReward", pvpKillReward);
            pv.addProperty("deathPenalty", pvpDeathPenalty);
            pv.addProperty("snapshotMaxBlocks", snapshotMaxBlocks);
            pv.addProperty("combatSeconds", pvpCombatSeconds);
            pv.addProperty("combatLogKill", pvpCombatLogKill);
            pv.addProperty("assistReward", pvpAssistReward);
            pv.addProperty("streakBonus", pvpStreakBonus);
            pv.addProperty("bountyTaxPercent", pvpBountyTaxPct);
            pv.addProperty("bountyMin", pvpBountyMin);
            pv.addProperty("openWorldPvp", pvpWild);
            pv.addProperty("tiers", pvpTiers);
            root.add("pvp", pv);
            JsonObject adm = new JsonObject();
            adm.addProperty("rankAdminPower", rankAdminPower);
            adm.addProperty("layoutVersion", layoutVersion);
            adm.addProperty("autoClear", autoClear);
            adm.addProperty("autoClearMinutes", autoClearMinutes);
            adm.addProperty("backupHours", backupHours);
            adm.addProperty("backupKeep", backupKeep);
            root.add("admin", adm);
            Store.write(FILE, Store.GSON.toJson(root));
        } catch (Exception e) {
            Mc.LOG.error("settings.json could not be written", e);
        }
    }
}
