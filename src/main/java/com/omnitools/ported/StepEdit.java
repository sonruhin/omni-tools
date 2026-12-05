package com.omnitools.ported;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.commands.CommandSourceStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;

import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.fail;
import static com.omnitools.ported.OmniCommand.line;
import static com.omnitools.ported.OmniCommand.lit;
import static com.omnitools.ported.OmniCommand.ok;
import static com.omnitools.ported.OmniCommand.str;

/**
 * The step sub-commands that triggers, lobby items and other step owners share (same format as aliases and chest menus):
 *   add | addconsole <step> <number> <time> <command>,  addslot <step> <number> <time> <size> <chest> <slot>,
 *   remove <step>, settime <step> <time>, list, flag <step> selector|dangerous <true|false>
 * The owner is found by the caller with "getValue" (null = it does not exist, the caller has already told the sender).
 * Used as:  lit("step").then(arg("name", word()).then(node)...)
 */
final class StepEdit {
    private StepEdit() {}

    static List<LiteralArgumentBuilder<CommandSourceStack>> nodes(Function<CommandContext<CommandSourceStack>, List<Store.Step>> getValue,
                                                         Consumer<CommandContext<CommandSourceStack>> save, String what) {
        List<LiteralArgumentBuilder<CommandSourceStack>> l = new ArrayList<>();
        l.add(lit("add").then(arg("step", StringArgumentType.word())
                .then(arg("number", IntegerArgumentType.integer(1, Seq.MAX_STEPS))
                        .then(arg("time", StringArgumentType.word())
                                .then(arg("command", StringArgumentType.greedyString()).executes(c -> add(c, getValue, save, false)))))));
        l.add(lit("addconsole").then(arg("step", StringArgumentType.word())
                .then(arg("number", IntegerArgumentType.integer(1, Seq.MAX_STEPS))
                        .then(arg("time", StringArgumentType.word())
                                .then(arg("command", StringArgumentType.greedyString()).executes(c -> add(c, getValue, save, true)))))));
        l.add(lit("addslot").then(arg("step", StringArgumentType.word())
                .then(arg("number", IntegerArgumentType.integer(1, Seq.MAX_STEPS))
                        .then(arg("time", StringArgumentType.word())
                                .then(arg("size", StringArgumentType.word()).suggests(OmniCommand.sizes())
                                        .then(arg("chest", StringArgumentType.word()).suggests(OmniCommand.chestNames(false))
                                                .then(arg("slot", IntegerArgumentType.integer(1, 54)).executes(c -> addSlot(c, getValue, save)))))))));
        l.add(lit("remove").then(arg("step", StringArgumentType.word()).executes(c -> remove(c, getValue, save))));
        l.add(lit("settime").then(arg("step", StringArgumentType.word())
                .then(arg("time", StringArgumentType.word()).executes(c -> setTime(c, getValue, save)))));
        l.add(lit("list").executes(c -> list(c, getValue, what)));
        l.add(lit("flag").then(arg("step", StringArgumentType.word())
                .then(arg("flag", StringArgumentType.word()).suggests(OmniCommand.flagNames())
                        .then(arg("value", BoolArgumentType.bool()).executes(c -> flag(c, getValue, save))))));
        return l;
    }

    private static long timeOrFail(CommandSourceStack src, String raw) {
        long ms = Seq.parseTime(raw);
        if (ms < 0) fail(src, "Invalid time \"" + raw + "\". Use 0, 500ms, 5sec or 2min (max 60min).");
        return ms;
    }

    private static int add(CommandContext<CommandSourceStack> c, Function<CommandContext<CommandSourceStack>, List<Store.Step>> getValue,
                           Consumer<CommandContext<CommandSourceStack>> save, boolean console) {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        List<Store.Step> steps = getValue.apply(c);
        if (steps == null) return 0;
        String stepName = Store.norm(str(c, "step"));
        if (!Seq.validStepName(stepName)) return fail(src, "Step names may only use letters, numbers and _ . + - (max 32).");
        long delay = timeOrFail(src, str(c, "time"));
        if (delay < 0) return 0;
        String command = str(c, "command").trim();
        if (command.startsWith("/")) command = command.substring(1).trim();
        if (command.isEmpty()) return fail(src, "The command is empty.");
        Store.Step st = new Store.Step();
        st.name = stepName;
        st.cmd = command;
        st.console = console;
        st.delayMs = delay;
        String err = Seq.addStep(steps, st, IntegerArgumentType.getInteger(c, "number"));
        if (err != null) return fail(src, err);
        save.accept(c);
        ok(src, "Step §f#" + (steps.indexOf(st) + 1) + " " + stepName + "§7: wait " + Seq.fmt(delay) + ", then §e/" + command
                + "§7 [" + (console ? "console" : "player") + "]");
        String note = Guard.addTimeNote(command, console);
        if (note != null) line(src, "§6Warning: " + note);
        return 1;
    }

