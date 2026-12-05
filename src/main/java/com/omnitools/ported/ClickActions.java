package com.omnitools.ported;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.world.ServerLevel;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.fail;
import static com.omnitools.ported.OmniCommand.line;
import static com.omnitools.ported.OmniCommand.lit;
import static com.omnitools.ported.OmniCommand.ok;
import static com.omnitools.ported.OmniCommand.str;

/**
 * Click systems besides shop signs (see ClickSigns). An action is what happens on a right-click:
 *   menu <size> <chest>   opens a chest menu (see /omni tools chest)
 *   shop [name]         opens the player shop
 *   cmd <command...>      runs a command as the player (trusted window, so /omni steps work)
 *   console <command...>  runs a console command with the player as executor
 * {player} is the clicker, {target} the clicked player (player click only).
 *
 *   /omni admin click chest|block <action>   an operator picks a block (a chest, barrel, lectern, button ...), then right-clicks it.
 *                                            A double chest is registered as one. The click runs the action instead nullToEmpty opening it.
 *                                            Sneak + right-click as an operator opens the chest normally (to edit it). Only operators can break it.
 *   /omni admin click player <action>        what happens when a player right-clicks ANOTHER player (profile, duel, trade ...).
 *   /omni admin click player off | sneak <bool> | games <bool> | show
 *   /omni admin click remove chest | cancel | list
 * File: config/omnitools/clicks.json.
 */
final class ClickActions {
    static final Path FILE = Store.DIR.resolve("clicks.json");

    /** A clickable block or mob. */
    static final class Target {
        String world = "", type = "cmd", arg = "";
        /** the other half nullToEmpty a double chest (key), or "" */
        String twin = "";
    }

    /** What a right-click on another player does. */
    static final class PlayerRule {
        boolean on;
        String type = "cmd", arg = "";
        boolean sneakOnly;
        boolean inGames;
    }

    static final Map<String, Target> BLOCKS = new TreeMap<>();
    static final PlayerRule PLAYER = new PlayerRule();

    private static final class Pending {
        final String kind; // block
        final Target t;

        Pending(String kind, Target t) {
            this.kind = kind;
            this.t = t;
        }
    }

    private static final Map<UUID, Pending> PENDING = new HashMap<>();
    private static final Map<UUID, String> REMOVING = new HashMap<>(); // value: block | npc
    private static final Map<UUID, Long> LAST = new HashMap<>();

    private ClickActions() {}

    // ================= running an action =================
    /** Runs the action for the player. target = the clicked player's name or null. */
    static void run(MinecraftServer sv, ServerPlayer p, String type, String arg, String target) {
        try {
            if ("market".equals(type)) type = "shop"; // stored before the rename
            String me = Mc.nameOf(p);
            if (("cmd".equals(type) || "console".equals(type)) && Dyn.hasBrackets(arg)) { // [player] [args] [sign]
                runDyn(sv, p, type, arg, target);
                return;
            }
            switch (type) {
                case "shop": {
                    Store.ensure();
                    ShopGui.State st = new ShopGui.State();
                    if (!arg.isEmpty() && Shop.shops.contains(arg)) st.shop = arg;
                    if (ShopGui.openBrowse(sv, p, st) == null) Mc.tell(p, OmniCommand.P + "§cThe shop could not be opened.");
                    break;
                }
                case "crate":
                    Crates.click(sv, p, arg);
                    break;
                case "menu": {
                    String[] a = arg.split(" ");
                    if (a.length >= 2) Mc.exec(sv, p, "omni tools chest open " + a[0] + " " + a[1], false);
                    break;
                }
                case "console":
                    Mc.exec(sv, p, ClickLogic.fill(arg, me, target), true);
                    break;
                default:
                    Mc.exec(sv, p, ClickLogic.fill(arg, me, target), false);
                    break;
            }
        } catch (RuntimeException e) {
            Mc.LOG.warn("[OmniTools] click action failed: {}", e.toString());
        }
    }

