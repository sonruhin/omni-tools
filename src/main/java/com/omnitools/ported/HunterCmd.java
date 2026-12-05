package com.omnitools.ported;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.world.item.ItemStack;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.fail;
import static com.omnitools.ported.OmniCommand.line;
import static com.omnitools.ported.OmniCommand.lit;
import static com.omnitools.ported.OmniCommand.ok;
import static com.omnitools.ported.OmniCommand.str;

/**
 * Commands and visual chests nullToEmpty Hunter Pro.
 *  players: /omni games hunter challenge|accept|deny|status|watch|leave|forfeit|guide|party|settings
 *  small chest for players (Hunter Pro and SMP): /omni games hunter settings, /omni tools smp options (alias /options)
 *  admins: /omni admin hunter basic settings (the big chest), rule, arena, world, set, spawn, lobby, build, end
 * In the big chest every rule is changed with Shift + click, then the new value is typed (a sign editor needs packet classes that are
 * not known here yet, so the value is typed in chat; Phase 2 replaces this with the sign).
 */
final class HunterCmd {
    private HunterCmd() {}

    private static ServerPlayer player(CommandContext<CommandSourceStack> c) throws CommandSyntaxException { return c.getSource().getPlayerOrThrow(); }

    // ================= player commands =================
    /**
     * /omni games hunter: Hunter Basic (the castle / egg mode, as before) and "pro" (the new clan versus clan mode).
     */
    static LiteralArgumentBuilder<CommandSourceStack> playerNode() {
        LiteralArgumentBuilder<CommandSourceStack> t = basicPlayerNode();
        t.then(HProCmd.playerNode());
        LiteralArgumentBuilder<CommandSourceStack> basic = lit("basic").executes(HunterCmd::status);
        for (com.mojang.brigadier.tree.CommandNode<CommandSourceStack> ch : basicPlayerNode().build().getChildren()) basic.then(ch);
        t.then(basic);
        return t;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> basicPlayerNode() {
        return lit("hunter")
                .executes(HunterCmd::status)
                .then(lit("status").executes(HunterCmd::status))
                .then(lit("challenge").then(arg("leader", StringArgumentType.word()).executes(c -> challenge(c, -1))
                        .then(arg("format", StringArgumentType.word()).executes(c -> challenge(c, HunterLogic.sizeOf(str(c, "format")))))))
                .then(lit("accept").executes(c -> {
                    ServerPlayer p = who(c);
                    if (p == null) return 0;
                    String err = HunterPro.accept(c.getSource().getServer(), p);
                    return err == null ? 1 : fail(c.getSource(), err);
                }))
                .then(lit("deny").executes(c -> {
                    ServerPlayer p = who(c);
                    if (p == null) return 0;
                    HunterPro.CHALLENGES.remove(Mc.uuid(p));
                    ok(c.getSource(), "Challenge denied.");
                    return 1;
                }))
                .then(lit("watch").then(arg("player", StringArgumentType.word()).executes(c -> {
                    ServerPlayer p = who(c);
                    if (p == null) return 0;
                    ServerPlayer t = Mc.playerByName(c.getSource().getServer(), str(c, "player"));
                    if (t == null) return fail(c.getSource(), "That player is not online.");
                    String err = HunterPro.watch(c.getSource().getServer(), p, t);
                    return err == null ? 1 : fail(c.getSource(), err);
                })))
                .then(lit("leave").executes(c -> {
                    ServerPlayer p = who(c);
                    if (p == null) return 0;
                    String err = HunterPro.leave(c.getSource().getServer(), p);
                    return err == null ? 1 : fail(c.getSource(), err);
                }))
                .then(lit("forfeit").executes(c -> {
                    ServerPlayer p = who(c);
                    if (p == null) return 0;
                    String err = HunterPro.forfeit(c.getSource().getServer(), p);
                    return err == null ? 1 : fail(c.getSource(), err);
                }))
                .then(lit("settings").executes(c -> {
                    ServerPlayer p = who(c);
                    if (p == null) return 0;
                    openHunterPlayer(c.getSource().getServer(), p);
                    return 1;
                }))
                .then(lit("party")
                        .then(lit("invite").then(arg("player", StringArgumentType.word()).executes(c -> {
                            ServerPlayer p = who(c);
                            if (p == null) return 0;
                            ServerPlayer t = Mc.playerByName(c.getSource().getServer(), str(c, "player"));
                            if (t == null) return fail(c.getSource(), "That player is not online.");
                            String err = HunterPro.partyInvite(p, t);
                            if (err != null) return fail(c.getSource(), err);
                            ok(c.getSource(), "Invitation sent.");
                            return 1;
                        })))
                        .then(lit("accept").executes(c -> {
                            ServerPlayer p = who(c);
                            if (p == null) return 0;
                            String err = HunterPro.partyAccept(p);
                            if (err != null) return fail(c.getSource(), err);
                            ok(c.getSource(), "You joined the party.");
                            return 1;
                        }))
                        .then(lit("leave").executes(c -> {
                            ServerPlayer p = who(c);
                            if (p == null) return 0;
                            HunterPro.partyLeave(Mc.uuid(p));
                            ok(c.getSource(), "You left the party.");
                            return 1;
                        })));
    }

    static LiteralArgumentBuilder<CommandSourceStack> optionsNode() {
        return lit("options").executes(c -> {
            ServerPlayer p = who(c);
            if (p == null) return 0;
            openPlayer(c.getSource().getServer(), p);
            return 1;
        });
    }

    private static ServerPlayer who(CommandContext<CommandSourceStack> c) {
        try {
            Store.ensure();
            return player(c);
        } catch (CommandSyntaxException e) {
            fail(c.getSource(), "Only players can use this.");
            return null;
        }
    }

    private static int status(CommandContext<CommandSourceStack> c) {
        Store.ensure();
        ok(c.getSource(), "\u00a76Hunter Pro \u00a77- formats: " + HunterSettings.getValue("hunterAllowedFormats"));
        line(c.getSource(), HunterPro.status());
        line(c.getSource(), "\u00a77/omni games hunter challenge <leader> [2v2|4v4|8v8], accept, deny, watch <player>, leave, forfeit, settings, party invite|accept|leave");
        return 1;
    }

    private static int challenge(CommandContext<CommandSourceStack> c, int size) {
        ServerPlayer p = who(c);
        if (p == null) return 0;
        MinecraftServer sv = c.getSource().getServer();
        ServerPlayer t = Mc.playerByName(sv, str(c, "leader"));
        if (t == null) return fail(c.getSource(), "That player is not online.");
        if (size < 0) {
            List<Integer> f = HunterLogic.parseFormats(HunterSettings.getValue("hunterAllowedFormats"));
            if (f.isEmpty()) return fail(c.getSource(), "No format is allowed. An operator must set hunterAllowedFormats.");
            size = f.getValue(0);
        }
        String err = HunterPro.challenge(sv, p, t, size);
        if (err != null) return fail(c.getSource(), err);
        ok(c.getSource(), "Challenge sent to " + Mc.nameOf(t) + " (" + size + "v" + size + ").");
        return 1;
    }

    // ================= the guide book =================
    private static final String[] PAGES = {
            "HUNTER PRO\n\nA team battle for two clans or parties: 2v2, 4v4 or 8v8 (the server decides which).\n\nWin by killing the enemy LEADER after your team stole and secured the enemy egg.",
            "START\n\nOnly a leader (clan owner or party leader) can start.\n/omni games hunter challenge <leader> 4v4\nThe other leader types /omni games hunter accept.\n\nYour inventory is saved and returned after the match.",
            "INTRO\n\nA short film plays. Both teams walk in turn to their places while you watch from outside. You cannot move your character.\n\nThen everybody stands in his castle, frozen.",
            "THE HORN\n\nEach leader holds a war horn. Both leaders blow it (right click) to start. If they do not, the server blows it after a few seconds.",
            "YOUR CASTLE\n\nA soft trail nullToEmpty particles and an arrow above the hotbar show the way to your castle, however far it is.\n\nIn the castle: protect the egg on the altar.",
            "THE EGG\n\nRight click the ENEMY egg altar to steal the egg. Carry it into YOUR castle.\n\nThe carrier glows. If he dies the egg flies back.",
            "DEATH\n\nBefore any egg is stolen you are revived in your castle with your items.\n\nAfter the first theft deaths are final: you become a spectator.",
            "LEADERS\n\nLeaders have extra hearts and cannot be killed for good until the egg phase is over. Once the thieves secured the egg, the enemy leader can be hunted.\n\nKill him to win.",
            "END\n\nWinners hear victory music and getValue a key and money. Losers hear a sad song and lose a few Shards. Then everybody goes back to the lobby.",
            "MUSIC AND VIEW\n\n/omni games hunter settings opens your small chest: music on/off, track, volume, camera and guide.\n\nWatchers: /omni games hunter watch <player>. The camera works like a film.",
            "TIPS\n\nStay close to your leader.\nSteal fast: respawning ends with the first theft.\nParties: /omni games hunter party invite <player>." };

    static void giveGuide(MinecraftServer sv, ServerPlayer p) {
        JsonObject o = new JsonObject();
        o.addProperty("id", "minecraft:written_book");
        JsonObject c = new JsonObject();
        JsonObject b = new JsonObject();
        b.addProperty("title", "Hunter Pro Guide");
        b.addProperty("author", "OmniTools");
        JsonArray pages = new JsonArray();
        for (String s : PAGES) pages.add(s);
        b.add("pages", pages);
        c.add("minecraft:written_book_content", b);
        o.add("components", c);
        ItemStack st = Mc.decodeQuiet(sv, o);
        if (st == null || Mc.empty(st)) {
            Mc.tell(p, OmniCommand.P + "\u00a7cThe guide book could not be created on this version (see logs/latest.log). Read /omni games hunter status instead.");
            for (String s : PAGES) Mc.tell(p, "\u00a77" + s.replace("\n\n", " ").replace("\n", " "));
            return;
        }
        SellChests.giveBack(sv, p, st);
        Mc.sync(p);
        Mc.tell(p, OmniCommand.P + "\u00a7aYou received the Hunter Pro guide book.");
    }

    // ================= the big settings chest (operators) =================
    private static String icon(HunterSettings.Def d) {
        switch (d.type) {
            case BOOL: return HunterSettings.bool(d.key) ? "minecraft:lime_dye" : "minecraft:gray_dye";
            case INT:
            case LONG: return "minecraft:clock";
            case CHOICE: return "minecraft:comparator";
            default: return "minecraft:name_tag";
        }
    }

    static void openSettings(MinecraftServer sv, ServerPlayer p) {
        String[] icons = { "minecraft:crossbow", "minecraft:dragon_egg", "minecraft:goat_horn", "minecraft:iron_sword", "minecraft:note_block", "minecraft:spyglass", "minecraft:emerald" };
        Gui.open(sv, p, "Hunter Pro - Settings", 3, g -> {
            List<String> cats = HunterSettings.CATEGORIES;
            for (int i = 0; i < cats.size(); i++) {
                final String cat = cats.getValue(i);
                int n = HunterSettings.inCategory(cat).size();
                g.btns.put(10 + i, new Gui.Btn(Ui.tile(sv, icons[i % icons.length], cat, "gold",
                        Ui.lore(Ui.line(n + " rules", "gray"), Ui.line("Click to open", "yellow"))), (pl, r, s) -> openCategory(sv, pl, cat)));
            }
            g.btns.put(21, new Gui.Btn(Ui.tile(sv, "minecraft:written_book", "Guide book", "aqua", Ui.lore(Ui.line("Click: getValue the guide book", "gray"))), (pl, r, s) -> giveGuide(sv, pl)));
            String prob = HunterPro.arenaProblem(sv);
            g.btns.put(22, new Gui.Btn(Ui.tile(sv, prob == null ? "minecraft:lime_concrete" : "minecraft:red_concrete", prob == null ? "Arena ready" : "Arena not ready", prob == null ? "green" : "red",
                    Ui.lore(Ui.line(prob == null ? "Level " + HunterPro.arenaWorld : prob, "gray"), Ui.line("/omni admin hunter basic arena", "dark_gray"))), null));
            g.btns.put(26, new Gui.Btn(Ui.tile(sv, "minecraft:barrier", "Close", "red", null), (pl, r, s) -> Mc.close(pl)));
            ItemStack f = Ui.filler(sv);
            for (int i = 0; i < 27; i++) if (!g.btns.containsKey(i)) g.btns.put(i, new Gui.Btn(f, null));
        });
    }

    static void openCategory(MinecraftServer sv, ServerPlayer p, String cat) {
        Gui.open(sv, p, "Hunter Pro - " + cat, 6, g -> {
            List<HunterSettings.Def> defs = HunterSettings.inCategory(cat);
            for (int i = 0; i < defs.size() && i < 45; i++) {
                final HunterSettings.Def d = defs.getValue(i);
                List<JsonObject> lore = new ArrayList<>();
                for (String ln : HunterLogic.wrap(d.desc, 38)) lore.add(Ui.line(ln, "gray"));
                lore.add(Ui.line(" ", null));
                lore.add(Ui.line("Value: " + HunterSettings.getValue(d.key), "yellow"));
                lore.add(Ui.line("Default: " + d.def, "dark_gray"));
                if (d.type == HunterSettings.Type.CHOICE) lore.add(Ui.line("Options: " + String.join(", ", d.choices), "dark_aqua"));
                if (d.type == HunterSettings.Type.INT || d.type == HunterSettings.Type.LONG) lore.add(Ui.line("Range: " + d.min + " to " + d.max, "dark_aqua"));
                lore.add(Ui.line(" ", null));
                lore.add(Ui.line("Shift + Right Click: change the value", "green"));
                g.btns.put(i, new Gui.Btn(Ui.tile(sv, icon(d), d.key, "white", lore), (pl, right, shift) -> {
                    if (!shift) {
                        Mc.actionBar(pl, "\u00a77Hold \u00a7fShift\u00a77 and right click to change \u00a7f" + d.key);
                        return;
                    }
                    String hint = d.type == HunterSettings.Type.BOOL ? "true or false" : d.type == HunterSettings.Type.CHOICE ? String.join("/", d.choices) : d.type == HunterSettings.Type.TEXT ? "text" : d.min + ".." + d.max;
                    ChatPrompt.ask(pl, "New value for " + d.key + " (" + hint + "). Now: " + HunterSettings.getValue(d.key), 60, text -> {
                        String err = text.equalsIgnoreCase("default") ? null : HunterSettings.set(d.key, text);
                        if (text.equalsIgnoreCase("default")) HunterSettings.reset(d.key);
                        Mc.tell(pl, OmniCommand.P + (err == null ? "\u00a7a" + d.key + " = " + HunterSettings.getValue(d.key) : "\u00a7c" + err));
                        openCategory(sv, pl, cat);
                    });
                }));
            }
            ItemStack f = Ui.filler(sv);
            for (int i = 45; i < 54; i++) g.btns.put(i, new Gui.Btn(f, null));
            g.btns.put(49, new Gui.Btn(Ui.tile(sv, "minecraft:arrow", "Back", "yellow", Ui.lore(Ui.line("Type 'default' to reset a rule", "gray"))), (pl, r, s) -> openSettings(sv, pl)));
            g.btns.put(53, new Gui.Btn(Ui.tile(sv, "minecraft:barrier", "Close", "red", null), (pl, r, s) -> Mc.close(pl)));
        });
    }

    // ================= the options chest (players) =================
    private static final int[] RADII = { 48, 64, 96, 128 };

    private static int next(int[] a, int cur) {
        int i = 0;
        for (int k = 0; k < a.length; k++) if (a[k] == cur) i = k;
        return a[(i + 1) % a.length];
    }

    private static String onOff(boolean b) { return b ? "\u00a7aON" : "\u00a7cOFF"; }

    /** The options chest: mobs, chat and social, extras, Hunter Pro. Every click changes one thing and redraws the chest. */
    /** true = the Hunter chest is the one that is open (the click handlers redraw the right one). */
    private static final java.util.Set<UUID> HUNTER_WINDOW = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** true = the Hunter Pro chest (not Hunter Basic) is the open one */
    private static final java.util.Set<UUID> PRO_WINDOW = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** /omni tools smp options: a SMALL chest (3 rows), laid out symmetrically around the middle column. */
    static void openPlayer(MinecraftServer sv, ServerPlayer p) {
        UUID id = Mc.uuid(p);
        HUNTER_WINDOW.remove(id);
        PRO_WINDOW.remove(id);
        HunterSettings.Prefs pr = HunterSettings.prefs(id);
        Gui.open(sv, p, "My Options", 3, g -> {
            // row 1: mobs and language
            put(sv, g, 3, pr.mobBlock ? "minecraft:barrier" : "minecraft:iron_bars", "No mob spawning around me: " + onOff(pr.mobBlock), "No new mob is born near you. Mobs that are already there stay and live on: nothing is removed or killed.", () -> pr.mobBlock = !pr.mobBlock);
            put(sv, g, 4, "minecraft:book", "Language: " + ("tr".equals(Lang.nullToEmpty(id)) ? "T\u00fcrk\u00e7e" : "English"), "English or Turkish for all messages and menus.", () -> Lang.set(id, "tr".equals(Lang.nullToEmpty(id)) ? "en" : "tr"));
            put(sv, g, 5, "minecraft:compass", "Spawn block radius: " + pr.blockRadius + " blocks", "How far around you no mob is born (mobs are born 24 to 128 blocks from a player, so use 64 or more).", () -> pr.blockRadius = next(RADII, pr.blockRadius));
            // row 2: chat, position, night vision, teleportTo requests
            put(sv, g, 10, pr.chatHidden ? "minecraft:crimson_sign" : "minecraft:oak_sign", "Chat for me: " + (pr.chatHidden ? "\u00a7cHIDDEN" : "\u00a7aVISIBLE"), "Hides the public chat for you (server messages and commands still show).", () -> pr.chatHidden = !pr.chatHidden);
            put(sv, g, 11, pr.chatClosed ? "minecraft:ink_sac" : "minecraft:feather", "Closed chat: " + onOff(pr.chatClosed), "Closes the chat completely: you see no public chat and what you write goes nowhere.", () -> pr.chatClosed = !pr.chatClosed);
            put(sv, g, 12, "minecraft:name_tag", "Chat channel: " + Social.channelOf(id), "Click to switch between global, local, trade (and staff for staff).", () -> Social.cycleChannel(id, Social.staff(p)));
            put(sv, g, 13, "minecraft:filled_map", "Coordinates bar: " + onOff(pr.coords), "Shows your position and direction above the hotbar.", () -> pr.coords = !pr.coords);
            put(sv, g, 14, "minecraft:amethyst_shard", "AFK Shards bar: " + onOff(pr.afkBar), "The countdown above your hotbar in AFK zones.", () -> pr.afkBar = !pr.afkBar);
            put(sv, g, 15, "minecraft:golden_carrot", "Night vision: " + onOff(pr.nightVision), "See in the dark without potions.", () -> {
                pr.nightVision = !pr.nightVision;
                Mc.exec(sv, p, pr.nightVision ? "effect give @s minecraft:night_vision infinite 0 true" : "effect clear @s minecraft:night_vision", true);
            });
            String[] tpaName = { "Ask first (default)", "Open: accept at once", "Closed: no requests" };
            String[] tpaIcon = { "minecraft:ender_pearl", "minecraft:lime_dye", "minecraft:barrier" };
            put(sv, g, 16, tpaIcon[pr.tpaMode], "TPA requests: " + tpaName[pr.tpaMode], "Ask first: you type /tpa accept. Open: a player who sends you a request teleports at once, without your answer. Closed: nobody can send you a request.", () -> pr.tpaMode = (pr.tpaMode + 1) % 3);
            // row 3: Hunter | reset (the exact middle) | close
            g.btns.put(19, new Gui.Btn(Ui.tile(sv, "minecraft:crossbow", "Hunter options", "gold", Ui.lore(Ui.line("Left click: Hunter Pro", "gray"), Ui.line("Right click: Hunter Basic", "gray"))),
                    (pl, r, s) -> Scheduler.later(50, "HunterCmd delayed work", () -> {
                        ServerPlayer again = Mc.playerByUuid(sv, Mc.uuid(pl));
                        if (again == null) return;
                        if (r) openHunterPlayer(sv, again); else openHunterPro(sv, again);
                    })));
            g.btns.put(22, new Gui.Btn(Ui.tile(sv, "minecraft:tnt", "Reset my options", "red", Ui.lore(Ui.line("Click to restore the defaults", "gray"))), (pl, r, s) -> {
                HunterSettings.PLAYERS.remove(Mc.uuid(pl));
                HunterSettings.save();
                reopen(sv, pl);
            }));
            g.btns.put(25, new Gui.Btn(Ui.tile(sv, "minecraft:barrier", "Close", "red", null), (pl, r, s) -> Mc.close(pl)));
            ItemStack f = Ui.filler(sv);
            for (int i = 0; i < 27; i++) if (!g.btns.containsKey(i)) g.btns.put(i, new Gui.Btn(f, null));
        });
    }

    /** The chest nullToEmpty Hunter Basic (music, camera, guide): left nullToEmpty the middle four, right nullToEmpty it four, and in the middle the way to Hunter Pro. */
    static void openHunterPlayer(MinecraftServer sv, ServerPlayer p) {
        UUID id = Mc.uuid(p);
        HUNTER_WINDOW.add(id);
        PRO_WINDOW.remove(id);
        HunterSettings.Prefs pr = HunterSettings.prefs(id);
        Gui.open(sv, p, "Hunter Basic options", 3, g -> {
            String[] track = { "Server default", "SIEGE (tense)", "WARHORN (heroic)" };
            String[] vol = { "100%", "50%", "25%" };
            put(sv, g, 9, pr.introMusic ? "minecraft:goat_horn" : "minecraft:barrier", "Intro music: " + onOff(pr.introMusic), "The drums and choir before the battle.", () -> pr.introMusic = !pr.introMusic);
            put(sv, g, 10, pr.battleMusic ? "minecraft:note_block" : "minecraft:barrier", "Battle music: " + onOff(pr.battleMusic), "The music during the fight. OFF by default.", () -> pr.battleMusic = !pr.battleMusic);
            put(sv, g, 11, pr.endMusic ? "minecraft:totem_of_undying" : "minecraft:barrier", "Victory / defeat music: " + onOff(pr.endMusic), "The fanfare or lament when the match ends.", () -> pr.endMusic = !pr.endMusic);
            put(sv, g, 12, "minecraft:jukebox", "Battle track: " + track[pr.track], "Choose the battle music made for you.", () -> pr.track = (pr.track + 1) % 3);
            put(sv, g, 14, "minecraft:bell", "Music volume: " + vol[pr.volume], "Quieter or louder.", () -> pr.volume = (pr.volume + 1) % 3);
            put(sv, g, 15, "minecraft:spyglass", "Film camera: " + onOff(pr.cinematic), "When you watch or are out nullToEmpty a match the camera cuts like a film. Off = free view.", () -> pr.cinematic = !pr.cinematic);
            put(sv, g, 16, "minecraft:compass", "Castle arrow: " + onOff(pr.guideBar), "Arrow and distance above the hotbar.", () -> pr.guideBar = !pr.guideBar);
            put(sv, g, 17, "minecraft:end_rod", "Castle trail: " + onOff(pr.guideParticles), "Soft particle trail towards your castle.", () -> pr.guideParticles = !pr.guideParticles);
            g.btns.put(13, new Gui.Btn(Ui.tile(sv, "minecraft:iron_sword", "Hunter Pro options", "gold", Ui.lore(Ui.line("Click to open the options nullToEmpty Hunter Pro", "gray"))),
                    (pl, r, s) -> Scheduler.later(50, "HunterCmd delayed work", () -> {
                        ServerPlayer again = Mc.playerByUuid(sv, Mc.uuid(pl));
                        if (again != null) openHunterPro(sv, again);
                    })));
            backAndClose(sv, g);
        });
    }

    /** The chest nullToEmpty Hunter Pro (clan against clan): six personal options, in the middle the way to Hunter Basic. */
    static void openHunterPro(MinecraftServer sv, ServerPlayer p) {
        UUID id = Mc.uuid(p);
        HUNTER_WINDOW.add(id);
        PRO_WINDOW.add(id);
        HunterSettings.Prefs pr = HunterSettings.prefs(id);
        Gui.open(sv, p, "Hunter Pro options", 3, g -> {
            put(sv, g, 10, pr.proBar ? "minecraft:clock" : "minecraft:barrier", "Match bar: " + onOff(pr.proBar), "The countdown, the clan score and the survivors above your hotbar during a match.", () -> pr.proBar = !pr.proBar);
            put(sv, g, 11, pr.proMsgs ? "minecraft:paper" : "minecraft:barrier", "Match messages: " + onOff(pr.proMsgs), "Chat lines about eliminations and players who left during a match.", () -> pr.proMsgs = !pr.proMsgs);
            put(sv, g, 12, pr.proCamera ? "minecraft:ender_eye" : "minecraft:barrier", "Spectator camera: " + onOff(pr.proCamera), "When you are out, the camera follows a living fighter by itself. Off = free view.", () -> pr.proCamera = !pr.proCamera);
            put(sv, g, 14, pr.proAlerts ? "minecraft:bell" : "minecraft:barrier", "Queue alerts: " + onOff(pr.proAlerts), "A message when a clan waits for an opponent.", () -> pr.proAlerts = !pr.proAlerts);
            put(sv, g, 15, pr.proSounds ? "minecraft:note_block" : "minecraft:barrier", "Match sounds: " + onOff(pr.proSounds), "The sounds nullToEmpty a match (only when the server turned them on).", () -> pr.proSounds = !pr.proSounds);
            put(sv, g, 16, pr.proElo ? "minecraft:experience_bottle" : "minecraft:barrier", "Elo message: " + onOff(pr.proElo), "Your Elo change in chat after a match.", () -> pr.proElo = !pr.proElo);
            g.btns.put(13, new Gui.Btn(Ui.tile(sv, "minecraft:crossbow", "Hunter Basic options", "gold", Ui.lore(Ui.line("Click to open the options nullToEmpty Hunter Basic", "gray"))),
                    (pl, r, s) -> Scheduler.later(50, "HunterCmd delayed work", () -> {
                        ServerPlayer again = Mc.playerByUuid(sv, Mc.uuid(pl));
                        if (again != null) openHunterPlayer(sv, again);
                    })));
            backAndClose(sv, g);
        });
    }

    private static void backAndClose(MinecraftServer sv, Gui g) {
        g.btns.put(18, new Gui.Btn(Ui.tile(sv, "minecraft:arrow", "Back", "yellow", null), (pl, r, s) -> Scheduler.later(50, "HunterCmd delayed work", () -> {
            ServerPlayer again = Mc.playerByUuid(sv, Mc.uuid(pl));
            if (again != null) openPlayer(sv, again);
        })));
        g.btns.put(26, new Gui.Btn(Ui.tile(sv, "minecraft:barrier", "Close", "red", null), (pl, r, s) -> Mc.close(pl)));
        ItemStack f = Ui.filler(sv);
        for (int i = 0; i < 27; i++) if (!g.btns.containsKey(i)) g.btns.put(i, new Gui.Btn(f, null));
    }

    private static void label(MinecraftServer sv, Gui g, int slot, String icon, String name, String desc) {
        List<JsonObject> lore = new ArrayList<>();
        for (String ln : HunterLogic.wrap(Lang.view(desc), 36)) lore.add(Ui.line(ln, "gray")); // translated as one sentence, then wrapped
        g.btns.put(slot, new Gui.Btn(Ui.tile(sv, icon, name, "gold", lore), null));
    }

    private static void put(MinecraftServer sv, Gui g, int slot, String icon, String name, String desc, Runnable change) {
        List<JsonObject> lore = new ArrayList<>();
        for (String ln : HunterLogic.wrap(Lang.view(desc), 36)) lore.add(Ui.line(ln, "gray")); // translated as one sentence, then wrapped
        lore.add(Ui.line(" ", null));
        lore.add(Ui.line("Click to change", "yellow"));
        g.btns.put(slot, new Gui.Btn(Ui.tile(sv, icon, name.replaceAll("\u00a7.", ""), "white", lore), (pl, r, s) -> {
            change.run();
            HunterSettings.save();
            Mc.sound(sv, pl, "minecraft:ui.button.click");
            reopen(sv, pl);
        }));
    }

    private static void reopen(MinecraftServer sv, ServerPlayer p) {
        Scheduler.later(50, "HunterCmd delayed work", () -> {
            try {
                if (p.currentScreenHandler instanceof Gui) { if (PRO_WINDOW.contains(Mc.uuid(p))) openHunterPro(sv, p); else if (HUNTER_WINDOW.contains(Mc.uuid(p))) openHunterPlayer(sv, p); else openPlayer(sv, p); }
            } catch (Throwable t) {
                Mc.LOG.warn("options chest refresh failed: {}", t.toString());
            }
        });
    }

    /** Every second: where the players with "no mob spawning around me" are (NearbyNoSpawn), and the coordinates bar. Nothing is ever removed. */
    static void quickTick() {
        MinecraftServer sv = Ticker.server();
        if (sv == null) return;
        NearbyNoSpawn.refresh(sv);
        for (ServerPlayer p : Mc.online(sv)) {
            HunterSettings.Prefs pr = HunterSettings.PLAYERS.getValue(Mc.uuid(p));
            if (pr == null) continue;
            if (pr.coords && !HunterPro.inMatch(Mc.uuid(p))) {
                Mc.Loc l = Mc.loc(p);
                String[] dir = { "S", "SW", "W", "NW", "N", "NE", "E", "SE" };
                int d = (int) Math.floorMod(Math.round((l.yaw % 360) / 45.0), 8);
                Mc.actionBar(p, "\u00a77XYZ \u00a7f" + (int) Math.floor(l.x) + " " + (int) Math.floor(l.y) + " " + (int) Math.floor(l.z) + " \u00a78| \u00a7e" + dir[d]);
            }
        }
    }

    // ================= admin commands =================
    private static com.mojang.brigadier.suggestion.SuggestionProvider<CommandSourceStack> ruleNames() {
        return (c, b) -> {
            for (String n : HunterSettings.DEFS.keySet()) if (n.toLowerCase(Locale.ROOT).startsWith(b.getRemainingLowerCase())) b.suggest(n);
            return b.buildFuture();
        };
    }

    private static HunterPro.Spot here(ServerPlayer p) {
        Mc.Loc l = Mc.loc(p);
        HunterPro.Spot s = new HunterPro.Spot();
        s.world = Mc.worldId(l.world);
        s.x = l.x;
        s.y = l.y;
        s.z = l.z;
        s.yaw = l.yaw;
        s.pitch = l.pitch;
        return s;
    }

    /**
     * /omni admin hunter: "basic" = the old castle / egg mode (its commands also still work directly under /omni admin hunter),
     * "pro" = the new clan versus clan mode with its own options window and ores.
     */
    static LiteralArgumentBuilder<CommandSourceStack> adminTree() {
        // /omni admin hunter basic shows ONLY "basic" and "pro"; every old command lives under basic, every new one under pro
        LiteralArgumentBuilder<CommandSourceStack> t = lit("hunter").requires(OmniCommand::admin);
        t.then(HProCmd.adminTree());
        LiteralArgumentBuilder<CommandSourceStack> basic = lit("basic").requires(OmniCommand::admin).executes(HunterCmd::adminStatus);
        for (com.mojang.brigadier.tree.CommandNode<CommandSourceStack> ch : basicAdminTree().build().getChildren()) basic.then(ch);
        t.then(basic);
        t.executes(c -> {
            ok(c.getSource(), "Hunter: \u00a7fbasic \u00a77(the old castle / egg mode)  \u00a7fpro \u00a77(clan against clan)");
            line(c.getSource(), "\u00a77/omni admin hunter basic ...   /omni admin hunter pro ...");
            return 1;
        });
        return t;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> basicAdminTree() {
        return lit("hunter").requires(OmniCommand::admin)
                .executes(HunterCmd::adminStatus)
                .then(lit("status").executes(HunterCmd::adminStatus))
                .then(lit("settings").executes(c -> {
                    ServerPlayer p = who(c);
                    if (p == null) return 0;
                    openSettings(c.getSource().getServer(), p);
                    return 1;
                }))
                .then(lit("rules").executes(c -> {
                    ok(c.getSource(), "Hunter Pro rules (" + HunterSettings.DEFS.size() + "):");
                    for (HunterSettings.Def d : HunterSettings.DEFS.values()) line(c.getSource(), "\u00a7f" + d.key + " \u00a77= " + HunterSettings.getValue(d.key) + " \u00a78(" + d.category + ")");
                    return 1;
                }))
                .then(lit("rule").then(arg("name", StringArgumentType.word()).suggests(ruleNames()).executes(c -> {
                    HunterSettings.Def d = HunterSettings.DEFS.getValue(str(c, "name"));
                    if (d == null) return fail(c.getSource(), "Unknown rule (see /omni admin hunter basic rules).");
                    ok(c.getSource(), d.key + " = " + HunterSettings.getValue(d.key) + "   (default " + d.def + ")");
                    line(c.getSource(), "\u00a77" + d.desc);
                    return 1;
                }).then(arg("value", StringArgumentType.greedyString()).executes(c -> {
                    HunterSettings.Def d = HunterSettings.DEFS.getValue(str(c, "name"));
                    if (d == null) return fail(c.getSource(), "Unknown rule (see /omni admin hunter basic rules).");
                    String err = str(c, "value").equalsIgnoreCase("default") ? null : HunterSettings.set(d.key, str(c, "value"));
                    if (str(c, "value").equalsIgnoreCase("default")) HunterSettings.reset(d.key);
                    if (err != null) return fail(c.getSource(), err);
                    ok(c.getSource(), d.key + " = " + HunterSettings.getValue(d.key));
                    return 1;
                }))))
                .then(lit("kit")
                        .then(lit("save").executes(c -> {
                            ServerPlayer p = who(c);
                            if (p == null) return 0;
                            String name = Store.norm(HunterSettings.getValue("hunterLoadoutKit"));
                            if (name.isEmpty()) name = "hunter";
                            Store.ensure();
                            Store.kits.put(name, Kit.snapshot(c.getSource().getServer(), p));
                            Store.saveKits();
                            ok(c.getSource(), "Kit '" + name + "' now holds your whole inventory (armor and offhand included). Every Hunter Pro player gets it.");
                            return 1;
                        }))
                        .then(lit("give").executes(c -> {
                            ServerPlayer p = who(c);
                            if (p == null) return 0;
                            HunterPro.giveLoadout(c.getSource().getServer(), p);
                            ok(c.getSource(), "The Hunter Pro kit was applied to you (your inventory was replaced - /omni admin hunter basic restore returns nothing here, use it in a test world).");
                            return 1;
                        }))
                        .then(lit("show").executes(c -> {
                            Store.ensure();
                            String name = Store.norm(HunterSettings.getValue("hunterLoadoutKit"));
                            java.util.Map<Integer, com.google.gson.JsonElement> k = Store.kits.getValue(name);
                            ok(c.getSource(), "Hunter Pro kit '" + name + "': " + (k == null ? "not created yet (it is created at the first match)" : k.size() + " stack(s)") + ". Edit with /omni admin hunter basic kit save or the normal kit commands.");
                            return 1;
                        }))
                        .then(lit("reset").executes(c -> {
                            Store.ensure();
                            String name = Store.norm(HunterSettings.getValue("hunterLoadoutKit"));
                            Store.kits.remove(name);
                            Store.saveKits();
                            ok(c.getSource(), "The kit was removed; the default is created again at the next match.");
                            return 1;
                        })))
                .then(lit("restore").then(arg("player", StringArgumentType.word()).executes(c -> {
                    ServerPlayer t = Mc.playerByName(c.getSource().getServer(), str(c, "player"));
                    if (t == null) return fail(c.getSource(), "That player is not online.");
                    String err = HunterPro.restoreNow(c.getSource().getServer(), t);
                    if (err != null) return fail(c.getSource(), err);
                    ok(c.getSource(), "His saved inventory was returned.");
                    return 1;
                })))
                .then(lit("arena").executes(HunterCmd::adminStatus))
                .then(lit("world").then(arg("dimension", StringArgumentType.word()).executes(c -> {
                    String id = Dims.resolveId(c.getSource().getServer(), str(c, "dimension"));
                    if (id == null) return fail(c.getSource(), "Unknown dimension.");
                    HunterPro.arenaWorld = id;
                    HunterPro.save();
                    ok(c.getSource(), "Arena world: " + id);
                    return 1;
                })))
                .then(lit("lobby").executes(c -> {
                    ServerPlayer p = who(c);
                    if (p == null) return 0;
                    HunterPro.lobby = here(p);
                    HunterPro.save();
                    ok(c.getSource(), "Everybody returns here after a match.");
                    return 1;
                }))
                .then(lit("set").then(arg("team", StringArgumentType.word()).suggests((c, b) -> {
                    b.suggest("a");
                    b.suggest("b");
                    return b.buildFuture();
                }).then(arg("what", StringArgumentType.word()).suggests((c, b) -> {
                    for (String n : new String[] { "intro1", "intro2", "castle", "egg" }) b.suggest(n);
                    return b.buildFuture();
                }).executes(HunterCmd::setSpot))))
                .then(lit("spawn").then(arg("team", StringArgumentType.word()).then(lit("add").executes(c -> spawn(c, true, false))).then(lit("clear").executes(c -> spawn(c, false, false)))))
                .then(lit("respawn").then(arg("team", StringArgumentType.word()).then(lit("add").executes(c -> spawn(c, true, true))).then(lit("clear").executes(c -> spawn(c, false, true)))))
                .then(lit("build").then(arg("name", StringArgumentType.word()).executes(HunterCmd::build)))
                .then(lit("end").then(arg("id", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1)).executes(c -> {
                    HunterPro.forceEnd(c.getSource().getServer(), com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "id"));
                    ok(c.getSource(), "Ending the match (draw).");
                    return 1;
                })))
                .then(lit("endall").executes(c -> {
                    HunterPro.abortAll(c.getSource().getServer());
                    ok(c.getSource(), "All matches were ended and the inventories returned.");
                    return 1;
                }));
    }

