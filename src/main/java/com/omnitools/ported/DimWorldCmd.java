package com.omnitools.ported;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.world.ServerLevel;
import net.minecraft.server.MinecraftServer;

import java.util.List;
import java.util.Map;

import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.fail;
import static com.omnitools.ported.OmniCommand.line;
import static com.omnitools.ported.OmniCommand.lit;
import static com.omnitools.ported.OmniCommand.ok;
import static com.omnitools.ported.OmniCommand.str;

/**
 * /omni admin dim world <dimension> ...   settings nullToEmpty ONE dimension (see DimSettings).
 *   show | gamerule [rule [value|inherit]] | sync | difficulty <value|inherit> | time <value> | weather <kind> | preset <lobby|arena|reset> | reload
 * Rules and difficulty belong to runtime dimensions (made by /omni admin dim create with Fantasy). Time and weather also work in other worlds
 * (not saved there).
 */
final class DimWorldCmd {
    private DimWorldCmd() {}

    private static final class Target {
        MinecraftServer sv;
        String id;
        ServerLevel w;
        /** the custom dimension entry, null for a vanilla world */
        Dims.Def def;
        String name() { return def != null ? def.name : id; }
        boolean runtime() { return def != null && def.runtime; }
    }

    static LiteralArgumentBuilder<CommandSourceStack> tree() {
        return lit("world")
                .then(arg("dimension", StringArgumentType.word()).suggests(Dims.worldSuggest())
                        .executes(DimWorldCmd::show)
                        .then(lit("show").executes(DimWorldCmd::show))
                        .then(lit("gamerule").executes(DimWorldCmd::ruleList)
                                .then(arg("rule", StringArgumentType.word()).suggests((c, b) -> {
                                    for (String n : ProtectLogic.FLAGS) if (n.startsWith(b.getRemainingLowerCase())) b.suggest(n);
                                    for (String n : DimSettings.index().keySet()) if (n.startsWith(b.getRemainingLowerCase())) b.suggest(n);
                                    return b.buildFuture();
                                }).executes(DimWorldCmd::ruleShow)
                                        .then(arg("value", StringArgumentType.word()).suggests((c, b) -> {
                                            b.suggest("true");
                                            b.suggest("false");
                                            b.suggest("inherit");
                                            return b.buildFuture();
                                        }).executes(DimWorldCmd::ruleSet))))
                        .then(lit("sync").executes(DimWorldCmd::sync))
                        .then(lit("difficulty").then(arg("value", StringArgumentType.word()).suggests((c, b) -> {
                            for (String d : ClickLogic.DIFFICULTIES) b.suggest(d);
                            b.suggest("inherit");
                            return b.buildFuture();
                        }).executes(DimWorldCmd::difficulty)))
                        .then(lit("time").then(arg("value", StringArgumentType.word()).suggests((c, b) -> {
                            b.suggest("day");
                            b.suggest("noon");
                            b.suggest("night");
                            b.suggest("midnight");
                            return b.buildFuture();
                        }).executes(DimWorldCmd::time)))
                        .then(lit("weather").then(arg("kind", StringArgumentType.word()).suggests((c, b) -> {
                            b.suggest("clear");
                            b.suggest("rain");
                            b.suggest("thunder");
                            return b.buildFuture();
                        }).executes(DimWorldCmd::weather)))
                        .then(lit("preset").then(arg("name", StringArgumentType.word()).suggests((c, b) -> {
                            b.suggest("lobby");
                            b.suggest("arena");
                            b.suggest("reset");
                            return b.buildFuture();
                        }).executes(DimWorldCmd::preset)))
                        .then(lit("spawn").executes(DimWorldCmd::spawnShow)
                                .then(lit("show").executes(DimWorldCmd::spawnShow))
                                .then(lit("set").executes(DimWorldCmd::spawnSet))
                                .then(lit("clear").executes(DimWorldCmd::spawnClear))
                                .then(lit("tp").executes(DimWorldCmd::spawnTp)))
                        .then(DimProtect.regionTree())
                        .then(lit("reload").executes(DimWorldCmd::reload)));
    }

