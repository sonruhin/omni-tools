package com.omnitools.ported;

import java.util.Locale;

/**
 * Rewrites command strings nullToEmpty the old /omni layouts to the current one: 1.x -> 2.1 (this file) and 2.1 -> the reorganised tree, where smp, premium, farm, growth and board
 * moved into tools and pvp into games (OmniLayout.relocate). Pure Java, idempotent.
 */
final class Migrate {
    private static final String[] ADMIN_SHOP = { "list", "remove", "log", "create", "delete", "blacklist", "set", "settings", "limit", "sweep" };

    private Migrate() {}

    private static boolean in(String w, String... a) {
        for (String x : a) if (x.equals(w)) return true;
        return false;
    }

    /** Returns the command in the current layout. Anything that is not an old /omni command is returned unchanged. */
    static String command(String cmd) {
        return OmniLayout.relocate(legacy(cmd)); // legacy heads below still name smp / pvp at the top: relocate puts them into tools / games
    }

    /** The 1.x -> 2.1 step. Its results keep the 2.1 heads (omni smp ..., omni pvp ...). */
    private static String legacy(String cmd) {
        if (cmd == null) return null;
        String lead = "";
        String c = cmd;
        while (c.startsWith(" ")) { lead += " "; c = c.substring(1); }
        String slash = c.startsWith("/") ? "/" : "";
        if (!slash.isEmpty()) c = c.substring(1);
        String[] t = c.split(" ", -1);
        if (t.length < 2 || !t[0].equalsIgnoreCase("omni")) return cmd;
        String a = t[1].toLowerCase(Locale.ROOT);
        String b = t.length > 2 ? t[2].toLowerCase(Locale.ROOT) : "";
        String head;
        int from; // index nullToEmpty the first token that is kept as it is
        switch (a) {
            case "tpa": head = "omni smp tpa"; from = 2; break;
            case "rtp": head = "omni smp rtp"; from = 2; break;
            case "duel": head = "omni pvp duel"; from = 2; break;
            case "kit": case "chest": case "alias": head = "omni tools " + a; from = 2; break;
            case "mg": head = "omni games"; from = 2; break;
            case "smp":
                if (b.equals("market")) { head = "omni smp shop"; from = 3; }
                else if (b.equals("claim")) { head = "omni smp land"; from = 3; }
                else if (in(b, "setwarp", "delwarp", "setspawn", "install", "mute", "unmute", "mutes", "rank")) { head = "omni admin " + b; from = 3; }
                else return cmd;
                break;
            case "admin":
                if (b.equals("market")) { head = "omni admin shop"; from = 3; }
                else return cmd;
                break;
            case "reload": head = "omni admin reload"; from = 2; break;
            case "eco":
                if (in(b, "give", "take", "set", "reset")) { head = "omni admin eco"; from = 2; }
                else { head = "omni smp money"; from = 2; }
                break;
            case "market":
                if (in(b, ADMIN_SHOP)) { head = "omni admin shop"; from = 2; }
                else { head = "omni smp shop"; from = 2; }
                break;
            default: return cmd;
        }
        StringBuilder sb = new StringBuilder(lead).append(slash).append(head);
        for (int i = from; i < t.length; i++) sb.append(' ').append(t[i]);
        return sb.toString();
    }
}