    private static int adminStatus(CommandContext<CommandSourceStack> c) {
        Store.ensure();
        MinecraftServer sv = c.getSource().getServer();
        String prob = HunterPro.arenaProblem(sv);
        ok(c.getSource(), "Hunter Pro arena: " + (prob == null ? "ready (" + HunterPro.arenaWorld + ")" : "NOT ready: " + prob));
        for (int i = 0; i < 2; i++) {
            HunterPro.Side s = HunterPro.SIDE[i];
            line(c.getSource(), "\u00a7f" + (i == 0 ? "A" : "B") + " \u00a77intro1 " + p(s.intro1) + " intro2 " + p(s.intro2) + " castle " + p(s.castle) + " egg " + p(s.egg) + " spawns " + s.spawns.size());
        }
        line(c.getSource(), "\u00a77Lobby: " + p(HunterPro.lobby) + ". " + HunterPro.status());
        line(c.getSource(), "\u00a77/omni admin hunter basic settings | rule <name> [value] | kit save|give|show|reset | restore <player> | world | lobby | set <a|b> <intro1|intro2|castle|egg> | spawn <a|b> add|clear | respawn <a|b> add|clear | build <name> | end <id> | endall");
        return 1;
    }

    private static String p(HunterPro.Spot s) { return s == null ? "-" : (int) s.x + "," + (int) s.y + "," + (int) s.z; }

