package com.example.omni_tools;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Self-contained tests for the pure AntiCheat logic (no JUnit needed): run with the command in ANTICHEAT_DEVELOPMENT_PROGRESS.md.
 * Each test prints PASS/FAIL; the process exits with code 1 if any test fails.
 * These tests prove the DECISION LOGIC on synthetic numbers. They do NOT prove behaviour in the real game.
 */
public final class AcTests {
    static int pass, fail;
    static final List<String> FAILED = new ArrayList<>();

    static void check(String name, boolean ok) {
        if (ok) pass++;
        else {
            fail++;
            FAILED.add(name);
        }
        System.out.println((ok ? "PASS  " : "FAIL  ") + name);
    }

    static boolean has(List<AcFinding> l, String check) {
        for (AcFinding f : l) if (f.check.equals(check)) return true;
        return false;
    }

    static AcCtx ctx() { return new AcCtx(); }

    // ---------------- helpers ----------------
    /** one hit: player at origin looking at a target 'dist' blocks away on +Z (yaw 0). */
    static List<AcFinding> hit(AcCombat.State s, long t, long target, double dist, float yaw, AcCtx c) {
        return AcCombat.onHit(s, t, target, 0, 64, 0, yaw, 0f, 0, 64, dist, 0.6, 1.8, c);
    }

    static AcMove.Sample sample(long t, double x, double y, double z) {
        AcMove.Sample s = new AcMove.Sample();
        s.t = t;
        s.x = x;
        s.y = y;
        s.z = z;
        s.onGround = AcMove.YES;
        s.inLiquid = AcMove.NO;
        s.liquidBelow = AcMove.NO;
        s.climbing = AcMove.NO;
        s.vehicle = AcMove.NO;
        s.gliding = AcMove.NO;
        s.flying = AcMove.NO;
        s.slippery = AcMove.NO;
        s.special = AcMove.NO;
        s.effectsKnown = true;
        return s;
    }

    /** Runs 'seconds' of walking at 'speed' blocks/s along +X in 100 ms samples. Returns all findings. */
    static List<AcFinding> run(AcMove.State st, double speed, double seconds, java.util.function.Consumer<AcMove.Sample> tweak) {
        List<AcFinding> all = new ArrayList<>();
        double x = 0;
        long t = 1000;
        int n = (int) (seconds * 10);
        for (int i = 0; i < n; i++) {
            x += speed * 0.1;
            t += 100;
            AcMove.Sample s = sample(t, x, 64, 0);
            if (tweak != null) tweak.accept(s);
            all.addAll(AcMove.onSample(st, s, ctx()));
        }
        return all;
    }

    public static void main(String[] args) {
        configTests();
        registryTests();
        combatTests();
        movementTests();
        worldTests();
        playerTests();
        System.out.println();
        System.out.println("RESULT: " + pass + " passed, " + fail + " failed");
        if (fail > 0) {
            for (String f : FAILED) System.out.println("  FAILED: " + f);
            System.exit(1);
        }
    }

    // ---------------- config ----------------
    static void configTests() {
        check("config: bool rejects text", AcCfg.set("general.enabled", "maybe") != null);
        check("config: bool accepts true", AcCfg.set("general.monitorOnly", "TRUE") == null && AcCfg.bool("general.monitorOnly"));
        check("config: int range rejected", AcCfg.set("alert.cooldownSec", "999999") != null);
        check("config: int stored", AcCfg.set("alert.cooldownSec", "12") == null && AcCfg.integer("alert.cooldownSec") == 12);
        check("config: double comma accepted", AcCfg.set("tune.reach.max", "3,8") == null && Math.abs(AcCfg.dbl("tune.reach.max") - 3.8) < 1e-9);
        check("config: unknown key refused", AcCfg.set("nope.nope", "1") != null);
        check("config: NaN refused", AcCfg.set("tune.reach.max", "NaN") != null);
        check("config: webhook garbage refused", AcCfg.set("webhook.url", "http://evil.example/x") != null);
        check("config: webhook valid", AcCfg.set("webhook.url", "https://discord.com/api/webhooks/123/abcDEF") == null);
        check("config: webhook masked for others", !AcCfg.display("webhook.url", false).contains("abcDEF") && AcCfg.display("webhook.url", true).contains("abcDEF"));
        check("config: webhook masked text has no token", AcCfg.mask("https://discord.com/api/webhooks/123/abcDEF").endsWith("****"));
        AcCfg.reset("webhook.url");
        check("config: reset restores default", AcCfg.str("webhook.url").isEmpty());
        AcCfg.reset("tune.reach.max");
        AcCfg.reset("general.monitorOnly");
        AcCfg.reset("alert.cooldownSec");
        check("config: every check has per-check keys", AcCfg.def("check.reach.threshold") != null && AcCfg.def("check.fly.decay") != null && AcCfg.def("check.speed.bedrock") != null);
        check("config: undetectable checks are disabled by default", !AcCfg.checkBool("oreesp", "enabled"));
        check("config: implemented checks are enabled and monitor-only by default", AcCfg.checkBool("reach", "enabled") && AcCfg.checkBool("reach", "monitor"));
        check("config: auto punishment off by default", !AcCfg.bool("punish.auto") && !AcCfg.bool("punish.permban") && AcCfg.bool("general.monitorOnly"));
    }

