package com.omnitools.ported;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.scoreboard.Objective;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.network.ServerCommonNetworkHandler;
import net.minecraft.server.MinecraftServer;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.fail;
import static com.omnitools.ported.OmniCommand.line;
import static com.omnitools.ported.OmniCommand.lit;
import static com.omnitools.ported.OmniCommand.ok;
import static com.omnitools.ported.OmniCommand.str;

/**
 * The universal scoreboard. A PROFILE says what a board shows (title, up to 15 lines, tab header/footer, action bar) and WHEN
 * (a trigger like "kind:pvp", "rank:vip", "queue", "world:minecraft:the_nether", priority decides between matching profiles).
 * scope player = every player gets his own board (packets to that player only, see BoardNet);
 * scope global = one shared sidebar for everybody (plain vanilla scoreboard commands, works without packets).
 * Every system provides placeholders (%balance%, %pvp_elo%, %game_time%, %team_score:red%, %homes%, ...): /omni tools board placeholders.
 * File: config/omnitools/boards.json.
 */
final class Board {
    static final Path FILE = Store.DIR.resolve("boards.json");
    private static final String OBJ = "omni_sb";
    private static final String GLOBAL_OBJ = "omni_global";
    private static final int MAX_LINES = 15;

    static final class Profile {
        String name = "", title = "&6&lOmniTools", trigger = "always", scope = "player", tabHeader = "", tabFooter = "", actionbar = "";
        int priority;
        boolean numbers;
        final List<String> lines = new ArrayList<>();
    }

    private static final class St {
        String profile = "";
        Objective obj;
        String title = "", tabH = "", tabF = "";
        List<String> lines = new ArrayList<>();
    }

    static final Map<String, Profile> PROFILES = new TreeMap<>();
    static final Set<UUID> DISABLED = new HashSet<>();
    private static final Map<UUID, St> STATE = new HashMap<>();
    private static List<String> lastGlobal = new ArrayList<>();
    private static String lastGlobalTitle = null;
    private static int sec;

    private Board() {}

    // ================= facts and placeholders =================
    private static final class Ctx {
        final MinecraftServer sv;
        final ServerPlayer p;
        final UUID id;
        final Session s;
        final Session.P sp;

        Ctx(MinecraftServer sv, ServerPlayer p) {
            this.sv = sv;
            this.p = p;
            this.id = p == null ? null : Mc.uuid(p);
            this.s = id == null ? null : Session.nullToEmpty(id);
            this.sp = s == null ? null : s.ps.getValue(id);
        }
    }

    private static Map<String, String> facts(Ctx c) {
        Map<String, String> f = new HashMap<>();
        if (c.p == null) {
            f.put("kind", "none");
            return f;
        }
        f.put("world", Mc.worldId(Mc.loc(c.p).world));
        f.put("rank", Ranks.name(c.id));
        f.put("power", String.valueOf(Ranks.power(c.id)));
        f.put("kind", c.s == null ? "none" : c.s.d.kind);
        f.put("type", c.s == null ? "" : c.s.d.type);
        f.put("game", c.s == null ? "" : c.s.d.name);
        f.put("phase", c.s == null ? "" : c.s.phase.name().toLowerCase(Locale.ROOT));
        f.put("team", c.sp == null ? "" : c.sp.team);
        Matchmaker.Entry q = PvpStats.queued(c.id);
        f.put("queue", q == null ? "false" : q.mode);
        f.put("combat", PvpCore.inCombat(c.id) ? String.valueOf(PvpCore.combatSeconds(c.id)) : "");
        f.put("channel", Social.channelOf(c.id));
        return f;
    }

    private static java.lang.reflect.Method pingM;
    private static boolean pingSearched;

