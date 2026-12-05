package com.example.omni_tools;

import java.util.Locale;

/** Pure team/clan rules (no Minecraft classes, unit tested): names, roles and who may do what. */
final class ClanLogic {
    static final int MEMBER = 0, MOD = 1, OWNER = 2;

    private ClanLogic() {}

    static boolean validName(String s) { return s != null && s.matches("[A-Za-z0-9_]{3,16}"); }

    static boolean validTag(String s) { return s != null && s.matches("[A-Za-z0-9]{2,5}"); }

    static String key(String s) { return s == null ? "" : s.toLowerCase(Locale.ROOT); }

    static String roleName(int role) { return role >= OWNER ? "owner" : role == MOD ? "moderator" : "member"; }

    static boolean canInvite(int role) { return role >= MOD; }

    static boolean canKick(int actor, int target) { return actor >= MOD && actor > target; }

    static boolean canPromote(int actor, int target) { return actor == OWNER && target < MOD; }

    static boolean canDemote(int actor, int target) { return actor == OWNER && target == MOD; }

    static boolean canDisband(int role) { return role == OWNER; }

    static boolean canSetHome(int role) { return role >= MOD; }

    /** Friendly fire is blocked only when both are in the same clan and the clan has pvp off. */
    static boolean blocksDamage(String clanA, String clanB, boolean clanPvp) {
        return clanA != null && clanA.equals(clanB) && !clanPvp;
    }

    static int maxMembers(int base, int upgrades, int perUpgrade) { return Math.max(1, base + Math.max(0, upgrades) * Math.max(0, perUpgrade)); }
}