    // ---------------- registry ----------------
    static void registryTests() {
        Set<String> ids = new HashSet<>();
        boolean unique = true, plannedHonest = true, undetectableNotRunning = true;
        for (AcCheck c : AcCheck.all()) {
            if (!ids.add(c.id)) unique = false;
            if (c.impl == AcCheck.Impl.PLANNED && c.runs()) plannedHonest = false;
            if (c.impl == AcCheck.Impl.UNDETECTABLE && c.runs()) undetectableNotRunning = false;
        }
        check("registry: ids are unique", unique);
        check("registry: PLANNED checks never run", plannedHonest);
        check("registry: UNDETECTABLE checks never run", undetectableNotRunning);
        check("registry: all six categories present", AcCheck.of(AcCheck.Cat.COMBAT).size() == 13 && AcCheck.of(AcCheck.Cat.MOVEMENT).size() == 16
                && AcCheck.of(AcCheck.Cat.WORLD).size() == 9 && AcCheck.of(AcCheck.Cat.INVENTORY).size() == 7
                && AcCheck.of(AcCheck.Cat.NETWORK).size() == 9 && AcCheck.of(AcCheck.Cat.VISUAL).size() == 5);
        check("registry: confidence labels", AcCheck.confidenceLabel(0.9).equals("High") && AcCheck.confidenceLabel(0.6).equals("Medium") && AcCheck.confidenceLabel(0.2).equals("Low"));
    }

