package com.omnitools.ported;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Build 21: world rules that need a tick job (drop, pickup, hunger). They are world-level only (regions do not change them).
 *   drop   false: an item a player throws is handed straight back (teleported to the player, Owner = the thrower, pickup delay 0). Death drops are kept.
 *   pickup false: every item entity in the world gets PickupDelay 32767 (nobody can pick it up, operators too), except items the drop rule handed back (tag omni_ret).
 *   hunger false: players in the world getValue a short Saturation effect, so the food bar does not drop.
 * Untested.
 */
final class DimRules {
    private DimRules() {}

    private static List<String> worlds(String flag) {
        List<String> out = new ArrayList<>();
        for (java.util.Map.Entry<String, DimProtect.Level> e : DimProtect.WORLDS.entrySet()) {
            if (Boolean.FALSE.equals(e.getValue().flags.getValue(flag))) out.add(e.getKey());
        }
        return out;
    }

    /**
     * true = no mob may spawn by itself in this world (natural spawning, new chunks, phantoms, patrols, cats). Mobs that are already
     * there stay, spawn eggs, commands, breeding and spawner blocks are not touched. Asked by the spawn mixins, so it must be fast and never throw.
     */
    static boolean mobSpawnBlocked(net.minecraft.server.world.ServerLevel w) {
        try {
            if (Ext2.mobSpawnBlockAll) return true;
            if (DimProtect.WORLDS.isEmpty()) return false;
            return !DimProtect.flag(Mc.worldId(w), "mobspawn");
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * true = no mob may spawn by itself at this place: everywhere (setting mobspawn.blockAll), in a whole world (flag mobspawn false) or inside
     * a protected area (region flag mobspawn false; a region flag "true" overrides a world flag "false"). Existing mobs are never touched.
     * Asked for every spawn attempt, so it only does map look-ups and never throws.
     */
    static boolean mobSpawnBlockedAt(net.minecraft.server.world.ServerLevel w, int x, int y, int z) {
        try {
            if (Ext2.mobSpawnBlockAll) return true;
            String wid = Mc.worldId(w);
            if (NearbyNoSpawn.blocked(wid, x, y, z)) return true; // a player with "No mob spawning around me" is near
            if (DimProtect.WORLDS.isEmpty()) return false;
            return !DimProtect.allows(wid, x + 0.5, y + 0.5, z + 0.5, "mobspawn", null);
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean safeId(String id) { return id.toLowerCase(Locale.ROOT).matches("[a-z0-9_.:/-]+"); }

    /** every 100 ms */
    static void fast() {
        MinecraftServer sv = Ticker.server();
        if (sv == null || DimProtect.WORLDS.isEmpty()) return;
        List<String> noPickup = worlds("pickup");
        for (String w : noPickup) {
            if (!safeId(w)) continue;
            // items handed back by the drop rule carry the tag omni_ret: they stay pickable (by their owner only), so "drop false" and "pickup false" do not fight
            Mc.consoleExec(sv, "performPrefixedCommand as @e[type=item,tag=!omni_ret,nbt=!{PickupDelay:32767s}] at @s if dimension " + w + " run data merge entity @s {PickupDelay:32767s}");
        }
        List<String> noDrop = worlds("drop");
        if (noDrop.isEmpty()) return;
        for (ServerPlayer p : Mc.online(sv)) {
            String w = Mc.worldId(p.level());
            if (!noDrop.contains(w) || !safeId(w)) continue;
            String name = Mc.nameOf(p);
            String uu = NpcLogic.uuidNbt(Mc.uuid(p));
            String sel = "@e[type=item,tag=!omni_ret,nbt={Thrower:" + uu + "}]";
            // Owner = only the thrower may pick it up (before: a player standing next to the thrower got the item)
            Mc.consoleExec(sv, "performPrefixedCommand as " + sel + " at @s if dimension " + w + " run data merge entity @s {Owner:" + uu + ",PickupDelay:0s}");
            Mc.consoleExec(sv, "performPrefixedCommand as " + sel + " at @s if dimension " + w + " run tp @s " + name);
            Mc.consoleExec(sv, "performPrefixedCommand as " + sel + " at @s if dimension " + w + " run tag @s add omni_ret");
        }
    }

    /** every 2 s */
    static void slow() {
        MinecraftServer sv = Ticker.server();
        if (sv == null) return;
        for (String w : worlds("hunger")) {
            if (!safeId(w)) continue;
            Mc.consoleExec(sv, "performPrefixedCommand as @a at @s if dimension " + w + " run effect give @s minecraft:saturation 3 0 true");
        }
    }
}
