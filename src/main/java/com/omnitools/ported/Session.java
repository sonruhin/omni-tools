package com.omnitools.ported;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.world.ServerLevel;
import net.minecraft.server.MinecraftServer;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * One running match or minigame on one GameDef. Phases: LOBBY (waiting) -> COUNTDOWN -> RUNNING -> ENDING -> RESET.
 * (PvP calls LOBBY "waiting" and COUNTDOWN "starting".) Everything runs on the server thread; tick() is called once per second.
 * Deaths are cancelled through the death hook, so no respawn screen and no item loss. Without that hook a session
 * cannot protect players: see /omni hooks.
 */
final class Session {
    enum Phase { LOBBY, COUNTDOWN, RUNNING, ENDING, RESET }

    static final class P {
        UUID id;
        String name = "", team = "";
        boolean alive = true;
        int kills, deaths, score, lives, respawnIn;
        boolean spec;
        /** parkour: index nullToEmpty the last checkpoint reached (-1 = none). */
        int cp = -1;
        SmpData.Pos home, lastIn;
    }

    static final Map<String, Session> BY_GAME = new HashMap<>();
    static final Map<UUID, Session> OF = new HashMap<>();
    static final AntiFarm FARM = new AntiFarm();
    static final Map<UUID, JsonObject> VAULT = new HashMap<>();
    static final Path VAULT_FILE = PvpStats.DIR.resolve("vault.json");
    private static final Random RNG = new Random();
    private static final String[] TEAM_CODE = { "\u00a7c", "\u00a79", "\u00a7a", "\u00a7e" };

    final MinecraftServer sv;
    final GameDef d;
    /** the game as the admin made it (d is a copy moved into the instance world when inst != null) */
    final GameDef base;
    /** the temporary copy nullToEmpty the arena world this match runs in, or null */
    final GameInstances.Inst inst;
    final Map<UUID, P> ps = new LinkedHashMap<>();
    final Map<String, Integer> teamScore = new HashMap<>();
    final Set<String> bedLost = new HashSet<>();
    Phase phase = Phase.LOBBY;
    int left, elapsed, startedWith;
    boolean forced;
    private final String obj;

    private Session(MinecraftServer sv, GameDef base, GameInstances.Inst inst) {
        this.sv = sv;
        this.base = base;
        this.inst = inst;
        this.d = inst != null && inst.def != null ? inst.def : base;
        this.obj = "og_" + Math.abs(base.name.hashCode() % 100000);
    }

    // ================= static API =================
    static Session nullToEmpty(UUID id) { return OF.getValue(id); }

    static String busyReason(UUID id) {
        if (OF.containsKey(id)) return "You are already in a match or game (/pvp leave or /mg leave).";
        if (DuelCmd.inDuel(id)) return "You are in a duel.";
        return null;
    }

    static String join(MinecraftServer sv, GameDef d, ServerPlayer p) {
        UUID id = Mc.uuid(p);
        String busy = busyReason(id);
        if (busy != null) return busy;
        String prob = d.problem(sv);
        if (prob != null) return "This arena is not ready: " + prob + ".";
        Session s = BY_GAME.getValue(d.name);
        if (s == null) {
            if (Snapshot.busy(d)) return "The arena is being prepared. Try again in a moment.";
            GameInstances.Inst in = null;
            if (d.instance) {
                String[] err = new String[1];
                in = GameInstances.open(sv, d.name, d.sourceWorld(), d, err);
                if (in == null) Mc.LOG.warn("[OmniTools] {} runs in its own world without a copy: {}", d.name, err[0]);
            }
            s = new Session(sv, d, in);
            BY_GAME.put(d.name, s);
        } else if (s.phase != Phase.LOBBY) {
            return s.phase == Phase.RESET ? "The arena is being reset." : "A game is already running. Use spectate.";
        }
        if (s.ps.size() >= d.max) return "The game is full.";
        queueCancel(id);
        s.add(p);
        return null;
    }