    // ---------------- combat ----------------
    static void combatTests() {
        AcCombat.State s = new AcCombat.State();
        check("combat: normal hit at 2.5 blocks, aimed -> nothing", hit(s, 1000, 1, 2.5, 0f, ctx()).isEmpty());
        s = new AcCombat.State();
        AcCtx p50 = ctx();
        p50.ping = 50;
        check("combat: hit at 4.5 blocks (ping 50) -> reach", has(hit(s, 1000, 1, 4.5, 0f, p50), "reach"));
        s = new AcCombat.State();
        AcCtx hp = ctx();
        hp.ping = 300;
        check("combat: 3.9 blocks at 300 ms ping is tolerated", !has(hit(s, 1000, 1, 3.9, 0f, hp), "reach"));
        s = new AcCombat.State();
        AcCtx unk = ctx();
        unk.ping = -1;
        check("combat: unknown ping uses the widest allowance", !has(hit(s, 1000, 1, 4.2, 0f, unk), "reach"));
        s = new AcCombat.State();
        check("combat: hit while looking the other way -> attackdirection", has(hit(s, 1000, 1, 3.0, 180f, ctx()), "attackdirection"));
        s = new AcCombat.State();
        boolean aura = false;
        for (int i = 0; i < 5; i++) aura |= has(hit(s, 1000 + i * 700L, 1, 3.0, 180f, ctx()), "killaura");
        check("combat: repeated off-target hits escalate to killaura", aura);
        s = new AcCombat.State();
        boolean any = false;
        for (int i = 0; i < 10; i++) any |= !hit(s, 1000 + i * 250L, 1, 2.0 + (i % 3) * 0.3, (float) ((i % 2) * 8 - 4), ctx()).isEmpty();
        check("combat: normal fight with small aim wobble -> nothing", !any);
        s = new AcCombat.State();
        AcCtx lag = ctx();
        lag.tps = 12;
        check("combat: low TPS pauses the checks", hit(s, 1000, 1, 6.0, 0f, lag).isEmpty());
        s = new AcCombat.State();
        AcCtx gr = ctx();
        gr.grace = true;
        check("combat: grace pauses the checks", hit(s, 1000, 1, 6.0, 0f, gr).isEmpty());
        s = new AcCombat.State();
        List<AcFinding> unknownBox = AcCombat.onHit(s, 1000, 1, 0, 64, 0, 180f, 0f, 0, 64, 6.0, Double.NaN, Double.NaN, ctx());
        check("combat: unknown target box -> no geometric findings", unknownBox.isEmpty());
        // autoclicker
        s = new AcCombat.State();
        boolean ac = false;
        for (int i = 0; i < 40; i++) ac |= has(hit(s, 1000 + i * 40L, 1, 2.5, 0f, ctx()), "autoclicker"); // 25 per second
        check("combat: 25 hits per second -> autoclicker", ac);
        s = new AcCombat.State();
        boolean human = false;
        java.util.Random r = new java.util.Random(7);
        long t = 1000;
        for (int i = 0; i < 40; i++) {
            t += 85 + r.nextInt(80); // 6-12 cps with human-sized jitter
            human |= has(hit(s, t, 1, 2.5, 0f, ctx()), "autoclicker");
        }
        check("combat: human clicking 6-12 cps with jitter -> nothing", !human);
        s = new AcCombat.State();
        boolean steady = false;
        for (int i = 0; i < 30; i++) steady |= has(hit(s, 1000 + i * 100L, 1, 2.5, 0f, ctx()), "autoclicker"); // exactly 10 cps
        check("combat: perfectly steady intervals (Java) -> autoclicker", steady);
        s = new AcCombat.State();
        AcCtx bed = ctx();
        bed.platform = AcPlayer.Platform.BEDROCK;
        bed.leniency = 1.5;
        boolean bedSteady = false;
        for (int i = 0; i < 30; i++) bedSteady |= has(hit(s, 1000 + i * 100L, 1, 2.5, 0f, bed), "autoclicker");
        check("combat: steady intervals are not judged for Bedrock", !bedSteady);
        s = new AcCombat.State();
        boolean bedFast = false;
        for (int i = 0; i < 40; i++) bedFast |= has(hit(s, 1000 + i * 50L, 1, 2.5, 0f, bed), "autoclicker"); // 20 cps < 27 limit
        check("combat: 20 cps on Bedrock is inside the widened limit", !bedFast);
        // multiaura
        s = new AcCombat.State();
        hit(s, 1000, 1, 3.0, 0f, ctx());
        List<AcFinding> m = AcCombat.onHit(s, 1030, 2, 0, 64, 0, 90f, 0f, -3.0, 64, 0, 0.6, 1.8, ctx());
        check("combat: two targets 90 degrees apart in 30 ms -> multiaura", has(m, "multiaura"));
        s = new AcCombat.State();
        hit(s, 1000, 1, 3.0, 0f, ctx());
        List<AcFinding> m2 = AcCombat.onHit(s, 1400, 2, 0, 64, 0, 90f, 0f, -3.0, 64, 0, 0.6, 1.8, ctx());
        check("combat: same two targets 400 ms apart -> not multiaura", !has(m2, "multiaura") && !has(m2, "targetswitch"));
        s = new AcCombat.State();
        hit(s, 1000, 1, 3.0, 0f, ctx());
        check("combat: hitting the same target twice quickly -> not multiaura", !has(hit(s, 1030, 1, 3.0, 0f, ctx()), "multiaura"));
        s = new AcCombat.State();
        boolean burst = false;
        for (int i = 0; i < 4; i++) burst |= has(hit(s, 1000 + i * 15L, 1, 2.5, 0f, ctx()), "attacktiming");
        check("combat: 3+ hits inside 60 ms -> attacktiming", burst);
        s = new AcCombat.State();
        AcCtx hping = ctx();
        hping.ping = 900;
        boolean timingHighPing = false;
        for (int i = 0; i < 4; i++) timingHighPing |= has(hit(s, 1000 + i * 15L, 1, 2.5, 0f, hping), "attacktiming");
        check("combat: timing checks pause at very high ping (packet bursts)", !timingHighPing);
        // geometry helpers
        double[] d = AcCombat.look(0, 0);
        check("combat: look vector yaw 0 = +Z", Math.abs(d[2] - 1) < 1e-9 && Math.abs(d[0]) < 1e-9);
        d = AcCombat.look(90, 0);
        check("combat: look vector yaw 90 = -X", Math.abs(d[0] + 1) < 1e-6);
        check("combat: distance to box when inside is 0", AcCombat.distanceToBox(0, 65, 0, 0, 64, 0, 0.6, 1.8) == 0);
    }