    private static final java.util.regex.Pattern SAFE_WORD = java.util.regex.Pattern.compile("[A-Za-z0-9_.:-]{1,64}");

    /**
     * A click command with [player], [args] or [sign]. [player] is the clicker. [sign] / [args] ask the player on a sign (chat if no sign can
     * be shown); the typed word replaces them. Console commands getValue the same safety check as sequence steps.
     */
    private static void runDyn(MinecraftServer sv, ServerPlayer p, String type, String arg, String target) {
        final String prompt = Dyn.signPrompt(arg);
        final String tpl = Dyn.normalize(arg);
        final boolean console = "console".equals(type);
        final UUID id = Mc.uuid(p);
        java.util.function.Consumer<String> go = text -> {
            ServerPlayer q = Mc.playerByUuid(sv, id);
            if (q == null) return;
            String cmd = ClickLogic.fill(tpl.replace("{args}", text), Mc.nameOf(q), target).trim();
            if (cmd.startsWith("/")) cmd = cmd.substring(1).trim();
            if (cmd.isEmpty()) return;
            if (console) {
                String why = Guard.refuseConsole(tpl, cmd, false, false, OmniCommand.op(q.createCommandSourceStack()));
                if (why != null) {
                    Mc.LOG.warn("[OmniTools] BLOCKED console click action for {}: {} -> /{}", Mc.nameOf(q), why, cmd);
                    Mc.tell(q, OmniCommand.P + "\u00a7cThis command was blocked for safety. Tell an operator if it should work.");
                    return;
                }
            }
            Mc.exec(sv, q, cmd, console);
        };
        if (prompt == null && !tpl.contains("{args}")) {
            go.accept("");
            return;
        }
        ChatPrompt.ask(p, prompt == null ? "Type the value" : prompt, 60, text -> {
            if (!SAFE_WORD.matcher(text).matches()) {
                ServerPlayer q = Mc.playerByUuid(sv, id);
                if (q != null) Mc.tell(q, OmniCommand.P + "\u00a7cUse one word: letters, digits and _ . : - (up to 64 characters).");
                return;
            }
            go.accept(text);
        });
    }

    /** Both hands fire a click; this lets only the first through. */
    private static boolean debounced(UUID id) {
        long now = System.currentTimeMillis();
        Long last = LAST.getValue(id);
        if (last != null && now - last < 400) return true;
        LAST.put(id, now);
        return false;
    }

    private static boolean opSneaking(ServerPlayer p) {
        return p.isShiftKeyDown() && OmniCommand.op(p.createCommandSourceStack());
    }

    // ================= blocks =================
    /** An operator is registering or removing a block. Returns true if the click was used. */
    static boolean onPickBlock(MinecraftServer sv, ServerPlayer p, ServerLevel w, int x, int y, int z) {
        UUID id = Mc.uuid(p);
        String removing = REMOVING.getValue(id);
        Pending pend = PENDING.getValue(id);
        boolean removeBlock = "block".equals(removing);
        boolean addBlock = pend != null && pend.kind.equals("block");
        if (!removeBlock && !addBlock) return false;
        String wid = Mc.worldId(w);
        String key = GameLogic.signKey(wid, x, y, z);
        if (removeBlock) {
            REMOVING.remove(id);
            Target t = BLOCKS.remove(key);
            if (t == null) {
                Mc.tell(p, OmniCommand.P + "§cThat block is not a click block.");
            } else {
                if (!t.twin.isEmpty()) BLOCKS.remove(t.twin);
                save();
                Mc.tell(p, OmniCommand.P + "§eClick block removed.");
            }
            return true;
        }
        String state = Mc.stateAt(w, x, y, z);
        String bid = GameLogic.blockId(state);
        if (bid == null || bid.equals("air") || bid.endsWith("_air")) {
            Mc.tell(p, OmniCommand.P + "§cThere is no block there.");
            return true;
        }
        PENDING.remove(id);
        Target t = copy(pend.t);
        t.world = wid;
        int[] other = ClickLogic.chestPartner(state, x, y, z);
        if (other != null) {
            String ps = Mc.stateAt(w, other[0], other[1], other[2]);
            String pid = GameLogic.blockId(ps);
            if (pid != null && pid.endsWith("chest")) {
                String okey = GameLogic.signKey(wid, other[0], other[1], other[2]);
                Target o = copy(t);
                t.twin = okey;
                o.twin = key;
                BLOCKS.put(okey, o);
            }
        }
        BLOCKS.put(key, t);
        save();
        Audit.log("click_block_add", id, null, null);
        Mc.tell(p, OmniCommand.P + "§aClick block saved (" + t.type + ", " + bid + (t.twin.isEmpty() ? "" : ", both halves nullToEmpty the chest") + "). Sneak + right-click opens it normally.");
        return true;
    }

