package com.omnitools.core;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One JSON config for the whole suite, hot-reloadable with /omni reload.
 * Every module owns a nested section so nothing fights over fields.
 */
public final class Cfg {
    // ---- general ----
    public int configVersion = 2;
    public String locale = "en";
    public String prefix = "<gradient:#7ef9ff:#a86bff>OmniTools</gradient> &8» &7";
    public boolean debug = false;
    public Modules modules = new Modules();

    // ---- sections ----
    public Pack pack = new Pack();
    public Acoustic acoustic = new Acoustic();
    public Fonts fonts = new Fonts();
    public Admin admin = new Admin();
    public Lobby lobby = new Lobby();
    public Worlds worlds = new Worlds();
    public Holiday holiday = new Holiday();
    public Economy economy = new Economy();
    public Social social = new Social();
    public Combat combat = new Combat();
    public Progression progression = new Progression();
    public AntiCheat anticheat = new AntiCheat();
    public Perf perf = new Perf();

    public static final class Modules {
        public boolean resources = true;
        public boolean fonts = true;
        public boolean audio = true;
        public boolean admin = true;
        public boolean lobby = true;
        public boolean worlds = true;
        public boolean holiday = true;
        public boolean economy = true;
        public boolean social = true;
        public boolean combat = true;
        public boolean progression = true;
        public boolean anticheat = true;
        public boolean perf = true;

        public Map<String, Boolean> asMap() {
            Map<String, Boolean> m = new LinkedHashMap<>();
            m.put("resources", resources);
            m.put("fonts", fonts);
            m.put("audio", audio);
            m.put("admin", admin);
            m.put("lobby", lobby);
            m.put("worlds", worlds);
            m.put("holiday", holiday);
            m.put("economy", economy);
            m.put("social", social);
            m.put("combat", combat);
            m.put("progression", progression);
            m.put("anticheat", anticheat);
            m.put("perf", perf);
            return m;
        }

        public void set(String key, boolean value) {
            switch (key) {
                case "resources" -> resources = value;
                case "fonts" -> fonts = value;
                case "audio" -> audio = value;
                case "admin" -> admin = value;
                case "lobby" -> lobby = value;
                case "worlds" -> worlds = value;
                case "holiday" -> holiday = value;
                case "economy" -> economy = value;
                case "social" -> social = value;
                case "combat" -> combat = value;
                case "progression" -> progression = value;
                case "anticheat" -> anticheat = value;
                case "perf" -> perf = value;
                default -> { }
            }
        }
    }

    public static final class Pack {
        public boolean enabled = true;
        public int port = 25580;
        public String publicUrl = "";
        public boolean force = true;
        public String prompt = "&b&lOmniTools &8» &7accept the server textures &f(resource pack)&7 to see the full UI";
        public int rebuildMinutes = 30;
    }

    public static final class Acoustic {
        public boolean enabled = true;
        public String theme = "crystal";
        public double volume = 0.7;
        public int cooldownMs = 60;
        public boolean joinSound = true;
    }

    public static final class Fonts {
        public boolean enabled = true;
        public Map<String, String> surfaces = new LinkedHashMap<>();
        public Fonts() {
            surfaces.put("chat", "omnitools:smooth");
            surfaces.put("scoreboard", "omnitools:pixel_clean");
            surfaces.put("tablist", "omnitools:smooth");
            surfaces.put("bossbar", "omnitools:smooth3d");
            surfaces.put("actionbar", "omnitools:pixel_clean");
            surfaces.put("holograms", "omnitools:smooth");
            surfaces.put("npcs", "omnitools:smooth");
            surfaces.put("chestTitles", "omnitools:smooth");
            surfaces.put("dialogs", "omnitools:smooth");
            surfaces.put("itemLore", "omnitools:smooth");
            surfaces.put("titles", "omnitools:festive");
        }
        public String forSurface(String surface) {
            return surfaces.getOrDefault(surface, "omnitools:smooth");
        }
    }

    public static final class Admin {
        public int permissionLevel = 2;
        public boolean auditLog = true;
        public boolean acousticDashboard = true;
        public String motd = "&b&lOmniTools &7| &fA modern Fabric server suite";
        public boolean maintenance = false;
        public String maintenanceKick = "&cServer is under maintenance. Back soon!";
    }

