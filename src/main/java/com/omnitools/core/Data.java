package com.omnitools.core;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-player persistent data shared by every module (economy, combat, progression, social).
 * One map, one atomic file, saved on a timer instead of every mutation.
 */
public final class Data {
    public static final class PlayerData {
        public String name = "";
        public double coins = 500;
        public double shards = 0;
        public double bank = 0;
        public long lastInterest = System.currentTimeMillis();
        public int kills = 0;
        public int deaths = 0;
        public int streak = 0;
        public int bestStreak = 0;
        public int elo = 1000;
        public long playtimeSeconds = 0;
        public long lastSeen = System.currentTimeMillis();
        public long claimBlocks = 0;
        public int battlePassXp = 0;
        public int battlePassLevel = 0;
        public boolean premiumPass = false;
        public List<Integer> bpClaimed = new ArrayList<>();
        public String questDay = "";
        public int adventDay = 0;
        public long adventClaimedAt = 0;
        public boolean payEnabled = true;
        public boolean friendsEnabled = true;
        public String clanId = "";
        public Map<String, String> homes = new LinkedHashMap<>();
        public Map<String, Integer> skills = new LinkedHashMap<>();
        public Map<String, Integer> quests = new LinkedHashMap<>();
        public Map<String, Long> cooldowns = new LinkedHashMap<>();
        public Map<String, Long> crates = new LinkedHashMap<>();
        public List<String> friends = new ArrayList<>();
        public List<String> ignore = new ArrayList<>();
        public List<String> mail = new ArrayList<>();
        public Map<String, String> dimData = new LinkedHashMap<>();

        public int skill(String id) { return skills.getOrDefault(id, 0); }

        public boolean cooldownReady(String key, long ms) {
            Long last = cooldowns.get(key);
            return last == null || System.currentTimeMillis() - last >= ms;
        }

        public void markCooldown(String key) {
            cooldowns.put(key, System.currentTimeMillis());
        }
    }

    private static final Map<UUID, PlayerData> PLAYERS = new ConcurrentHashMap<>();
    private static Path file;
    private static boolean dirty;

    private Data() {}

    public static void init(Path dataDir) {
        file = dataDir.resolve("players.json");
        Map<String, PlayerData> raw = JsonFile.load(file, Map.class, LinkedHashMap::new);
        PLAYERS.clear();
        if (raw != null) {
            for (Map.Entry<String, PlayerData> e : raw.entrySet()) {
                try {
                    PLAYERS.put(UUID.fromString(e.getKey()), e.getValue());
                } catch (Exception ignored) {
                }
            }
        }
        Log.info("Loaded " + PLAYERS.size() + " player profiles");
    }

    public static PlayerData get(UUID id) {
        return PLAYERS.computeIfAbsent(id, k -> new PlayerData());
    }

    public static PlayerData get(ServerPlayer player) {
        PlayerData d = get(player.getUUID());
        d.name = player.getName().getString();
        return d;
    }

    public static PlayerData byName(MinecraftServer server, String name) {
        if (name == null) return null;
        ServerPlayer online = server.getPlayerList().getPlayerByName(name);
        if (online != null) return get(online);
        for (PlayerData d : PLAYERS.values()) {
            if (d.name.equalsIgnoreCase(name)) return d;
        }
        return null;
    }

    public static UUID uuidByName(MinecraftServer server, String name) {
        ServerPlayer online = server.getPlayerList().getPlayerByName(name);
        if (online != null) return online.getUUID();
        for (Map.Entry<UUID, PlayerData> e : PLAYERS.entrySet()) {
            if (e.getValue().name.equalsIgnoreCase(name)) return e.getKey();
        }
        return null;
    }

    public static String nameOf(UUID id) {
        PlayerData d = PLAYERS.get(id);
        return d == null ? "?" : d.name;
    }

    public static Map<UUID, PlayerData> all() {
        return PLAYERS;
    }

    public static void markDirty() { dirty = true; }

    public static void saveIfDirty() {
        if (!dirty || file == null) return;
        dirty = false;
        Map<String, PlayerData> out = new LinkedHashMap<>();
        for (Map.Entry<UUID, PlayerData> e : PLAYERS.entrySet()) out.put(e.getKey().toString(), e.getValue());
        JsonFile.saveAsync(file, out);
    }

    public static void saveNow() {
        if (file == null) return;
        dirty = false;
        Map<String, PlayerData> out = new LinkedHashMap<>();
        for (Map.Entry<UUID, PlayerData> e : PLAYERS.entrySet()) out.put(e.getKey().toString(), e.getValue());
        JsonFile.save(file, out);
    }

    /** Ensures a value never drops below zero after a purchase. */
    public static boolean take(PlayerData d, String currency, double amount) {
        if (amount < 0) return false;
        switch (currency) {
            case "shards" -> {
                if (d.shards < amount) return false;
                d.shards -= amount;
            }
            default -> {
                if (d.coins < amount) return false;
                d.coins -= amount;
            }
        }
        markDirty();
        return true;
    }

    public static void give(PlayerData d, String currency, double amount) {
        if ("shards".equals(currency)) d.shards += amount;
        else d.coins += amount;
        markDirty();
    }

    public static double balance(PlayerData d, String currency) {
        return "shards".equals(currency) ? d.shards : d.coins;
    }
}
