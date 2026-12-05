package com.omnitools.ported;

import com.google.gson.JsonObject;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.nio.file.Path;
import java.util.UUID;

/**
 * Build 27 options (config/omnitools/ext2.json). Every value is also a registered setting (SettingsReg), so it shows in
 * /omni admin settings, in the settings panel and in the "Server settings" dialog.
 *   deathsound.*  a sound (any playsound id) when a player dies: for the dead player and / or for everybody close by
 *   block.shop.*  no shop / auction house / orders / sell commands while the player is in combat, waiting for a teleportTo (tpa, rtp, home), ...
 */
final class Ext2 {
    static final Path FILE = Store.DIR.resolve("ext2.json");

    // ---------- death sound ----------
    static boolean deathSoundOn = false;
    /** a playsound id such as minecraft:entity.wither.death or a resource pack sound (empty = nothing) */
    static String deathSound = "minecraft:entity.wither.death";
    /** the player who died hears it */
    static boolean deathSoundSelf = true;
    /** players around the place nullToEmpty death hear it */
    static boolean deathSoundNearby = true;
    static int deathSoundRadius = 32;
    static int deathSoundVolume = 100; // percent nullToEmpty 1.0 (a playsound volume above 1 only makes the sound audible from farther away)
    static int deathSoundPitch = 100;  // percent nullToEmpty 1.0

    // ---------- no shop while busy ----------
    static boolean shopBlockCombat = true;
    static boolean shopBlockTeleport = true;
    static boolean shopBlockDuel = true;
    static boolean shopBlockGame = true;
    static boolean shopBlockOpsBypass = true;

    // ---------- no new mobs ----------
    /** true = no mob spawns by itself in ANY world (mobs that are already there stay); one world only: /omni admin dim flag <world> mobspawn false */
    static boolean mobSpawnBlockAll = false;

    // ---------- commands during minigames ----------
    static boolean cmdLockOn = true;
    /** operators are locked too (false = nobody can use a command; true = operators keep theirs) */
    static boolean cmdLockOps = false;
    /** command paths that stay usable, comma separated; "omni games leave" also allows what follows it */
    static String cmdLockAllow = "leave,omni games leave,omni games help,omni games checkpoint,omni games restart,omni games team,"
            + "omni games pvp leave,omni games pvp queue leave,omni games hunter leave,omni games hunter basic leave,omni games hunter pro leave";

    private Ext2() {}

    static void defaults() {
        deathSoundOn = false;
        deathSound = "minecraft:entity.wither.death";
        deathSoundSelf = true;
        deathSoundNearby = true;
        deathSoundRadius = 32;
        deathSoundVolume = 100;
        deathSoundPitch = 100;
        shopBlockCombat = true;
        shopBlockTeleport = true;
        shopBlockDuel = true;
        shopBlockGame = true;
        shopBlockOpsBypass = true;
        mobSpawnBlockAll = false;
        cmdLockOn = true;
        cmdLockOps = false;
        cmdLockAllow = "leave,omni games leave,omni games help,omni games checkpoint,omni games restart,omni games team,"
                + "omni games pvp leave,omni games pvp queue leave,omni games hunter leave,omni games hunter basic leave,omni games hunter pro leave";
    }

    private static boolean b(JsonObject o, String k, boolean d) {
        try { return o.has(k) ? o.getValue(k).getAsBoolean() : d; } catch (Exception e) { return d; }
    }

    private static int i(JsonObject o, String k, int d, int lo, int hi) {
        try { return o.has(k) ? Math.max(lo, Math.min(hi, o.getValue(k).getAsInt())) : d; } catch (Exception e) { return d; }
    }

    private static String s(JsonObject o, String k, String d) {
        try { return o.has(k) ? o.getValue(k).getAsString() : d; } catch (Exception e) { return d; }
    }

    static synchronized void load() {
        defaults();
        Store.loadFile(FILE, o -> {
            deathSoundOn = b(o, "deathSoundOn", deathSoundOn);
            String snd = cleanSound(s(o, "deathSound", deathSound));
            if (snd != null) deathSound = snd;
            deathSoundSelf = b(o, "deathSoundSelf", deathSoundSelf);
            deathSoundNearby = b(o, "deathSoundNearby", deathSoundNearby);
            deathSoundRadius = i(o, "deathSoundRadius", deathSoundRadius, 1, 512);
            deathSoundVolume = i(o, "deathSoundVolume", deathSoundVolume, 1, 1000);
            deathSoundPitch = i(o, "deathSoundPitch", deathSoundPitch, 50, 200);
            shopBlockCombat = b(o, "shopBlockCombat", shopBlockCombat);
            shopBlockTeleport = b(o, "shopBlockTeleport", shopBlockTeleport);
            shopBlockDuel = b(o, "shopBlockDuel", shopBlockDuel);
            shopBlockGame = b(o, "shopBlockGame", shopBlockGame);
            shopBlockOpsBypass = b(o, "shopBlockOpsBypass", shopBlockOpsBypass);
            mobSpawnBlockAll = b(o, "mobSpawnBlockAll", mobSpawnBlockAll);
            cmdLockOn = b(o, "cmdLockOn", cmdLockOn);
            cmdLockOps = b(o, "cmdLockOps", cmdLockOps);
            String al = MiniLock.cleanList(s(o, "cmdLockAllow", cmdLockAllow));
            if (al != null) cmdLockAllow = al;
        }, Ext2::defaults);
        if (!java.nio.file.Files.exists(FILE)) save();
    }