    public static final class Lobby {
        public boolean enabled = true;
        public String defaultWorld = "minecraft:overworld";
        public double voidY = -64;
        public boolean voidRescue = true;
        public boolean noBlockBreak = true;
        public boolean noBlockPlace = true;
        public boolean noInteract = false;
        public boolean noTrample = true;
        public boolean noExplosions = true;
        public boolean noFireSpread = true;
        public boolean noLeafDecay = true;
        public boolean noIceMelt = true;
        public boolean noSnowMelt = true;
        public boolean noMobSpawn = true;
        public boolean noMobGriefing = true;
        public boolean noFallDamage = true;
        public boolean noFireDamage = true;
        public boolean noDrowning = true;
        public boolean noVoidDamage = true;
        public boolean noPvp = true;
        public boolean noHunger = true;
        public boolean noItemDrop = true;
        public boolean noItemPickup = false;
        public boolean doubleJump = true;
        public double doubleJumpVelocity = 0.9;
        public long doubleJumpCooldownMs = 1200;
        public boolean visibilityItem = true;
        public boolean parkourEnabled = true;
        public String spawnWorld = "minecraft:overworld";
        public double spawnX = 0.5, spawnY = 65, spawnZ = 0.5;
        public float spawnYaw = 0f;
        public boolean afkEnabled = true;
        public int afkMinutes = 5;
        public String title = "&b&lOMNITOOLS";
        public String subtitle = "&7Welcome, &f%player%&7!";
    }

    public static final class Worlds {
        public boolean enabled = true;
        public boolean perDimensionInventory = false;
        public boolean protectNetherRoof = true;
        public int netherRoofY = 128;
        public boolean separateXp = true;
        public boolean voidTeleportToSpawn = true;
        public Map<String, DimRules> rules = new LinkedHashMap<>();
        public List<ResetJob> resets = new ArrayList<>();
    }

    public static final class DimRules {
        public Boolean pvp = null;
        public Boolean friendlyFire = null;
        public Boolean hunger = null;
        public Boolean naturalRegen = null;
        public Boolean fallDamage = null;
        public Boolean fireDamage = null;
        public Boolean drowning = null;
        public Boolean elytra = null;
        public Boolean enderPearl = null;
        public Boolean chorusFruit = null;
        public Boolean riptide = null;
        public Boolean windCharge = null;
        public Boolean portalCreation = null;
        public Boolean waterFlow = null;
        public Boolean lavaFlow = null;
        public Boolean iceMelt = null;
        public Boolean snowAccumulate = null;
        public Boolean leafDecay = null;
        public Boolean cropTrample = null;
        public Boolean explosionBlockDamage = null;
        public Boolean explosionEntityDamage = null;
        public Boolean mobGriefing = null;
        public Boolean itemDrop = null;
        public Boolean itemPickup = null;
        public Boolean keepInventory = null;
        public Boolean keepXp = null;
        public Double cropGrowthMultiplier = null;
        public Double gravityMultiplier = null;
        public Double movementSpeedMultiplier = null;
        public Integer minBuildY = null;
        public Integer maxBuildY = null;
    }

    public static final class ResetJob {
        public String id = "mining";
        public String world = "minecraft:overworld";
        public int everyMinutes = 0;
        public String cron = "";
        public boolean enabled = true;
        public int warnSeconds = 60;
        public ResetJob() {}
        public ResetJob(String id, String world, int everyMinutes) {
            this.id = id;
            this.world = world;
            this.everyMinutes = everyMinutes;
        }
    }

    public static final class Holiday {
        public boolean enabled = true;
        public String startDate = "12-15";
        public String endDate = "01-15";
        public boolean countdownBossBar = true;
        public String timezone = "";
        public boolean snowfall = true;
        public boolean aurora = true;
        public boolean fireworksAtMidnight = true;
        public int adventDays = 25;
        public boolean snowballArena = true;
        public String arenaWorld = "";
        public double arenaX = 0.5, arenaY = 80, arenaZ = 0.5;
        public Map<String, Long> adventRewards = new LinkedHashMap<>();
        {
            adventRewards.put("coins", 500L);
            adventRewards.put("shards", 5L);
        }
    }

    public static final class Economy {
        public boolean enabled = true;
        public String symbol = "$";
        public long startBalance = 500;
        public boolean bankInterest = true;
        public double interestRatePerHour = 0.01;
        public long maxBank = 10_000_000;
        public int payMin = 1;
        public boolean baltopHeads = true;
        public boolean dynamicPrices = true;
        public double inflationStrength = 0.35;
        public int auctionHours = 48;
        public double auctionTax = 0.05;
        public boolean bounties = true;
        public boolean auctionEnabled = true;
    }

    public static final class Social {
        public boolean clans = true;
        public int clanCreateCost = 5000;
        public boolean claims = true;
        public int claimBlocksPerPlayer = 256;
        public boolean parties = true;
        public boolean friends = true;
        public boolean mail = true;
        public boolean marriage = false;
        public boolean chatChannels = true;
        public boolean mentions = true;
        public boolean antiSpam = true;
        public int antiSpamMs = 900;
        public String clanTagFormat = "&8[&b%tag%&8] ";
    }

