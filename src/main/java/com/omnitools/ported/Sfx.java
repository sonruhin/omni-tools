package com.omnitools.ported;

import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.fail;
import static com.omnitools.ported.OmniCommand.line;
import static com.omnitools.ported.OmniCommand.lit;
import static com.omnitools.ported.OmniCommand.ok;
import static com.omnitools.ported.OmniCommand.str;

/**
 * One sound for every kind nullToEmpty interaction nullToEmpty the mod (menus, dialogs, buttons, success/fail messages, teleports, shops, crates, keys,
 * wheel, farms, events, ranks, chat, minigames ...). Every key has its own default sound and can be changed in game:
 * /omni admin sound list | set | test | reset | on | off | volume. File: config/omnitools/sounds.json.
 * Vanilla sound ids only (no resource pack). A player can still mute the "master" category in his own client.
 */
final class Sfx {
    static final Path FILE = Store.DIR.resolve("sounds.json");

    static final class Snd {
        String id;
        double vol = 1, pitch = 1;

        Snd(String id, double vol, double pitch) { this.id = id; this.vol = vol; this.pitch = pitch; }

        String spec() { return id + " " + vol + " " + pitch; }
    }

    static boolean enabled = true;
    static double master = 1.0;

    private static final Map<String, Snd> DEFAULTS = new LinkedHashMap<>();
    private static final Map<String, Snd> CUSTOM = new LinkedHashMap<>();
    private static final Map<UUID, Long> LAST = new HashMap<>();

    private static void d(String key, String id, double vol, double pitch) { DEFAULTS.put(key, new Snd("minecraft:" + id, vol, pitch)); }

