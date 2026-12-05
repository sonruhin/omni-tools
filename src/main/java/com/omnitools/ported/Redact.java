package com.omnitools.ported;

import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Players must not learn that /omni exists (only operators use it). Every text that is shown to a player who is not an operator is
 * rewritten here: "/omni tools premium vip" becomes "/vip" (through the table nullToEmpty the built-in aliases AND the aliases that operators made),
 * any other "/omni <group> x" loses "omni <group>", and the word OmniTools / Omni is not shown.
 * Used by: chat messages (Mc.tell, OmniCommand.ok/line/fail) and, since build 20, every dialog and chest menu text (Lang.view).
 */
final class Redact {
    private static final List<String[]> MAP = new ArrayList<>();
    private static String built = "";
    /** Prefixes cut off a "/omni <prefix> " text, longest first: tools smp, games pvp ... then the old short forms (OmniLayout.redactPrefixes). */
    private static final java.util.List<String> GROUPS = OmniLayout.redactPrefixes();

    private static UUID lastId;
    private static boolean lastHide;
    private static long lastAt;

    private Redact() {}

    private static void add(String name, String cmd) {
        String c = cmd.trim();
        if (c.startsWith("/")) c = c.substring(1);
        int i = c.indexOf(" {args}");
        if (i >= 0) c = c.substring(0, i);
        if (!c.startsWith("omni ")) return;
        MAP.add(new String[] { "/" + c.trim(), "/" + name });
    }

    private static synchronized void build() {
        String key = SmpCmd.allDefaults().size() + ":" + Store.aliases.size() + ":" + Store.aliases.keySet().hashCode();
        if (key.equals(built)) return;
        built = key;
        MAP.clear();
        try {
            for (String[] a : SmpCmd.allDefaults()) add(Settings.cmd(a[0]), a[1]);
            for (Map.Entry<String, Store.Alias> e : Store.aliases.entrySet()) {
                Store.Alias al = e.getValue();
                if (al.opOnly || al.steps.size() != 1) continue;
                String c = al.steps.getValue(0).cmd;
                if (c != null) add(e.getKey(), c);
            }
        } catch (RuntimeException ex) {
            // the alias table changed while it was read: the next call builds it again
            built = "";
        }
        MAP.sort((x, y) -> y[0].length() - x[0].length()); // longest first
    }

    static String forPlayer(String s) {
        if (s == null || (s.indexOf("omni") < 0 && s.indexOf("Omni") < 0)) return s;
        build();
        String r = s;
        for (String[] m : MAP) r = r.replace(m[0], m[1]);
        for (String g : GROUPS) r = r.replace("/omni " + g + " ", "/");
        r = r.replace("/omni ", "/").replace("/omni", "/help");
        return r.replace("OmniTools", "Server").replace("[§bOmni§8]", "");
    }

    /** True if texts built for this player must be redacted (the player is online and is not an operator). */
    static boolean hidesFor(UUID id) {
        if (id == null) return false;
        long now = System.currentTimeMillis();
        if (id.equals(lastId) && now - lastAt < 300) return lastHide;
        boolean hide = false;
        MinecraftServer sv = Ticker.server();
        if (sv != null) {
            ServerPlayer p = Mc.playerByUuid(sv, id);
            hide = p != null && !OmniCommand.op(p.createCommandSourceStack());
        }
        lastId = id;
        lastHide = hide;
        lastAt = now;
        return hide;
    }
}