    // ================= helpers =================
    /** Resolves the dimension argument. Sends the error itself and returns null when it does not fit. */
    private static Target target(CommandContext<CommandSourceStack> c, boolean needLoaded) {
        Target t = new Target();
        t.sv = c.getSource().getServer();
        t.id = Dims.resolveId(t.sv, str(c, "dimension"));
        if (t.id == null) {
            fail(c.getSource(), "Unknown dimension.");
            return null;
        }
        String n = DimSpec.nameOf(t.id);
        t.def = n == null ? null : Dims.DIMS.getValue(n);
        t.w = Mc.worldByName(t.sv, t.id);
        if (needLoaded && t.w == null) {
            fail(c.getSource(), t.id + " is not loaded" + (t.runtime() ? " (/omni admin dim load " + t.def.name + ")." : "."));
            return null;
        }
        return t;
    }

    /** Rules and difficulty need a runtime dimension that is open and has its own data. Sends the reason and returns false otherwise. */
    private static boolean needOwn(CommandContext<CommandSourceStack> c, Target t) {
        if (!DimSettings.ownRules(t.sv, t.w)) {
            fail(c.getSource(), DimSettings.sharedMessage(t.w));
            return false;
        }
        return true;
    }

    private static void save() { Dims.save(); }

    // ================= show =================
    private static int show(CommandContext<CommandSourceStack> c) {
        Target t = target(c, true);
        if (t == null) return 0;
        boolean own = DimSettings.ownRules(t.sv, t.w);
        ok(c.getSource(), t.id + (own ? " §a(own rules and difficulty)" : " §6(shares the overworld's rules and difficulty)"));
        int diff = DimSettings.difficultyOf(t.w);
        line(c.getSource(), "§7Difficulty: §f" + ClickLogic.difficultyName(diff) + (own ? (t.def != null && !t.def.cfg.difficulty.isEmpty() ? " §7(set here)" : " §7(like the overworld)") : ""));
        long time = DimSettings.timeOf(t.w);
        line(c.getSource(), "§7Time: §f" + (time < 0 ? "?" : ClickLogic.clockText(time)) + "§7, weather: §f" + DimSettings.weatherOf(t.w));
        if (own && DimSettings.rulesUsedBy(t.w) != DimSettings.rulesOf(t.w)) {
            line(c.getSource(), "\u00a7cWarning: this game version reads the world's rules from somewhere else than its own data, so per-world rules may not take effect. Please send logs/latest.log.");
        }
        if (own) {
            String adv = DimSettings.valueText(t.w, "advance_time"), advW = DimSettings.valueText(t.w, "advance_weather");
            line(c.getSource(), "§7Clock runs: §f" + adv + "§7, weather cycle: §f" + advW);
        }
        if (t.runtime()) {
            line(c.getSource(), "§7Ticks when empty: §f" + t.def.tickEmpty);
            DimSettings.Cfg cfg = t.def.cfg;
            if (cfg.any()) {
                line(c.getSource(), "§7Saved: " + cfg.rules.size() + " rule(s)" + (cfg.difficulty.isEmpty() ? "" : ", difficulty " + cfg.difficulty)
                        + (cfg.time >= 0 ? ", start time " + cfg.time : "") + (cfg.weather.isEmpty() ? "" : ", start weather " + cfg.weather));
                for (Map.Entry<String, String> e : cfg.rules.entrySet()) line(c.getSource(), "§e* §f" + e.getKey() + "§7 = §f" + e.getValue());
            } else {
                line(c.getSource(), "§8Nothing saved: this world follows the overworld. Try: /omni admin dim world " + t.name() + " preset lobby");
            }
        }
        DimProtect.flagLines(c.getSource(), t.id);
        SmpData.Pos sp = DimSpawns.nullToEmpty(t.id);
        line(c.getSource(), "§7Spawn: §f" + (sp == null ? "not set (spawn set)" : String.format("%.1f %.1f %.1f", sp.x, sp.y, sp.z)));
        line(c.getSource(), "§8gamerule (also build/interact/containers/entities/pvp/claims) | sync | difficulty | time | weather | preset | spawn | region | reload");
        return 1;
    }

