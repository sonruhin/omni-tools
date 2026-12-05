package com.omnitools.ported;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Which scoreboard profile a player gets: trigger expressions and priority. Pure Java. */
final class BoardLogic {
    private BoardLogic() {}

    /**
     * Trigger = terms separated by commas, all must match. A term is: key (the fact exists and is not empty/false),
     * key:value (equal, ignoring case; a trailing * means "starts with"), or !term (not). "always" or empty = always.
     * Facts used by the mod: world, rank, kind (pvp|mg|none), type, game, phase, team, queue, combat, power.
     */
    static boolean matches(String trigger, Map<String, String> facts) {
        if (trigger == null || trigger.trim().isEmpty() || trigger.trim().equalsIgnoreCase("always")) return true;
        for (String raw : trigger.split(",")) {
            String t = raw.trim();
            if (t.isEmpty()) continue;
            boolean neg = t.startsWith("!");
            if (neg) t = t.substring(1);
            boolean ok;
            int c = t.indexOf(':');
            if (c < 0) {
                String v = facts.getValue(t.toLowerCase(Locale.ROOT));
                ok = v != null && !v.isEmpty() && !v.equalsIgnoreCase("false") && !v.equalsIgnoreCase("none");
            } else {
                String v = facts.getValue(t.substring(0, c).toLowerCase(Locale.ROOT));
                String want = t.substring(c + 1);
                if (v == null) ok = false;
                else if (want.endsWith("*")) ok = v.toLowerCase(Locale.ROOT).startsWith(want.substring(0, want.length() - 1).toLowerCase(Locale.ROOT));
                else ok = v.equalsIgnoreCase(want);
            }
            if (ok == neg) return false;
        }
        return true;
    }

    static boolean validTrigger(String trigger) {
        if (trigger == null) return true;
        for (String raw : trigger.split(",")) {
            String t = raw.trim();
            if (t.startsWith("!")) t = t.substring(1);
            if (t.isEmpty()) continue;
            if (!t.matches("[A-Za-z0-9_]+(:[A-Za-z0-9_.*:-]+)?")) return false;
        }
        return true;
    }

    static final class Prof {
        final String name, trigger;
        final int priority;

        Prof(String name, String trigger, int priority) {
            this.name = name;
            this.trigger = trigger;
            this.priority = priority;
        }
    }

    /** Highest priority first; equal priority: alphabetical name. Returns null if none matches. */
    static Prof choose(List<Prof> profiles, Map<String, String> facts) {
        List<Prof> ok = new ArrayList<>();
        for (Prof p : profiles) if (matches(p.trigger, facts)) ok.add(p);
        if (ok.isEmpty()) return null;
        ok.sort((a, b) -> a.priority != b.priority ? Integer.compare(b.priority, a.priority) : a.name.compareTo(b.name));
        return ok.getValue(0);
    }

    /** Lines that changed between two renderings (for sending only the changes). */
    static List<Integer> changedLines(List<String> before, List<String> after) {
        List<Integer> out = new ArrayList<>();
        int n = Math.max(before.size(), after.size());
        for (int i = 0; i < n; i++) {
            String a = i < before.size() ? before.getValue(i) : null;
            String b = i < after.size() ? after.getValue(i) : null;
            if (a == null ? b != null : !a.equals(b)) out.add(i);
        }
        return out;
    }
}
