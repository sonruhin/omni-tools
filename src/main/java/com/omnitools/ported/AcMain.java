package com.omnitools.ported;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.server.MinecraftServer;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * AntiCheat glue: start/stop, Fabric hooks, the movement sampling job, delivery of alerts, execution of punishments and the manual
 * staff actions (every one audited, logged and mirrored to Discord). Detection logic is in AcMove/AcCombat/AcWorld, decisions in AcEngine/AcPunish.
 *
 * Fail-safe rule: nothing in here may break the rest of OmniTools. Every hook and the sampling job catch Throwable; errors are counted
 * (Performance Monitor), logged once per minute and sent to the Discord "error" category.
 * Hooks NEVER cancel anything: they always return the "pass"/"allow" default.
 */
final class AcMain {
    private AcMain() {}

    static final Path PROFILES = AcCfg.DIR.resolve("players.json");
    private static final Set<UUID> ALERTS_OFF = new HashSet<>(); // staff who switched their own alerts off (until restart)
    private static boolean started;
    private static long lastSample;
    private static double tps = 20.0;
    private static long tpsAt;
    private static int pingTick;
    static long errors;
    static String lastError = "";
    private static long lastErrorLog;
    static long samples;
    static long hitsSeen, breaksSeen, placesSeen;
    private static boolean profilesDirty;

    // ================= lifecycle =================
    static void start() {
        if (started) return;
        started = true;
        try {
            AcCfg.load();
            AcExempt.load();
            AcAlertPref.load();
            loadProfiles();
        } catch (Throwable t) {
            error("start", t);
        }
        AcEngine.sink = new SinkImpl();
        AcWebhook.report = (kind, text) -> {
            AcLog.Entry e = new AcLog.Entry("webhook", System.currentTimeMillis());
            e.event = kind;
            e.info = text;
            AcLog.log(e);
        };
        installHooks();
        Ticker.fastJob(AcMain::sampleTick);
        Ticker.job("ac-housekeeping", 5, AcMain::housekeeping);
        Ticker.job("ac-save", 60, AcMain::saveAll);
        Mc.LOG.info("[OmniTools] AntiCheat module ready ({} checks registered, {} with detection logic, monitor-only: {})", AcCheck.count(), runnableCount(), AcCfg.bool("general.monitorOnly"));
    }

    static void stop() {
        try {
            saveAll();
            AcLog.shutdown();
            AcWebhook.shutdown();
        } catch (Throwable t) {
            Mc.LOG.warn("[OmniTools] AntiCheat stop: {}", t.toString());
        }
    }

    static int runnableCount() {
        int n = 0;
        for (AcCheck c : AcCheck.all()) if (c.runs()) n++;
        return n;
    }

    static boolean enabled() { return AcCfg.bool("general.enabled"); }

    static void error(String where, Throwable t) {
        errors++;
        lastError = where + ": " + t;
        long now = System.currentTimeMillis();
        if (now - lastErrorLog > 60_000L) {
            lastErrorLog = now;
            Mc.LOG.warn("[OmniTools] AntiCheat error in {}", where, t);
            AcLog.Entry e = new AcLog.Entry("system", now);
            e.event = "error";
            e.info = where + ": " + t;
            AcLog.log(e);
            AcWebhook.Msg m = new AcWebhook.Msg("error", "AntiCheat error", where + ": " + t, AcWebhook.color("error"), now);
            AcWebhook.enqueue(m);
        }
    }

    // ================= hooks =================
    private static void installHooks() {
        String ae = "net.fabricmc.fabric.api.event.player.AttackEntityCallback";
        Hooks.install("ac-attack", ae, ae, "EVENT", "interact", InteractionResult.field_5811, a -> {
            onAttack(a[0], a[3]);
            return InteractionResult.field_5811;
        });
        String b = "net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents";
        Hooks.install("ac-break", b, b + "$Before", "BEFORE", "beforeBlockBreak", Boolean.TRUE, a -> {
            onBreak(a[1], a[2], a[3]);
            return Boolean.TRUE;
        });
        String u = "net.fabricmc.fabric.api.event.player.UseBlockCallback";
        Hooks.install("ac-place", u, u, "EVENT", "interact", InteractionResult.field_5811, a -> {
            onUseBlock(a[0], a[2], a[3]);
            return InteractionResult.field_5811;
        });
        String c = "net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents";
        Hooks.install("ac-join", c, c + "$Join", "JOIN", "onPlayReady", null, a -> {
            onJoin(a[0]);
            return null;
        });
        Hooks.install("ac-leave", c, c + "$Disconnect", "DISCONNECT", "onPlayDisconnect", null, a -> {
            onLeave(a[0]);
            return null;
        });
        String l = "net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents";
        Hooks.install("ac-damage", l, l + "$AllowDamage", "ALLOW_DAMAGE", "allowDamage", Boolean.TRUE, a -> {
            if (a[0] instanceof ServerPlayer p) AcMc.noteForced(Mc.uuid(p), System.currentTimeMillis());
            return Boolean.TRUE;
        });
    }