    public static final class Combat {
        public boolean pvp = true;
        public boolean combatTag = true;
        public int combatTagSeconds = 15;
        public boolean elo = true;
        public int eloStart = 1000;
        public boolean killstreaks = true;
        public String killMessage = "&7%victim% &8was slain by &7%killer% &8(%streak%&8)";
        public boolean duels = true;
        public boolean tournaments = true;
        public boolean kits = true;
        public boolean arenas = true;
        public boolean koth = true;
        public boolean supplyDrops = true;
    }

    public static final class Progression {
        public boolean battlePass = true;
        public int battlePassLevels = 50;
        public boolean quests = true;
        public boolean crates = true;
        public boolean wheel = true;
        public boolean skills = true;
        public boolean homes = true;
        public int maxHomes = 5;
        public boolean warps = true;
        public boolean rtp = true;
    }

    public static final class AntiCheat {
        public boolean enabled = true;
        public String preset = "medium";
        public boolean fly = true;
        public boolean speed = true;
        public boolean bhop = true;
        public boolean noSlow = true;
        public boolean jesus = true;
        public boolean step = true;
        public boolean blink = true;
        public boolean timer = true;
        public boolean reach = true;
        public boolean killAura = true;
        public boolean aimAssist = true;
        public boolean autoClicker = true;
        public boolean velocity = true;
        public boolean nuker = true;
        public boolean badPackets = true;
        public boolean inventory = true;
        public boolean antiXray = false;
        public String punishLadder = "alert,alert,kick,ban";
        public String webhookUrl = "";
        public double webhookMinVl = 10;
        public boolean logToFile = true;
        public int reachMax = 4;
        public double flyMaxTicks = 40;
        public double speedMax = 0.42;
    }

    public static final class Perf {
        public boolean lagClear = true;
        public int lagClearMinutes = 10;
        public int lagClearWarnSeconds = 10;
        public boolean itemMerge = true;
        public double itemMergeRadius = 1.2;
        public boolean entityLimiter = true;
        public int maxEntitiesPerChunk = 64;
        public boolean redstoneLimiter = true;
        public int redstonePerTick = 400;
        public boolean hopperLimiter = true;
        public int hopperPerTick = 200;
        public boolean tpsGuard = true;
        public double tpsGuardBelow = 15.0;
        public boolean memoryWatchdog = true;
        public int memoryWarnPercent = 90;
        public boolean autoSave = true;
    }

    // ---- plumbing ----
    private static Cfg INSTANCE;
    private static Path FILE;

    public static Cfg get() {
        return INSTANCE;
    }

    public static void init(Path dataDir) {
        FILE = dataDir.resolve("config.json");
        Cfg loaded = JsonFile.load(FILE, Cfg.class, Cfg::new);
        boolean migrate = loaded.configVersion < 2;
        INSTANCE = sanitize(loaded);
        if (migrate) save();
    }

    public static void reload() {
        if (FILE == null) return;
        Cfg loaded = JsonFile.load(FILE, Cfg.class, Cfg::new);
        boolean migrate = loaded.configVersion < 2;
        INSTANCE = sanitize(loaded);
        if (migrate) save();
    }

    /** Gson bypasses constructors; make sure object-typed sections are never null. */
    public static Cfg sanitize(Cfg c) {
        if (c.modules == null) c.modules = new Modules();
        if (c.pack == null) c.pack = new Pack();
        if (c.configVersion < 2) {
            // v3.0.1: the UI is a client resource pack, so every player must load it.
            c.pack.force = true;
            c.configVersion = 2;
        }
        if (c.acoustic == null) c.acoustic = new Acoustic();
        if (c.fonts == null) c.fonts = new Fonts();
        if (c.fonts.surfaces == null || c.fonts.surfaces.isEmpty()) {
            c.fonts.surfaces = new Fonts().surfaces;
        }
        if (c.admin == null) c.admin = new Admin();
        if (c.lobby == null) c.lobby = new Lobby();
        if (c.worlds == null) c.worlds = new Worlds();
        if (c.worlds.rules == null) c.worlds.rules = new LinkedHashMap<>();
        if (c.worlds.resets == null) c.worlds.resets = new ArrayList<>();
        if (c.holiday == null) c.holiday = new Holiday();
        if (c.holiday.adventRewards == null) c.holiday.adventRewards = new LinkedHashMap<>();
        if (c.economy == null) c.economy = new Economy();
        if (c.social == null) c.social = new Social();
        if (c.combat == null) c.combat = new Combat();
        if (c.progression == null) c.progression = new Progression();
        if (c.anticheat == null) c.anticheat = new AntiCheat();
        if (c.perf == null) c.perf = new Perf();
        return c;
    }

    public static void save() {
        if (FILE != null) JsonFile.saveAsync(FILE, INSTANCE);
    }

    public static Path dir() {
        return FILE == null ? Path.of("config/omnitools") : FILE.getParent();
    }
}
