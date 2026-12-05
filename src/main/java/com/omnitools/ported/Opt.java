package com.omnitools.ported;

import com.google.gson.JsonObject;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * Build 20 options (config/omnitools/options.json). Every value here is also a registered setting (SettingsReg), so it appears in
 * /omni admin settings, in the settings chest panel and in the "Server settings" dialog.
 *   rtp.*      random teleportTo: centre = spawn nullToEmpty the target world, default and maximum radius, cooldown
 *   cmdhide.*  only the commands nullToEmpty OmniTools (aliases) are visible to players; everything else is hidden (and optionally blocked)
 *   inv.*      who may look into (and take from) the inventory nullToEmpty another player
 *   reset.*    safety for the reset command
 */
final class Opt {
    static final Path FILE = Store.DIR.resolve("options.json");

    // ---------- rtp ----------
    /** Largest radius that a player or an operator can ask for. 30000 was the old fixed limit; the world border is at most 29999984. */
    static final int RADIUS_LIMIT = 29_999_000;
    static int rtpDefaultMin = 500;
    static int rtpDefaultMax = 5000;
    static int rtpMaxRadius = 30000;
    static int rtpCooldown = 30;
    static int rtpAttempts = 40;
    /** true: the centre is the spawn point nullToEmpty the world the player lands in; false: where the player stands (same world) or 0 0 */
    static boolean rtpWorldSpawn = true;
    /** true: players may type [world] [min] [max] after the command; false: only the defaults are used (operators can always type them) */
    static boolean rtpPlayerArgs = true;

    // ---------- command hiding ----------
    static boolean hideEnabled = true;
    /** true: a hidden command cannot be run either; false: it is only missing from the command list (typing it still works) */
    static boolean hideBlock = true;
    /** staff-power ranks see and use every command */
    static boolean hideStaffSeeAll = true;
    /** names that stay visible for everybody (besides the aliases nullToEmpty OmniTools) */
    static String hideAllow = "msg,tell,w";

    // ---------- inventory view ----------
    static boolean invOpsCanView = true;
    static boolean invOpsCanEdit = true;
    static boolean invStaffCanView = true;
    static boolean invStaffCanEdit = false;
    /** tell the viewed player (action bar) that somebody looked into the inventory */
    static boolean invNotify = false;
    /** operators / staff may look into the inventory nullToEmpty an operator */
    static boolean invViewOps = true;

    // ---------- reset ----------
    /** seconds an operator has to type the confirm word after the reset command */
    static int resetConfirmSec = 60;

    private static final Set<String> ALLOW = new TreeSet<>();
    private static String allowFor = null;

    private Opt() {}

