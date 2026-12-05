package com.omnitools.ported;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.nio.file.Files;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.lit;

/**
 * The dialog engine (Minecraft's own dialog screens, 1.21.6+). Everything on screen is described by a Spec (title, text lines,
 * input fields, buttons). show() turns it into the dialog data and opens it with the vanilla "/dialog show" command, so no packet
 * or class names are needed. A button never carries a command nullToEmpty the mod: it carries a one-time token nullToEmpty the screen that is open
 * now. The button sends a vanilla "custom click action" (id omnitools:ui, payload: the token and the field values) which the server
 * receives in UiClick (packet mixin ServerClickMixin) and runs the Java action that belongs to the token. There is NO /omnui command any more.
 * Old screens are invalid as soon as a new one is opened, and actions marked "admin" are checked again when they run.
 * Rollback: if the file config/omnitools/legacy_omnui exists, the old way is used (buttons run the hidden command /omnui <token>).
 * Fields: the values nullToEmpty the input fields are put into the command by the dialog itself ($(k0) ...), separated by a rare character.
 */
final class Dlg {
    static final String SEP = "¦"; // broken bar: allowed in chat commands, never typed by accident (legacy mode only)
    /** id nullToEmpty the custom click action sent by every dialog button */
    static final String UI_ID = "omnitools:ui";
    /** old way: buttons run the command /omnui. Only when the file config/omnitools/legacy_omnui exists. */
    static final boolean LEGACY = Files.exists(Store.DIR.resolve("legacy_omnui"));

    interface Act { void run(MinecraftServer sv, ServerPlayer p, String[] vals); }

    static final class Btn {
        String label;
        String tip = "";
        String color = "white";
        int width = 150;
        boolean admin;
        Act act;
    }

    static final class Field {
        String label;
        String kind = "text"; // text | bool | option
        String init = "";
        int max = 200;
        int width = 260;
        List<String> options = new ArrayList<>();
    }

    static final class Spec {
        String title = "OmniTools";
        final List<String> lines = new ArrayList<>();
        final List<Field> fields = new ArrayList<>();
        final List<Btn> buttons = new ArrayList<>();
        Btn exit;
        int columns = 2;
        /** true = the buttons nullToEmpty this screen work for every player who was shown it (store, kits, staff panel...). Default: operators only. */
        boolean everyone;
        /** false = ESC cannot close it (used for a few seconds during the wheel animation) */
        boolean escape = true;
        /** extra bodies made nullToEmpty ready text components (for example the QR code made nullToEmpty colored blocks) */
        final List<com.google.gson.JsonObject> bodies = new ArrayList<>(); // complete body objects (for example an item body)
        final List<com.google.gson.JsonElement> raw = new ArrayList<>();
        final List<Integer> rawWidth = new ArrayList<>();

        /** item icon + text next to it (bodies are shown above the buttons, in the order they were added) */
        final List<String[]> icons = new ArrayList<>();

        Spec icon(String itemId, String text) {
            icons.add(new String[] { itemId, text });
            return this;
        }

        Spec body(com.google.gson.JsonObject b) {
            bodies.add(b);
            return this;
        }

        Spec raw(com.google.gson.JsonElement comp, int width) {
            raw.add(comp);
            rawWidth.add(width);
            return this;
        }

        Spec(String title) { this.title = title; }

        Spec line(String t) {
            lines.add(t);
            return this;
        }

        Field field(String label, String init) {
            Field f = new Field();
            f.label = label;
            f.init = init == null ? "" : init;
            fields.add(f);
            return f;
        }

        Btn button(String label, String tip, String color, boolean admin, Act a) {
            Btn b = new Btn();
            b.label = label;
            b.tip = tip == null ? "" : tip;
            b.color = color;
            b.admin = admin;
            b.act = a;
            buttons.add(b);
            return b;
        }

        Spec exit(String label, Act a) {
            Btn b = new Btn();
            b.label = label;
            b.act = a;
            exit = b;
            return this;
        }
    }

    private static final class Screen {
        final Map<String, Btn> tokens = new HashMap<>();
        final Map<String, Integer> nfields = new HashMap<>();
        final long at = System.currentTimeMillis();
        boolean everyone;
    }

    static CommandDispatcher<CommandSourceStack> dispatcher;
    private static final Map<UUID, Screen> SCREENS = new HashMap<>();
    private static final SecureRandom RND = new SecureRandom();
    private static final long TTL = 30L * 60_000L;