    // ---------------- movement ----------------
    static void movementTests() {
        AcMove.State st = new AcMove.State();
        check("move: walking 4.3 b/s for 5 s -> nothing", run(st, 4.3, 5, null).isEmpty());
        st = new AcMove.State();
        check("move: sprinting 5.6 b/s -> nothing", run(st, 5.6, 5, null).isEmpty());
        st = new AcMove.State();
        check("move: sprint-jump 8.5 b/s with ground toggling -> nothing", run(st, 8.5, 5, s -> s.onGround = ((s.t / 100) % 4 == 0) ? AcMove.YES : AcMove.NO).stream().noneMatch(f -> f.check.equals("speed")));
        st = new AcMove.State();
        check("move: 25 b/s on the ground -> speed", has(run(st, 25, 3, null), "speed"));
        st = new AcMove.State();
        check("move: 25 b/s on ice is not judged", !has(run(st, 25, 3, s -> s.slippery = AcMove.YES), "speed"));
        st = new AcMove.State();
        check("move: unknown vehicle state -> no judgement", !has(run(st, 25, 3, s -> s.vehicle = AcMove.UNKNOWN), "speed"));
        st = new AcMove.State();
        check("move: gliding (elytra) at 30 b/s is not judged", !has(run(st, 30, 3, s -> s.gliding = AcMove.YES), "speed"));
        st = new AcMove.State();
        check("move: in a vehicle at 25 b/s is not judged", !has(run(st, 25, 3, s -> s.vehicle = AcMove.YES), "speed"));
        st = new AcMove.State();
        check("move: knockback/forced movement window is exempt", !has(run(st, 25, 3, s -> s.sinceForced = 800), "speed"));
        st = new AcMove.State();
        AcCtx bed = ctx();
        bed.leniency = 1.5;
        boolean bedSpeed = false;
        double x = 0;
        for (int i = 0; i < 30; i++) {
            x += 17 * 0.1;
            bedSpeed |= has(AcMove.onSample(st, sample(1100 + i * 100L, x, 64, 0), bed), "speed");
        }
        check("move: 17 b/s is inside the widened Bedrock limit (22.5)", !bedSpeed);
        st = new AcMove.State();
        check("move: speed finding is softer when effects are unknown", run(st, 25, 3, s -> s.effectsKnown = false).stream().filter(f -> f.check.equals("speed")).allMatch(f -> f.confidence < 0.6));
        // fly
        st = new AcMove.State();
        check("move: hovering 4 s in the air -> fly", has(run(st, 0.0, 4, s -> s.onGround = AcMove.NO), "fly"));
        st = new AcMove.State();
        List<AcFinding> fall = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            AcMove.Sample s = sample(1100 + i * 100L, 0, 200 - i * 1.0 - i * i * 0.05, 0);
            s.onGround = AcMove.NO;
            fall.addAll(AcMove.onSample(st, s, ctx()));
        }
        check("move: normal free fall -> nothing", fall.isEmpty());
        st = new AcMove.State();
        check("move: hovering in water is not fly", !has(run(st, 0.0, 4, s -> {
            s.onGround = AcMove.NO;
            s.inLiquid = AcMove.YES;
        }), "fly"));
        st = new AcMove.State();
        check("move: hovering on a ladder is not fly", !has(run(st, 0.0, 4, s -> {
            s.onGround = AcMove.NO;
            s.climbing = AcMove.YES;
        }), "fly"));
        st = new AcMove.State();
        check("move: hovering in a cobweb is not fly", !has(run(st, 0.0, 4, s -> {
            s.onGround = AcMove.NO;
            s.special = AcMove.YES;
        }), "fly"));
        st = new AcMove.State();
        check("move: unknown on-ground state -> no fly judgement", !has(run(st, 0.0, 4, s -> s.onGround = AcMove.UNKNOWN), "fly"));
        st = new AcMove.State();
        check("move: creative-style flying flag exempts fly", !has(run(st, 0.0, 4, s -> {
            s.onGround = AcMove.NO;
            s.flying = AcMove.YES;
        }), "fly"));
        // vertical
        st = new AcMove.State();
        List<AcFinding> rise = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            AcMove.Sample s = sample(1100 + i * 100L, 0, 64 + i * 0.4, 0);
            s.onGround = AcMove.NO;
            rise.addAll(AcMove.onSample(st, s, ctx()));
        }
        check("move: rising 12 blocks in the air -> vertical", has(rise, "vertical"));
        st = new AcMove.State();
        List<AcFinding> jump = new ArrayList<>();
        double[] jy = { 64, 64.4, 64.8, 65.1, 65.2, 65.25, 65.2, 65.0, 64.7, 64.3, 64 };
        for (int i = 0; i < jy.length; i++) {
            AcMove.Sample s = sample(1100 + i * 100L, 0, jy[i], 0);
            s.onGround = (i == 0 || i == jy.length - 1) ? AcMove.YES : AcMove.NO;
            jump.addAll(AcMove.onSample(st, s, ctx()));
        }
        check("move: a normal jump -> nothing", jump.isEmpty());
        // forced / teleport / impossible
        st = new AcMove.State();
        run(st, 4.0, 1, null);
        List<AcFinding> tp = AcMove.onSample(st, sample(5000, 500, 64, 500), ctx());
        check("move: one big jump (teleport) is not flagged", tp.isEmpty());
        st = new AcMove.State();
        run(st, 4.0, 1, null);
        boolean ip = false;
        for (int i = 0; i < 4; i++) ip |= has(AcMove.onSample(st, sample(5000 + i * 1000L, 100 * (i + 1), 64, 0), ctx()), "impossiblepos");
        check("move: repeated unexplained jumps -> impossiblepos", ip);
        st = new AcMove.State();
        run(st, 4.0, 1, null);
        AcCtx g = ctx();
        g.grace = true;
        check("move: grace clears evidence", AcMove.onSample(st, sample(5000, 900, 64, 0), g).isEmpty());
        st = new AcMove.State();
        check("move: NaN position -> invalidmovement", has(AcMove.onSample(st, sample(1000, Double.NaN, 64, 0), ctx()), "invalidmovement"));
        st = new AcMove.State();
        run(st, 4.0, 1, null);
        check("move: world change is not flagged", AcMove.onSample(st, withWorld(sample(5000, 900, 64, 0), 7), ctx()).isEmpty());
        // jesus
        st = new AcMove.State();
        check("move: walking 7 blocks on top of water -> jesus", has(run(st, 3.5, 2.5, s -> s.liquidBelow = AcMove.YES), "jesus"));
        st = new AcMove.State();
        check("move: boat on water is not jesus", !has(run(st, 3.5, 2.5, s -> {
            s.liquidBelow = AcMove.YES;
            s.vehicle = AcMove.YES;
        }), "jesus"));
    }

    static AcMove.Sample withWorld(AcMove.Sample s, int w) {
        s.worldKey = w;
        return s;
    }

    // ---------------- world ----------------
    static void worldTests() {
        AcWorld.State w = new AcWorld.State();
        boolean n = false;
        for (int i = 0; i < 10; i++) n |= !AcWorld.onBreak(w, 1000 + i * 100L, 3.0, AcWorld.Kind.OTHER, ctx()).isEmpty();
        check("world: 10 breaks per second -> nothing", !n);
        w = new AcWorld.State();
        boolean nuker = false;
        for (int i = 0; i < 40; i++) nuker |= has(AcWorld.onBreak(w, 1000 + i * 20L, 3.0, AcWorld.Kind.OTHER, ctx()), "nuker");
        check("world: 50 breaks per second -> nuker", nuker);
        w = new AcWorld.State();
        check("world: block 9 blocks away -> blockreach", has(AcWorld.onBreak(w, 1000, 9.0, AcWorld.Kind.OTHER, ctx()), "blockreach"));
        w = new AcWorld.State();
        check("world: normal reach 4.4 -> nothing", AcWorld.onBreak(w, 1000, 4.4, AcWorld.Kind.OTHER, ctx()).isEmpty());
        w = new AcWorld.State();
        boolean fp = false;
        for (int i = 0; i < 25; i++) fp |= has(AcWorld.onPlace(w, 1000 + i * 30L, 3.0, ctx()), "fastplace");
        check("world: 33 places per second -> fastplace", fp);
        w = new AcWorld.State();
        boolean bridge = false;
        for (int i = 0; i < 20; i++) bridge |= !AcWorld.onPlace(w, 1000 + i * 250L, 3.0, ctx()).isEmpty();
        check("world: bridging 4 blocks per second -> nothing", !bridge);
        w = new AcWorld.State();
        check("world: place against a block 10 away -> invalidplace", has(AcWorld.onPlace(w, 1000, 10.0, ctx()), "invalidplace"));
        // mining
        w = new AcWorld.State();
        boolean rep = false;
        for (int i = 0; i < 300; i++) rep |= has(AcWorld.onBreak(w, 1000 + i * 200L, 3.0, i % 3 == 0 ? AcWorld.Kind.ORE : AcWorld.Kind.STONE, ctx()), "miningpattern");
        check("world: 33% ore among 300 mined blocks -> miningpattern report", rep);
        w = new AcWorld.State();
        boolean rep2 = false;
        for (int i = 0; i < 300; i++) rep2 |= has(AcWorld.onBreak(w, 1000 + i * 200L, 3.0, i % 40 == 0 ? AcWorld.Kind.ORE : AcWorld.Kind.STONE, ctx()), "miningpattern");
        check("world: 2.5% ore (normal mining) -> nothing", !rep2);
        check("world: kindOf recognises ores and stone", AcWorld.kindOf("minecraft:diamond_ore") == AcWorld.Kind.ORE
                && AcWorld.kindOf("Block{minecraft:deepslate_iron_ore}") == AcWorld.Kind.ORE && AcWorld.kindOf("minecraft:stone") == AcWorld.Kind.STONE
                && AcWorld.kindOf("minecraft:stone_stairs") == AcWorld.Kind.OTHER && AcWorld.kindOf("minecraft:dirt") == AcWorld.Kind.OTHER
                && AcWorld.kindOf("minecraft:ancient_debris") == AcWorld.Kind.ORE);
    }

    // ---------------- player / violations ----------------
    static void playerTests() {
        AcPlayer p = new AcPlayer(java.util.UUID.randomUUID(), "Tester");
        long t = 1_000_000;
        double v = p.raise("reach", 5, 100, 0.65, t);
        check("player: raise adds VL", Math.abs(v - 5) < 1e-9 && Math.abs(p.vlOf("reach", t) - 5) < 1e-9);
        double decayPerMin = AcCfg.checkDbl("reach", "decay");
        check("player: VL decays with time", Math.abs(p.vlOf("reach", t + 60000) - (5 - decayPerMin)) < 1e-6);
        check("player: VL never negative", p.vlOf("reach", t + 3_600_000) == 0);
        p.raise("fly", 500, 100, 0.5, t);
        check("player: VL is capped at maxvl", Math.abs(p.vlOf("fly", t) - 100) < 1e-9);
        check("player: cooldown works", p.coolingDown("fly", t + 100, 2000) && !p.coolingDown("fly", t + 5000, 2000));
        p.raise("speed", 3, 100, 0.5, t);
        check("player: activeChecks sorted highest first", p.activeChecks(t).get(0).equals("fly"));
        p.clearVl("fly");
        check("player: clearVl removes one check", p.vlOf("fly", t) == 0 && p.vlOf("speed", t) > 0);
        p.clearAllVl();
        check("player: clearAllVl", p.totalVl(t) == 0);
        for (int i = 0; i < 50; i++) p.record(new AcPlayer.Det("reach", t + i, 1, 1, 0.5, "Java", 50, ""), 20);
        check("player: history is bounded", p.history().size() == 20 && p.history().get(0).at == t + 49);
        p.raise("reach", 1, 100, 0.5, t);
        p.onLeave();
        check("player: leave frees history but keeps VL (no reset by relog)", p.history().isEmpty() && p.vlOf("reach", t) > 0);
        p.grace(t, 5000);
        check("player: grace window", p.inGrace(t + 4000) && !p.inGrace(t + 6000));
    }
}