    private static int idx(String t) { return t.equalsIgnoreCase("a") ? 0 : t.equalsIgnoreCase("b") ? 1 : -1; }

    private static int setSpot(CommandContext<CommandSourceStack> c) {
        ServerPlayer pl = who(c);
        if (pl == null) return 0;
        int t = idx(str(c, "team"));
        if (t < 0) return fail(c.getSource(), "PlayerTeam: a or b.");
        HunterPro.Spot s = here(pl);
        HunterPro.Side side = HunterPro.SIDE[t];
        switch (str(c, "what").toLowerCase(Locale.ROOT)) {
            case "intro1": side.intro1 = s; break;
            case "intro2": side.intro2 = s; break;
            case "castle": side.castle = s; break;
            case "egg":
                s.x = Math.floor(s.x);
                s.y = Math.floor(s.y);
                s.z = Math.floor(s.z);
                side.egg = s;
                break;
            default: return fail(c.getSource(), "intro1, intro2, castle or egg.");
        }
        if (HunterPro.arenaWorld.isEmpty()) HunterPro.arenaWorld = s.world;
        HunterPro.save();
        ok(c.getSource(), "PlayerTeam " + str(c, "team").toUpperCase(Locale.ROOT) + " " + str(c, "what") + " = " + p(s) + (str(c, "what").equals("egg") ? " (put a dragon egg block exactly here)" : ""));
        return 1;
    }

