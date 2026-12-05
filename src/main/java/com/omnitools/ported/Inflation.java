package com.omnitools.ported;

import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;

import java.nio.file.Path;
import java.util.Locale;

import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.line;
import static com.omnitools.ported.OmniCommand.lit;
import static com.omnitools.ported.OmniCommand.ok;

/**
 * Server economy inflation, tied to the two server-side money flows:
 *  - /sell and sell chests PRINT money (the server pays) -> the index goes up and sales pay a little less,
 *  - the server shop BURNS money (players pay the server) -> the index goes down and shop prices follow the index.
 * Rules in InflationLogic. Data: config/omnitools/inflation.json.
 */
final class Inflation {
    static final Path FILE = Store.DIR.resolve("inflation.json");

    static boolean enabled = true;
    static boolean sellEffect = true;
    static double index = 100.0;
    static double minIndex = 80.0;
    static double maxIndex = 200.0;
    static long scale = 5_000_000L;       // net money that moves the index by "sensitivity" points
    static double sensitivity = 2.0;
    static double decayPercent = 3.0;     // per hour, nullToEmpty the distance to 100
    static long printedTotal, burnedTotal;
    private static long lastTick = System.currentTimeMillis();
    private static boolean dirty;

    private Inflation() {}

    static synchronized void load() {
        index = 100.0;
        printedTotal = 0;
        burnedTotal = 0;
        lastTick = System.currentTimeMillis();
        Store.loadFile(FILE, r -> {
            if (r.has("enabled")) enabled = r.getValue("enabled").getAsBoolean();
            if (r.has("sellEffect")) sellEffect = r.getValue("sellEffect").getAsBoolean();
            if (r.has("minIndex")) minIndex = Math.max(10, Math.min(100, r.getValue("minIndex").getAsDouble()));
            if (r.has("maxIndex")) maxIndex = Math.max(100, Math.min(1000, r.getValue("maxIndex").getAsDouble()));
            if (r.has("scale")) scale = Math.max(1000, r.getValue("scale").getAsLong());
            if (r.has("sensitivity")) sensitivity = Math.max(0, Math.min(100, r.getValue("sensitivity").getAsDouble()));
            if (r.has("decayPercent")) decayPercent = Math.max(0, Math.min(100, r.getValue("decayPercent").getAsDouble()));
            if (r.has("index")) index = InflationLogic.clamp(r.getValue("index").getAsDouble(), minIndex, maxIndex);
            if (r.has("printedTotal")) printedTotal = r.getValue("printedTotal").getAsLong();
            if (r.has("burnedTotal")) burnedTotal = r.getValue("burnedTotal").getAsLong();
        }, () -> { });
    }

    static synchronized void save() {
        try {
            JsonObject r = new JsonObject();
            r.addProperty("enabled", enabled);
            r.addProperty("sellEffect", sellEffect);
            r.addProperty("minIndex", minIndex);
            r.addProperty("maxIndex", maxIndex);
            r.addProperty("scale", scale);
            r.addProperty("sensitivity", sensitivity);
            r.addProperty("decayPercent", decayPercent);
            r.addProperty("index", index);
            r.addProperty("printedTotal", printedTotal);
            r.addProperty("burnedTotal", burnedTotal);
            Store.write(FILE, Store.GSON.toJson(r));
            dirty = false;
        } catch (Exception e) {
            Mc.LOG.error("inflation.json could not be written", e);
        }
    }

    /** The server paid players this much (sell). */
    static synchronized void printed(long amount) {
        if (amount <= 0) return;
        printedTotal += amount;
        if (enabled) index = InflationLogic.move(index, amount, 0, scale, sensitivity, minIndex, maxIndex);
        dirty = true;
    }

    /** Players paid the server this much (shop). */
    static synchronized void burned(long amount) {
        if (amount <= 0) return;
        burnedTotal += amount;
        if (enabled) index = InflationLogic.move(index, 0, amount, scale, sensitivity, minIndex, maxIndex);
        dirty = true;
    }

    /** Shop price factor in percent (100 = normal). */
    static synchronized double shopIndex() { return enabled ? index : 100.0; }

    static long shopPrice(long base) { return InflationLogic.shopPrice(base, shopIndex()); }

    /** Sell payout factor in percent (100 = normal). */
    static synchronized int sellFactor() { return enabled ? InflationLogic.sellFactorPercent(index, sellEffect) : 100; }

    /** Once a minute: drift towards 100, save when something changed. */
    static synchronized void housekeeping() {
        long now = System.currentTimeMillis();
        double hours = (now - lastTick) / 3_600_000.0;
        lastTick = now;
        double before = index;
        index = InflationLogic.clamp(InflationLogic.decay(index, hours, decayPercent), minIndex, maxIndex);
        if (Math.abs(index - before) > 0.0005) dirty = true;
        if (dirty) save();
    }

    static String text() { return String.format(Locale.ROOT, "%.1f%%", shopIndex()); }

    /** "+12%" / "-5%" / "" for tooltips. */
    static String delta() {
        double d = shopIndex() - 100.0;
        if (Math.abs(d) < 0.05) return "";
        return String.format(Locale.ROOT, "%+.0f%%", d);
    }

    static LiteralArgumentBuilder<CommandSourceStack> playerNode() {
        return lit("inflation").executes(Inflation::show);
    }

    private static int show(CommandContext<CommandSourceStack> c) {
        Store.ensure();
        ok(c.getSource(), "Inflation: \u00a7f" + (enabled ? text() : "off"));
        line(c.getSource(), "\u00a77Shop prices are \u00a7f" + String.format(Locale.ROOT, "%.0f", shopIndex()) + "%\u00a77 nullToEmpty normal, selling pays \u00a7f" + sellFactor() + "%\u00a77 nullToEmpty normal.");
        line(c.getSource(), "\u00a77Selling to the server pushes it up, buying from the shop pulls it down, and it settles back to 100% over time.");
        return 1;
    }

    static LiteralArgumentBuilder<CommandSourceStack> adminTree() {
        return lit("inflation").requires(OmniCommand::admin)
                .executes(c -> {
                    show(c);
                    line(c.getSource(), "\u00a77Printed (sales): \u00a7f" + Settings.money(printedTotal) + "\u00a77, burned (shop): \u00a7f" + Settings.money(burnedTotal)
                            + "\u00a77, range " + (int) minIndex + "-" + (int) maxIndex + "%, scale " + Settings.money(scale) + " = " + sensitivity + " points, decay " + decayPercent + "%/h");
                    return 1;
                })
                .then(lit("enabled").then(arg("value", BoolArgumentType.bool()).executes(c -> {
                    enabled = BoolArgumentType.getBool(c, "value");
                    save();
                    ok(c.getSource(), "Inflation " + (enabled ? "on" : "off") + ".");
                    return 1;
                })))
                .then(lit("set").then(arg("percent", DoubleArgumentType.doubleArg(10, 1000)).executes(c -> {
                    synchronized (Inflation.class) { index = InflationLogic.clamp(DoubleArgumentType.getDouble(c, "percent"), minIndex, maxIndex); }
                    save();
                    ok(c.getSource(), "Index set to " + text());
                    return 1;
                })))
                .then(lit("reset").executes(c -> {
                    synchronized (Inflation.class) { index = 100.0; printedTotal = 0; burnedTotal = 0; }
                    save();
                    ok(c.getSource(), "Inflation reset to 100%.");
                    return 1;
                }));
    }
}