    // ================= player bookkeeping =================
    /** The AntiCheat profile of an online player (platform is detected on first contact and again every 30 s while UNKNOWN). */
    static AcPlayer profile(ServerPlayer p, long now) {
        AcPlayer ap = AcEngine.player(Mc.uuid(p), Mc.nameOf(p));
        ap.online = true;
        ap.lastSeen = now;
        if (ap.firstJoin == 0) {
            ap.firstJoin = now;
            profilesDirty = true;
        }
        if (ap.platformSource.equals("none") || (ap.platform == AcPlayer.Platform.UNKNOWN && now - ap.joinedAtMs > 30_000L)) {
            AcPlatform.Result r = AcPlatform.detect(Mc.uuid(p), Bedrock.is(p));
            if (r.platform != ap.platform || !r.source.equals(ap.platformSource)) profilesDirty = true;
            ap.platform = r.platform;
            ap.platformSource = r.source;
            ap.floodgate = r.floodgate;
            ap.joinedAtMs = now;
        }
        return ap;
    }

    static boolean skip(ServerPlayer p, AcPlayer ap) {
        UUID id = Mc.uuid(p);
        if (Mc.dead(p)) return true;
        if (Session.of(id) != null || DuelCmd.inDuel(id)) return true; // minigames and duels run their own movement rules
        int mode = AcMc.modeOf(p);
        if (mode == 2 || (mode == 1 && AcCfg.bool("exempt.creative"))) return true;
        return AcCfg.bool("exempt.ops") && OmniCommand.vanillaOp(p.method_64396());
    }

    static AcCtx ctxOf(AcPlayer ap, long now) { return ctx(ap, now); }

    static double currentTps() { return tps; }

    private static AcCtx ctx(AcPlayer ap, long now) {
        AcCtx c = new AcCtx();
        c.ping = ap.ping;
        c.tps = tps;
        c.platform = ap.platform;
        c.leniency = AcPlatform.leniency(ap.platform);
        c.grace = ap.inGrace(now);
        return c;
    }

    static void submit(AcPlayer ap, java.util.List<AcFinding> fs, AcCtx c, long now) {
        for (AcFinding f : fs) AcEngine.process(ap, f, c, now);
    }

    static void onJoin(Object handler) {
        try {
            if (!(handler instanceof ServerGamePacketListenerImpl h)) return;
            ServerPlayer p = h.method_32311();
            long now = System.currentTimeMillis();
            AcPlayer ap = profile(p, now);
            ap.ping = Board.ping(p);
            ap.grace(now, AcCfg.integer("general.joinGraceSec") * 1000L);
            profilesDirty = true;
        } catch (Throwable t) {
            error("join", t);
        }
    }

    static void onLeave(Object handler) {
        try {
            if (!(handler instanceof ServerGamePacketListenerImpl h)) return;
            ServerPlayer p = h.method_32311();
            AcPlayer ap = AcEngine.peek(Mc.uuid(p));
            if (ap != null) {
                ap.lastSeen = System.currentTimeMillis();
                ap.onLeave();
            }
            AcMc.forget(Mc.uuid(p));
            profilesDirty = true;
        } catch (Throwable t) {
            error("leave", t);
        }
    }

    // ================= sampling job (every 100 ms) =================
    static void sampleTick() {
        if (!enabled()) return;
        MinecraftServer sv = Ticker.server();
        if (sv == null) return;
        long now = System.currentTimeMillis();
        if (now - lastSample < AcCfg.integer("perf.sampleMs") - 20L) return;
        lastSample = now;
        if (now - tpsAt > 1000) {
            tps = Perf.tps(sv);
            tpsAt = now;
        }
        pingTick++;
        AcXrayHook.pass(sv, now);
        for (ServerPlayer p : Mc.online(sv)) {
            try {
                sampleOne(p, now);
            } catch (Throwable t) {
                error("sample", t);
            }
        }
    }

    private static long flagCheckedAt;

    /** Fly enforcement: flight ability removal, the server's allow-flight flag (checked about once a minute) and the setback / kick answer to a fly finding. */
    /** Operators may fly: no ability removal, no setback, no kick (fly.block.exemptOps, default on). */
    static boolean flyExempt(ServerPlayer p) {
        try {
            return AcCfg.bool("fly.block.exemptOps") && OmniCommand.vanillaOp(p.method_64396());
        } catch (Throwable t) {
            return false;
        }
    }