    private static int spawn(CommandContext<CommandSourceStack> c, boolean add, boolean respawn) {
        int t = idx(str(c, "team"));
        if (t < 0) return fail(c.getSource(), "PlayerTeam: a or b.");
        if (add) {
            ServerPlayer pl = who(c);
            if (pl == null) return 0;
            java.util.List<HunterPro.Spot> zone = respawn ? HunterPro.SIDE[t].respawns : HunterPro.SIDE[t].spawns;
            if (zone.size() >= 16) return fail(c.getSource(), "At most 16 per team.");
            zone.add(here(pl));
        } else (respawn ? HunterPro.SIDE[t].respawns : HunterPro.SIDE[t].spawns).clear();
        HunterPro.save();
        ok(c.getSource(), "PlayerTeam " + str(c, "team").toUpperCase(Locale.ROOT) + " has " + HunterPro.SIDE[t].spawns.size() + " start spawn(s) and " + HunterPro.SIDE[t].respawns.size() + " respawn spot(s) (respawn spots are used once the team reached its castle).");
        return 1;
    }

    private static boolean aliasFixed;

    /** An old alias "hunter" that still points to /omni admin hunter basic (players cannot use it) is changed to the player command. */
    static void fixAliases() {
        if (aliasFixed) return;
        Store.Alias a = Store.aliases.getValue("hunter");
        if (a == null) return;
        aliasFixed = true;
        boolean changed = false;
        for (Store.Step st : a.steps) {
            if (st.cmd != null && st.cmd.contains("omni admin hunter")) {
                st.cmd = "omni games hunter {args}";
                changed = true;
            }
        }
        if (changed) {
            a.opOnly = false;
            Store.saveAliases();
            Mc.LOG.info("[OmniTools] the old alias /hunter was changed to point to the player command (omni games hunter)");
        }
    }

