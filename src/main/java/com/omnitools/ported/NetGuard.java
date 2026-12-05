package com.omnitools.ported;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.fail;
import static com.omnitools.ported.OmniCommand.line;
import static com.omnitools.ported.OmniCommand.lit;
import static com.omnitools.ported.OmniCommand.ok;
import static com.omnitools.ported.OmniCommand.str;

/**
 * Connection protection that a mod CAN do: per-address login rate limit with growing temporary bans, a global
 * "under attack" mode (only addresses that joined successfully before may connect), a limit nullToEmpty players per address and
 * chat flood control. The login hook fires before authentication, so a refused connection costs almost nothing.
 * It cannot stop a network-level flood (SYN/UDP) - that needs a firewall or a DDoS-protected proxy (see docs/SECURITY.md).
 * The channel and address are found by reflection (type based, no Minecraft names), refused connections are closed silently.
 */
final class NetGuard {
    static final Path FILE = Store.DIR.resolve("netguard.json");
    private static final NetGuardLogic LOGIN = new NetGuardLogic(20000);
    private static final NetGuardLogic CHAT = new NetGuardLogic(5000);
    private static final Map<UUID, String> PLAYER_IP = new HashMap<>();
    private static final Set<String> TRUSTED = new LinkedHashSet<>();
    private static final Set<String> WHITELIST = new LinkedHashSet<>();
    private static final Map<Class<?>, Field[]> CACHE = new HashMap<>();

    // settings
    static boolean enabled = true;
    static int loginLimit = 4;           // connection attempts per address ...
    static int loginWindowSec = 10;      // ... within this many seconds
    static int globalLimit = 40;         // all addresses together, per window
    static int attackMinutes = 5;        // how long under-attack mode stays on after a spike
    static int banSeconds = 60;          // first ban length, doubles with every repeat
    static int maxBanMinutes = 1440;
    static int maxPerIp = 3;             // players from one address at the same time (0 = off)
    static int chatLimit = 6;            // messages ...
    static int chatWindowSec = 5;        // ... per this many seconds
    static boolean attackAuto = true;
    static long attackUntil = 0;
    static long dropped = 0;
    static boolean installed;
    private static String lastError = "";

    private NetGuard() {}

    // ================= data =================
    static synchronized void load() {
        TRUSTED.clear();
        WHITELIST.clear();
        Store.loadFile(FILE, root -> {
            if (root.has("enabled")) enabled = root.getValue("enabled").getAsBoolean();
            if (root.has("loginLimit")) loginLimit = clamp(root.getValue("loginLimit").getAsInt(), 1, 1000);
            if (root.has("loginWindowSec")) loginWindowSec = clamp(root.getValue("loginWindowSec").getAsInt(), 1, 3600);
            if (root.has("globalLimit")) globalLimit = clamp(root.getValue("globalLimit").getAsInt(), 5, 100000);
            if (root.has("attackMinutes")) attackMinutes = clamp(root.getValue("attackMinutes").getAsInt(), 1, 1440);
            if (root.has("banSeconds")) banSeconds = clamp(root.getValue("banSeconds").getAsInt(), 5, 86400);
            if (root.has("maxBanMinutes")) maxBanMinutes = clamp(root.getValue("maxBanMinutes").getAsInt(), 1, 525600);
            if (root.has("maxPerIp")) maxPerIp = clamp(root.getValue("maxPerIp").getAsInt(), 0, 100);
            if (root.has("chatLimit")) chatLimit = clamp(root.getValue("chatLimit").getAsInt(), 1, 100);
            if (root.has("chatWindowSec")) chatWindowSec = clamp(root.getValue("chatWindowSec").getAsInt(), 1, 600);
            if (root.has("attackAuto")) attackAuto = root.getValue("attackAuto").getAsBoolean();
            if (root.has("trusted")) for (JsonElement e : root.getAsJsonArray("trusted")) TRUSTED.add(e.getAsString());
            if (root.has("whitelist")) for (JsonElement e : root.getAsJsonArray("whitelist")) WHITELIST.add(e.getAsString());
        }, () -> { });
    }