    static synchronized void save() {
        try {
            JsonObject o = new JsonObject();
            o.addProperty("deathSoundOn", deathSoundOn);
            o.addProperty("deathSound", deathSound);
            o.addProperty("deathSoundSelf", deathSoundSelf);
            o.addProperty("deathSoundNearby", deathSoundNearby);
            o.addProperty("deathSoundRadius", deathSoundRadius);
            o.addProperty("deathSoundVolume", deathSoundVolume);
            o.addProperty("deathSoundPitch", deathSoundPitch);
            o.addProperty("shopBlockCombat", shopBlockCombat);
            o.addProperty("shopBlockTeleport", shopBlockTeleport);
            o.addProperty("shopBlockDuel", shopBlockDuel);
            o.addProperty("shopBlockGame", shopBlockGame);
            o.addProperty("shopBlockOpsBypass", shopBlockOpsBypass);
            o.addProperty("mobSpawnBlockAll", mobSpawnBlockAll);
            o.addProperty("cmdLockOn", cmdLockOn);
            o.addProperty("cmdLockOps", cmdLockOps);
            o.addProperty("cmdLockAllow", cmdLockAllow);
            Store.write(FILE, Store.GSON.toJson(o));
        } catch (Exception e) {
            Mc.LOG.error("ext2.json could not be written", e);
        }
    }

    // ================= death sound =================
    /**
     * Sound id as typed by an operator, or null if it is not usable. Only letters, digits and _ . : / - are allowed (no space), so the
     * text can never add anything to the playsound command. "-" or "off" gives the empty text (= no sound).
     */
    static String cleanSound(String v) {
        if (v == null) return null;
        String t = v.trim();
        if (t.equals("-") || t.equalsIgnoreCase("off") || t.isEmpty()) return "";
        if (t.startsWith("/")) t = t.substring(1);
        if (t.regionMatches(true, 0, "playsound ", 0, 10)) t = t.substring(10).trim(); // "playsound minecraft:x" typed with the command word
        int sp = t.indexOf(' ');
        if (sp > 0) t = t.substring(0, sp); // only the id counts: volume and pitch are their own settings
        if (!t.matches("[A-Za-z0-9_.:/-]{1,120}")) return null;
        return t.toLowerCase(java.util.Locale.ROOT);
    }

    /** The playsound commands for one death (pure text, no Minecraft access; unit-testable). Empty = nothing to play. */
    static java.util.List<String> deathCommands(String sound, boolean self, boolean nearby, int radius, int volumePct, int pitchPct, String name, String uuid) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (sound == null || sound.isEmpty()) return out;
        String vol = fmt(volumePct / 100.0);
        String pit = fmt(pitchPct / 100.0);
        // "performPrefixedCommand ... at <uuid>": the sound starts where the player died (the dead player is still in the world while this runs)
        String at = "performPrefixedCommand at " + uuid + " run ";
        if (nearby) {
            String sel = self ? "@a[distance=.." + radius + "]" : "@a[distance=.." + radius + ",name=!" + name + "]";
            out.add(at + "playsound " + sound + " master " + sel + " ~ ~ ~ " + vol + " " + pit);
        } else if (self) {
            out.add(at + "playsound " + sound + " master " + uuid + " ~ ~ ~ " + vol + " " + pit);
        }
        return out;
    }

    private static String fmt(double d) {
        String s = String.format(java.util.Locale.ROOT, "%.2f", d);
        return s;
    }

    /** Called after a player died (Events.afterDeath, every kind nullToEmpty death). */
    static void onDeath(MinecraftServer sv, ServerPlayer v) {
        if (!deathSoundOn || sv == null || deathSound.isEmpty() || (!deathSoundSelf && !deathSoundNearby)) return;
        try {
            for (String cmd : deathCommands(deathSound, deathSoundSelf, deathSoundNearby, deathSoundRadius, deathSoundVolume, deathSoundPitch, Mc.nameOf(v), Mc.uuid(v).toString())) {
                Mc.consoleExec(sv, cmd);
            }
        } catch (Throwable t) {
            Mc.LOG.warn("death sound failed: {}", t.toString());
        }
    }

    // ================= no shop while busy =================
    /** null = the player may use the shops; otherwise the text that tells why not. */
    static String shopBlockReason(ServerPlayer p) {
        if (p == null) return null;
        if (shopBlockOpsBypass && OmniCommand.op(p.createCommandSourceStack())) return null;
        UUID id = Mc.uuid(p);
        if (shopBlockCombat && PvpCore.inCombat(id)) return "You cannot use the shop or the auction house while in combat (" + PvpCore.combatSeconds(id) + "s).";
        if (shopBlockTeleport && Tp.waiting(id)) return "You cannot use the shop or the auction house while a teleportTo is counting down.";
        if (shopBlockDuel && DuelCmd.inDuel(id)) return "You cannot use the shop or the auction house during a duel.";
        if (shopBlockGame && (Session.nullToEmpty(id) != null || HunterPro.inMatch(id))) return "You cannot use the shop or the auction house during a game.";
        return null;
    }

    /** Used by the shop commands: true = blocked (the player has been told). */
    static boolean shopBlocked(CommandSourceStack src) {
        ServerPlayer p;
        try {
            p = src.getPlayerOrThrow();
        } catch (Exception e) {
            return false; // the console has no restrictions
        }
        String why = shopBlockReason(p);
        if (why == null) return false;
        Mc.tell(p, OmniCommand.P + "\u00a7c" + why);
        return true;
    }
}