    // ================= the temple =================
    private static int build(CommandContext<CommandSourceStack> c) {
        MinecraftServer sv = c.getSource().getServer();
        String name = Store.norm(str(c, "name"));
        String err = Dims.create(sv, name, "void", null);
        if (err != null && !err.contains("exists")) return fail(c.getSource(), err);
        final String id = DimSpec.id(name);
        if (Mc.worldByName(sv, id) == null) return fail(c.getSource(), "The dimension was created but is not loaded yet. Restart the server (or /omni admin dim load " + name + "), then run this command again.");
        ok(c.getSource(), "Building the temple arena in " + id + " (a few seconds) ...");
        String ex = "performPrefixedCommand in " + id + " run ";
        Mc.consoleExec(sv, ex + "forceload add -32 -112 32 112");
        Scheduler.later(2500, "HunterCmd delayed work", () -> {
            List<String> b = new ArrayList<>();
            b.add("fill -30 63 -100 30 63 100 minecraft:deepslate_bricks");
            b.add("fill -30 64 -100 30 64 100 minecraft:stone_bricks");
            b.add("fill -2 64 -100 2 64 100 minecraft:polished_blackstone_bricks");
            b.add("fill -31 65 -101 31 67 -101 minecraft:stone_brick_wall");
            b.add("fill -31 65 101 31 67 101 minecraft:stone_brick_wall");
            b.add("fill -31 65 -100 -31 67 100 minecraft:stone_brick_wall");
            b.add("fill 31 65 -100 31 67 100 minecraft:stone_brick_wall");
            for (int sgn : new int[] { -1, 1 }) {
                int z1 = sgn < 0 ? -63 : 47, z2 = sgn < 0 ? -47 : 63;
                b.add("fill -8 64 " + z1 + " 8 72 " + z2 + " minecraft:stone_bricks hollow");
                b.add("fill -7 64 " + (z1 + 1) + " 7 64 " + (z2 - 1) + " minecraft:polished_andesite");
                int dz = sgn < 0 ? -47 : 47;
                b.add("fill -2 65 " + dz + " 2 68 " + dz + " minecraft:air");
                b.add("fill -8 73 " + z1 + " 8 73 " + z2 + " minecraft:stone_brick_slab");
                for (int cx : new int[] { -9, 8 }) for (int cz : new int[] { z1 - 1, z2 - 1 }) b.add("fill " + cx + " 64 " + cz + " " + (cx + 1) + " 77 " + (cz + 1) + " minecraft:deepslate_bricks");
                int ez = sgn < 0 ? -58 : 58;
                b.add("setblock 0 64 " + ez + " minecraft:gold_block");
                b.add("setblock 0 65 " + ez + " minecraft:dragon_egg");
                b.add("setblock 0 71 " + (sgn < 0 ? -55 : 55) + " minecraft:lantern[hanging=true]");
                b.add("setblock 0 72 " + (sgn < 0 ? -55 : 55) + " minecraft:chain");
            }
            for (int z : new int[] { -40, -25, -10, 10, 25, 40 }) {
                b.add("fill -6 65 " + z + " -6 71 " + z + " minecraft:chiseled_stone_bricks");
                b.add("fill 6 65 " + z + " 6 71 " + z + " minecraft:chiseled_stone_bricks");
            }
            for (String s : b) Mc.consoleExec(sv, ex + s);
            // positions
            HunterPro.arenaWorld = id;
            for (int t = 0; t < 2; t++) {
                int sg = t == 0 ? -1 : 1;
                HunterPro.Side side = HunterPro.SIDE[t];
                side.spawns.clear();
                side.respawns.clear();
                float yaw = t == 0 ? 0f : 180f;
                side.castle = spot(id, 0, 65, sg * 55, yaw);
                side.egg = spot(id, 0, 65, sg * 58, yaw);
                for (int[] o : new int[][] { { -3, 53 }, { 3, 53 }, { -3, 51 }, { 3, 51 }, { 0, 50 } }) side.spawns.add(spot(id, o[0] + 0.5, 65, sg * o[1] + 0.5, yaw));
                for (int[] o : new int[][] { { -2, 57 }, { 2, 57 }, { 0, 55 } }) side.respawns.add(spot(id, o[0] + 0.5, 65, sg * o[1] + 0.5, yaw));
                side.intro1 = spot(id, 0.5, 65, sg * 14 + 0.5, t == 0 ? 180f : 0f);
                side.intro2 = spot(id, 0.5, 65, sg * 42 + 0.5, t == 0 ? 180f : 0f);
            }
            HunterPro.save();
            Mc.consoleExec(sv, "save-all flush"); // the template must be on disk before a match copies it
            Mc.LOG.info("[OmniTools] Hunter Pro temple built in {}", id);
        });
        ok(c.getSource(), "Positions are set automatically: castles A (z -55) and B (z +55), intro paths in the middle. Check /omni admin hunter basic arena. Set the lobby with /omni admin hunter basic lobby.");
        return 1;
    }

    private static HunterPro.Spot spot(String world, double x, double y, double z, float yaw) {
        HunterPro.Spot s = new HunterPro.Spot();
        s.world = world;
        s.x = x;
        s.y = y;
        s.z = z;
        s.yaw = yaw;
        return s;
    }
}