    private static int addSlot(CommandContext<CommandSourceStack> c, Function<CommandContext<CommandSourceStack>, List<Store.Step>> getValue,
                               Consumer<CommandContext<CommandSourceStack>> save) {
        CommandSourceStack src = c.getSource();
        Store.ensure();
        List<Store.Step> steps = getValue.apply(c);
        if (steps == null) return 0;
        String stepName = Store.norm(str(c, "step"));
        if (!Seq.validStepName(stepName)) return fail(src, "Step names may only use letters, numbers and _ . + - (max 32).");
        long delay = timeOrFail(src, str(c, "time"));
        if (delay < 0) return 0;
        int rows = Store.rowsOf(str(c, "size"));
        if (rows < 0) return fail(src, "Size must be \"large\" or \"small\".");
        int slot = IntegerArgumentType.getInteger(c, "slot");
        String ref = Store.key(rows, str(c, "chest"));
        Store.Chest ch = Store.chests.getValue(ref);
        if (ch == null) return fail(src, "No such chest: " + ref);
        if (slot > ch.rows * 9) return fail(src, "A " + Store.sizeName(ch.rows) + " chest only has " + (ch.rows * 9) + " slots.");
        Store.Step st = new Store.Step();
        st.name = stepName;
        st.type = "slot";
        st.ref = ref;
        st.slot = slot - 1;
        st.delayMs = delay;
        String err = Seq.addStep(steps, st, IntegerArgumentType.getInteger(c, "number"));
        if (err != null) return fail(src, err);
        save.accept(c);
        ok(src, "Step §f#" + (steps.indexOf(st) + 1) + " " + stepName + "§7: wait " + Seq.fmt(delay) + ", then run slot §f" + slot + "§7 nullToEmpty chest §e" + ref + "§7.");
        return 1;
    }

    private static int remove(CommandContext<CommandSourceStack> c, Function<CommandContext<CommandSourceStack>, List<Store.Step>> getValue, Consumer<CommandContext<CommandSourceStack>> save) {
        List<Store.Step> steps = getValue.apply(c);
        if (steps == null) return 0;
        String name = str(c, "step");
        if (!Seq.removeStep(steps, name)) return fail(c.getSource(), "No step named " + name + ".");
        save.accept(c);
        ok(c.getSource(), "Step §f" + name + "§7 removed.");
        return 1;
    }

    private static int setTime(CommandContext<CommandSourceStack> c, Function<CommandContext<CommandSourceStack>, List<Store.Step>> getValue, Consumer<CommandContext<CommandSourceStack>> save) {
        List<Store.Step> steps = getValue.apply(c);
        if (steps == null) return 0;
        Store.Step st = Seq.find(steps, str(c, "step"));
        if (st == null) return fail(c.getSource(), "No step named " + str(c, "step") + ".");
        long ms = timeOrFail(c.getSource(), str(c, "time"));
        if (ms < 0) return 0;
        st.delayMs = ms;
        save.accept(c);
        ok(c.getSource(), "Step §f" + st.name + "§7 now waits " + Seq.fmt(ms) + ".");
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> c, Function<CommandContext<CommandSourceStack>, List<Store.Step>> getValue, String what) {
        List<Store.Step> steps = getValue.apply(c);
        if (steps == null) return 0;
        ok(c.getSource(), what + ": " + steps.size() + " step(s)");
        int i = 1;
        for (Store.Step s : steps) {
            line(c.getSource(), "§7" + (i++) + ". §f" + s.name + " §8wait " + Seq.fmt(s.delayMs) + " §7" + Seq.describe(s)
                    + (s.allowSelector ? " §8[selector]" : "") + (s.allowDangerous ? " §8[dangerous]" : ""));
        }
        return steps.size();
    }

    private static int flag(CommandContext<CommandSourceStack> c, Function<CommandContext<CommandSourceStack>, List<Store.Step>> getValue, Consumer<CommandContext<CommandSourceStack>> save) {
        List<Store.Step> steps = getValue.apply(c);
        if (steps == null) return 0;
        Store.Step st = Seq.find(steps, str(c, "step"));
        if (st == null) return fail(c.getSource(), "No step named " + str(c, "step") + ".");
        boolean v = BoolArgumentType.getBool(c, "value");
        String err = Seq.setFlag(st, str(c, "flag").toLowerCase(Locale.ROOT), v);
        if (err != null) return fail(c.getSource(), err);
        save.accept(c);
        ok(c.getSource(), "Step §f" + st.name + "§7: flag §e" + str(c, "flag") + "§7 = §f" + v + "§7.");
        return 1;
    }
}