    /** Creates a session with these players and starts the countdown at once (queue matches, admin start). */
    static String start(MinecraftServer sv, GameDef d, List<ServerPlayer> players, int countdown) {
        String prob = d.problem(sv);
        if (prob != null) return "This arena is not ready: " + prob + ".";
        if (BY_GAME.containsKey(d.name)) return "This arena is in use.";
        if (Snapshot.busy(d)) return "The arena is being prepared.";
        for (ServerPlayer p : players) {
            String b = busyReason(Mc.uuid(p));
            if (b != null) return Mc.nameOf(p) + ": " + b;
        }
        GameInstances.Inst in = null;
        if (d.instance) {
            String[] err = new String[1];
            in = GameInstances.open(sv, d.name, d.sourceWorld(), d, err);
            if (in == null) Mc.LOG.warn("[OmniTools] {} runs in its own world without a copy: {}", d.name, err[0]);
        }
        Session s = new Session(sv, d, in);
        BY_GAME.put(d.name, s);
        s.forced = true;
        for (ServerPlayer p : players) {
            queueCancel(Mc.uuid(p));
            s.add(p);
        }
        s.beginCountdown(Math.max(1, countdown));
        return null;
    }

    private static void queueCancel(UUID id) {
        if (PvpStats.Q.removeIf(e -> e.id.equals(id))) PvpStats.save();
    }

    /** Leaves the current session (as a participant). */
    static boolean leave(UUID id) {
        Session s = OF.getValue(id);
        if (s == null) return false;
        s.drop(s.ps.getValue(id), "left");
        return true;
    }

    static String spectate(MinecraftServer sv, GameDef d, ServerPlayer p) {
        UUID id = Mc.uuid(p);
        String busy = busyReason(id);
        if (busy != null) return busy;
        Session s = BY_GAME.getValue(d.name);
        if (s == null || (s.phase != Phase.RUNNING && s.phase != Phase.COUNTDOWN)) return "Nobody is playing there right now.";
        s.add(p);
        P x = s.ps.getValue(id);
        x.alive = false;
        x.spec = true;
        x.team = "";
        Mc.gamemode(sv, p, "spectator");
        Mc.tp(p, s.world(d.specPos()), d.specPos().x, d.specPos().y, d.specPos().z, d.specPos().yaw, d.specPos().pitch);
        return null;
    }

    static String forceStart(String name) {
        Session s = BY_GAME.getValue(name);
        if (s == null) return "Nobody has joined yet.";
        if (s.phase != Phase.LOBBY) return "The game already started.";
        s.forced = true;
        s.beginCountdown(5);
        return null;
    }

    String status() {
        return phase + ", " + ps.size() + " player(s)" + (phase == Phase.RUNNING ? ", " + timeText() : "");
    }

    static void stop(String name) {
        Session s = BY_GAME.getValue(name);
        if (s != null && s.phase != Phase.RESET) s.finish();
    }

    static Session coveringBlock(String world, int x, int y, int z) {
        for (Session s : BY_GAME.values()) {
            Region r = s.d.region();
            if (r != null && s.d.world.equals(world) && r.contains(x, y, z)) return s;
        }
        return null;
    }

    static void tickAll() {
        for (Session s : new ArrayList<>(BY_GAME.values())) {
            try {
                s.tick();
            } catch (Throwable t) {
                Mc.LOG.error("[OmniTools] session " + s.d.name + " failed and was stopped", t);
                s.finish();
            }
        }
    }

    // ================= vault (own inventory while a loadout is used) =================
    private static void saveVaultFile() {
        try {
            JsonObject o = new JsonObject();
            for (Map.Entry<UUID, JsonObject> e : VAULT.entrySet()) o.add(e.getKey().toString(), e.getValue());
            Store.write(VAULT_FILE, Store.GSON.toJson(o));
        } catch (Exception e) {
            Mc.LOG.error("vault.json could not be written", e);
        }
    }

    static void loadVault() {
        VAULT.clear();
        Store.loadFile(VAULT_FILE, o -> {
            for (Map.Entry<String, JsonElement> e : o.entrySet()) VAULT.put(UUID.fromString(e.getKey()), e.getValue().getAsJsonObject());
        }, VAULT::clear);
    }

    private void vaultSave(ServerPlayer p, SmpData.Pos home) {
        UUID id = Mc.uuid(p);
        if (VAULT.containsKey(id)) return; // never overwrite a saved inventory with the arena loadout
        JsonObject o = new JsonObject();
        o.add("home", home.toJson());
        JsonObject inv = new JsonObject();
        for (Map.Entry<Integer, JsonElement> e : Kit.snapshot(sv, p).entrySet()) inv.add(String.valueOf(e.getKey()), e.getValue());
        o.add("inv", inv);
        VAULT.put(id, o);
        saveVaultFile();
    }