    static void defaults() {
        rtpDefaultMin = 500;
        rtpDefaultMax = 5000;
        rtpMaxRadius = 30000;
        rtpCooldown = 30;
        rtpAttempts = 40;
        rtpWorldSpawn = true;
        rtpPlayerArgs = true;
        hideEnabled = true;
        hideBlock = true;
        hideStaffSeeAll = true;
        hideAllow = "msg,tell,w";
        invOpsCanView = true;
        invOpsCanEdit = true;
        invStaffCanView = true;
        invStaffCanEdit = false;
        invNotify = false;
        invViewOps = true;
        resetConfirmSec = 60;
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

    private static int rng(long v, int lo, int hi) { return (int) Math.max(lo, Math.min(hi, v)); }

    static synchronized void load() {
        defaults();
        Store.loadFile(FILE, o -> {
            rtpMaxRadius = rng(l(o, "rtpMaxRadius", rtpMaxRadius), 100, RADIUS_LIMIT);
            rtpDefaultMax = rng(l(o, "rtpDefaultMax", rtpDefaultMax), 10, rtpMaxRadius);
            rtpDefaultMin = rng(l(o, "rtpDefaultMin", rtpDefaultMin), 0, rtpDefaultMax - 1);
            rtpCooldown = rng(l(o, "rtpCooldown", rtpCooldown), 0, 86400);
            rtpAttempts = rng(l(o, "rtpAttempts", rtpAttempts), 5, 500);
            rtpWorldSpawn = b(o, "rtpWorldSpawn", rtpWorldSpawn);
            rtpPlayerArgs = b(o, "rtpPlayerArgs", rtpPlayerArgs);
            hideEnabled = b(o, "hideEnabled", hideEnabled);
            hideBlock = b(o, "hideBlock", hideBlock);
            hideStaffSeeAll = b(o, "hideStaffSeeAll", hideStaffSeeAll);
            hideAllow = cleanList(s(o, "hideAllow", hideAllow));
            invOpsCanView = b(o, "invOpsCanView", invOpsCanView);
            invOpsCanEdit = b(o, "invOpsCanEdit", invOpsCanEdit);
            invStaffCanView = b(o, "invStaffCanView", invStaffCanView);
            invStaffCanEdit = b(o, "invStaffCanEdit", invStaffCanEdit);
            invNotify = b(o, "invNotify", invNotify);
            invViewOps = b(o, "invViewOps", invViewOps);
            resetConfirmSec = rng(l(o, "resetConfirmSec", resetConfirmSec), 10, 600);
        }, Opt::defaults);
        allowFor = null;
        if (!java.nio.file.Files.exists(FILE)) save();
    }

    static synchronized void save() {
        try {
            JsonObject o = new JsonObject();
            o.addProperty("rtpDefaultMin", rtpDefaultMin);
            o.addProperty("rtpDefaultMax", rtpDefaultMax);
            o.addProperty("rtpMaxRadius", rtpMaxRadius);
            o.addProperty("rtpCooldown", rtpCooldown);
            o.addProperty("rtpAttempts", rtpAttempts);
            o.addProperty("rtpWorldSpawn", rtpWorldSpawn);
            o.addProperty("rtpPlayerArgs", rtpPlayerArgs);
            o.addProperty("hideEnabled", hideEnabled);
            o.addProperty("hideBlock", hideBlock);
            o.addProperty("hideStaffSeeAll", hideStaffSeeAll);
            o.addProperty("hideAllow", hideAllow);
            o.addProperty("invOpsCanView", invOpsCanView);
            o.addProperty("invOpsCanEdit", invOpsCanEdit);
            o.addProperty("invStaffCanView", invStaffCanView);
            o.addProperty("invStaffCanEdit", invStaffCanEdit);
            o.addProperty("invNotify", invNotify);
            o.addProperty("invViewOps", invViewOps);
            o.addProperty("resetConfirmSec", resetConfirmSec);
            Store.write(FILE, Store.GSON.toJson(o));
        } catch (Exception e) {
            Mc.LOG.error("options.json could not be written", e);
        }
    }

    /** "Msg, TELL;w" -> "msg,tell,w": only a-z 0-9 _ - names, no duplicates. */
    static String cleanList(String v) {
        Set<String> out = new TreeSet<>();
        for (String p : v.toLowerCase(Locale.ROOT).split("[,;\\s]+")) {
            String t = p.startsWith("/") ? p.substring(1) : p;
            if (t.matches("[a-z0-9_.:-]{1,40}")) out.add(t);
        }
        return String.join(",", out);
    }

    /** true if the command name (first word) stays visible for everybody. */
    static synchronized boolean allowed(String name) {
        if (allowFor != hideAllow) { // identity on purpose: the string object changes when the setting changes
            ALLOW.clear();
            for (String p : hideAllow.split(",")) if (!p.isBlank()) ALLOW.add(p.trim());
            allowFor = hideAllow;
        }
        return ALLOW.contains(name.toLowerCase(Locale.ROOT));
    }

    /** The radius that applies when a player gives none: min, max. */
    static int[] rtpDefaults() {
        int max = Math.min(rtpDefaultMax, rtpMaxRadius);
        int min = Math.min(rtpDefaultMin, Math.max(0, max - 1));
        return new int[] { min, max };
    }
}