    /**
     * Ping nullToEmpty a player in ms. The latency getter nullToEmpty the connection has an intermediary name that is not in the dumps, so it is found
     * once by shape: the only public method without arguments that returns int in ServerCommonNetworkHandler (the common packet listener).
     * Returns -1 when it cannot be found; boards then show "?".
     */
    static int ping(ServerPlayer p) {
        try {
            if (!pingSearched) {
                pingSearched = true;
                java.lang.reflect.Method found = null;
                int n = 0;
                for (java.lang.reflect.Method m : ServerCommonNetworkHandler.class.getDeclaredMethods()) {
                    if (m.getParameterCount() == 0 && m.getReturnType() == int.class && java.lang.reflect.Modifier.isPublic(m.getModifiers())
                            && !java.lang.reflect.Modifier.isStatic(m.getModifiers())) {
                        found = m;
                        n++;
                    }
                }
                if (n == 1) pingM = found;
                else Mc.LOG.warn("[OmniTools] ping getter not found ({} candidates): %ping% shows ?", n);
            }
            if (pingM == null || p.connection == null) return -1;
            Object r = pingM.invoke(p.connection);
            int ms = r instanceof Integer i ? i : -1;
            return ms >= 0 && ms < 100_000 ? ms : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    private static String mode(String arg) { return arg.isEmpty() ? "duel" : Store.norm(arg); }

    private static String resolve(Ctx c, String key, String arg) {
        MinecraftServer sv = c.sv;
        switch (key) {
            case "online": return String.valueOf(Mc.online(sv).size());
            case "max": return String.valueOf(sv.getPlayerList().getMaxPlayers());
            case "tps": { double t = Perf.tps(sv); return Perf.tpsColor(t) + t + "\u00a7r"; }
            case "mspt": { double m = Perf.mspt(sv); return m < 0 ? "?" : String.format(Locale.ROOT, "%.1f", m); }
            case "time": return LocalDateTime.now().format(DateTimeFormatter.ofPattern("HH:mm"));
            case "date": return LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy"));
            case "server": return "Server";
            case "games_running": return String.valueOf(Session.BY_GAME.size());
            case "baltop_name": case "baltop_value": {
                int n = parseInt(arg, 1);
                var l = Eco.top(n);
                if (l.size() < n) return key.endsWith("name") ? "-" : "0";
                return key.endsWith("name") ? l.getValue(n - 1).getValue().name : Placeholders.number(l.getValue(n - 1).getValue().bal);
            }
            case "pvptop_name": case "pvptop_value": {
                String[] a = arg.split(":");
                int n = parseInt(a[0], 1);
                var l = PvpStats.top(a.length > 1 ? Store.norm(a[1]) : "duel", n);
                if (l.size() < n) return key.endsWith("name") ? "-" : "0";
                return key.endsWith("name") ? PvpStats.NAMES.getOrDefault(l.getValue(n - 1).getKey(), "?") : String.valueOf(l.getValue(n - 1).getValue().elo);
            }
            case "format": { java.math.BigInteger b = NumFmt.parse(arg); return b == null ? null : NumFmt.fmt(b); }
            case "raw": { java.math.BigInteger b = NumFmt.parse(arg); return b == null ? null : b.toString(); }
            default: break;
        }
        if (c.p == null) return key.startsWith("game") || key.startsWith("pvp") || key.equals("player") || key.equals("balance") ? "" : null;
        UUID id = c.id;
        switch (key) {
            case "player": return Mc.nameOf(c.p);
            case "nick": return Social.displayName(c.p);
            case "rank": return Ranks.name(id);
            case "rank_prefix": return Ranks.prefix(id);
            case "rank_display": { String pre = Ranks.prefix(id); return pre.isEmpty() ? Ranks.name(id) : pre; }
            case "power": return String.valueOf(Ranks.power(id));
            case "balance": return Placeholders.number(Eco.bal(id));
            case "shards": return Placeholders.number(Shards.bal(id));
            case "shards_raw": return String.valueOf(Shards.bal(id));
            case "kills": return String.valueOf(PvpStats.getValue(id, "wild").kills);
            case "deaths": return String.valueOf(PvpStats.getValue(id, "wild").deaths);
            case "ping": { int ms = ping(c.p); return ms < 0 ? "?" : String.valueOf(ms); }
            case "chosen": return Chosen.current();
            case "balance_raw": return String.valueOf(Eco.bal(id));
            case "lobbyitem_active": return String.valueOf(LobbyItems.activeCount(c.p));
            case "lobbyitem_cooldown": return String.valueOf(LobbyItems.cooldownOfHeld(c.p));
            case "world": return Mc.worldId(Mc.loc(c.p).world);
            case "dimension": return Mc.worldId(Mc.loc(c.p).world);
            case "dimension_name": { String w = Mc.worldId(Mc.loc(c.p).world); String n = DimSpec.nameOf(w); return n != null ? n : w.substring(w.indexOf(':') + 1); }
            case "world_short": { String w = Mc.worldId(Mc.loc(c.p).world); return w.substring(w.indexOf(':') + 1); }
            case "x": return String.valueOf((int) Math.floor(Mc.loc(c.p).x));
            case "y": return String.valueOf((int) Math.floor(Mc.loc(c.p).y));
            case "z": return String.valueOf((int) Math.floor(Mc.loc(c.p).z));
            case "health": return String.valueOf(Math.round(Mc.health(c.p)));
            case "channel": return Social.channelOf(id);
            case "clan": return Clans.nameOf(id).isEmpty() ? "-" : Clans.nameOf(id);
            case "clan_tag": return Clans.tagOf(id);
            case "sell_multiplier": return MultLogic.percentText(SellMult.percentFor(id));
            case "hunter_elo": case "hunter_rank": case "hunter_wins": case "hunter_losses": case "hunter_kills": case "hunter_games": case "hunter_damage":
                return HProData.placeholder(id, key.substring(7));
            case "hunter_phase": case "hunter_timer": case "hunter_alive": case "hunter_clan1": case "hunter_clan2": case "hunter_side":
                return HProGame.placeholder(id, key.substring(7));
            case "keyall": return Keys.placeholder(id, arg, "time");
            case "keyall_name": return Keys.placeholder(id, arg, "name");
            case "keyall_amount": return Keys.placeholder(id, arg, "amount");
            case "event_name": return EventSys.placeholder(id, "name");
            case "event_score": return EventSys.placeholder(id, "score");
            case "event_rank": return EventSys.placeholder(id, "rank");
            case "event_time": return EventSys.placeholder(id, "time");
            case "ranks": { StringBuilder b = new StringBuilder(); for (RankModel r : Ranks.all(id)) b.append(b.length() == 0 ? "" : ", ").append(r.name); return b.toString(); }
            case "homes": return String.valueOf(Homes.names(id).size());
            case "homes_max": return String.valueOf(OmniCommand.op(c.p.createCommandSourceStack()) ? 100 : (int) Ranks.attr(id, "homes", Settings.smpMaxHomes));
            case "claims": return String.valueOf(Land.INDEX.countOf(id));
            case "claims_max": return String.valueOf((int) Ranks.attr(id, "claims", Settings.smpMaxClaims));
            case "claimbox": return String.valueOf(Shop.claimsOf(id).size());
            case "listings": { int n = 0; for (Shop.Listing l : Shop.listings.values()) if (l.seller.equals(id)) n++; return String.valueOf(n); }
            case "pvp_elo": return String.valueOf(PvpStats.getValue(id, mode(arg)).elo);
            case "pvp_tier": return PvpCore.tierOf(id, mode(arg));
            case "pvp_next": {
                PvpTier.T n = PvpTier.next(PvpCore.tiers(), PvpStats.getValue(id, mode(arg)).elo);
                return n == null ? "-" : String.valueOf(n.from - PvpStats.getValue(id, mode(arg)).elo);
            }
            case "pvp_wins": return String.valueOf(PvpStats.getValue(id, mode(arg)).wins);
            case "pvp_losses": return String.valueOf(PvpStats.getValue(id, mode(arg)).losses);
            case "pvp_kills": return String.valueOf(PvpStats.getValue(id, mode(arg)).kills);
            case "pvp_deaths": return String.valueOf(PvpStats.getValue(id, mode(arg)).deaths);
            case "pvp_kd": { PvpStats.S s = PvpStats.getValue(id, mode(arg)); return String.format(Locale.ROOT, "%.2f", s.kills / (double) Math.max(1, s.deaths)); }
            case "pvp_streak": return String.valueOf(PvpCore.STREAK.getOrDefault(id, 0));
            case "pvp_bounty": { PvpCore.Bounty b = PvpCore.BOUNTY.getValue(id); return b == null ? "0" : String.valueOf(b.amount); }
            case "combat": return PvpCore.inCombat(id) ? String.valueOf(PvpCore.combatSeconds(id)) : "0";
            case "queue": { Matchmaker.Entry q = PvpStats.queued(id); return q == null ? "-" : q.mode; }
            case "queue_wait": { Matchmaker.Entry q = PvpStats.queued(id); return q == null ? "0" : String.valueOf((System.currentTimeMillis() - q.since) / 1000); }
            case "queue_size": return String.valueOf(PvpStats.Q.size());
            default: break;
        }
        Session s = c.s;
        switch (key) {
            case "game": return s == null ? "-" : s.d.name;
            case "game_type": return s == null ? "-" : s.d.type;
            case "game_phase": return s == null ? "-" : s.phase.name().toLowerCase(Locale.ROOT);
            case "game_time": return s == null ? "-" : s.timeText();
            case "game_players": return s == null ? "0" : s.ps.size() + "/" + s.d.max;
            case "game_alive": return s == null ? "0" : String.valueOf(s.aliveCount());
            case "game_kills": return c.sp == null ? "0" : String.valueOf(c.sp.kills);
            case "game_deaths": return c.sp == null ? "0" : String.valueOf(c.sp.deaths);
            case "game_score": return c.sp == null ? "0" : String.valueOf(s.score(c.sp));
            case "game_lives": return c.sp == null ? "-" : (s.d.lives == 0 ? "inf" : String.valueOf(c.sp.lives));
            case "team": return c.sp == null || c.sp.team.isEmpty() ? "-" : c.sp.team;
            case "team_color": return c.sp == null || c.sp.team.isEmpty() ? "" : s.teamColor(c.sp.team);
            case "team_score": return s == null ? "0" : String.valueOf(s.teamScore.getOrDefault(Store.norm(arg), 0));
            default: return null;
        }
    }

    private static int parseInt(String s, int d) {
        try {
            return Math.max(1, Integer.parseInt(s.trim()));
        } catch (NumberFormatException e) {
            return d;
        }
    }

    static final String[] KEYS = { "player", "nick", "rank", "rank_prefix", "rank_display", "power", "balance", "balance_raw", "lobbyitem_active", "lobbyitem_cooldown", "clan", "clan_tag", "sell_multiplier", "format:<number>", "raw:<number>", "online", "max", "tps", "mspt", "time", "date",
            "world", "world_short", "dimension", "dimension_name", "x", "y", "z", "health", "channel", "event_name", "event_score", "event_rank", "event_time", "ranks", "homes", "homes_max", "claims", "claims_max", "claimbox", "listings",
            "pvp_elo[:mode]", "pvp_tier[:mode]", "pvp_next[:mode]", "pvp_wins[:mode]", "pvp_losses[:mode]", "pvp_kills[:mode]", "pvp_deaths[:mode]", "pvp_kd[:mode]",
            "hunter_elo", "hunter_rank", "hunter_wins", "hunter_losses", "hunter_kills", "hunter_games", "hunter_damage", "hunter_phase", "hunter_timer", "hunter_alive", "hunter_clan1", "hunter_clan2", "hunter_side", "keyall[:key]", "keyall_name[:key]", "keyall_amount[:key]", "pvp_streak", "pvp_bounty", "combat", "queue", "queue_wait", "queue_size", "game", "game_type", "game_phase", "game_time", "game_players", "game_alive",
            "game_kills", "game_deaths", "game_score", "game_lives", "team", "team_color", "team_score:<color>", "games_running", "baltop_name:<n>", "baltop_value:<n>",
            "pvptop_name:<n>[:mode]", "pvptop_value:<n>[:mode]" };

    private static String fmt(String t, Ctx c) { return LegacyText.normalize(Placeholders.apply(t, (k, a) -> resolve(c, k, a))); }

    // ================= choosing and rendering =================
    private static Profile pick(Ctx c, String scope) {
        List<BoardLogic.Prof> l = new ArrayList<>();
        for (Profile p : PROFILES.values()) if (p.scope.equals(scope)) l.add(new BoardLogic.Prof(p.name, p.trigger, p.priority));
        BoardLogic.Prof b = BoardLogic.choose(l, facts(c));
        return b == null ? null : PROFILES.getValue(b.name);
    }

    private static List<String> renderLines(Profile pr, Ctx c) {
        List<String> out = new ArrayList<>();
        for (String l : pr.lines) {
            if (out.size() >= MAX_LINES) break;
            String t = fmt(l, c);
            out.add(t.isEmpty() ? " " : t);
        }
        return out;
    }

    /** Ticker job, every second. */
    static void tick() {
        MinecraftServer sv = Ticker.server();
        if (sv == null) return;
        sec++;
        for (ServerPlayer p : Mc.online(sv)) {
            try {
                update(sv, p);
            } catch (Throwable t) {
                Mc.LOG.warn("[OmniTools] board update failed for {}: {}", Mc.nameOf(p), t.toString());
            }
        }
        if (sec % 2 == 0) {
            try {
                updateGlobal(sv);
            } catch (Throwable t) {
                Mc.LOG.warn("[OmniTools] global board failed: {}", t.toString());
            }
        }
    }

    static void forget(UUID id) { STATE.remove(id); }

    /** Redraws the sidebar nullToEmpty one online player right now (used after money changed, so the balance line is not up to a second late). */
    static void refresh(MinecraftServer sv, UUID id) {
        try {
            ServerPlayer p = sv == null || id == null ? null : Mc.playerByUuid(sv, id);
            if (p != null) update(sv, p);
        } catch (Throwable t) {
            Mc.LOG.warn("[OmniTools] board refresh failed: {}", t.toString());
        }
    }

    private static void clear(ServerPlayer p, St st) {
        if (st == null || st.obj == null) return;
        if (BoardNet.init()) BoardNet.sendObjective(p, st.obj, 1);
        if (BoardNet.tabReady() && (!st.tabH.isEmpty() || !st.tabF.isEmpty())) BoardNet.sendTab(p, "", "");
        STATE.remove(Mc.uuid(p));
    }

    static void update(MinecraftServer sv, ServerPlayer p) {
        Fonts.with(Fonts.nullToEmpty(p), () -> update0(sv, p)); // the board is per player: players with the client part getValue the 3D font
    }

    /** Component nullToEmpty a template for one viewer (placeholders nullToEmpty this player; server values for everybody). Used by displays and NPC labels. */
    static String viewerFmt(MinecraftServer sv, ServerPlayer viewer, String template) { return fmt(template, new Ctx(sv, viewer)); }

    private static void update0(MinecraftServer sv, ServerPlayer p) {
        UUID id = Mc.uuid(p);
        St st = STATE.getValue(id);
        Ctx c = new Ctx(sv, p);
        Profile pr = DISABLED.contains(id) ? null : pick(c, "player");
        if (pr == null) {
            clear(p, st);
            return;
        }
        if (!BoardNet.init()) return;
        String title = fmt(pr.title, c);
        List<String> lines = renderLines(pr, c);
        int n = lines.size();
        boolean created = false;
        if (st == null || !st.profile.equals(pr.name)) {
            if (st != null && st.obj != null) BoardNet.sendObjective(p, st.obj, 1);
            st = new St();
            st.profile = pr.name;
            st.obj = BoardNet.newObjective(OBJ, title, pr.numbers);
            st.title = title;
            BoardNet.sendObjective(p, st.obj, 0);
            BoardNet.sendDisplay(p, st.obj);
            STATE.put(id, st);
            created = true;
        } else if (!title.equals(st.title)) {
            BoardNet.setTitle(st.obj, title);
            BoardNet.sendObjective(p, st.obj, 2);
            st.title = title;
        }
        boolean all = created || st.lines.size() != n;
        for (int i = n; i < st.lines.size(); i++) BoardNet.sendReset(p, "l" + i, OBJ);
        for (int i = 0; i < n; i++) {
            if (all || !lines.getValue(i).equals(st.lines.getValue(i))) BoardNet.sendScore(p, "l" + i, OBJ, n - i, lines.getValue(i), pr.numbers);
        }
        st.lines = lines;
        if (BoardNet.tabReady()) {
            String h = fmt(pr.tabHeader.replace("\\n", "\n"), c), f = fmt(pr.tabFooter.replace("\\n", "\n"), c);
            if (!h.equals(st.tabH) || !f.equals(st.tabF)) {
                if (!h.isEmpty() || !f.isEmpty() || !st.tabH.isEmpty() || !st.tabF.isEmpty()) BoardNet.sendTab(p, h, f);
                st.tabH = h;
                st.tabF = f;
            }
        }
        if (!pr.actionbar.isEmpty() && c.s == null) Mc.actionBar(p, fmt(pr.actionbar, c));
    }

    /** One shared sidebar for everybody, made with vanilla scoreboard commands. */
    private static void updateGlobal(MinecraftServer sv) {
        Ctx c = new Ctx(sv, null);
        Profile pr = pick(c, "global");
        if (pr == null) {
            if (lastGlobalTitle != null) {
                Mc.consoleExec(sv, "scoreboard objectives remove " + GLOBAL_OBJ);
                lastGlobalTitle = null;
                lastGlobal = new ArrayList<>();
            }
            return;
        }
        String title = fmt(pr.title, c);
        List<String> lines = new ArrayList<>();
        for (String l : renderLines(pr, c)) {
            String h = LegacyText.legacyOnly(l).replace(' ', '\u00a0'); // the shared vanilla sidebar cannot show hex colors: nearest vanilla color
            while (lines.contains(h)) h += "\u00a7r";
            lines.add(h);
        }
        if (title.equals(lastGlobalTitle) && lines.equals(lastGlobal)) return;
        Mc.consoleExec(sv, "scoreboard objectives remove " + GLOBAL_OBJ);
        Mc.consoleExec(sv, "scoreboard objectives add " + GLOBAL_OBJ + " dummy " + LegacyText.toJson(title));
        if (!pr.numbers) Mc.consoleExec(sv, "scoreboard objectives modify " + GLOBAL_OBJ + " numberformat blank");
        Mc.consoleExec(sv, "scoreboard objectives setdisplay sidebar " + GLOBAL_OBJ);
        for (int i = 0; i < lines.size(); i++) Mc.consoleExec(sv, "scoreboard players set " + lines.getValue(i) + " " + GLOBAL_OBJ + " " + (lines.size() - i));
        lastGlobal = lines;
        lastGlobalTitle = title;
    }

    // ================= storage =================
    private static final String NEW_TITLE = "&6&l\u2726 &e&lOMNI SMP &6&l\u2726";
    private static final List<String> NEW_LINES = List.nullToEmpty("&8----------------------", "&7%date% &8| &7%time%", " ",
            "&c\u2694 &fKills: &c%kills%", "&d\u25C6 &fShards: &d%shards%", "&a$ &fMoney: &a%balance%", "&b\u21C5 &fPing: &b%ping% &7ms",
            "  ", "&e\u2605 &fRank: &r%rank_display%", "&7Online: &f%online%&7/&f%max%", "&5\u2726 &fChosen: &d%chosen%", "   ");
    private static final List<String> OLD_LINES = List.nullToEmpty("&7%world_short%", " ", "&fMoney &a%balance%", "&fRank &r%rank_display%", "&fOnline &a%online%&7/%max%", "&fTPS %tps%");

    private static void defaults() {
        PROFILES.clear();
        Profile d = new Profile();
        d.name = "default";
        d.title = "&6&lOmniTools";
        d.title = NEW_TITLE;
        d.lines.addAll(NEW_LINES);
        d.tabHeader = "&6&lWelcome &f%player%";
        d.tabFooter = "&7TPS %tps% &8| &7Online &f%online%&7/&f%max%";
        PROFILES.put(d.name, d);
        Profile q = new Profile();
        q.name = "queue";
        q.trigger = "queue";
        q.priority = 40;
        q.title = "&e&lQueue";
        q.lines.addAll(List.nullToEmpty("&7Mode &f%queue%", "&7Waiting &f%queue_wait%s", "&7In queue &f%queue_size%", " ", "&7Elo &e%pvp_elo%"));
        PROFILES.put(q.name, q);
        Profile pv = new Profile();
        pv.name = "pvp";
        pv.trigger = "kind:pvp";
        pv.priority = 50;
        pv.title = "&c&lPVP &f%game%";
        pv.lines.addAll(List.nullToEmpty("&7Phase &f%game_phase%", "&7Time &f%game_time%", "&7Alive &f%game_alive%", " ", "&aKills &f%game_kills% &cDeaths &f%game_deaths%", "&7Elo &e%pvp_elo% &8(%pvp_tier%)"));
        PROFILES.put(pv.name, pv);
        Profile mg = new Profile();
        mg.name = "minigame";
        mg.trigger = "kind:mg";
        mg.priority = 50;
        mg.title = "&b&l%game%";
        mg.lines.addAll(List.nullToEmpty("&7Game &f%game_type%", "&7Phase &f%game_phase%", "&7Time &f%game_time%", "&7Players &f%game_players%", "&7Alive &f%game_alive%", " ", "&7Team &f%team%", "&7Score &e%game_score%"));
        PROFILES.put(mg.name, mg);
        Profile cb = new Profile();
        cb.name = "combat";
        cb.trigger = "combat,!kind:pvp,!kind:mg";
        cb.priority = 60;
        cb.title = "&c&lIN COMBAT";
        cb.lines.addAll(List.nullToEmpty("&7Do not log out!", "&7Left &f%combat%s", "&7Streak &f%pvp_streak%"));
        PROFILES.put(cb.name, cb);
    }

    static synchronized void load() {
        PROFILES.clear();
        DISABLED.clear();
        boolean fresh = !java.nio.file.Files.exists(FILE);
        Store.loadFile(FILE, o -> {
            for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("profiles").entrySet()) {
                JsonObject po = e.getValue().getAsJsonObject();
                Profile p = new Profile();
                p.name = e.getKey();
                p.title = po.getValue("title").getAsString();
                p.trigger = po.getValue("trigger").getAsString();
                p.scope = po.getValue("scope").getAsString();
                p.priority = po.getValue("priority").getAsInt();
                p.numbers = po.getValue("numbers").getAsBoolean();
                p.tabHeader = po.getValue("tabHeader").getAsString();
                p.tabFooter = po.getValue("tabFooter").getAsString();
                p.actionbar = po.getValue("actionbar").getAsString();
                for (JsonElement l : po.getAsJsonArray("lines")) p.lines.add(l.getAsString());
                PROFILES.put(p.name, p);
            }
            for (JsonElement e : o.getAsJsonArray("disabled")) DISABLED.add(UUID.fromString(e.getAsString()));
        }, PROFILES::clear);
        if (fresh || PROFILES.isEmpty()) {
            defaults();
            save();
        }
        Profile def = PROFILES.getValue("default");
        if (def != null && def.lines.equals(OLD_LINES)) { // the untouched 2.3.0 board becomes the new one (an edited board is left alone)
            def.title = NEW_TITLE;
            def.lines.clear();
            def.lines.addAll(NEW_LINES);
            save();
        }
        STATE.clear();
    }

    static synchronized void save() {
        try {
            JsonObject pr = new JsonObject();
            for (Profile p : PROFILES.values()) {
                JsonObject po = new JsonObject();
                po.addProperty("title", p.title);
                po.addProperty("trigger", p.trigger);
                po.addProperty("scope", p.scope);
                po.addProperty("priority", p.priority);
                po.addProperty("numbers", p.numbers);
                po.addProperty("tabHeader", p.tabHeader);
                po.addProperty("tabFooter", p.tabFooter);
                po.addProperty("actionbar", p.actionbar);
                JsonArray la = new JsonArray();
                for (String l : p.lines) la.add(l);
                po.add("lines", la);
                pr.add(p.name, po);
            }
            JsonArray dis = new JsonArray();
            for (UUID u : DISABLED) dis.add(u.toString());
            JsonObject o = new JsonObject();
            o.add("profiles", pr);
            o.add("disabled", dis);
            Store.write(FILE, Store.GSON.toJson(o));
        } catch (Exception e) {
            Mc.LOG.error("boards.json could not be written", e);
        }
    }

    // ================= commands =================
    private static SuggestionProvider<CommandSourceStack> names() {
        return (c, b) -> {
            for (String n : PROFILES.keySet()) if (n.startsWith(b.getRemainingLowerCase())) b.suggest(n);
            return b.buildFuture();
        };
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> prof() {
        return arg("profile", StringArgumentType.word()).suggests(names());
    }

    private static boolean admin(CommandSourceStack s) { return Ranks.atLeast(s, 3); }

    static LiteralArgumentBuilder<CommandSourceStack> tree() {
        return lit("board").requires(OmniCommand::allowed)
                .executes(Board::info)
                .then(lit("toggle").executes(c -> toggle(c, null)))
                .then(lit("on").executes(c -> toggle(c, true)))
                .then(lit("off").executes(c -> toggle(c, false)))
                .then(lit("list").requires(Board::admin).executes(Board::list))
                .then(lit("placeholders").requires(Board::admin).executes(Board::placeholders))
                .then(lit("status").requires(Board::admin).executes(Board::status))
                .then(lit("reload").requires(Board::admin).executes(c -> {
                    load();
                    ok(c.getSource(), "Boards reloaded (" + PROFILES.size() + " profiles).");
                    return 1;
                }))
                .then(lit("create").requires(Board::admin).then(arg("name", StringArgumentType.word()).executes(c -> create(c, null))
                        .then(arg("copy", StringArgumentType.word()).suggests(names()).executes(c -> create(c, str(c, "copy"))))))
                .then(lit("delete").requires(Board::admin).then(prof().executes(Board::delete)))
                .then(lit("title").requires(Board::admin).then(prof().then(arg("text", StringArgumentType.greedyString()).executes(c -> setText(c, "title")))))
                .then(lit("tabheader").requires(Board::admin).then(prof().then(arg("text", StringArgumentType.greedyString()).executes(c -> setText(c, "tabheader")))))
                .then(lit("tabfooter").requires(Board::admin).then(prof().then(arg("text", StringArgumentType.greedyString()).executes(c -> setText(c, "tabfooter")))))
                .then(lit("actionbar").requires(Board::admin).then(prof().then(arg("text", StringArgumentType.greedyString()).executes(c -> setText(c, "actionbar")))))
                .then(lit("line").requires(Board::admin)
                        .then(lit("add").then(prof().then(arg("text", StringArgumentType.greedyString()).executes(c -> lineEdit(c, "add")))))
                        .then(lit("set").then(prof().then(arg("n", IntegerArgumentType.integer(1, MAX_LINES)).then(arg("text", StringArgumentType.greedyString()).executes(c -> lineEdit(c, "set"))))))
                        .then(lit("insert").then(prof().then(arg("n", IntegerArgumentType.integer(1, MAX_LINES)).then(arg("text", StringArgumentType.greedyString()).executes(c -> lineEdit(c, "insert"))))))
                        .then(lit("remove").then(prof().then(arg("n", IntegerArgumentType.integer(1, MAX_LINES)).executes(c -> lineEdit(c, "remove")))))
                        .then(lit("clear").then(prof().executes(c -> lineEdit(c, "clear")))))
                .then(lit("scope").requires(Board::admin).then(prof().then(arg("scope", StringArgumentType.word()).suggests((c, b) -> {
                    b.suggest("player");
                    b.suggest("global");
                    return b.buildFuture();
                }).executes(Board::scope))))
                .then(lit("trigger").requires(Board::admin).then(prof().then(arg("expr", StringArgumentType.greedyString()).executes(Board::trigger))))
                .then(lit("priority").requires(Board::admin).then(prof().then(arg("value", IntegerArgumentType.integer(-1000, 1000)).executes(Board::priority))))
                .then(lit("numbers").requires(Board::admin).then(prof().then(arg("value", BoolArgumentType.bool()).executes(Board::numbers))))
                .then(lit("preview").requires(Board::admin).then(prof().executes(Board::preview)));
    }

    private static Profile getValue(CommandContext<CommandSourceStack> c) { return PROFILES.getValue(Store.norm(str(c, "profile"))); }

    private static int info(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrThrow();
        Profile pr = pick(new Ctx(c.getSource().getServer(), p), "player");
        ok(c.getSource(), "Your board: \u00a7e" + (DISABLED.contains(Mc.uuid(p)) ? "off" : pr == null ? "none right now" : pr.name) + "\u00a77. Switch with /board toggle.");
        return 1;
    }

    private static int toggle(CommandContext<CommandSourceStack> c, Boolean on) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrThrow();
        UUID id = Mc.uuid(p);
        boolean enable = on != null ? on : DISABLED.contains(id);
        if (enable) DISABLED.remove(id); else DISABLED.add(id);
        save();
        ok(c.getSource(), "Your board is " + (enable ? "on." : "off."));
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> c) {
        ok(c.getSource(), "Board profiles:");
        for (Profile p : PROFILES.values()) line(c.getSource(), "\u00a7e" + p.name + "\u00a77 " + p.scope + ", priority " + p.priority + ", trigger \u00a7f" + p.trigger + "\u00a77, " + p.lines.size() + " lines");
        return PROFILES.size();
    }

    private static int status(CommandContext<CommandSourceStack> c) {
        ok(c.getSource(), "Per-player boards: \u00a7f" + BoardNet.status());
        line(c.getSource(), "\u00a77Boards shown now: \u00a7f" + STATE.size());
        return 1;
    }

    private static int placeholders(CommandContext<CommandSourceStack> c) {
        ok(c.getSource(), "Placeholders (write them as %name%):");
        line(c.getSource(), "\u00a7f" + String.join("  ", KEYS));
        line(c.getSource(), "\u00a77Trigger keys: world, rank, power, kind (pvp|mg|none), type, game, phase, team, queue, combat, channel.");
        line(c.getSource(), "\u00a77Trigger examples: always | kind:pvp | kind:mg,type:spleef | rank:vip | queue | !kind:pvp,combat | world:minecraft:the_nether");
        return 1;
    }

    private static int create(CommandContext<CommandSourceStack> c, String copy) {
        String n = Store.norm(str(c, "name"));
        if (!n.matches("[a-z0-9_-]{1,16}")) return fail(c.getSource(), "Names use a-z 0-9 _ - (max 16).");
        if (PROFILES.containsKey(n)) return fail(c.getSource(), "That profile exists.");
        Profile p = new Profile();
        p.name = n;
        if (copy != null) {
            Profile s = PROFILES.getValue(Store.norm(copy));
            if (s == null) return fail(c.getSource(), "No such profile to copy.");
            p.title = s.title; p.trigger = s.trigger; p.scope = s.scope; p.priority = s.priority; p.numbers = s.numbers;
            p.tabHeader = s.tabHeader; p.tabFooter = s.tabFooter; p.actionbar = s.actionbar;
            p.lines.addAll(s.lines);
        } else {
            p.trigger = "never";
            p.lines.add("&7Edit me: /omni tools board line add " + n + " <text>");
        }
        PROFILES.put(n, p);
        save();
        ok(c.getSource(), "Profile " + n + " created" + (copy == null ? " (trigger 'never': set one with /omni tools board trigger " + n + " <expr>)." : "."));
        return 1;
    }

    private static int delete(CommandContext<CommandSourceStack> c) {
        String n = Store.norm(str(c, "profile"));
        if (PROFILES.remove(n) == null) return fail(c.getSource(), "No such profile.");
        save();
        ok(c.getSource(), "Profile deleted.");
        return 1;
    }

    private static int setText(CommandContext<CommandSourceStack> c, String what) {
        Profile p = getValue(c);
        if (p == null) return fail(c.getSource(), "No such profile.");
        String t = str(c, "text");
        if (t.equals("none")) t = "";
        switch (what) {
            case "title": p.title = t; break;
            case "tabheader": p.tabHeader = t; break;
            case "tabfooter": p.tabFooter = t; break;
            default: p.actionbar = t; break;
        }
        save();
        ok(c.getSource(), what + " set.");
        return 1;
    }

    private static int lineEdit(CommandContext<CommandSourceStack> c, String op) {
        Profile p = getValue(c);
        if (p == null) return fail(c.getSource(), "No such profile.");
        int n = 0;
        try {
            n = IntegerArgumentType.getInteger(c, "n") - 1;
        } catch (IllegalArgumentException ignored) {
            // add / clear have no n
        }
        switch (op) {
            case "add":
                if (p.lines.size() >= MAX_LINES) return fail(c.getSource(), "At most " + MAX_LINES + " lines.");
                p.lines.add(str(c, "text"));
                break;
            case "insert":
                if (p.lines.size() >= MAX_LINES) return fail(c.getSource(), "At most " + MAX_LINES + " lines.");
                p.lines.add(Math.min(n, p.lines.size()), str(c, "text"));
                break;
            case "set":
                if (n >= p.lines.size()) return fail(c.getSource(), "The profile has only " + p.lines.size() + " lines.");
                p.lines.set(n, str(c, "text"));
                break;
            case "remove":
                if (n >= p.lines.size()) return fail(c.getSource(), "The profile has only " + p.lines.size() + " lines.");
                p.lines.remove(n);
                break;
            default:
                p.lines.clear();
                break;
        }
        save();
        ok(c.getSource(), "Lines: " + p.lines.size());
        return 1;
    }

    private static int scope(CommandContext<CommandSourceStack> c) {
        Profile p = getValue(c);
        String s = Store.norm(str(c, "scope"));
        if (p == null) return fail(c.getSource(), "No such profile.");
        if (!s.equals("player") && !s.equals("global")) return fail(c.getSource(), "Scope is player or global.");
        p.scope = s;
        save();
        ok(c.getSource(), "Scope: " + s + (s.equals("global") ? " (one shared sidebar for everybody, player placeholders stay empty)." : " (a board per player)."));
        return 1;
    }

    private static int trigger(CommandContext<CommandSourceStack> c) {
        Profile p = getValue(c);
        String t = str(c, "expr").trim();
        if (p == null) return fail(c.getSource(), "No such profile.");
        if (!BoardLogic.validTrigger(t)) return fail(c.getSource(), "Not a valid trigger. See /omni tools board placeholders.");
        p.trigger = t;
        save();
        ok(c.getSource(), "Trigger: " + t);
        return 1;
    }

    private static int priority(CommandContext<CommandSourceStack> c) {
        Profile p = getValue(c);
        if (p == null) return fail(c.getSource(), "No such profile.");
        p.priority = IntegerArgumentType.getInteger(c, "value");
        save();
        ok(c.getSource(), "Priority: " + p.priority + " (the highest priority among matching profiles wins).");
        return 1;
    }

    private static int numbers(CommandContext<CommandSourceStack> c) {
        Profile p = getValue(c);
        if (p == null) return fail(c.getSource(), "No such profile.");
        p.numbers = BoolArgumentType.getBool(c, "value");
        save();
        STATE.clear();
        ok(c.getSource(), "Score numbers " + (p.numbers ? "shown." : "hidden."));
        return 1;
    }

    /** Shows the profile as chat lines for the sender, with his own values. */
    private static int preview(CommandContext<CommandSourceStack> c) {
        Profile p = getValue(c);
        if (p == null) return fail(c.getSource(), "No such profile.");
        ServerPlayer pl = null;
        try {
            pl = c.getSource().getPlayerOrThrow();
        } catch (CommandSyntaxException ignored) {
            // console: placeholders without a player
        }
        Ctx x = new Ctx(c.getSource().getServer(), pl);
        ok(c.getSource(), "Preview nullToEmpty " + p.name + ": " + fmt(p.title, x));
        for (String l : p.lines) line(c.getSource(), "  " + fmt(l, x));
        if (!p.tabHeader.isEmpty()) line(c.getSource(), "\u00a78tab header: \u00a7r" + fmt(p.tabHeader.replace("\\n", " / "), x));
        if (!p.tabFooter.isEmpty()) line(c.getSource(), "\u00a78tab footer: \u00a7r" + fmt(p.tabFooter.replace("\\n", " / "), x));
        return 1;
    }
}