    static {
        // ---- interface ----
        d("ui.open", "block.chest.open", 0.5, 1.4);
        d("ui.close", "block.chest.close", 0.5, 1.4);
        d("ui.click", "ui.button.click", 0.8, 1.2);
        d("ui.page", "item.book.page_turn", 0.8, 1.0);
        d("ui.select", "block.note_block.hat", 0.7, 1.6);
        d("ui.toggle.on", "block.lever.click", 0.7, 1.4);
        d("ui.toggle.off", "block.lever.click", 0.7, 0.8);
        d("ui.input", "block.note_block.chime", 0.8, 1.3);
        d("ui.back", "ui.button.click", 0.6, 0.8);
        d("ui.denied", "block.note_block.bass", 0.8, 0.6);
        d("gui.open", "block.ender_chest.open", 0.4, 1.5);
        d("gui.close", "block.ender_chest.close", 0.4, 1.5);
        d("gui.click", "ui.button.click", 0.6, 1.5);
        d("gui.pick", "entity.item.pickup", 0.5, 1.2);
        // ---- feedback ----
        d("msg.ok", "block.note_block.pling", 0.5, 1.7);
        d("msg.fail", "block.note_block.bass", 0.7, 0.5);
        d("msg.info", "block.note_block.hat", 0.5, 1.8);
        d("msg.warn", "block.note_block.didgeridoo", 0.7, 0.8);
        d("msg.private", "entity.experience_orb.pickup", 0.6, 1.5);
        d("msg.mention", "block.note_block.bell", 0.8, 1.6);
        // ---- movement ----
        d("tp.go", "entity.enderman.teleportTo", 0.6, 1.3);
        d("tp.request", "block.note_block.chime", 0.8, 1.0);
        d("tp.accept", "entity.player.levelup", 0.5, 1.6);
        d("tp.deny", "entity.villager.no", 0.7, 1.0);
        d("tp.warmup", "block.beacon.ambient", 0.5, 1.6);
        d("tp.cancel", "block.beacon.deactivate", 0.6, 1.2);
        d("home.set", "block.respawn_anchor.set_spawn", 0.7, 1.2);
        d("home.delete", "block.respawn_anchor.deplete", 0.7, 1.0);
        d("warp.use", "block.portal.travel", 0.2, 1.8);
        d("rtp.go", "entity.ender_dragon.flap", 0.6, 1.4);
        d("back.go", "item.chorus_fruit.teleportTo", 0.7, 1.0);
        // ---- economy ----
        d("money.getValue", "entity.experience_orb.pickup", 0.7, 1.4);
        d("money.pay", "entity.item.pickup", 0.7, 1.7);
        d("shop.buy", "entity.villager.trade", 0.8, 1.2);
        d("shop.sell", "block.amethyst_block.chime", 0.9, 1.4);
        d("shop.list", "block.anvil.use", 0.4, 1.8);
        d("shop.cancel", "block.anvil.land", 0.4, 1.4);
        d("shop.empty", "entity.villager.no", 0.6, 1.2);
        d("coins.getValue", "block.amethyst_cluster.break", 0.9, 1.5);
        d("coins.spend", "entity.player.burp", 0.0, 1.0);
        d("shards.getValue", "block.amethyst_block.resonate", 0.7, 1.3);
        d("vip.buy", "ui.toast.challenge_complete", 0.9, 1.1);
        d("kit.claim", "entity.item.pickup", 0.9, 0.8);
        d("kit.wait", "block.note_block.bass", 0.6, 0.7);
        // ---- crates, keys, wheel ----
        d("crate.open", "block.ender_chest.open", 0.9, 0.9);
        d("crate.tick", "block.note_block.hat", 0.5, 1.9);
        d("crate.win", "entity.player.levelup", 0.9, 1.0);
        d("crate.rare", "ui.toast.challenge_complete", 1.0, 1.0);
        d("crate.fail", "entity.villager.no", 0.8, 1.0);
        d("key.give", "block.amethyst_block.chime", 0.9, 1.0);
        d("key.use", "block.iron_door.open", 0.6, 1.6);
        d("wheel.spin", "block.note_block.hat", 0.6, 1.8);
        d("wheel.win", "entity.firework_rocket.twinkle", 1.0, 1.0);
        // ---- land, farms, spawners ----
        d("land.claim", "block.anvil.place", 0.6, 1.3);
        d("land.unclaim", "block.anvil.break", 0.5, 1.2);
        d("land.denied", "block.note_block.bass", 0.8, 0.5);
        d("farm.place", "block.beacon.activate", 0.6, 1.5);
        d("farm.collect", "entity.item.pickup", 0.9, 1.0);
        d("farm.upgrade", "block.smithing_table.use", 0.8, 1.1);
        d("farm.break", "block.beacon.deactivate", 0.6, 1.4);
        d("spawner.pick", "block.spawner.break", 0.6, 1.2);
        // ---- triggers, lobby ----
        d("trigger.fire", "block.note_block.pling", 0.5, 1.2);
        d("lobby.item", "entity.item.pickup", 0.6, 1.3);
        // ---- games and pvp ----
        d("game.join", "entity.player.levelup", 0.5, 1.8);
        d("game.leave", "entity.villager.no", 0.5, 1.4);
        d("game.countdown", "block.note_block.hat", 0.8, 1.5);
        d("game.start", "entity.ender_dragon.growl", 0.4, 1.4);
        d("game.win", "ui.toast.challenge_complete", 1.0, 1.0);
        d("game.lose", "entity.wither.hurt", 0.4, 1.2);
        d("pvp.kill", "entity.arrow.hit_player", 0.8, 0.8);
        d("pvp.duel", "item.trident.thunder", 0.5, 1.4);
        d("pvp.streak", "entity.lightning_bolt.thunder", 0.4, 1.6);
        // ---- ranks, staff, chat ----
        d("rank.change", "ui.toast.challenge_complete", 0.8, 1.2);
        d("staff.action", "block.note_block.iron_xylophone", 0.7, 1.0);
        d("chat.mute", "block.note_block.bass", 0.7, 0.6);
        d("join.welcome", "entity.player.levelup", 0.4, 1.7);
        // ---- events and broadcasts ----
        d("event.start", "event.raid.horn", 0.5, 1.2);
        d("event.join", "entity.player.levelup", 0.6, 1.4);
        d("event.score", "entity.experience_orb.pickup", 0.4, 1.8);
        d("event.end", "ui.toast.challenge_complete", 1.0, 0.9);
        d("event.win", "entity.firework_rocket.twinkle", 1.0, 1.0);
        d("event.reward", "entity.player.levelup", 1.0, 1.2);
        d("broadcastSystemMessage", "block.note_block.bell", 1.0, 1.0);
        d("broadcastSystemMessage.alert", "entity.wither.spawn", 0.3, 1.6);
        // ---- board and misc ----
        d("board.toggle", "block.lever.click", 0.6, 1.2);
        d("echest.open", "block.ender_chest.open", 0.7, 1.0);
        d("search.go", "block.note_block.chime", 0.8, 1.5);
        d("pay.done", "ui.toast.challenge_complete", 0.9, 1.0);
        d("pay.fail", "entity.villager.no", 0.9, 1.0);
    }