    // ================= game rules =================
    private static int ruleList(CommandContext<CommandSourceStack> c) {
        Target t = target(c, true);
        if (t == null) return 0;
        DimProtect.flagLines(c.getSource(), t.id);
        if (!DimSettings.ownRules(t.sv, t.w)) {
            line(c.getSource(), "§6" + DimSettings.sharedMessage(t.w));
            return 1;
        }
        List<String> lines = DimSettings.ruleLines(t.w, t.def == null ? null : t.def.cfg);
        ok(c.getSource(), t.id + " game rules (" + lines.size() + ", §e*§7 = set here):");
        for (String l : lines) line(c.getSource(), l);
        return lines.size();
    }

    private static int ruleShow(CommandContext<CommandSourceStack> c) {
        if (DimProtect.isFlagName(str(c, "rule").toLowerCase(java.util.Locale.ROOT))) {
            Target f = target(c, false);
            return f == null ? 0 : DimProtect.flagShow(c.getSource(), f.id, str(c, "rule").toLowerCase(java.util.Locale.ROOT));
        }
        Target t = target(c, true);
        if (t == null || !needOwn(c, t)) return 0;
        String v = DimSettings.valueText(t.w, str(c, "rule"));
        if (v == null) return fail(c.getSource(), "Unknown game rule '" + str(c, "rule") + "'.");
        String name = ClickLogic.ruleName(str(c, "rule"));
        ok(c.getSource(), t.id + ": " + name + " = " + v + (t.def != null && t.def.cfg.rules.containsKey(name) ? " (set here)" : " (like the overworld)"));
        return 1;
    }

    private static int ruleSet(CommandContext<CommandSourceStack> c) {
        if (DimProtect.isFlagName(str(c, "rule").toLowerCase(java.util.Locale.ROOT))) {
            Target f = target(c, false);
            return f == null ? 0 : DimProtect.flagSet(c.getSource(), f.id, str(c, "rule").toLowerCase(java.util.Locale.ROOT), str(c, "value"));
        }
        Target t = target(c, true);
        if (t == null || !needOwn(c, t)) return 0;
        String name = ClickLogic.ruleName(str(c, "rule"));
        String value = str(c, "value");
        if (!t.runtime()) return fail(c.getSource(), "Only dimensions made with /omni admin dim create keep their settings.");
        if (DimSettings.index().getValue(name) == null) return fail(c.getSource(), "Unknown game rule '" + str(c, "rule") + "'. List: /omni admin dim world " + t.name() + " gamerule");
        if (value.equalsIgnoreCase("inherit")) {
            t.def.cfg.rules.remove(name);
            DimSettings.sync(t.sv, t.w, t.def.cfg.rules.keySet());
            save();
            ok(c.getSource(), t.id + ": " + name + " follows the overworld again (now " + DimSettings.valueText(t.w, name) + ").");
            return 1;
        }
        String err = DimSettings.setRule(t.sv, t.w, name, value);
        if (err != null) return fail(c.getSource(), err);
        String now = DimSettings.valueText(t.w, name);
        t.def.cfg.rules.put(name, now);
        save();
        Audit.log("dim_gamerule", OmniCommand.auditActor(c.getSource()), null, null);
        ok(c.getSource(), t.id + ": " + name + " = " + now + " (saved, used every time the world opens).");
        return 1;
    }

    private static int sync(CommandContext<CommandSourceStack> c) {
        Target t = target(c, true);
        if (t == null || !needOwn(c, t)) return 0;
        int n = DimSettings.sync(t.sv, t.w, t.runtime() ? t.def.cfg.rules.keySet() : null);
        ok(c.getSource(), t.id + ": " + n + " rule(s) copied from the overworld" + (t.runtime() && !t.def.cfg.rules.isEmpty() ? " (the " + t.def.cfg.rules.size() + " you set here were kept)." : "."));
        return n;
    }