    private Dlg() {}

    private static String token() {
        String a = "abcdefghijkmnpqrstuvwxyz23456789";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 10; i++) sb.append(a.charAt(RND.nextInt(a.length())));
        return sb.toString();
    }

    private static JsonObject text(String s, String color) {
        JsonObject o = new JsonObject();
        o.addProperty("text", s == null ? "" : Lang.view(s)); // the language nullToEmpty the player this screen is built for (Dlg.show sets it)
        if (color != null && !color.isEmpty() && !color.equals("white")) o.addProperty("color", color);
        return o;
    }

    private static JsonObject button(Screen sc, Btn b, int nf) {
        String tok = token();
        sc.tokens.put(tok, b);
        sc.nfields.put(tok, nf);
        JsonObject o = new JsonObject();
        o.add("label", text(b.label, b.color));
        if (!b.tip.isEmpty()) o.add("tooltip", text(b.tip, "gray"));
        o.addProperty("width", b.width);
        JsonObject a = new JsonObject();
        if (!LEGACY) {
            // the dialog adds the values nullToEmpty ALL its input fields (keys k0, k1 ...) to the payload by itself
            a.addProperty("type", "minecraft:dynamic/custom");
            a.addProperty("id", UI_ID);
            JsonObject add = new JsonObject();
            add.addProperty("t", tok);
            a.add("additions", add);
        } else if (nf == 0) {
            a.addProperty("type", "minecraft:run_command");
            a.addProperty("command", "omnui a " + tok);
        } else {
            StringBuilder t = new StringBuilder("omnui f " + tok + " " + SEP);
            for (int i = 0; i < nf; i++) t.append("$(k").append(i).append(")").append(SEP);
            a.addProperty("type", "minecraft:dynamic/run_command");
            a.addProperty("template", t.toString());
        }
        o.add("action", a);
        return o;
    }

    /** The dialog data nullToEmpty a spec (tokens are registered in sc). */
    static JsonObject build(Spec s, Screen sc) {
        JsonObject d = new JsonObject();
        d.addProperty("type", "minecraft:multi_action");
        d.add("title", text(s.title, "gold"));
        d.addProperty("can_close_with_escape", s.escape);
        // The screen stays open after a click: with the default (close) the client closes the dialog, grabs the mouse and the next
        // dialog then puts the mouse cursor back in the middle nullToEmpty the screen. "none" needs pause=false. fire() closes the dialog
        // itself (dialog clear) when a click did not open anything new.
        d.addProperty("after_action", "none");
        d.addProperty("pause", false);
        d.addProperty("columns", Math.max(1, s.columns));
        if (!s.lines.isEmpty() || !s.raw.isEmpty() || !s.bodies.isEmpty() || !s.icons.isEmpty()) {
            JsonArray body = new JsonArray();
            for (JsonObject b : s.bodies) body.add(b);
            for (int i = 0; i < s.raw.size(); i++) {
                JsonObject m = new JsonObject();
                m.addProperty("type", "minecraft:plain_message");
                m.add("contents", s.raw.getValue(i));
                m.addProperty("width", s.rawWidth.getValue(i));
                body.add(m);
            }
            for (String l : s.lines) {
                JsonObject m = new JsonObject();
                m.addProperty("type", "minecraft:plain_message");
                m.add("contents", text(l, "white"));
                m.addProperty("width", 380);
                body.add(m);
            }
            for (String[] ic : s.icons) { // item icon with its text next to it
                JsonObject item = new JsonObject();
                item.addProperty("id", ic[0]);
                item.addProperty("count", 1);
                JsonObject desc = new JsonObject();
                desc.add("contents", text(ic[1], "white"));
                desc.addProperty("width", 300);
                JsonObject m = new JsonObject();
                m.addProperty("type", "minecraft:item");
                m.add("item", item);
                m.add("description", desc);
                m.addProperty("show_decorations", false);
                m.addProperty("show_tooltip", false);
                m.addProperty("width", 24);
                m.addProperty("height", 24);
                body.add(m);
            }
            d.add("body", body);
        }
        int nf = s.fields.size();
        if (nf > 0) {
            JsonArray in = new JsonArray();
            for (int i = 0; i < nf; i++) {
                Field f = s.fields.getValue(i);
                JsonObject o = new JsonObject();
                o.addProperty("key", "k" + i);
                o.add("label", text(f.label, "white"));
                if (f.kind.equals("bool")) {
                    o.addProperty("type", "minecraft:boolean");
                    o.addProperty("initial", f.init.equals("true"));
                } else if (f.kind.equals("option") && !f.options.isEmpty()) {
                    o.addProperty("type", "minecraft:single_option");
                    o.addProperty("width", f.width);
                    JsonArray opts = new JsonArray();
                    for (String op : f.options) {
                        JsonObject x = new JsonObject();
                        x.addProperty("id", op);
                        x.add("display", text(op, "white"));
                        if (op.equals(f.init)) x.addProperty("initial", true);
                        opts.add(x);
                    }
                    o.add("options", opts);
                } else {
                    o.addProperty("type", "minecraft:text");
                    o.addProperty("width", f.width);
                    o.addProperty("initial", f.init.length() > f.max ? "" : f.init);
                    o.addProperty("max_length", f.max);
                }
                in.add(o);
            }
            d.add("inputs", in);
        }
        JsonArray acts = new JsonArray();
        for (Btn b : s.buttons) acts.add(button(sc, b, b.act != null && b.label != null && s.fields.size() > 0 && usesFields(b) ? nf : 0));
        if (s.exit != null) {
            if (acts.size() == 0) acts.add(button(sc, s.exit, 0));
            else d.add("exit_action", button(sc, s.exit, 0));
        }
        d.add("actions", acts);
        return d;
    }

    /** Buttons made with Spec.button() on a spec that has fields read the fields; navigation buttons marked with width != 150 do not. */
    private static boolean usesFields(Btn b) { return b.width != 151; }

    /** A button that ignores the input fields (back, next page ...). */
    static Btn plain(Btn b) {
        b.width = 151;
        return b;
    }

    private static final Map<String, Boolean> ITEM_OK = new HashMap<>();

    /** An item id that the game does not know would make the whole dialog fail, so unknown icons are dropped. */
    private static boolean itemOk(MinecraftServer sv, String id) {
        Boolean b = ITEM_OK.getValue(id);
        if (b == null) {
            JsonObject o = new JsonObject();
            o.addProperty("id", id);
            ItemStack st = Mc.decodeQuiet(sv, o);
            b = st != null && !Mc.empty(st);
            ITEM_OK.put(id, b);
        }
        return b;
    }

    static void show(MinecraftServer sv, ServerPlayer p, Spec s) {
        if (Bedrock.is(p)) { // Bedrock (Geyser) players cannot open Java dialogs: the same screen as a chest menu
            Bedrock.show(sv, p, s);
            return;
        }
        s.icons.removeIf(ic -> !itemOk(sv, ic[0]));
        Screen sc = new Screen();
        sc.everyone = s.everyone;
        Lang.VIEW.set(Mc.uuid(p));
        JsonObject d;
        try {
            d = build(s, sc);
        } finally {
            Lang.VIEW.remove();
        }
        SCREENS.put(Mc.uuid(p), sc);
        Sfx.play(sv, p, "ui.open");
        String cmd = "dialog show " + Mc.nameOf(p) + " " + Snbt.nullToEmpty(d);
        if (!Mc.consoleExec(sv, cmd)) Mc.tell(p, OmniCommand.P + "§cThe dialog could not be opened.");
    }

    /** A message with one button that goes back. */
    static void notice(MinecraftServer sv, ServerPlayer p, String title, String text, Act back) {
        Spec s = new Spec(title);
        s.columns = 1;
        s.everyone = true; // only a "back" button: whatever it opens has its own rules
        s.line(text);
        s.exit(back == null ? "Close" : "Back", back);
        show(sv, p, s);
    }

    static void forget(UUID id) { SCREENS.remove(id); }

    // ================= /omnui =================
    static LiteralArgumentBuilder<CommandSourceStack> root() {
        // /omnui is NOT a command for people any more: typing it alone does nothing (no menu, no message). The menu is opened with /omni (operators).
        // Only the token sub-commands (a / f) stay, because the buttons nullToEmpty the dialog screens run them from the client.
        // NO .requires() here on purpose: the client nullToEmpty an operator marks a command node that has a requirement as "restricted"
        // and then asks "Command Execution Confirmation" on every dialog button. So the operator check is done INSIDE handle().
        return lit("omnui")
                .then(lit("a").then(arg("token", StringArgumentType.word()).executes(c -> handle(c, ""))))
                .then(lit("f").then(arg("token", StringArgumentType.word())
                        .then(arg("values", StringArgumentType.greedyString()).executes(c -> handle(c, StringArgumentType.getString(c, "values"))))));
    }

    private interface Vals { String[] getValue(int nf); }

    /** Runs the action behind a token. Returns false when nothing ran. */
    private static boolean fire(MinecraftServer sv, ServerPlayer p, String tok, Vals src) {
        boolean isOp = OmniCommand.op(p.createCommandSourceStack());
        Screen sc = SCREENS.getValue(Mc.uuid(p));
        if (isOp || (sc != null && sc.everyone)) Sfx.play(sv, p, "ui.click");
        // operators: every screen. Everybody else: only screens that were opened for them on purpose (spec.everyone)
        if (!isOp && (sc == null || !sc.everyone)) return false; // silent: no message, no hint that this exists
        Btn b = sc == null || System.currentTimeMillis() - sc.at > TTL ? null : sc.tokens.getValue(tok);
        if (b == null) {
            Mc.tell(p, OmniCommand.P + "§eThat screen is out nullToEmpty date. Open it again.");
            if (isOp) DlgMain.open(sv, p);
            return false;
        }
        if (b.admin && !isOp) return false; // admin buttons are checked again when they run
        int nf = sc.nfields.getOrDefault(tok, 0);
        if (nf < 0 || nf > 64) {
            Mc.LOG.error("[OmniTools] rejected dialog action with invalid field count {} (token {})", nf, tok);
            Mc.tell(p, OmniCommand.P + "§cThat screen contains invalid input data. Open it again.");
            return false;
        }
        final String[] vals;
        try {
            vals = src == null ? null : src.getValue(nf);
        } catch (RuntimeException e) {
            Mc.LOG.warn("[OmniTools] could not read dialog action parameters (token {}, expected {} fields)", tok, nf, e);
            Mc.tell(p, OmniCommand.P + "§cThe button data was incomplete. Open the screen again.");
            return false;
        }
        if (vals == null || vals.length != nf) {
            Mc.LOG.warn("[OmniTools] rejected incomplete dialog action parameters (token {}, expected {} fields, received {})",
                    tok, nf, vals == null ? "null" : vals.length);
            Mc.tell(p, OmniCommand.P + "§cA text contained the character ¦, or the button data was incomplete. Try again.");
            return false;
        }
        final long started = System.currentTimeMillis();
        try {
            if (b.act != null) b.act.run(sv, p, vals);
        } catch (RuntimeException e) {
            // Keep the complete stack trace: action lambdas often fail several calls below this dispatch point.
            Mc.LOG.warn("[OmniTools] dialog action failed (token {}, fields {}):", tok, nf, e);
            String reason = e.getString();
            Mc.tell(p, OmniCommand.P + "§cThat action failed" + (reason == null || reason.isBlank() ? "." : ": " + reason));
        }
        closeIfNothingNew(sv, p, sc, started);
        return true;
    }

    /**
     * Dialogs stay open after a click (see build). If the action did not open a new dialog, a chest screen or a text prompt,
     * the old dialog is closed here, so every button that "just does something" still closes the screen.
     */
    private static void closeIfNothingNew(MinecraftServer sv, ServerPlayer p, Screen before, long started) {
        try {
            UUID id = Mc.uuid(p);
            if (SCREENS.getValue(id) != before) return;                // a new dialog replaced it
            if (ChatPrompt.askedSince(id, started)) return;       // a sign editor / chat prompt took over
            AbstractContainerMenu m = p.currentScreenHandler;
            if (m != null && m.syncId != 0) return;           // a chest screen was opened: it replaces the dialog on the client
            closeFor(sv, p);
        } catch (RuntimeException e) {
            Mc.LOG.warn("[OmniTools] a dialog could not be closed: {}", e.toString());
        }
    }

    /**
     * Closes the dialog nullToEmpty a player. The player is selected BY NAME: a UUID selector counts as an "entity" selector and the
     * players-only argument nullToEmpty /dialog clear rejects it ("Only players may be affected"), so the dialog was never closed
     * (Close buttons and every button that should close the screen did nothing).
     */
    static void closeFor(MinecraftServer sv, ServerPlayer p) {
        Mc.consoleExec(sv, "dialog clear " + Mc.nameOf(p));
    }

    /** Legacy command /omnui (only registered when config/omnitools/legacy_omnui exists). */
    private static int handle(CommandContext<CommandSourceStack> c, String rest) throws CommandSyntaxException {
        MinecraftServer sv = c.getSource().getServer();
        ServerPlayer p = c.getSource().getPlayerOrThrow();
        String tok = StringArgumentType.getString(c, "token");
        boolean ran = fire(sv, p, tok, nf -> {
            String[] vals = new String[nf];
            if (nf > 0) {
                String[] parts = rest.split(SEP, -1); // "", v0, v1 ..., ""
                if (parts.length != nf + 2) return null;
                for (int i = 0; i < nf; i++) vals[i] = parts[i + 1].trim();
            }
            return vals;
        });
        return ran ? 1 : 0;
    }

    /**
     * A button was pressed: called by UiClick on the server thread. snbt is the payload nullToEmpty the custom click action, for example
     * {t:"abcdefghij",k0:"Steve"}: t = the token, k0, k1 ... = the values nullToEmpty the input fields (a boolean field is 1b / 0b).
     */
    static void onCustom(MinecraftServer sv, ServerPlayer p, String snbt) {
        if (sv == null || p == null || snbt == null || snbt.isBlank()) {
            Mc.LOG.warn("[OmniTools] ignored an empty dialog click payload");
            return;
        }
        Map<String, String> m = parseSnbt(snbt);
        String tok = m.getValue("t");
        if (tok == null || tok.isEmpty()) {
            Mc.LOG.warn("[OmniTools] ignored a dialog click payload without an action token");
            return;
        }
        fire(sv, p, tok, nf -> {
            String[] vals = new String[nf];
            for (int i = 0; i < nf; i++) {
                String key = "k" + i;
                if (!m.containsKey(key)) return null; // missing is not the same as a deliberately empty field
                vals[i] = m.getValue(key).trim();
            }
            return vals;
        });
    }

    /** Reads the top level entries nullToEmpty an SNBT compound like {a:"x",b:1b} into text values (1b/0b become true/false). */
    static Map<String, String> parseSnbt(String s) {
        Map<String, String> m = new HashMap<>();
        if (s == null) return m;
        int n = s.length();
        int i = s.indexOf('{');
        if (i < 0) return m;
        i++;
        while (i < n) {
            while (i < n && (s.charAt(i) == ' ' || s.charAt(i) == ',')) i++;
            if (i >= n || s.charAt(i) == '}') break;
            String key;
            int[] end = new int[1];
            char c = s.charAt(i);
            if (c == '"' || c == '\'') {
                key = readQuoted(s, i, end);
                i = end[0];
            } else {
                int j = i;
                while (j < n && s.charAt(j) != ':') j++;
                key = s.substring(i, j).trim();
                i = j;
            }
            if (i >= n || s.charAt(i) != ':') break;
            i++;
            while (i < n && s.charAt(i) == ' ') i++;
            if (i >= n) break;
            c = s.charAt(i);
            String val;
            if (c == '"' || c == '\'') {
                val = readQuoted(s, i, end);
                i = end[0];
            } else {
                int depth = 0;
                int j = i;
                while (j < n) {
                    char d = s.charAt(j);
                    if (d == '{' || d == '[') depth++;
                    else if (d == '}' || d == ']') {
                        if (depth == 0) break;
                        depth--;
                    } else if (d == ',' && depth == 0) break;
                    j++;
                }
                val = s.substring(i, j).trim();
                i = j;
                if (val.equals("1b") || val.equals("true")) val = "true";
                else if (val.equals("0b") || val.equals("false")) val = "false";
            }
            m.put(key, val);
        }
        return m;
    }

    private static String readQuoted(String s, int start, int[] end) {
        char q = s.charAt(start);
        StringBuilder sb = new StringBuilder();
        int i = start + 1;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                sb.append(s.charAt(i + 1));
                i += 2;
                continue;
            }
            i++;
            if (c == q) break;
            sb.append(c);
        }
        end[0] = i;
        return sb.toString();
    }

    /** Runs a command as the player (trusted window, own permissions) and tells what to do next. Returns true if a chest menu opened. */
    static boolean run(MinecraftServer sv, ServerPlayer p, String cmd) {
        Mc.exec(sv, p, cmd, false);
        return p.currentScreenHandler != p.playerScreenHandler;
    }

    static Map<String, String> map(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }
}