    private static void flyGuard(ServerPlayer p, AcPlayer ap, AcMove.Sample s, java.util.List<AcFinding> mv, long now) {
        try {
            if (flyExempt(p)) {
                AcFlyGuard.noteGround(ap.flyGuard, s);
                return;
            }
            boolean hit = ap.predictFly;
            ap.predictFly = false;
            for (AcFinding f : mv) if ("fly".equals(f.check) || "vertical".equals(f.check)) hit = true;
            if (!hit) {
                AcFlyGuard.noteGround(ap.flyGuard, s);
                return;
            }
            AcFlyGuard.Result r = AcFlyGuard.onFly(ap.flyGuard, now, s.worldKey, AcCfg.bool("fly.block.setback"), AcCfg.integer("fly.block.kickAfter"), AcCfg.integer("fly.block.windowSec"));
            if (r.act == AcFlyGuard.Act.SETBACK && !AcCfg.bool("general.monitorOnly")) {
                if (AcMc.setback(p, r.x, r.y, r.z)) {
                    ap.grace(now, 1500);
                    AcPredict.expectTeleport(ap.predict, now, r.x, r.y, r.z);
                }
            } else if (r.act == AcFlyGuard.Act.KICK && !AcCfg.bool("general.monitorOnly")) {
                MinecraftServer sv = Ticker.server();
                if (sv != null) Mc.consoleExec(sv, "kick " + ap.name + " Flying is not allowed on this server");
            }
        } catch (Throwable t) {
            error("flyguard", t);
        }
    }

    private static void flyAbilities(ServerPlayer p, long now) {
        if (!AcCfg.bool("general.enabled")) return;
        if (AcCfg.bool("fly.block.abilities") && !flyExempt(p) && AcMc.denyFlight(p)) flyAbilityStripped++;
        if (AcCfg.bool("fly.block.serverFlag") && now - flagCheckedAt > 60_000L) {
            flagCheckedAt = now;
            AcMc.denyServerFlight(Ticker.server());
        }
    }

    static int flyAbilityStripped;

    private static void sampleOne(ServerPlayer p, long now) {
        AcPlayer ap = profile(p, now);
        if (pingTick % 10 == 0) ap.ping = Board.ping(p);
        if (skip(p, ap)) {
            ap.move.reset();
            ap.predict.reset();
            ap.grace(now, 3000); // coming back from a minigame / death / creative: no judgement for a moment
            return;
        }
        flyAbilities(p, now);
        // a missing signal (on-ground, vehicle ...) reads as UNKNOWN in the sample: the movement checks then do not judge, impossible numbers still are
        AcMove.Sample prev = ap.move.last;
        double[] kb = AcMc.takeKb(Mc.uuid(p)); // the newest velocity packet the server sent this player (a hit): the Velocity / AntiKnockback measurement starts from it
        if (kb != null) ap.move.noteKnockback((long) kb[0], kb[1], kb[3], AcMc.pushBlocked(p, kb[1], kb[3]));
        AcMove.Sample s = AcMc.sample(p, now, prev);
        if (prev != null && prev.worldKey != s.worldKey) ap.grace(now, 3000);
        AcCtx c = ctx(ap, now);
        samples++;
        if (!ap.protocolDone) {
            ap.protocolDone = true;
            AcFinding pf = AcProtocolHook.onJoin(p);
            if (pf != null) submit(ap, java.util.List.of(pf), c, now);
        }
        java.util.List<AcFinding> mv = AcMove.onSample(ap.move, s, c);
        if (s.vehicle == AcMove.YES && !flyExempt(p)) {
            Object veh = AcMc.vehicleOf(p);
            Boolean air = AcMc.boatInAir(veh);
            if (air != null) {
                java.util.List<AcFinding> bf = AcPredict.boatAir(ap.predict, now, air, AcMc.vehicleY(veh), c);
                if (!bf.isEmpty()) {
                    mv = new java.util.ArrayList<>(mv);
                    mv.addAll(bf);
                }
            }
        } else {
            AcPredict.boatAir(ap.predict, now, false, Double.NaN, c);
        }
        flyGuard(p, ap, s, mv, now);
        submit(ap, mv, c, now);
        submit(ap, ap.net.drain(), c, now); // Timer findings made on the network thread
    }