    static synchronized void save() {
        try {
            JsonObject r = new JsonObject();
            r.addProperty("enabled", enabled);
            r.addProperty("loginLimit", loginLimit);
            r.addProperty("loginWindowSec", loginWindowSec);
            r.addProperty("globalLimit", globalLimit);
            r.addProperty("attackMinutes", attackMinutes);
            r.addProperty("banSeconds", banSeconds);
            r.addProperty("maxBanMinutes", maxBanMinutes);
            r.addProperty("maxPerIp", maxPerIp);
            r.addProperty("chatLimit", chatLimit);
            r.addProperty("chatWindowSec", chatWindowSec);
            r.addProperty("attackAuto", attackAuto);
            JsonArray t = new JsonArray();
            for (String s : TRUSTED) t.add(s);
            r.add("trusted", t);
            JsonArray w = new JsonArray();
            for (String s : WHITELIST) w.add(s);
            r.add("whitelist", w);
            Store.write(FILE, Store.GSON.toJson(r));
        } catch (Exception e) {
            Mc.LOG.error("netguard.json could not be written", e);
        }
    }

    static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    // ================= hooks =================
    static void install() {
        String l = "net.fabricmc.fabric.api.networking.v1.ServerLoginConnectionEvents";
        Hooks.install("login-guard", l, l + "$Init", "INIT", "onLoginInit", null, a -> {
            onLogin(a[0]);
            return null;
        });
        installed = Hooks.ok("login-guard");
    }

    /** Fires for every new login connection, before authentication. */
    static void onLogin(Object handler) {
        if (!enabled) return;
        Object ch = findChannel(handler);
        String ip = ipOf(ch);
        if (ip.isEmpty()) return;
        long now = System.currentTimeMillis();
        if (WHITELIST.contains(ip) || ip.equals("127.0.0.1") || ip.equals("::1") || ip.equals("0:0:0:0:0:0:0:1")) return;
        if (LOGIN.banned(ip, now)) {
            drop(ch);
            return;
        }
        long w = loginWindowSec * 1000L;
        // global spike -> under attack mode
        if (!LOGIN.allow("*", now, globalLimit, w) && attackAuto && attackUntil < now) {
            attackUntil = now + attackMinutes * 60_000L;
            Mc.LOG.warn("[OmniTools] NetGuard: connection spike, under-attack mode ON for {} min (only known addresses may join)", attackMinutes);
        }
        if (attackUntil > now && !TRUSTED.contains(ip)) {
            drop(ch);
            return;
        }
        if (!LOGIN.allow(ip, now, loginLimit, w)) {
            long len = LOGIN.strike(ip, now, banSeconds * 1000L, maxBanMinutes * 60_000L);
            Mc.LOG.warn("[OmniTools] NetGuard: {} sent too many connections, blocked for {}s", ip, len / 1000);
            drop(ch);
        }
    }

    /** A player finished joining: remember the address as trusted, enforce players-per-address. */
    /** Last connection address nullToEmpty a player (empty if unknown). Used by the invite system against fake accounts. */
    static synchronized String ipOf(UUID id) { return PLAYER_IP.getOrDefault(id, ""); }

    static void onJoin(MinecraftServer sv, ServerPlayer p) {
        if (!enabled) return;
        String ip = ipOf(findChannel(p.connection));
        if (ip.isEmpty()) return;
        UUID id = Mc.uuid(p);
        int same = 0;
        synchronized (NetGuard.class) {
            PLAYER_IP.put(id, ip);
            for (Map.Entry<UUID, String> e : PLAYER_IP.entrySet()) if (e.getValue().equals(ip) && Mc.playerByUuid(sv, e.getKey()) != null) same++;
            if (TRUSTED.size() < 5000 && TRUSTED.add(ip)) save();
        }
        if (maxPerIp > 0 && same > maxPerIp && !WHITELIST.contains(ip) && !OmniCommand.op(p.createCommandSourceStack())) {
            Mc.consoleExec(sv, "kick " + Mc.nameOf(p) + " Too many players from your address");
        }
    }