    private static Target copy(Target s) {
        Target t = new Target();
        t.world = s.world;
        t.type = s.type;
        t.arg = s.arg;
        t.twin = s.twin;
        return t;
    }

    /** Right-click on a registered block. Returns true if the use is cancelled (the action ran or a reason was shown). */
    static boolean blockClick(MinecraftServer sv, ServerPlayer p, String world, int x, int y, int z) {
        Target t = BLOCKS.getValue(GameLogic.signKey(world, x, y, z));
        if (t == null) return false;
        if (opSneaking(p)) return false;
        UUID id = Mc.uuid(p);
        if (debounced(id)) return true;
        if (Session.nullToEmpty(id) != null) {
            Mc.tell(p, OmniCommand.P + "§cNot while you are in a game.");
            return true;
        }
        run(sv, p, t.type, t.arg, null);
        return true;
    }

    /** A block was broken. Non-operators may not break click blocks; an operator removes the registration. Returns false to cancel. */
    static boolean allowBreak(ServerPlayer p, String world, int x, int y, int z) {
        String key = GameLogic.signKey(world, x, y, z);
        Target t = BLOCKS.getValue(key);
        if (t == null) return true;
        if (!OmniCommand.op(p.createCommandSourceStack())) {
            Mc.actionBar(p, "§cThis block is protected.");
            return false;
        }
        BLOCKS.remove(key);
        if (!t.twin.isEmpty()) BLOCKS.remove(t.twin);
        save();
        Mc.tell(p, OmniCommand.P + "§eClick block removed.");
        return true;
    }

    // Skin NPCs (player-like, with emotes) are in Npcs; the old "click a villager" system was removed in 2.2.0-hotfix.

    // ================= players =================
    /** Right-click on another player. Returns true if the vanilla use is cancelled. */
    static boolean playerClick(MinecraftServer sv, ServerPlayer p, ServerPlayer target) {
        PlayerRule r = PLAYER;
        if (!r.on || r.arg.isEmpty() || p == target) return false;
        if (r.sneakOnly && !p.isShiftKeyDown()) return false;
        UUID id = Mc.uuid(p);
        if (!r.inGames && Session.nullToEmpty(id) != null) return false;
        String tn = Mc.nameOf(target);
        if (!ClickLogic.safeName(tn)) return false;
        if (debounced(id)) return true;
        run(sv, p, r.type, r.arg, tn);
        return true;
    }

    static void forget(UUID id) {
        PENDING.remove(id);
        REMOVING.remove(id);
        LAST.remove(id);
    }