    // ================= combat / world events =================
    static void onAttack(Object player, Object entity) {
        try {
            if (!enabled() || !(player instanceof ServerPlayer p) || !(entity instanceof Entity e)) return;
            if (Npcs.isNpc(e)) return;
            long now = System.currentTimeMillis();
            AcPlayer ap = profile(p, now);
            if (skip(p, ap)) return;
            hitsSeen++;
            double[] box = AcMc.boxOf(e);
            if (Double.isNaN(box[0]) && e instanceof Player) box = new double[] { 0.6, 1.8 }; // players have a known box even without the size getters
            Mc.Loc l = Mc.loc(p);
            UUID tid = e.method_5667();
            long key = tid.getMostSignificantBits() ^ tid.getLeastSignificantBits();
            AcCtx c = ctx(ap, now);
            AcMc.readRanges(p, c);
            submit(ap, AcCombat.onHit(ap.combat, now, key, l.x, l.y, l.z, l.yaw, l.pitch, e.method_23317(), e.method_23318(), e.method_23321(), box[0], box[1], c), c, now);
            // Criticals: the state is read BEFORE noteHit (a mace smash resets the fall counter on purpose)
            AcMove.Sample last = ap.move.last;
            boolean ctxClear = last != null && now - last.t < 1000 && last.vehicle == AcMove.NO && last.climbing == AcMove.NO && last.inLiquid == AcMove.NO
                    && last.gliding == AcMove.NO && last.flying == AcMove.NO && last.special == AcMove.NO && last.levitationAmp < 0 && !last.slowFalling
                    && AcMc.sinceForced(Mc.uuid(p), now) >= 2500;
            double[] fs = AcMc.fallState(p);
            submit(ap, AcCombat.crit(ap.combat, now, fs[0], (int) fs[1], ap.move.yRange(now, 1000), ctxClear, c), c, now);
            ap.move.noteHit();
            submit(ap, AcCombat.pattern(ap.combat, now, AcMc.usingAny(p), AcMc.containerOpen(p), c), c, now);
            // GhostHand: a hit on a target that cannot be seen from the eye
            if (!Double.isNaN(box[0]) && !Double.isNaN(box[1])) {
                submit(ap, AcWorld.onSight(ap.world, now, AcMc.entityVisible(p, e.method_23317(), e.method_23318(), e.method_23321(), box[0], box[1]), "hit a target", c), c, now);
            }
        } catch (Throwable t) {
            error("attack", t);
        }
    }