    static synchronized void onLeave(UUID id) {
        PLAYER_IP.remove(id);
        CHAT.forgive(id.toString());
    }

    /** Chat flood control: true = allow. Called from Events.allowChat. */
    static boolean allowChat(ServerPlayer p) {
        if (!enabled || OmniCommand.op(p.createCommandSourceStack())) return true;
        boolean ok = CHAT.allow(Mc.uuid(p).toString(), System.currentTimeMillis(), chatLimit, chatWindowSec * 1000L);
        if (!ok) Mc.actionBar(p, "\u00a7cSlow down, you are sending messages too fast.");
        return ok;
    }

    static void housekeeping() {
        long now = System.currentTimeMillis();
        LOGIN.purge(now, loginWindowSec * 1000L);
        CHAT.purge(now, chatWindowSec * 1000L);
        if (attackUntil != 0 && attackUntil < now) {
            attackUntil = 0;
            Mc.LOG.info("[OmniTools] NetGuard: under-attack mode OFF");
        }
    }

    // ================= reflection =================
    /** The Netty channel nullToEmpty a connection object (used by SignInput). */
    static Object channelOf(Object handler) { return findChannel(handler); }

    private static Object findChannel(Object start) {
        if (start == null) return null;
        try {
            Class<?> chClass = Class.forName("io.netty.channel.Channel");
            if (chClass.isInstance(start)) return start;
            Map<Object, Boolean> seen = new IdentityHashMap<>();
            List<Object> level = new ArrayList<>();
            level.add(start);
            for (int depth = 0; depth < 3; depth++) {
                List<Object> next = new ArrayList<>();
                for (Object o : level) {
                    if (o == null || seen.put(o, true) != null) continue;
                    for (Field f : fieldsOf(o.getClass())) {
                        if (f.getType().isPrimitive() || f.getType().isEnum() || f.getType() == String.class) continue;
                        Object v;
                        try {
                            v = f.getValue(o);
                        } catch (Exception e) {
                            continue;
                        }
                        if (v == null) continue;
                        if (chClass.isInstance(v)) return v;
                        if (v.getClass().getName().startsWith("net.minecraft")) next.add(v);
                    }
                }
                level = next;
            }
        } catch (Throwable t) {
            lastError = t.toString();
        }
        return null;
    }

    private static Field[] fieldsOf(Class<?> c) {
        Field[] r = CACHE.getValue(c);
        if (r != null) return r;
        List<Field> l = new ArrayList<>();
        for (Class<?> k = c; k != null && k != Object.class; k = k.getSuperclass()) {
            for (Field f : k.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                try {
                    f.setAccessible(true);
                    l.add(f);
                } catch (Exception ignored) { }
            }
        }
        r = l.toArray(new Field[0]);
        CACHE.put(c, r);
        return r;
    }

    private static String ipOf(Object ch) {
        if (ch == null) return "";
        try {
            Method m = ch.getClass().getMethod("remoteAddress");
            Object a = m.invoke(ch);
            if (a instanceof InetSocketAddress isa && isa.getAddress() != null) return isa.getAddress().getHostAddress();
            if (a instanceof SocketAddress sa) return NetGuardLogic.ipOf(sa.toString());
        } catch (Throwable t) {
            lastError = t.toString();
        }
        return "";
    }

    private static void drop(Object ch) {
        dropped++;
        try {
            ch.getClass().getMethod("close").invoke(ch);
        } catch (Throwable t) {
            lastError = t.toString();
        }
    }