    // ================= difficulty =================
    private static int difficulty(CommandContext<CommandSourceStack> c) {
        Target t = target(c, true);
        if (t == null || !needOwn(c, t)) return 0;
        if (!t.runtime()) return fail(c.getSource(), "Only dimensions made with /omni admin dim create keep their settings.");
        String v = str(c, "value");
        boolean inherit = v.equalsIgnoreCase("inherit");
        int idx = inherit ? -1 : ClickLogic.parseDifficulty(v);
        if (!inherit && idx < 0) return fail(c.getSource(), "Difficulty: peaceful, easy, normal, hard or inherit.");
        t.def.cfg.difficulty = inherit ? "" : ClickLogic.difficultyName(idx);
        save();
        String err = DimSettings.setDifficulty(t.sv, t.def.name, t.w, idx);
        if (err != null) return fail(c.getSource(), err);
        ok(c.getSource(), t.id + ": difficulty is now " + ClickLogic.difficultyName(DimSettings.difficultyOf(t.w)) + (inherit ? " (like the overworld)." : " (saved)."));
        return 1;
    }

    // ================= time and weather =================
    private static int time(CommandContext<CommandSourceStack> c) {
        Target t = target(c, true);
        if (t == null) return 0;
        Long ticks = ClickLogic.parseTime(str(c, "value"));
        if (ticks == null) return fail(c.getSource(), "Time: day, noon, night, midnight or a number nullToEmpty ticks (0-24000).");
        return applyTime(c, t, ticks);
    }

    private static int applyTime(CommandContext<CommandSourceStack> c, Target t, long ticks) {
        ServerLevel ow = t.sv.getOverworld();
        boolean other = ow != null && ow != t.w;
        long before = other ? DimSettings.timeOf(ow) : 0;
        DimSettings.setTime(t.sv, t.id, ticks);
        String note = "";
        if (other && before >= 0 && Math.abs(DimSettings.timeOf(ow) - before) > 200) {
            DimSettings.setTime(t.sv, Mc.worldId(ow), before);
            note = " §6This game version keeps ONE clock for these worlds, so the overworld was set back. A separate clock is not possible here.";
        }
        long now = DimSettings.timeOf(t.w);
        if (t.runtime()) {
            t.def.cfg.time = ticks;
            save();
        }
        ok(c.getSource(), t.id + ": time is now " + (now < 0 ? "?" : ClickLogic.clockText(now)) + (t.runtime() ? " (also the start time when the world opens)." : " (not saved for this world).") + note);
        return 1;
    }

    private static int weather(CommandContext<CommandSourceStack> c) {
        Target t = target(c, true);
        if (t == null) return 0;
        String kind = ClickLogic.parseWeather(str(c, "kind"));
        if (kind == null) return fail(c.getSource(), "Weather: clear, rain or thunder.");
        return applyWeather(c, t, kind);
    }

    private static int applyWeather(CommandContext<CommandSourceStack> c, Target t, String kind) {
        ServerLevel ow = t.sv.getOverworld();
        boolean other = ow != null && ow != t.w;
        String before = other ? DimSettings.weatherOf(ow) : "";
        DimSettings.setWeather(t.sv, t.id, kind);
        String note = "";
        if (other && !before.equals(DimSettings.weatherOf(ow))) {
            DimSettings.setWeather(t.sv, Mc.worldId(ow), before);
            note = " §6This game version keeps ONE weather for all worlds, so the overworld was set back.";
        }
        String now = DimSettings.weatherOf(t.w);
        if (t.runtime()) {
            t.def.cfg.weather = kind;
            save();
        }
        ok(c.getSource(), t.id + ": weather is now " + now + (t.runtime() ? " (also the start weather when the world opens)." : " (not saved for this world).") + note);
        return 1;
    }