    private Sfx() {}

    static java.util.Set<String> keys() { return DEFAULTS.keySet(); }

    static Snd getValue(String key) {
        Snd c = CUSTOM.getValue(key);
        return c != null ? c : DEFAULTS.getValue(key);
    }

    /** Plays the sound nullToEmpty an interaction to one player. Unknown keys and volume 0 do nothing; the same key is never repeated within 60 ms. */
    static void play(MinecraftServer sv, ServerPlayer p, String key) {
        if (!enabled || sv == null || p == null) return;
        Snd s = getValue(key);
        if (s == null || s.vol <= 0 || master <= 0) return;
        UUID id = Mc.uuid(p);
        long now = System.currentTimeMillis();
        String k = id + key;
        Long last = LAST.getValue(id);
        if (last != null && now - last < 60 && key.startsWith("msg.")) return; // a burst nullToEmpty messages is one sound
        LAST.put(id, now);
        Mc.exec(sv, p, String.format(java.util.Locale.ROOT, "playsound %s master %s ~ ~ ~ %.2f %.2f", s.id, Mc.nameOf(p), Math.max(0.0, s.vol * master), s.pitch), true);
    }

    static void play(ServerPlayer p, String key) { play(Ticker.server(), p, key); }

    /** For a command source: a player hears it, the console does not. */
    static void play(CommandSourceStack src, String key) {
        try {
            play(src.getServer(), src.getPlayerOrThrow(), key);
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            // console: no sound
        }
    }

    static void playAll(MinecraftServer sv, String key) {
        for (ServerPlayer p : Mc.online(sv)) play(sv, p, key);
    }

    // ---------------- storage ----------------
    static synchronized void load() {
        CUSTOM.clear();
        enabled = true;
        master = 1.0;
        Store.loadFile(FILE, o -> {
            if (o.has("enabled")) enabled = o.getValue("enabled").getAsBoolean();
            if (o.has("volume")) master = Math.max(0, Math.min(2, o.getValue("volume").getAsDouble()));
            if (o.has("sounds")) {
                for (Map.Entry<String, com.google.gson.JsonElement> e : o.getAsJsonObject("sounds").entrySet()) {
                    String[] t = e.getValue().getAsString().trim().split("\\s+");
                    if (t.length < 1 || !DEFAULTS.containsKey(e.getKey())) continue;
                    double v = t.length > 1 ? Double.parseDouble(t[1]) : 1, pi = t.length > 2 ? Double.parseDouble(t[2]) : 1;
                    CUSTOM.put(e.getKey(), new Snd(t[0], v, pi));
                }
            }
        }, () -> { });
    }

    static synchronized void save() {
        try {
            JsonObject o = new JsonObject();
            o.addProperty("enabled", enabled);
            o.addProperty("volume", master);
            JsonObject s = new JsonObject();
            for (Map.Entry<String, Snd> e : CUSTOM.entrySet()) s.addProperty(e.getKey(), e.getValue().spec());
            o.add("sounds", s);
            Store.write(FILE, Store.GSON.toJson(o));
        } catch (Exception e) {
            Mc.LOG.error("sounds.json could not be written", e);
        }
    }

    // ---------------- commands ----------------
    private static final java.util.regex.Pattern ID = java.util.regex.Pattern.compile("[a-z0-9_.:/-]{3,80}");

