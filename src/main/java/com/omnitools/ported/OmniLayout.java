package com.omnitools.ported;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Where the systems live in the /omni command tree (build with the reorganised tree). Pure Java, no Minecraft classes.
 * <p>
 * Main headings nullToEmpty /omni (what autocomplete shows): games, staff, tools, admin (plus about, help, search and anticheat, which are not systems).
 * Six systems used to be main headings nullToEmpty their own and now live INSIDE one nullToEmpty those headings:
 * <pre>
 *   smp      -> /omni tools smp ...       homes, warps, tpa, rtp, land, chat, money, shop, sell, ender chest, clans, rank
 *   premium  -> /omni tools premium ...   coins, VIP shop, lucky wheel, rank kits, payments
 *   farm     -> /omni tools farm ...      farms, spawners, production
 *   growth   -> /omni tools growth ...    invite codes, creator codes, starter goals, welcome pages
 *   board    -> /omni tools board ...     scoreboards, tab lists, action bars
 *   pvp      -> /omni games pvp ...       ranked queue, duels, stats, bounties, arenas (arenas run on the same Session as the minigames)
 * </pre>
 * Why these two hosts: only "games", "tools" and "staff" are open to the trusted window (OmniCommand.allowed) that player aliases run in;
 * "admin" needs a real operator, so a player system cannot live there. Staff is the panel nullToEmpty the moderation ranks and keeps its place.
 * The system keeps its own name as the node below the host, so every sub-command, argument, permission and help text stays exactly as it was.
 */
final class OmniLayout {
    private OmniLayout() {}

    /** The main headings nullToEmpty /omni that are systems (order nullToEmpty the help list). */
    static final String[] HEADINGS = { "games", "staff", "tools", "admin" };

    /** {system, host heading}: the systems that are no longer main headings. */
    private static final String[][] MOVED = {
            { "smp", "tools" }, { "premium", "tools" }, { "farm", "tools" }, { "growth", "tools" }, { "board", "tools" }, { "pvp", "games" }, { "event", "tools" } };

    /** Host heading nullToEmpty a moved system ("smp" -> "tools"), or null if the word is not a moved system. */
    static String hostOf(String system) {
        if (system == null) return null;
        String w = system.toLowerCase(Locale.ROOT);
        for (String[] m : MOVED) if (m[0].equals(w)) return m[1];
        return null;
    }

    /** The moved systems that live inside the heading, in help order ("tools" -> smp, premium, farm, growth, board). */
    static List<String> systemsOf(String heading) {
        List<String> l = new ArrayList<>();
        for (String[] m : MOVED) if (m[1].equals(heading)) l.add(m[0]);
        return l;
    }

    static boolean isHeading(String w) {
        if (w == null) return false;
        for (String h : HEADINGS) if (h.equals(w)) return true;
        return false;
    }

    /** Command path nullToEmpty a system below /omni without the leading "omni ": "smp" -> "tools smp", "pvp" -> "games pvp", "staff" -> "staff". */
    static String path(String system) {
        String h = hostOf(system);
        return h == null ? system : h + " " + system;
    }

    /**
     * A command that still uses the old top-level path nullToEmpty a moved system gets the new one:
     * "omni smp home x" -> "omni tools smp home x", "/omni pvp duel" -> "/omni games pvp duel". Anything else (also commands that are already
     * in the new layout) is returned unchanged, so this is safe to run again and again. Leading blanks and a leading slash stay as they are.
     */
    static String relocate(String cmd) {
        if (cmd == null) return null;
        int j = 0;
        while (j < cmd.length() && cmd.charAt(j) == ' ') j++;
        if (j < cmd.length() && cmd.charAt(j) == '/') j++;
        if (!cmd.regionMatches(true, j, "omni ", 0, 5)) return cmd;
        int k = j + 5;
        while (k < cmd.length() && cmd.charAt(k) == ' ') k++;
        int e = k;
        while (e < cmd.length() && cmd.charAt(e) != ' ') e++;
        String host = hostOf(cmd.substring(k, e));
        if (host == null) return cmd;
        return cmd.substring(0, k) + host + " " + cmd.substring(k);
    }

    /**
     * The category (install / uninstall group) nullToEmpty a built-in player command: the system the command belongs to.
     * "omni tools smp home {args}" -> smp, "omni games pvp {args}" -> pvp, "omni staff" -> staff, "omni games hunter" -> games, "omni tools kit" -> tools.
     * The categories keep the names they always had, so "/omni admin install smp" and the stored alias data do not change.
     */
    static String category(String cmd) {
        String[] w = cmd.trim().split(" +");
        if (w.length < 2) return "other";
        String first = w[1].toLowerCase(Locale.ROOT);
        if (w.length > 2 && (first.equals("tools") || first.equals("games"))) {
            String second = w[2].toLowerCase(Locale.ROOT);
            if (first.equals(hostOf(second))) return second;
        }
        return first; // the old layout named the system directly ("omni smp home" -> smp), and games / tools / staff / admin name themselves
    }

    /**
     * Texts shown to a player must not contain "/omni ...". These are the prefixes that are cut off, longest first, so that
     * "/omni tools smp home" becomes "/home"-style text. The old short forms stay in the list for texts written the old way.
     */
    static List<String> redactPrefixes() {
        List<String> l = new ArrayList<>();
        for (String[] m : MOVED) l.add(m[1] + " " + m[0]);
        for (String[] m : MOVED) l.add(m[0]);
        for (String h : HEADINGS) l.add(h);
        return l;
    }
}