    private static double eyeDistance(ServerPlayer p, BlockPos pos) {
        double dx = pos.method_10263() + 0.5 - p.method_23317();
        double dy = pos.method_10264() + 0.5 - (p.method_23318() + AcCombat.EYE_HEIGHT);
        double dz = pos.method_10260() + 0.5 - p.method_23321();
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    static void onBreak(Object player, Object pos, Object state) {
        try {
            if (!enabled() || !(player instanceof ServerPlayer p) || !(pos instanceof BlockPos bp)) return;
            long now = System.currentTimeMillis();
            AcPlayer ap = profile(p, now);
            if (skip(p, ap)) return;
            breaksSeen++;
            AcCtx c = ctx(ap, now);
            AcMc.readRanges(p, c);
            submit(ap, AcWorld.onBreak(ap.world, now, eyeDistance(p, bp), AcWorld.kindOf(String.valueOf(state)), AcXrayHook.hidesOres() && AcWorld.kindOf(String.valueOf(state)) == AcWorld.Kind.ORE ? Double.NaN : AcMc.breakDelta(p, state, bp), c), c, now);
            AcWorld.Kind bk = AcWorld.kindOf(String.valueOf(state));
            submit(ap, AcWorld.onBlindOre(ap.world, now, bk, bp.method_10263(), bp.method_10264(), bp.method_10260(),
                    bk == AcWorld.Kind.ORE && AcMc.blindOre(p, bp, AcWorld.lastBreak(ap.world)), c), c, now);
            submit(ap, AcWorld.onSight(ap.world, now, AcMc.blockVisible(p, bp, null), "broke a block", c), c, now);
            Mc.Loc bl = Mc.loc(p);
            if (bl != null) {
                double err = AcCombat.aimAngle(bl.x, bl.y, bl.z, bl.yaw, bl.pitch, bp.method_10263() + 0.5, bp.method_10264() + 0.5, bp.method_10260() + 0.5);
                submit(ap, AcWorld.onAim(ap.world, now, eyeDistance(p, bp), err, bl.yaw, bl.pitch, c), c, now);
            }
        } catch (Throwable t) {
            error("break", t);
        }
    }

    static void onUseBlock(Object player, Object hand, Object hit) {
        try {
            if (!enabled() || !(player instanceof ServerPlayer p) || !(hit instanceof BlockHitResult h)) return;
            long now = System.currentTimeMillis();
            AcPlayer ap = profile(p, now);
            if (skip(p, ap)) return;
            AcCtx c = ctx(ap, now);
            // GhostHand: any use of a block (also with an empty hand: chests, doors, buttons) must be possible from where the player stands
            Vec3 hp = h.method_17784();
            double[] aim = hp == null ? null : new double[] { hp.field_1352, hp.field_1351, hp.field_1350 };
            submit(ap, AcWorld.onSight(ap.world, now, AcMc.blockVisible(p, h.method_17777(), aim), "used a block", c), c, now);
            if (Mc.empty(Mc.heldIn(p, hand))) return; // an empty hand places nothing
            placesSeen++;
            AcMc.readRanges(p, c);
            submit(ap, AcWorld.onPlace(ap.world, now, eyeDistance(p, h.method_17777()), c), c, now);
            // Scaffold: is the new block under the feet, how fast does the player walk, how far is the clicked point from the look direction
            Direction side = h.method_17780();
            BlockPos placed = side == null ? h.method_17777() : h.method_17777().method_10093(side);
            double px = p.method_23317(), py = p.method_23318(), pz = p.method_23321();
            int fy = (int) Math.floor(py);
            boolean under = placed.method_10264() <= fy - 1 && placed.method_10264() >= fy - 2
                    && Math.abs(placed.method_10263() + 0.5 - px) <= 1.6 && Math.abs(placed.method_10260() + 0.5 - pz) <= 1.6;
            double mismatch = Double.NaN;
            if (hp != null) {
                double vx = hp.field_1352 - px, vy = hp.field_1351 - (py + AcCombat.EYE_HEIGHT), vz = hp.field_1350 - pz;
                double len = Math.sqrt(vx * vx + vy * vy + vz * vz);
                if (len > 0.5) {
                    Mc.Loc l = Mc.loc(p);
                    double[] look = AcCombat.look(l.yaw, l.pitch);
                    double dot = (look[0] * vx + look[1] * vy + look[2] * vz) / len;
                    mismatch = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, dot))));
                }
            }
            submit(ap, AcWorld.onScaffold(ap.world, now, under, ap.move.horizSpeed(), mismatch, c), c, now);
            submit(ap, AcWorld.onTower(ap.world, now, under, py, c), c, now);
        } catch (Throwable t) {
            error("place", t);
        }
    }

    // ================= alerts =================
    static boolean alertsOn(UUID id) { return !ALERTS_OFF.contains(id); }

    static void setAlerts(UUID id, boolean on) {
        if (on) ALERTS_OFF.remove(id);
        else ALERTS_OFF.add(id);
    }

    static String alertText(AcEngine.Alert a) {
        String act = a.wouldAct == AcPunish.Action.NONE ? "" : " \u00a78[" + a.wouldAct.name().toLowerCase(Locale.ROOT) + "]";
        return "\u00a78\u00bb \u00a7c[AC] \u00a7f" + a.player + " \u00a77failed \u00a7e" + a.checkName + " \u00a77(\u00a7f" + Math.round(a.vl) + " VL\u00a77, \u00a7f"
                + a.confidenceLabel() + "\u00a77 confidence, \u00a7f" + a.platform + "\u00a77, " + (a.ping < 0 ? "ping ?" : a.ping + " ms") + ")" + act
                + (a.info.isEmpty() ? "" : " \u00a78" + a.info);
    }

    static void tellStaff(MinecraftServer sv, String perm, String text) {
        for (ServerPlayer s : Mc.online(sv)) if (AcPerm.has(s, perm)) Mc.tell(s, text);
    }

    private static final class SinkImpl implements AcEngine.Sink {
        @Override
        public void alert(AcEngine.Alert a) {
            MinecraftServer sv = Ticker.server();
            if (sv == null) return;
            String text = alertText(a);
            for (ServerPlayer s : Mc.online(sv)) {
                if (alertsOn(Mc.uuid(s)) && AcPerm.has(s, AcPerm.ALERTS) && AcAlertPref.allows(Mc.uuid(s), a.cat, a.vl)) Mc.tell(s, text);
            }
            if (AcCfg.bool("debug.alertsToConsole")) Mc.LOG.info("[AntiCheat] {} {} VL {} ({}) {}", a.player, a.checkName, Math.round(a.vl), a.confidenceLabel(), a.info);
        }

        @Override
        public void punish(AcPlayer p, AcCheck chk, AcPunish.Decision d, AcPlayer.Det det) {
            if (d.monitorOnly) return; // already in the log as "monitor:would_..."
            MinecraftServer sv = Ticker.server();
            if (sv == null) return;
            try {
                execute(sv, p, d.action, "AntiCheat: " + chk.name, AcPunish.tempMinutes(chk), "AntiCheat", chk, d.reason);
            } catch (Throwable t) {
                error("punish", t);
            }
        }
    }

    // ================= punishment execution =================
    private static boolean safeName(String n) { return n != null && n.matches("[.A-Za-z0-9_]{1,17}"); }

    private static String clean(String s) { return s == null ? "" : s.replaceAll("[\\r\\n\"\\\\]", " ").trim(); }

    /** Runs a punishment. Used by the automatic path and by the manual staff actions. Returns an error text or null. */
    static String execute(MinecraftServer sv, AcPlayer ap, AcPunish.Action action, String reasonIn, int minutes, String by, AcCheck chk, String detail) {
        if (!safeName(ap.name)) return "Unsafe player name.";
        ServerPlayer online = Mc.playerByUuid(sv, ap.uuid);
        String reason = clean(reasonIn);
        JsonObject data = Audit.data();
        data.addProperty("action", action.name());
        data.addProperty("by", by);
        data.addProperty("reason", reason);
        if (chk != null) data.addProperty("check", chk.id);
        if (detail != null && !detail.isEmpty()) data.addProperty("detail", detail);
        switch (action) {
            case WARN:
                if (online == null) return "That player is not online.";
                Mc.tell(online, "\u00a78\u00bb \u00a7c[AntiCheat] \u00a77Suspicious activity was detected on your account. Play fair.");
                break;
            case FREEZE:
                if (online == null) return "That player is not online.";
                Mc.consoleExec(sv, "omni admin freeze " + ap.name);
                final String nm = ap.name;
                Scheduler.later(AcCfg.integer("punish.freezeSeconds") * 1000L, "anticheat-unfreeze", () -> {
                    MinecraftServer s2 = Ticker.server();
                    if (s2 != null) Mc.consoleExec(s2, "omni admin unfreeze " + nm);
                });
                break;
            case KICK:
                if (online == null) return "That player is not online.";
                Mc.consoleExec(sv, "kick " + ap.name + (reason.isEmpty() ? "" : " " + reason));
                break;
            case TEMPBAN:
            case PERMBAN: {
                Staff.Ban b = new Staff.Ban();
                b.name = ap.name;
                b.reason = reason;
                b.by = by;
                b.at = System.currentTimeMillis();
                b.until = action == AcPunish.Action.PERMBAN ? 0 : b.at + Math.max(1, minutes) * 60_000L;
                Staff.BANS.put(ap.name.toLowerCase(Locale.ROOT), b);
                Staff.save();
                Mc.consoleExec(sv, "ban " + ap.name + (reason.isEmpty() ? "" : " " + reason));
                data.addProperty("minutes", action == AcPunish.Action.PERMBAN ? 0 : minutes);
                break;
            }
            default:
                return "Nothing to do.";
        }
        Audit.log("anticheat_" + action.name().toLowerCase(Locale.ROOT), ap.uuid, ap.name, data);
        String cat = action == AcPunish.Action.KICK ? "kick" : (action == AcPunish.Action.TEMPBAN || action == AcPunish.Action.PERMBAN) ? "ban" : "staff";
        AcWebhook.Msg m = new AcWebhook.Msg(cat, action.name() + " - " + ap.name, reason, AcWebhook.color(cat), System.currentTimeMillis());
        m.field("Player", ap.name, true).field("By", by, true).field("Platform", ap.platform.label, true);
        if (action == AcPunish.Action.TEMPBAN) m.field("Minutes", String.valueOf(minutes), true);
        AcWebhook.enqueue(m);
        if (chk != null) tellStaff(sv, AcPerm.ALERTS, "\u00a78\u00bb \u00a7c[AC] \u00a77" + by + " \u00a7f" + action.name().toLowerCase(Locale.ROOT) + " \u00a7f" + ap.name + " \u00a78(" + reason + ")");
        return null;
    }

    /** Result of a manual staff action: null = done, otherwise the text to show. */
    static String manual(MinecraftServer sv, ServerPlayer actor, String targetName, AcPunish.Action action, String reason, int minutes) {
        if (!AcPerm.has(actor, AcPerm.PUNISH)) return "You are not allowed to do that.";
        AcPlayer ap = AcEngine.byName(targetName);
        if (ap == null) {
            ServerPlayer t = Mc.playerByName(sv, targetName);
            if (t == null) return "Unknown player (AntiCheat has not seen them).";
            ap = profile(t, System.currentTimeMillis());
        }
        ServerPlayer tOnline = Mc.playerByUuid(sv, ap.uuid);
        if (tOnline != null && OmniCommand.vanillaOp(tOnline.method_64396())) return "You cannot punish an operator.";
        if (!OmniCommand.vanillaOp(actor.method_64396()) && Ranks.power(ap.uuid) >= Ranks.power(Mc.uuid(actor)) && Ranks.power(ap.uuid) > 0) return "That player has the same or a higher rank power.";
        if (Mc.uuid(actor).equals(ap.uuid)) return "You cannot do that to yourself.";
        String err = execute(sv, ap, action, reason.isEmpty() ? "Manual action by " + Mc.nameOf(actor) : reason, minutes, Mc.nameOf(actor), null, "manual");
        if (err == null) {
            if (action == AcPunish.Action.WARN) ap.warnings++;
            else if (action == AcPunish.Action.KICK) ap.kicks++;
            else if (action == AcPunish.Action.TEMPBAN || action == AcPunish.Action.PERMBAN) ap.bans++;
            profilesDirty = true;
            staffLog(actor, ap, "manual_" + action.name().toLowerCase(Locale.ROOT), reason);
        }
        return err;
    }

    static void staffLog(ServerPlayer actor, AcPlayer target, String what, String info) {
        AcLog.Entry e = new AcLog.Entry("staff", System.currentTimeMillis());
        e.player = target == null ? "" : target.name;
        e.uuid = target == null ? "" : target.uuid.toString();
        e.event = what;
        e.action = actor == null ? "console" : Mc.nameOf(actor);
        e.info = info == null ? "" : info;
        AcLog.log(e);
        JsonObject d = Audit.data();
        d.addProperty("what", what);
        if (info != null && !info.isEmpty()) d.addProperty("info", info);
        Audit.log("anticheat_staff", actor == null ? null : Mc.uuid(actor), actor == null ? "console" : Mc.nameOf(actor), d);
        AcWebhook.Msg m = new AcWebhook.Msg("staff", "Staff action: " + what, info, AcWebhook.color("staff"), e.ts);
        m.field("Staff", e.action, true).field("Player", e.player, true);
        AcWebhook.enqueue(m);
    }

    // ================= exemptions (audited) =================
    static String addExemption(ServerPlayer actor, AcPlayer target, AcExempt.Scope scope, String targetId, int minutes, String reason) {
        if (!AcPerm.has(actor, AcPerm.EXEMPT)) return "You are not allowed to do that.";
        if (scope == AcExempt.Scope.CHECK && AcCheck.get(targetId) == null) return "Unknown check.";
        if (scope == AcExempt.Scope.CATEGORY) {
            boolean ok = false;
            for (AcCheck.Cat c : AcCheck.Cat.values()) ok |= c.name().equalsIgnoreCase(targetId);
            if (!ok) return "Unknown category.";
        }
        AcExempt.Entry e = new AcExempt.Entry();
        e.uuid = target.uuid;
        e.name = target.name;
        e.scope = scope;
        e.target = scope == AcExempt.Scope.PLAYER ? "" : targetId.toLowerCase(Locale.ROOT);
        e.at = System.currentTimeMillis();
        e.until = minutes <= 0 ? 0 : e.at + minutes * 60_000L;
        e.reason = clean(reason);
        e.by = Mc.nameOf(actor);
        AcExempt.add(e);
        AcExempt.saveIfDirty();
        AcLog.Entry le = new AcLog.Entry("exemption", e.at);
        le.player = e.name;
        le.uuid = e.uuid.toString();
        le.event = "added: " + e.describe();
        le.action = e.by;
        le.info = e.reason;
        AcLog.log(le);
        JsonObject d = Audit.data();
        d.addProperty("exemption", e.describe());
        d.addProperty("reason", e.reason);
        Audit.log("anticheat_exempt_add", Mc.uuid(actor), e.by, d);
        AcWebhook.Msg m = new AcWebhook.Msg("exempt", "Exemption added: " + e.name, e.describe(), AcWebhook.color("exempt"), e.at);
        m.field("By", e.by, true).field("Reason", e.reason, false);
        AcWebhook.enqueue(m);
        return null;
    }

    static String removeExemption(ServerPlayer actor, AcPlayer target, AcExempt.Scope scope, String targetId) {
        if (!AcPerm.has(actor, AcPerm.EXEMPT)) return "You are not allowed to do that.";
        int n = AcExempt.remove(target.uuid, scope, targetId);
        if (n == 0) return "No such exemption.";
        AcExempt.saveIfDirty();
        AcLog.Entry le = new AcLog.Entry("exemption", System.currentTimeMillis());
        le.player = target.name;
        le.uuid = target.uuid.toString();
        le.event = "removed " + n + " exemption(s)";
        le.action = Mc.nameOf(actor);
        AcLog.log(le);
        Audit.log("anticheat_exempt_remove", Mc.uuid(actor), Mc.nameOf(actor), null);
        AcWebhook.enqueue(new AcWebhook.Msg("exempt", "Exemption removed: " + target.name, "by " + Mc.nameOf(actor), AcWebhook.color("exempt"), System.currentTimeMillis()));
        return null;
    }

    // ================= configuration changes (audited) =================
    /** Applies settings from the GUI or a command. null = done; otherwise the reason it was refused. Secrets (webhook URL) are never written to logs. */
    static String applyConfig(ServerPlayer actor, Map<String, String> kv) {
        boolean web = false;
        for (String k : kv.keySet()) web |= k.startsWith("webhook.");
        if (!AcPerm.has(actor, AcPerm.CONFIG) && !(web && AcPerm.has(actor, AcPerm.WEBHOOK))) return "You are not allowed to do that.";
        if (kv.containsKey("webhook.url") && !AcPerm.has(actor, AcPerm.WEBHOOK)) return "You are not allowed to change the webhook URL.";
        java.util.List<String> changed = new java.util.ArrayList<>();
        Map<String, String> before = new java.util.LinkedHashMap<>();
        for (String k : kv.keySet()) before.put(k, AcCfg.raw(k));
        String err = AcCfg.setAll(kv, changed);
        if (err != null) return err;
        if (changed.isEmpty()) return null;
        if (!AcCfg.save()) return "The change is active but could not be saved to disk (see the server log).";
        StringBuilder sb = new StringBuilder();
        for (String k : changed) {
            AcCfg.Def d = AcCfg.def(k);
            boolean secret = d != null && d.secret;
            sb.append(k).append(": ").append(secret ? "(hidden)" : before.get(k)).append(" -> ").append(secret ? "(hidden)" : AcCfg.raw(k)).append("; ");
        }
        String text = sb.length() > 600 ? sb.substring(0, 600) + "..." : sb.toString();
        staffLog(actor, null, "config change", text);
        return null;
    }

    // ================= housekeeping / persistence =================
    private static void housekeeping() {
        try {
            long now = System.currentTimeMillis();
            for (AcExempt.Entry e : AcExempt.expire(now)) {
                AcLog.Entry le = new AcLog.Entry("exemption", now);
                le.player = e.name;
                le.uuid = e.uuid.toString();
                le.event = "expired: " + e.describe();
                AcLog.log(le);
            }
            AcEngine.housekeeping(now);
        } catch (Throwable t) {
            error("housekeeping", t);
        }
    }

    static void saveAll() {
        try {
            AcExempt.saveIfDirty();
            AcAlertPref.saveIfDirty();
            if (profilesDirty) saveProfiles();
        } catch (Throwable t) {
            error("save", t);
        }
    }

    static void markProfilesDirty() { profilesDirty = true; }

    private static void saveProfiles() {
        try {
            JsonObject root = new JsonObject();
            for (AcPlayer p : AcEngine.players()) {
                if (p.firstJoin == 0) continue;
                JsonObject o = new JsonObject();
                o.addProperty("name", p.name);
                o.addProperty("platform", p.platform.name());
                o.addProperty("source", p.platformSource);
                o.addProperty("floodgate", p.floodgate);
                o.addProperty("first", p.firstJoin);
                o.addProperty("last", p.lastSeen);
                o.addProperty("det", p.totalDetections);
                o.addProperty("warn", p.warnings);
                o.addProperty("kick", p.kicks);
                o.addProperty("ban", p.bans);
                o.addProperty("peak", p.highestVl);
                o.addProperty("peakCheck", p.highestCheck);
                root.add(p.uuid.toString(), o);
            }
            Store.write(PROFILES, Store.GSON.toJson(root));
            profilesDirty = false;
        } catch (Throwable t) {
            error("save profiles", t);
        }
    }

    private static void loadProfiles() throws java.io.IOException {
        if (!Files.exists(PROFILES)) return;
        try {
            JsonElement el = JsonParser.parseString(Files.readString(PROFILES, StandardCharsets.UTF_8));
            if (!el.isJsonObject()) return;
            for (Map.Entry<String, JsonElement> e : el.getAsJsonObject().entrySet()) {
                try {
                    JsonObject o = e.getValue().getAsJsonObject();
                    AcPlayer p = AcEngine.player(UUID.fromString(e.getKey()), o.get("name").getAsString());
                    p.platform = AcPlayer.Platform.valueOf(o.get("platform").getAsString());
                    p.platformSource = o.has("source") ? o.get("source").getAsString() : "none";
                    p.floodgate = o.has("floodgate") ? o.get("floodgate").getAsString() : "unknown";
                    p.firstJoin = o.has("first") ? o.get("first").getAsLong() : 0;
                    p.lastSeen = o.has("last") ? o.get("last").getAsLong() : 0;
                    p.totalDetections = o.has("det") ? o.get("det").getAsInt() : 0;
                    p.warnings = o.has("warn") ? o.get("warn").getAsInt() : 0;
                    p.kicks = o.has("kick") ? o.get("kick").getAsInt() : 0;
                    p.bans = o.has("ban") ? o.get("ban").getAsInt() : 0;
                    p.highestVl = o.has("peak") ? o.get("peak").getAsDouble() : 0;
                    p.highestCheck = o.has("peakCheck") ? o.get("peakCheck").getAsString() : "";
                    p.online = false;
                } catch (RuntimeException ex) {
                    Mc.LOG.warn("[OmniTools] anticheat profile {} skipped: {}", e.getKey(), ex.toString());
                }
            }
        } catch (RuntimeException ex) {
            Mc.LOG.error("[OmniTools] anticheat players.json could not be read (file kept as .broken)", ex);
            Files.move(PROFILES, PROFILES.resolveSibling("players.json.broken-" + System.currentTimeMillis()));
        }
    }

    /** Reload from disk (config + exemptions). Returns a text for the user. */
    static String reload() {
        int skipped = AcCfg.load();
        AcExempt.load();
        AcAlertPref.load();
        AcLog.Entry e = new AcLog.Entry("system", System.currentTimeMillis());
        e.event = "reload";
        e.info = skipped < 0 ? "config file unusable, running settings kept" : "config reloaded, " + skipped + " invalid entries skipped";
        AcLog.log(e);
        return e.info;
    }

    /** Floating kick limit in ticks for this connection (0 = leave vanilla). Operators and players who may fly are left alone. */
    static int floatLimit(Object handler) {
        try {
            int lim = AcCfg.integer("fly.block.floatTicks");
            if (lim <= 0 || !enabled() || !(handler instanceof ServerGamePacketListenerImpl h)) return 0;
            ServerPlayer p = h.field_14140;
            if (p == null || flyExempt(p)) return 0;
            Boolean may = AcMc.mayFly(p);
            return may == null || may ? 0 : lim;
        } catch (Throwable t) {
            return 0;
        }
    }
}
