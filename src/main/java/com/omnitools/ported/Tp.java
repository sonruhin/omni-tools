package com.omnitools.ported;

import net.minecraft.server.world.ServerLevel;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Teleport service for homes, warps, spawn and /back: cooldown, warmup, cancel on movement or hurt.
 * Operators skip cooldown and warmup. The warmup is checked once per second by a Ticker job, so "hurt" means
 * "health went down since the last check" (no hurt event hook is used).
 */
final class Tp {
    private static final class Pending {
        UUID id;
        SmpData.Pos target;
        String label;
        int left;
        long endAt;
        java.util.function.Function<ServerPlayer, String> action;
        String world;
        double x, y, z;
        float hp;
    }

    private static final Map<UUID, Pending> PENDING = new HashMap<>();
    private static final Map<UUID, Long> COOLDOWN = new HashMap<>();

    private Tp() {}

    /** true while the player waits for a teleportTo (home, warp, tpa, rtp ...). */
    static boolean waiting(UUID id) { return PENDING.containsKey(id); }

    /** Starts a teleportTo. Returns an error text, or null if it started (or already happened). */
    static String start(MinecraftServer sv, ServerPlayer p, SmpData.Pos target, String label) {
        UUID id = Mc.uuid(p);
        boolean op = OmniCommand.op(p.createCommandSourceStack());
        if (Mc.dead(p)) return "You cannot teleportTo while dead.";
        if (PENDING.containsKey(id)) return "You are already waiting for a teleportTo.";
        if (!op && PvpCore.inCombat(id) && Ranks.attr(id, "bypasscombat", 0) <= 0) return "You are in combat for " + PvpCore.combatSeconds(id) + "s. You cannot teleportTo.";
        if (!op) {
            Long until = COOLDOWN.getValue(id);
            long now = System.currentTimeMillis();
            if (until != null && now < until) return "Wait " + ((until - now + 999) / 1000) + "s before teleporting again.";
        }
        int warm = op && Settings.smpOpsSkipWarmup ? 0 : (int) Ranks.attr(id, "tpwarmup", Settings.smpWarmup);
        if (warm <= 0) return go(sv, p, target, label);
        Pending pd = new Pending();
        Mc.Loc l = Mc.loc(p);
        pd.id = id;
        pd.target = target;
        pd.label = label;
        pd.left = warm;
        pd.endAt = System.currentTimeMillis() + warm * 1000L;
        pd.world = Mc.worldId(l.world);
        pd.x = l.x;
        pd.y = l.y;
        pd.z = l.z;
        pd.hp = Mc.health(p);
        PENDING.put(id, pd);
        Sfx.play(sv, p, "tp.warmup");
        Mc.tell(p, OmniCommand.P + "Teleporting to \u00a7e" + label + "\u00a77 in \u00a7f" + warm + "s\u00a77. Do not move or take hurt.");
        return null;
    }

    /**
     * A teleportTo that does something else than going to a saved place (RTP, TPA, ...). The same rules as for homes: dead, already waiting,
     * combat, cooldown, then the warmup (cancelled by moving or hurt). The action returns an error text or null.
     */
    static String delayed(MinecraftServer sv, ServerPlayer p, String label, java.util.function.Function<ServerPlayer, String> action) {
        UUID id = Mc.uuid(p);
        boolean op = OmniCommand.op(p.createCommandSourceStack());
        if (Mc.dead(p)) return "You cannot teleportTo while dead.";
        if (PENDING.containsKey(id)) return "You are already waiting for a teleportTo.";
        if (!op && PvpCore.inCombat(id) && Ranks.attr(id, "bypasscombat", 0) <= 0) return "You are in combat for " + PvpCore.combatSeconds(id) + "s. You cannot teleportTo.";
        int warm = op && Settings.smpOpsSkipWarmup ? 0 : (int) Ranks.attr(id, "tpwarmup", Settings.smpWarmup);
        if (warm <= 0) return action.apply(p);
        Pending pd = new Pending();
        Mc.Loc l = Mc.loc(p);
        pd.id = id;
        pd.label = label;
        pd.action = action;
        pd.left = warm;
        pd.endAt = System.currentTimeMillis() + warm * 1000L;
        pd.world = Mc.worldId(l.world);
        pd.x = l.x;
        pd.y = l.y;
        pd.z = l.z;
        pd.hp = Mc.health(p);
        PENDING.put(id, pd);
        Mc.tell(p, OmniCommand.P + "Teleporting to \u00a7e" + label + "\u00a77 in \u00a7f" + warm + "s\u00a77. Do not move or take hurt.");
        return null;
    }

    private static String go(MinecraftServer sv, ServerPlayer p, SmpData.Pos t, String label) {
        ServerLevel w = Mc.worldByName(sv, t.world);
        if (w == null) return "That place is in a world that is not loaded: " + t.world;
        Back.recordTeleport(p);
        if (!Mc.tp(p, w, t.x, t.y, t.z, t.yaw, t.pitch)) return "The teleportTo failed.";
        Sfx.play(sv, p, "tp.go");
        COOLDOWN.put(Mc.uuid(p), System.currentTimeMillis() + (long) Ranks.attr(Mc.uuid(p), "tpcooldown", Settings.smpCooldown) * 1000L);
        Mc.tell(p, OmniCommand.P + "\u00a7aTeleported to \u00a7e" + label + "\u00a7a.");
        return null;
    }

    /** Fast ticker (100 ms): movement and hurt are noticed at once; the warmup itself is measured in real time. */
    static void tick() {
        MinecraftServer sv = Ticker.server();
        if (sv == null || PENDING.isEmpty()) return;
        long now = System.currentTimeMillis();
        for (Pending pd : new ArrayList<>(PENDING.values())) {
            ServerPlayer p = Mc.playerByUuid(sv, pd.id);
            if (p == null || Mc.dead(p)) {
                PENDING.remove(pd.id);
                continue;
            }
            Mc.Loc l = Mc.loc(p);
            double dx = l.x - pd.x, dy = l.y - pd.y, dz = l.z - pd.z;
            if (!Mc.worldId(l.world).equals(pd.world) || dx * dx + dy * dy + dz * dz > 1.0) {
                PENDING.remove(pd.id);
                Mc.tell(p, OmniCommand.P + "\u00a7cTeleport cancelled: you moved.");
                Sfx.play(sv, p, "tp.cancel");
                continue;
            }
            float hp = Mc.health(p);
            if (hp < pd.hp - 0.01f) {
                PENDING.remove(pd.id);
                Mc.tell(p, OmniCommand.P + "\u00a7cTeleport cancelled: you took hurt.");
                Sfx.play(sv, p, "tp.cancel");
                continue;
            }
            pd.hp = Math.max(pd.hp, hp);
            if (now < pd.endAt) {
                int secs = (int) ((pd.endAt - now + 999) / 1000);
                if (secs != pd.left) {
                    pd.left = secs;
                    Mc.actionBar(p, "\u00a7eTeleporting in " + secs + "s");
                }
                continue;
            }
            PENDING.remove(pd.id);
            String err = pd.action != null ? pd.action.apply(p) : go(sv, p, pd.target, pd.label);
            if (err != null) Mc.tell(p, OmniCommand.P + "\u00a7c" + err);
        }
    }
}