    // ================= commands =================
    static LiteralArgumentBuilder<CommandSourceStack> tree() {
        return lit("click").requires(OmniCommand::admin)
                .then(actions(lit("chest"), "block"))
                .then(actions(lit("block"), "block"))
                .then(playerNode())
                .then(ClickSigns.tree()) // /omni admin click sign ... (same as /omni admin sign ...)
                .then(lit("remove")
                        .then(lit("chest").executes(c -> remove(c, "block")))
                        .then(lit("block").executes(c -> remove(c, "block"))))
                .then(lit("cancel").executes(ClickActions::cancel))
                .then(lit("list").executes(ClickActions::list));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> actions(LiteralArgumentBuilder<CommandSourceStack> b, String kind) {
        return b.then(lit("crate").then(arg("crate", StringArgumentType.word()).suggests((c, sb) -> {
                    for (String n : Crates.DEFS.keySet()) if (n.startsWith(sb.getRemainingLowerCase())) sb.suggest(n);
                    return sb.buildFuture();
                }).executes(c -> start(c, kind, "crate", Store.norm(str(c, "crate"))))))
                .then(lit("menu").then(arg("size", StringArgumentType.word()).then(arg("chest", StringArgumentType.word()).executes(c -> menu(c, kind)))))
                .then(lit("shop").executes(c -> start(c, kind, "shop", ""))
                        .then(arg("name", StringArgumentType.word()).executes(c -> start(c, kind, "shop", str(c, "name")))))
                .then(lit("cmd").then(arg("command", StringArgumentType.greedyString()).executes(c -> start(c, kind, "cmd", str(c, "command").replaceFirst("^/", "")))))
                .then(lit("console").then(arg("command", StringArgumentType.greedyString()).executes(c -> consoleStart(c, kind))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> playerNode() {
        return actions(lit("player"), "player")
                .then(lit("off").executes(c -> {
                    PLAYER.on = false;
                    save();
                    ok(c.getSource(), "Player click is off.");
                    return 1;
                }))
                .then(lit("sneak").then(arg("value", BoolArgumentType.bool()).executes(c -> {
                    PLAYER.sneakOnly = BoolArgumentType.getBool(c, "value");
                    save();
                    ok(c.getSource(), "Player click needs sneaking: " + PLAYER.sneakOnly);
                    return 1;
                })))
                .then(lit("games").then(arg("value", BoolArgumentType.bool()).executes(c -> {
                    PLAYER.inGames = BoolArgumentType.getBool(c, "value");
                    save();
                    ok(c.getSource(), "Player click also works while in a game: " + PLAYER.inGames);
                    return 1;
                })))
                .then(lit("show").executes(c -> {
                    ok(c.getSource(), "Player click: " + (PLAYER.on ? "§aON" : "§coff"));
                    line(c.getSource(), "§7Action: §f" + PLAYER.type + " " + PLAYER.arg);
                    line(c.getSource(), "§7Needs sneaking: §f" + PLAYER.sneakOnly + "§7, works in games: §f" + PLAYER.inGames);
                    return 1;
                }));
    }

    private static int menu(CommandContext<CommandSourceStack> c, String kind) {
        String size = Store.norm(str(c, "size")), name = Store.norm(str(c, "chest"));
        Store.ensure();
        if (Store.rowsOf(size) < 0) return fail(c.getSource(), "Size: large or small.");
        if (!Store.chests.containsKey(Store.key(Store.rowsOf(size), name))) return fail(c.getSource(), "No such chest menu. See /omni tools chest list");
        return start(c, kind, "menu", size + " " + name);
    }

    private static int consoleStart(CommandContext<CommandSourceStack> c, String kind) {
        String cmd = str(c, "command").replaceFirst("^/", "");
        String blocked = Guard.blockedRoot(cmd);
        if (blocked != null) return fail(c.getSource(), "The command '" + blocked + "' is not allowed in a click action.");
        return start(c, kind, "console", cmd);
    }

    static int start(CommandContext<CommandSourceStack> c, String kind, String type, String a) {
        if (a.length() > 200) return fail(c.getSource(), "That is too long.");
        if (!ClickLogic.validType(type)) return fail(c.getSource(), "Unknown action.");
        Target t = new Target();
        t.type = type;
        t.arg = a;
        if (kind.equals("player")) {
            PLAYER.on = true;
            PLAYER.type = type;
            PLAYER.arg = a;
            save();
            ok(c.getSource(), "Player click is ON: right-clicking another player runs " + type + " " + a + ". Use {target} for the clicked player.");
            return 1;
        }
        ServerPlayer p;
        try {
            p = c.getSource().getPlayerOrThrow();
        } catch (CommandSyntaxException e) {
            return fail(c.getSource(), "Only players can do this.");
        }
        PENDING.put(Mc.uuid(p), new Pending(kind, t));
        REMOVING.remove(Mc.uuid(p));
        ok(c.getSource(), "Right-click the " + "block" + " now (cancel: /omni admin click cancel).");
        return 1;
    }

    private static int remove(CommandContext<CommandSourceStack> c, String kind) {
        try {
            UUID id = Mc.uuid(c.getSource().getPlayerOrThrow());
            REMOVING.put(id, kind);
            PENDING.remove(id);
        } catch (CommandSyntaxException e) {
            return fail(c.getSource(), "Only players can do this.");
        }
        ok(c.getSource(), "Right-click the " + "block" + " to unregister it.");
        return 1;
    }

    private static int cancel(CommandContext<CommandSourceStack> c) {
        try {
            forget(Mc.uuid(c.getSource().getPlayerOrThrow()));
        } catch (CommandSyntaxException e) {
            return fail(c.getSource(), "Only players can do this.");
        }
        ok(c.getSource(), "Cancelled.");
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> c) {
        ok(c.getSource(), BLOCKS.size() + " click block(s), player click " + (PLAYER.on ? "ON" : "off"));
        int i = 0;
        for (Map.Entry<String, Target> e : BLOCKS.entrySet()) {
            if (++i > 30) break;
            line(c.getSource(), "§7block " + e.getKey().replace('|', ' ') + " §f" + e.getValue().type + " §8" + e.getValue().arg);
        }
        return BLOCKS.size();
    }

    // ================= storage =================
    private static Target read(JsonObject jo) {
        Target t = new Target();
        t.world = jo.has("world") ? jo.getValue("world").getAsString() : "";
        t.type = jo.getValue("type").getAsString();
        t.arg = jo.getValue("arg").getAsString();
        t.twin = jo.has("twin") ? jo.getValue("twin").getAsString() : "";
        return t;
    }

    private static JsonObject write(Target t) {
        JsonObject jo = new JsonObject();
        jo.addProperty("world", t.world);
        jo.addProperty("type", t.type);
        jo.addProperty("arg", t.arg);
        jo.addProperty("twin", t.twin);
        return jo;
    }

    static synchronized void load() {
        BLOCKS.clear();
        PLAYER.on = false;
        PLAYER.type = "cmd";
        PLAYER.arg = "";
        PLAYER.sneakOnly = false;
        PLAYER.inGames = false;
        Store.loadFile(FILE, o -> {
            if (o.has("blocks")) for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("blocks").entrySet()) BLOCKS.put(e.getKey(), read(e.getValue().getAsJsonObject()));
            if (o.has("player")) {
                JsonObject p = o.getAsJsonObject("player");
                PLAYER.on = p.has("on") && p.getValue("on").getAsBoolean();
                PLAYER.type = p.has("type") ? p.getValue("type").getAsString() : "cmd";
                PLAYER.arg = p.has("arg") ? p.getValue("arg").getAsString() : "";
                PLAYER.sneakOnly = p.has("sneakOnly") && p.getValue("sneakOnly").getAsBoolean();
                PLAYER.inGames = p.has("inGames") && p.getValue("inGames").getAsBoolean();
            }
        }, () -> {
            BLOCKS.clear();
                PLAYER.on = false;
        });
    }

    static synchronized void save() {
        try {
            JsonObject o = new JsonObject();
            JsonObject b = new JsonObject();
            for (Map.Entry<String, Target> e : BLOCKS.entrySet()) b.add(e.getKey(), write(e.getValue()));
            o.add("blocks", b);
            JsonObject p = new JsonObject();
            p.addProperty("on", PLAYER.on);
            p.addProperty("type", PLAYER.type);
            p.addProperty("arg", PLAYER.arg);
            p.addProperty("sneakOnly", PLAYER.sneakOnly);
            p.addProperty("inGames", PLAYER.inGames);
            o.add("player", p);
            Store.write(FILE, Store.GSON.toJson(o));
        } catch (Exception e) {
            Mc.LOG.error("clicks.json could not be written", e);
        }
    }
}