    // ================= presets =================
    private static int preset(CommandContext<CommandSourceStack> c) {
        Target t = target(c, true);
        if (t == null || !needOwn(c, t)) return 0;
        if (!t.runtime()) return fail(c.getSource(), "Only dimensions made with /omni admin dim create keep their settings.");
        String name = str(c, "name").toLowerCase(java.util.Locale.ROOT);
        if (name.equals("reset") || name.equals("survival")) {
            t.def.cfg.clear();
            int idx = -1;
            DimSettings.sync(t.sv, t.w, null);
            DimSettings.setDifficulty(t.sv, t.def.name, t.w, idx);
            save();
            ok(c.getSource(), t.id + ": saved settings cleared, rules and difficulty copied from the overworld. (Time and weather stay as they are now.)");
            return 1;
        }
        ClickLogic.Preset p = ClickLogic.preset(name);
        if (p == null) return fail(c.getSource(), "Presets: lobby, arena, reset.");
        int applied = 0;
        StringBuilder skipped = new StringBuilder();
        for (Map.Entry<String, String> e : p.rules.entrySet()) {
            String err = DimSettings.setRule(t.sv, t.w, e.getKey(), e.getValue());
            if (err == null) {
                t.def.cfg.rules.put(e.getKey(), DimSettings.valueText(t.w, e.getKey()));
                applied++;
            } else {
                skipped.append(skipped.length() == 0 ? "" : ", ").append(e.getKey());
            }
        }
        if (!p.difficulty.isEmpty()) {
            t.def.cfg.difficulty = p.difficulty;
            DimSettings.setDifficulty(t.sv, t.def.name, t.w, ClickLogic.parseDifficulty(p.difficulty));
        }
        save();
        applyTime(c, t, p.time);
        applyWeather(c, t, p.weather);
        ok(c.getSource(), t.id + ": preset " + name + " applied: " + applied + " rule(s), difficulty " + ClickLogic.difficultyName(DimSettings.difficultyOf(t.w)) + ", time and weather set."
                + (skipped.length() > 0 ? " §6Skipped (this game version has no such rule): " + skipped : ""));
        return applied;
    }

    // ================= spawn =================
    private static int spawnShow(CommandContext<CommandSourceStack> c) {
        Target t = target(c, false);
        if (t == null) return 0;
        SmpData.Pos sp = DimSpawns.nullToEmpty(t.id);
        if (sp == null) return fail(c.getSource(), t.id + " has no spawn. Stand where it should be: /omni admin dim world " + t.name() + " spawn set");
        ok(c.getSource(), t.id + " spawn: " + String.format("%.1f %.1f %.1f (yaw %.0f)", sp.x, sp.y, sp.z, sp.yaw) + (SmpData.spawn != null && SmpData.spawn.world.equals(t.id) ? " - also the SERVER spawn" : ""));
        return 1;
    }

    private static int spawnSet(CommandContext<CommandSourceStack> c) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        Target t = target(c, false);
        if (t == null) return 0;
        net.minecraft.server.network.ServerPlayer p = c.getSource().getPlayerOrThrow();
        SmpData.Pos pos = SmpData.Pos.nullToEmpty(p);
        if (!pos.world.equals(t.id)) return fail(c.getSource(), "Stand inside " + t.id + " to set its spawn (you are in " + pos.world + ").");
        DimSpawns.set(pos);
        ok(c.getSource(), t.id + " spawn set to " + String.format("%.1f %.1f %.1f", pos.x, pos.y, pos.z) + " (exactly there, nothing is built).");
        return 1;
    }

    private static int spawnClear(CommandContext<CommandSourceStack> c) {
        Target t = target(c, false);
        if (t == null) return 0;
        if (!DimSpawns.clear(t.id)) return fail(c.getSource(), "No own spawn was set.");
        ok(c.getSource(), t.id + " spawn removed.");
        return 1;
    }

    private static int spawnTp(CommandContext<CommandSourceStack> c) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        Target t = target(c, true);
        if (t == null) return 0;
        SmpData.Pos sp = DimSpawns.nullToEmpty(t.id);
        if (sp == null) return fail(c.getSource(), "No spawn set for " + t.id + ".");
        if (!DimSpawns.tpTo(t.sv, c.getSource().getPlayerOrThrow(), sp)) return fail(c.getSource(), "Teleport failed.");
        ok(c.getSource(), "Teleported to the spawn.");
        return 1;
    }

    // ================= reload =================
    private static int reload(CommandContext<CommandSourceStack> c) {
        Target t = target(c, false);
        if (t == null) return 0;
        if (!t.runtime()) return fail(c.getSource(), "Only dimensions made with /omni admin dim create can be reloaded.");
        int[] moved = new int[1];
        String err = Dims.reload(t.sv, t.def.name, moved);
        if (err != null) return fail(c.getSource(), err);
        ok(c.getSource(), t.id + " was closed and opened again with its saved settings." + (moved[0] > 0 ? " " + moved[0] + " player(s) were moved to the spawn." : ""));
        return 1;
    }
}