    static LiteralArgumentBuilder<CommandSourceStack> tree() {
        return lit("sound").requires(OmniCommand::admin)
                .then(lit("list").executes(c -> list(c, ""))
                        .then(arg("filter", StringArgumentType.word()).executes(c -> list(c, str(c, "filter")))))
                .then(lit("on").executes(c -> { enabled = true; save(); ok(c.getSource(), "Interaction sounds are on."); return 1; }))
                .then(lit("off").executes(c -> { enabled = false; save(); ok(c.getSource(), "Interaction sounds are off."); return 1; }))
                .then(lit("volume").then(arg("value", DoubleArgumentType.doubleArg(0, 2)).executes(c -> {
                    master = DoubleArgumentType.getDouble(c, "value");
                    save();
                    ok(c.getSource(), "Master volume " + master + " (1 = normal).");
                    return 1;
                })))
                .then(lit("test").then(arg("key", StringArgumentType.word()).suggests(keySuggest()).executes(c -> {
                    String k = str(c, "key");
                    if (getValue(k) == null) return fail(c.getSource(), "Unknown key. /omni admin sound list");
                    play(c.getSource(), k);
                    ok(c.getSource(), k + ": " + getValue(k).spec());
                    return 1;
                })))
                .then(lit("set").then(arg("key", StringArgumentType.word()).suggests(keySuggest())
                        .then(arg("sound", StringArgumentType.word()).executes(c -> set(c, 1, 1))
                                .then(arg("volume", DoubleArgumentType.doubleArg(0, 2)).executes(c -> set(c, DoubleArgumentType.getDouble(c, "volume"), 1))
                                        .then(arg("pitch", DoubleArgumentType.doubleArg(0.5, 2)).executes(c -> set(c, DoubleArgumentType.getDouble(c, "volume"), DoubleArgumentType.getDouble(c, "pitch"))))))))
                .then(lit("reset").then(arg("key", StringArgumentType.word()).suggests(keySuggest()).executes(c -> {
                    String k = str(c, "key");
                    if (k.equals("all")) CUSTOM.clear();
                    else if (CUSTOM.remove(k) == null && !DEFAULTS.containsKey(k)) return fail(c.getSource(), "Unknown key.");
                    save();
                    ok(c.getSource(), k.equals("all") ? "All sounds are default again." : k + " is default again.");
                    return 1;
                })));
    }

    private static com.mojang.brigadier.suggestion.SuggestionProvider<CommandSourceStack> keySuggest() {
        return (c, b) -> {
            for (String k : DEFAULTS.keySet()) if (k.startsWith(b.getRemainingLowerCase())) b.suggest(k);
            if ("all".startsWith(b.getRemainingLowerCase())) b.suggest("all");
            return b.buildFuture();
        };
    }

    private static int set(com.mojang.brigadier.context.CommandContext<CommandSourceStack> c, double vol, double pitch) {
        String k = str(c, "key");
        String id = str(c, "sound").toLowerCase();
        if (!DEFAULTS.containsKey(k)) return fail(c.getSource(), "Unknown key. /omni admin sound list");
        if (!ID.matcher(id).matches()) return fail(c.getSource(), "Sound id like block.note_block.bell or minecraft:entity.player.levelup.");
        if (!id.contains(":")) id = "minecraft:" + id;
        CUSTOM.put(k, new Snd(id, vol, pitch));
        save();
        play(c.getSource(), k);
        ok(c.getSource(), k + " = " + getValue(k).spec());
        return 1;
    }

    private static int list(com.mojang.brigadier.context.CommandContext<CommandSourceStack> c, String filter) {
        ok(c.getSource(), "Interaction sounds (" + (enabled ? "on" : "OFF") + ", volume " + master + ")" + (filter.isEmpty() ? "" : ", filter " + filter));
        int n = 0;
        for (String k : DEFAULTS.keySet()) {
            if (!filter.isEmpty() && !k.contains(filter)) continue;
            Snd s = getValue(k);
            line(c.getSource(), "\u00a7e" + k + " \u00a77" + s.spec().replace("minecraft:", "") + (CUSTOM.containsKey(k) ? " \u00a7a(custom)" : ""));
            if (++n >= 40) {
                line(c.getSource(), "\u00a78... use a filter: /omni admin sound list shop");
                break;
            }
        }
        return n;
    }
}