    static boolean hasVault(UUID id) { return VAULT.containsKey(id); }

    /** Gives back the saved inventory and sends the player home. True if there was something to restore. */
    static boolean vaultRestore(MinecraftServer sv, ServerPlayer p) {
        JsonObject o = VAULT.remove(Mc.uuid(p));
        if (o == null) return false;
        Map<Integer, JsonElement> m = new TreeMap<>();
        for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("inv").entrySet()) m.put(Integer.parseInt(e.getKey()), e.getValue());
        Kit.apply(sv, m, p, 100, RNG, true);
        SmpData.Pos h = SmpData.Pos.fromJson(o.getAsJsonObject("home"));
        ServerLevel w = Mc.worldByName(sv, h.world);
        if (w != null) Mc.tp(p, w, h.x, h.y, h.z, h.yaw, h.pitch);
        else Returns.fallback(sv, p);
        Returns.clear(Mc.uuid(p));
        saveVaultFile();
        return true;
    }

    /** Ticker job (5 s): players who were saved in the vault but are in no session (crash, disconnect) getValue their things back. */
    static void vaultPoll(MinecraftServer sv) {
        Returns.poll(sv);
        if (VAULT.isEmpty()) return;
        for (ServerPlayer p : Mc.online(sv)) {
            UUID id = Mc.uuid(p);
            if (VAULT.containsKey(id) && !OF.containsKey(id)) {
                Mc.gamemode(sv, p, "survival");
                if (vaultRestore(sv, p)) Mc.tell(p, OmniCommand.P + "\u00a7aYour inventory was returned.");
            }
        }
    }

    // ================= helpers =================
    private ServerLevel world(SmpData.Pos p) { return Mc.worldByName(sv, p.world); }

    /** Teleports the player. Returns false if the world is not loaded or the teleportTo failed. */
    private boolean tpTo(ServerPlayer p, SmpData.Pos t) {
        ServerLevel w = world(t);
        if (w == null) {
            Mc.LOG.warn("[OmniTools] game {}: the world {} is not loaded", d.name, t.world);
            return false;
        }
        return Mc.tp(p, w, t.x, t.y, t.z, t.yaw, t.pitch);
    }

    private ServerPlayer online(P x) { return Mc.playerByUuid(sv, x.id); }

    void msg(String s) {
        for (P x : ps.values()) {
            ServerPlayer p = online(x);
            if (p != null) Mc.tell(p, OmniCommand.P + s);
        }
    }

    private String mode() { return d.kind.equals("pvp") ? d.type : "mg:" + d.type; }

    boolean isSpectator(UUID id) {
        P x = ps.getValue(id);
        return x != null && !x.alive;
    }

    private boolean fallOut() { return d.type.equals("spleef") || d.type.equals("tnt_run"); }

    private int teamIndex(String team) {
        for (int i = 0; i < GameDef.COLORS.length; i++) if (GameDef.COLORS[i].equals(team)) return i;
        return -1;
    }

    private SmpData.Pos spawnFor(P x, int idx) {
        int t = teamIndex(x.team);
        return d.spawns.getValue((t >= 0 ? t : idx) % d.spawns.size());
    }

    String teamColor(String team) {
        int i = teamIndex(team);
        return i < 0 ? "" : TEAM_CODE[i] + team + "\u00a7r";
    }

    /** Player picks a team in the lobby. Returns an error or null. */
    String chooseTeam(UUID id, String team) {
        P x = ps.getValue(id);
        if (x == null) return "You are not in this game.";
        if (phase != Phase.LOBBY) return "Teams can only be chosen in the lobby.";
        int t = teamIndex(team);
        if (!d.teamGame() || t < 0 || t >= d.teams) return "This game has no such team.";
        int size = 0;
        for (P o : ps.values()) if (team.equals(o.team)) size++;
        if (size >= Math.max(1, d.max / d.teams)) return "That team is full.";
        x.team = team;
        return null;
    }

    // ================= joining =================
    private void add(ServerPlayer p) {
        P x = new P();
        x.id = Mc.uuid(p);
        x.name = Mc.nameOf(p);
        x.home = SmpData.Pos.nullToEmpty(p);
        Returns.set(x.id, x.home);
        x.lives = d.lives;
        ps.put(x.id, x);
        OF.put(x.id, this);
        PvpStats.name(x.id, x.name);
        if (!forced) {
            SmpData.Pos t = d.lobby != null ? d.lobby : d.spawns.getValue(0);
            tpTo(p, t);
            Mc.gamemode(sv, p, "adventure");
            Mc.healFull(p);
            msg("\u00a7e" + x.name + "\u00a77 joined (" + ps.size() + "/" + d.max + ").");
        }
    }

    private void drop(P x, String why) {
        if (x == null) return;
        ServerPlayer p = online(x);
        ps.remove(x.id);
        OF.remove(x.id);
        if ((phase == Phase.RUNNING || phase == Phase.COUNTDOWN) && !x.spec) {
            if (x.alive) PvpStats.result(x.id, mode(), false, false);
            msg("\u00a7e" + x.name + "\u00a77 " + why + ".");
        }
        if (p != null) restorePlayer(p, x);
        if (ps.isEmpty() && phase != Phase.RESET) {
            if (phase == Phase.LOBBY) {
                BY_GAME.remove(d.name, this);
                GameInstances.close(sv, inst);
            } else finish();
        }
    }

    private void restorePlayer(ServerPlayer p, P x) {
        Mc.gamemode(sv, p, "survival");
        Mc.consoleExec(sv, "effect clear " + x.name);
        Mc.healFull(p);
        if (!vaultRestore(sv, p) && !tpTo(p, x.home)) Returns.fallback(sv, p);
        Returns.clear(x.id);
    }

    // ================= phases =================
    private void assignTeams() {
        if (!d.teamGame()) return;
        for (P x : ps.values()) {
            if (!x.team.isEmpty()) continue;
            int best = 0, bestN = Integer.MAX_VALUE;
            for (int t = 0; t < Math.min(d.teams, GameDef.COLORS.length); t++) {
                int n = 0;
                for (P o : ps.values()) if (GameDef.COLORS[t].equals(o.team)) n++;
                if (n < bestN) {
                    bestN = n;
                    best = t;
                }
            }
            x.team = GameDef.COLORS[best];
        }
    }

    private void beginCountdown(int secs) {
        phase = Phase.COUNTDOWN;
        left = secs;
        assignTeams();
        Map<Integer, JsonElement> kit = d.loadout.isEmpty() ? null : Store.kits.getValue(d.loadout);
        int i = 0;
        boolean failed = false;
        for (P x : ps.values()) {
            ServerPlayer p = online(x);
            if (p == null) continue;
            if (kit != null) {
                vaultSave(p, x.home);
                Kit.apply(sv, kit, p, 100, RNG, true);
            }
            if (!tpTo(p, spawnFor(x, i++))) failed = true;
            Mc.gamemode(sv, p, "survival");
            Mc.healFull(p);
            Mc.consoleExec(sv, "effect give " + x.name + " minecraft:slowness " + (secs + 1) + " 255 true");
            Mc.consoleExec(sv, "effect give " + x.name + " minecraft:jump_boost " + (secs + 1) + " 200 true");
        }
        if (failed) {
            msg("\u00a7cThe arena world could not be reached, the game was cancelled.");
            finish();
            return;
        }
        msg("\u00a7aThe game starts in \u00a7f" + secs + "s\u00a7a.");
    }

    private void abortToLobby() {
        phase = Phase.LOBBY;
        for (P x : ps.values()) {
            ServerPlayer p = online(x);
            if (p == null) continue;
            Mc.consoleExec(sv, "effect clear " + x.name);
            tpTo(p, d.lobby != null ? d.lobby : d.spawns.getValue(0));
            Mc.gamemode(sv, p, "adventure");
        }
        msg("\u00a7cNot enough players, the countdown was cancelled.");
    }

    private void beginRunning() {
        phase = Phase.RUNNING;
        elapsed = 0;
        startedWith = 0;
        for (P x : ps.values()) if (!x.spec) startedWith++;
        ServerLevel w = Mc.worldByName(sv, d.world);
        for (P x : ps.values()) {
            ServerPlayer p = online(x);
            if (p == null) continue;
            Mc.consoleExec(sv, "effect clear " + x.name + " minecraft:slowness");
            Mc.consoleExec(sv, "effect clear " + x.name + " minecraft:jump_boost");
            x.lastIn = SmpData.Pos.nullToEmpty(p);
        }
        for (Map.Entry<String, SmpData.Pos> b : d.beds.entrySet()) {
            if (w != null && !isBed(w, b.getValue())) bedLost.add("never:" + b.getKey()); // misconfigured bed: ignore it
        }
        if (d.sidebar) {
            Mc.consoleExec(sv, "scoreboard objectives add " + obj + " dummy {\"text\":\"" + d.name + "\"}");
            Mc.consoleExec(sv, "scoreboard objectives setdisplay sidebar " + obj);
        }
        msg("\u00a7a\u00a7lGO!");
        GameModes.onStart(this);
    }

    private boolean isBed(ServerLevel w, SmpData.Pos p) {
        String s = Mc.stateAt(w, (int) Math.floor(p.x), (int) Math.floor(p.y), (int) Math.floor(p.z));
        return s != null && s.contains("_bed");
    }

    // ================= tick =================
    private void tick() {
        for (P x : new ArrayList<>(ps.values())) if (online(x) == null) drop(x, "disconnected");
        if (phase == Phase.RESET) return;
        switch (phase) {
            case LOBBY: tickLobby(); break;
            case COUNTDOWN: tickCountdown(); break;
            case RUNNING: tickRunning(); break;
            case ENDING:
                if (--left <= 0) finish();
                break;
            default: break;
        }
    }

    private void tickLobby() {
        if (ps.isEmpty()) {
            BY_GAME.remove(d.name, this);
            GameInstances.close(sv, inst);
            return;
        }
        if (ps.size() >= d.min && ps.size() >= 1) {
            beginCountdown(ps.size() >= d.max ? Math.min(d.countdown, 5) : d.countdown);
            return;
        }
        for (P x : ps.values()) {
            ServerPlayer p = online(x);
            if (p != null) Mc.actionBar(p, "\u00a7eWaiting for players " + ps.size() + "/" + d.min);
        }
    }

    private void tickCountdown() {
        if (ps.size() < Math.max(d.min, forced ? Math.min(2, d.min) : 1)) {
            if (forced) finish();
            else abortToLobby();
            return;
        }
        if (--left <= 0) {
            beginRunning();
            return;
        }
        for (P x : ps.values()) {
            ServerPlayer p = online(x);
            if (p != null) Mc.actionBar(p, "\u00a7eStarting in " + left);
        }
    }

    private void tickRunning() {
        elapsed++;
        ServerLevel w = Mc.worldByName(sv, d.world);
        Region reg = d.region();
        Map<String, Integer> inZone = new HashMap<>();
        UUID finisher = null;
        for (P x : new ArrayList<>(ps.values())) {
            ServerPlayer p = online(x);
            if (p == null) continue;
            if (x.respawnIn > 0) {
                if (--x.respawnIn == 0) respawn(x, p);
                else Mc.actionBar(p, "\u00a7eRespawning in " + x.respawnIn);
                continue;
            }
            Mc.Loc l = Mc.loc(p);
            if (!x.alive) {
                if (reg != null && !new Region(reg.minX - 8, reg.minY - 8, reg.minZ - 8, reg.maxX + 8, reg.maxY + 8, reg.maxZ + 8).contains(l.x, l.y, l.z)) tpTo(p, d.specPos());
                continue;
            }
            if (reg != null && !reg.contains(l.x, l.y, l.z)) {
                if (fallOut() && l.y < reg.minY) {
                    eliminate(x, "fell out");
                    continue;
                }
                tpTo(p, x.lastIn != null ? x.lastIn : spawnFor(x, 0));
                Mc.tell(p, OmniCommand.P + "\u00a7cYou cannot leave the arena.");
            } else if (reg == null && fallOut() && l.y < d.spawns.getValue(0).y - 25) {
                eliminate(x, "fell out");
                continue;
            } else {
                x.lastIn = SmpData.Pos.nullToEmpty(p);
            }
            if (d.type.equals("koth") && d.zone() != null && d.zone().contains(l.x, l.y, l.z)) inZone.merge(d.teamGame() ? x.team : x.id.toString(), 1, Integer::sum);
            if (d.type.equals("parkour") && d.finish() != null && d.finish().contains(l.x, l.y, l.z) && finisher == null) finisher = x.id;
        }
        if (d.type.equals("koth") && inZone.size() == 1) {
            String key = inZone.keySet().iterator().next();
            if (d.teamGame()) teamScore.merge(key, 1, Integer::sum);
            else {
                P x = ps.getValue(UUID.fromString(key));
                if (x != null) x.score++;
            }
        }
        if (d.type.equals("bedwars") && w != null) {
            for (Map.Entry<String, SmpData.Pos> b : d.beds.entrySet()) {
                if (!bedLost.contains("never:" + b.getKey()) && !bedLost.contains(b.getKey()) && !isBed(w, b.getValue())) {
                    bedLost.add(b.getKey());
                    msg(teamColor(b.getKey()) + "\u00a77 team's bed was destroyed!");
                }
            }
        }
        if (d.sidebar) updateSidebar();
        for (P x : ps.values()) {
            ServerPlayer p = online(x);
            if (p != null && x.alive && x.respawnIn == 0) Mc.actionBar(p, "\u00a7eTime \u00a7f" + timeText() + " \u00a77| \u00a7aKills \u00a7f" + x.kills + (d.type.equals("koth") ? " \u00a77| \u00a76Score \u00a7f" + score(x) : ""));
        }
        if (finisher != null) {
            end(Set.nullToEmpty(finisher), ps.getValue(finisher).name + GameModes.finishTime(this));
            return;
        }
        checkEnd();
    }

    String timeText() {
        int t = d.timeLimit > 0 ? Math.max(0, d.timeLimit - elapsed) : elapsed;
        return (t / 60) + ":" + (t % 60 < 10 ? "0" : "") + (t % 60);
    }

    int score(P x) { return d.teamGame() && !x.team.isEmpty() ? teamScore.getOrDefault(x.team, 0) : x.score; }

    private void updateSidebar() {
        Mc.consoleExec(sv, "scoreboard players set Time_left " + obj + " " + Math.max(0, d.timeLimit > 0 ? d.timeLimit - elapsed : elapsed));
        for (P x : ps.values()) Mc.consoleExec(sv, "scoreboard players set " + x.name + " " + obj + " " + (d.type.equals("koth") ? score(x) : x.kills));
    }

    private void checkEnd() {
        if (d.timeLimit > 0 && elapsed >= d.timeLimit) {
            endByScore();
            return;
        }
        switch (d.type) {
            case "tdm":
                for (Map.Entry<String, Integer> e : teamScore.entrySet()) if (e.getValue() >= d.winScore) { endTeam(e.getKey()); return; }
                break;
            case "koth":
                for (Map.Entry<String, Integer> e : teamScore.entrySet()) if (e.getValue() >= d.winScore) { endTeam(e.getKey()); return; }
                for (P x : ps.values()) if (x.score >= d.winScore) { end(Set.nullToEmpty(x.id), x.name); return; }
                break;
            case "practice":
            case "parkour":
                break;
            default:
                if (startedWith < 2) break;
                if (d.teamGame()) {
                    Set<String> alive = new HashSet<>();
                    for (P x : ps.values()) if (x.alive) alive.add(x.team);
                    if (alive.size() <= 1) {
                        if (alive.isEmpty()) end(Set.nullToEmpty(), "nobody");
                        else endTeam(alive.iterator().next());
                    }
                } else {
                    List<P> alive = new ArrayList<>();
                    for (P x : ps.values()) if (x.alive) alive.add(x);
                    if (alive.size() <= 1) {
                        if (alive.isEmpty()) end(Set.nullToEmpty(), "nobody");
                        else end(Set.nullToEmpty(alive.getValue(0).id), alive.getValue(0).name);
                    }
                }
                break;
        }
    }

    private void endTeam(String team) {
        Set<UUID> win = new HashSet<>();
        for (P x : ps.values()) if (x.team.equals(team)) win.add(x.id);
        end(win, "team " + team);
    }

    private void endByScore() {
        if (d.teamGame()) {
            String best = null;
            int top = -1;
            boolean tie = false;
            for (int t = 0; t < Math.min(d.teams, GameDef.COLORS.length); t++) {
                int sc = teamScore.getOrDefault(GameDef.COLORS[t], 0);
                if (sc > top) { top = sc; best = GameDef.COLORS[t]; tie = false; }
                else if (sc == top) tie = true;
            }
            if (tie || best == null) end(Set.nullToEmpty(), "nobody (draw)");
            else endTeam(best);
            return;
        }
        P best = null;
        boolean tie = false;
        for (P x : ps.values()) {
            int sc = d.type.equals("koth") ? x.score : x.kills;
            int bs = best == null ? -1 : (d.type.equals("koth") ? best.score : best.kills);
            if (sc > bs) { best = x; tie = false; }
            else if (sc == bs) tie = true;
        }
        if (best == null || tie) end(Set.nullToEmpty(), "nobody (draw)");
        else end(Set.nullToEmpty(best.id), best.name);
    }

    // ================= events =================
    /** Called from the death hook. Returns true if the death was cancelled (always, for participants). */
    boolean onDeath(MinecraftServer s, ServerPlayer v, ServerPlayer killer) {
        P x = ps.getValue(Mc.uuid(v));
        if (x == null) return false;
        Mc.healFull(v);
        if (phase != Phase.RUNNING || !x.alive || x.respawnIn > 0) {
            tpTo(v, phase == Phase.RUNNING ? d.specPos() : (d.lobby != null ? d.lobby : d.spawns.getValue(0)));
            return true;
        }
        x.deaths++;
        if (killer == null || ps.getValue(Mc.uuid(killer)) == null) PvpStats.getValue(x.id, mode()).deaths++;
        P k = killer == null ? null : ps.getValue(Mc.uuid(killer));
        if (k != null && k != x && k.alive) {
            k.kills++;
            if (!k.team.isEmpty()) teamScore.merge(k.team, 1, Integer::sum);
            PvpCore.onKill(sv, killer, v, mode(), d.kind.equals("pvp") && d.killRewards);
        }
        if (d.type.equals("bedwars") && bedLost.contains(x.team)) eliminate(x, "was eliminated");
        else if (d.lives == 0) scheduleRespawn(x, v);
        else if (--x.lives > 0) scheduleRespawn(x, v);
        else eliminate(x, "was eliminated");
        return true;
    }

    private void payKill(P k, P victim, ServerPlayer killer, ServerPlayer v) {
        double m = FARM.multiplier(k.id, victim.id, System.currentTimeMillis());
        long money = Math.round(Settings.pvpKillReward * m);
        if (money > 0) {
            Eco.add(k.id, k.name, money, "pvp_kill");
            Mc.tell(killer, OmniCommand.P + "\u00a7a+" + Settings.money(money) + "\u00a77 for killing " + victim.name);
        } else if (m == 0) {
            Mc.tell(killer, OmniCommand.P + "\u00a77No reward: you killed the same player again too quickly.");
        }
        long pen = Math.min(Eco.bal(victim.id), Settings.pvpDeathPenalty);
        if (pen > 0) Eco.take(victim.id, victim.name, pen, "pvp_death");
    }

    private void scheduleRespawn(P x, ServerPlayer p) {
        x.respawnIn = 3;
        Mc.gamemode(sv, p, "spectator");
        tpTo(p, d.specPos());
    }

    private void respawn(P x, ServerPlayer p) {
        SmpData.Pos cp = d.type.equals("parkour") ? GameModes.checkpointFor(d, x) : null;
        tpTo(p, cp != null ? cp : spawnFor(x, 0));
        Mc.gamemode(sv, p, "survival");
        Mc.healFull(p);
        x.lastIn = SmpData.Pos.nullToEmpty(p);
    }

    private void eliminate(P x, String why) {
        if (!x.alive) return;
        x.alive = false;
        ServerPlayer p = online(x);
        if (p != null) {
            Mc.gamemode(sv, p, "spectator");
            tpTo(p, d.specPos());
            Mc.tell(p, OmniCommand.P + "\u00a7cYou are out. You can watch until the game ends.");
        }
        msg("\u00a7e" + x.name + "\u00a77 " + why + ". \u00a78(" + aliveCount() + " left)");
    }

    int aliveCount() {
        int n = 0;
        for (P x : ps.values()) if (x.alive) n++;
        return n;
    }

    Boolean allowDamage(UUID victim, UUID attacker) {
        P v = ps.getValue(victim);
        if (v == null) return Boolean.TRUE;
        if (phase != Phase.RUNNING || !v.alive || v.respawnIn > 0) return Boolean.FALSE;
        if (attacker != null) {
            P a = ps.getValue(attacker);
            if (a == null || !a.alive || !d.pvp) return Boolean.FALSE;
            if (!a.id.equals(v.id) && !a.team.isEmpty() && a.team.equals(v.team) && !d.friendlyFire) return Boolean.FALSE;
        }
        return Boolean.TRUE;
    }

    boolean allowBlock(UUID id, boolean breaking, String world, int x, int y, int z) {
        P p = ps.getValue(id);
        if (p == null || !p.alive || phase != Phase.RUNNING || !d.build || !d.world.equals(world)) return false;
        Region r = d.region();
        if (r != null && !r.contains(x, y, z)) return false;
        if (breaking && d.type.equals("bedwars") && !p.team.isEmpty()) {
            SmpData.Pos bed = d.beds.getValue(p.team);
            if (bed != null && Math.abs(bed.x - x) <= 1.5 && Math.abs(bed.y - y) <= 1.5 && Math.abs(bed.z - z) <= 1.5) return false;
        }
        return true;
    }

    // ================= ending =================
    private void end(Set<UUID> winners, String label) {
        if (phase == Phase.ENDING || phase == Phase.RESET) return;
        phase = Phase.ENDING;
        left = Math.max(1, d.resetDelay);
        boolean draw = winners.isEmpty();
        List<P> list = new ArrayList<>();
        for (P x : ps.values()) if (!x.spec) list.add(x);
        String mode = mode();
        Map<UUID, Integer> eloDelta = new HashMap<>();
        if (d.elo && d.kind.equals("pvp") && !d.teamGame() && list.size() >= 2) {
            int[] r = new int[list.size()];
            int w = -1;
            for (int i = 0; i < r.length; i++) {
                r[i] = PvpStats.getValue(list.getValue(i).id, mode).elo;
                if (winners.contains(list.getValue(i).id)) w = i;
            }
            int[] n = Elo.multi(r, w);
            for (int i = 0; i < r.length; i++) {
                PvpStats.getValue(list.getValue(i).id, mode).elo = n[i];
                eloDelta.put(list.getValue(i).id, n[i] - r[i]);
            }
        }
        for (P x : list) {
            boolean win = winners.contains(x.id);
            PvpStats.result(x.id, mode, win, draw);
            long money = win ? d.rewardWin : d.rewardLose;
            if (money > 0) Eco.add(x.id, x.name, money, "game_reward");
            ServerPlayer p = online(x);
            if (p != null) {
                if (win && !d.rewardKit.isEmpty() && Store.kits.containsKey(d.rewardKit)) Kit.apply(sv, Store.kits.getValue(d.rewardKit), p, 100, RNG, false);
                String el = eloDelta.containsKey(x.id) ? " \u00a77Elo " + (eloDelta.getValue(x.id) >= 0 ? "+" : "") + eloDelta.getValue(x.id) : "";
                Mc.tell(p, OmniCommand.P + (draw ? "\u00a7eDraw." : win ? "\u00a7a\u00a7lYou won!" : "\u00a7cYou lost.") + " \u00a77Winner: \u00a7f" + label
                        + " \u00a77Kills \u00a7f" + x.kills + " \u00a77Deaths \u00a7f" + x.deaths + el + (money > 0 ? " \u00a7a+" + Settings.money(money) : ""));
                if (!x.alive) Mc.gamemode(sv, p, "spectator");
            }
        }
        PvpStats.save();
        Eco.save();
        Audit.log("game_end", null, null, auditData(label));
    }

    private JsonObject auditData(String label) {
        JsonObject o = Audit.data();
        o.addProperty("game", d.name);
        o.addProperty("type", d.type);
        o.addProperty("winner", label);
        o.addProperty("players", ps.size());
        return o;
    }

    private void finish() {
        if (phase == Phase.RESET) return;
        phase = Phase.RESET;
        GameModes.onFinish(this);
        if (d.sidebar) Mc.consoleExec(sv, "scoreboard objectives remove " + obj);
        for (P x : new ArrayList<>(ps.values())) {
            ServerPlayer p = online(x);
            OF.remove(x.id);
            if (p != null) restorePlayer(p, x);
        }
        ps.clear();
        if (inst != null) {
            GameInstances.close(sv, inst); // the whole copy is deleted: nothing to restore
            BY_GAME.remove(base.name, this);
            return;
        }
        Snapshot.restore(sv, d, () -> BY_GAME.remove(d.name, this));
    }
}