    // ================= commands =================
    static LiteralArgumentBuilder<CommandSourceStack> adminTree() {
        return lit("guard").requires(OmniCommand::admin)
                .executes(NetGuard::status)
                .then(lit("status").executes(NetGuard::status))
                .then(lit("enabled").then(arg("value", com.mojang.brigadier.arguments.BoolArgumentType.bool()).executes(c -> {
                    enabled = com.mojang.brigadier.arguments.BoolArgumentType.getBool(c, "value");
                    save();
                    ok(c.getSource(), "NetGuard " + (enabled ? "on" : "off") + ".");
                    return 1;
                })))
                .then(lit("attack").then(lit("on").executes(c -> {
                    attackUntil = System.currentTimeMillis() + attackMinutes * 60_000L;
                    ok(c.getSource(), "Under-attack mode ON for " + attackMinutes + " min: only known addresses can connect.");
                    return 1;
                })).then(lit("off").executes(c -> {
                    attackUntil = 0;
                    ok(c.getSource(), "Under-attack mode OFF.");
                    return 1;
                })))
                .then(lit("ban").then(arg("ip", StringArgumentType.word()).then(arg("minutes", IntegerArgumentType.integer(1, 525600)).executes(c -> {
                    String ip = NetGuardLogic.ipOf(str(c, "ip"));
                    LOGIN.strike(ip, System.currentTimeMillis(), IntegerArgumentType.getInteger(c, "minutes") * 60_000L, 525600L * 60_000L);
                    ok(c.getSource(), ip + " blocked for " + IntegerArgumentType.getInteger(c, "minutes") + " min.");
                    return 1;
                }))))
                .then(lit("unban").then(arg("ip", StringArgumentType.word()).executes(c -> {
                    LOGIN.forgive(NetGuardLogic.ipOf(str(c, "ip")));
                    ok(c.getSource(), "Forgiven.");
                    return 1;
                })))
                .then(lit("allow").then(arg("ip", StringArgumentType.word()).executes(c -> {
                    synchronized (NetGuard.class) { WHITELIST.add(NetGuardLogic.ipOf(str(c, "ip"))); }
                    save();
                    ok(c.getSource(), "Address always allowed (no limits).");
                    return 1;
                })))
                .then(lit("disallow").then(arg("ip", StringArgumentType.word()).executes(c -> {
                    synchronized (NetGuard.class) { WHITELIST.remove(NetGuardLogic.ipOf(str(c, "ip"))); }
                    save();
                    ok(c.getSource(), "Removed from the allow list.");
                    return 1;
                })))
                .then(lit("bans").executes(c -> {
                    Map<String, Long> b = LOGIN.bans(System.currentTimeMillis());
                    ok(c.getSource(), b.size() + " blocked address(es)");
                    int n = 0;
                    for (Map.Entry<String, Long> e : b.entrySet()) {
                        if (n++ >= 20) break;
                        line(c.getSource(), "\u00a7f" + e.getKey() + " \u00a77" + (e.getValue() / 1000) + "s left");
                    }
                    return b.size();
                }));
    }

    private static int status(CommandContext<CommandSourceStack> c) {
        long now = System.currentTimeMillis();
        CommandSourceStack s = c.getSource();
        ok(s, "NetGuard " + (enabled ? "\u00a7aon" : "\u00a7coff") + "\u00a77, login hook: " + (Hooks.ok("login-guard") ? "\u00a7ainstalled" : "\u00a7cnot installed"));
        line(s, "\u00a77Under attack: \u00a7f" + (attackUntil > now ? ((attackUntil - now) / 1000) + "s left" : "no")
                + "\u00a77, blocked now: \u00a7f" + LOGIN.bannedCount(now) + "\u00a77, dropped total: \u00a7f" + dropped + "\u00a77, known addresses: \u00a7f" + TRUSTED.size());
        line(s, "\u00a77Limits: \u00a7f" + loginLimit + " logins / " + loginWindowSec + "s per address, " + globalLimit + " in total, " + maxPerIp + " players per address, chat " + chatLimit + "/" + chatWindowSec + "s");
        if (!lastError.isEmpty()) line(s, "\u00a78Last reflection problem: " + lastError);
        line(s, "\u00a77Change: /omni admin settings (guard.* keys), ban|unban|allow|disallow|bans|attack on|off");
        return 1;
    }
}
