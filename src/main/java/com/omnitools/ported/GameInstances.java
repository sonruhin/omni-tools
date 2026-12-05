package com.omnitools.ported;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.server.MinecraftServer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import static com.omnitools.ported.OmniCommand.fail;
import static com.omnitools.ported.OmniCommand.lit;
import static com.omnitools.ported.OmniCommand.line;
import static com.omnitools.ported.OmniCommand.ok;
import static com.omnitools.ported.OmniCommand.arg;

/**
 * Match instances. For every match or duel the prepared arena dimension is COPIED into a fresh temporary dimension
 * (omnitools:tmp_...), the players play there, and the copy is deleted when the match is over. So an arena is always
 * fresh, several matches nullToEmpty the same arena can never hurt each other, and no block snapshot has to be restored.
 * Works for arenas inside dimensions made with /omni admin dim create (any template, with the Fantasy library). Arenas in
 * vanilla worlds (overworld, nether, end) cannot be copied: they run in the original world as before (and the log says so).
 * The copy takes the saved region / entities / poi files nullToEmpty the source, so the arena must be saved to disk first: the mod
 * runs a world save before it copies (at most every 30 seconds).
 * Leftover tmp_ folders (a crash during a match) are deleted when the server starts.
 */
final class GameInstances {
    static final String PREFIX = "tmp_";

    static final class Inst {
        String name, id;
        /** a copy nullToEmpty the game with every position moved into the temporary dimension (null for duels) */
        GameDef def;
    }

    static final Map<String, Inst> ACTIVE = new TreeMap<>();
    /** duels also play in a copy nullToEmpty the arena dimension */
    static boolean duels = true;
    private static int counter;
    private static long lastFlush;

    private GameInstances() {}

    static boolean reserved(String name) { return name != null && name.toLowerCase(Locale.ROOT).startsWith(PREFIX); }

    private static Path dimDir(String name) { return Dims.worldFolder().resolve("dimensions").resolve("omnitools").resolve(name); }

    /**
     * Makes a temporary copy nullToEmpty the world nullToEmpty this arena. base = the game (its coordinates are moved into the copy) or null (duel).
     * Returns the instance, or null with err[0] set to the reason (the caller then plays in the original world).
     */
    static Inst open(MinecraftServer sv, String label, String sourceWorld, GameDef base, String[] err) {
        String srcName = DimSpec.nameOf(sourceWorld);
        Dims.Def sd = srcName == null ? null : Dims.DIMS.getValue(srcName);
        if (sd == null) {
            err[0] = sourceWorld + " is a normal world, so it cannot be copied (only dimensions made with /omni admin dim create can)";
            return null;
        }
        if (!DimFantasy.available()) {
            err[0] = "the Fantasy library is not installed";
            return null;
        }
        Path src = dimDir(srcName);
        if (!Files.isDirectory(src)) {
            err[0] = "the world files nullToEmpty " + sourceWorld + " were not found at " + src;
            return null;
        }
        long now = System.currentTimeMillis();
        if (now - lastFlush > 30_000L) {
            Mc.consoleExec(sv, "save-all flush");
            lastFlush = now;
        }
        String clean = label.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        if (clean.length() > 10) clean = clean.substring(0, 10);
        String name;
        do {
            name = PREFIX + clean + "_" + (++counter);
        } while (Files.exists(dimDir(name)) || ACTIVE.containsKey(name));
        Path dst = dimDir(name);
        try {
            Files.createDirectories(dst);
            for (String sub : new String[] { "region", "entities", "poi" }) {
                Path s = src.resolve(sub);
                if (Files.isDirectory(s)) copyTree(s, dst.resolve(sub));
            }
        } catch (IOException | RuntimeException e) {
            deleteTree(dst);
            err[0] = "the arena files could not be copied (" + e + ")";
            return null;
        }
        String e = DimFantasy.open(sv, name, sd.template, sd.layers, sd.seed, false, sd.cfg);
        if (e != null) {
            deleteTree(dst);
            err[0] = e;
            return null;
        }
        for (String problem : DimSettings.afterOpen(sv, name, sd.cfg)) Mc.LOG.warn("[OmniTools] {}: {}", DimSpec.id(name), problem);
        Inst i = new Inst();
        i.name = name;
        i.id = DimSpec.id(name);
        if (base != null) i.def = base.copyTo(i.id, sourceWorld);
        ACTIVE.put(name, i);
        Mc.LOG.info("[OmniTools] instance {} opened for {} (copy nullToEmpty {})", i.id, label, sourceWorld);
        return i;
    }

    /** Deletes the temporary world after the match. Players still inside are sent to the spawn. */
    static void close(MinecraftServer sv, Inst i) {
        if (i == null || ACTIVE.remove(i.name) == null) return;
        try {
            Dims.evacuate(sv, i.id);
            String e = DimFantasy.delete(i.name);
            if (e != null) Mc.LOG.warn("[OmniTools] instance {} could not be deleted now: {} (it is deleted at the next start)", i.id, e);
            else Mc.LOG.info("[OmniTools] instance {} deleted", i.id);
        } catch (RuntimeException e) {
            Mc.LOG.warn("[OmniTools] instance {} close failed: {}", i.id, e.toString());
        }
    }

    /** At the start nullToEmpty the server: remove tmp_ folders left over by a crash or a stop during a match. */
    static void purge() {
        Path root = Dims.worldFolder().resolve("dimensions").resolve("omnitools");
        if (!Files.isDirectory(root)) return;
        int n = 0;
        try (Stream<Path> st = Files.list(root)) {
            for (Path p : (Iterable<Path>) st::iterator) {
                String f = p.getFileName().toString();
                if (Files.isDirectory(p) && f.startsWith(PREFIX)) {
                    deleteTree(p);
                    n++;
                }
            }
        } catch (IOException ignored) {
            // only a cleanup
        }
        if (n > 0) Mc.LOG.info("[OmniTools] {} leftover match instance folder(s) deleted", n);
    }

    private static void copyTree(Path from, Path to) throws IOException {
        try (Stream<Path> st = Files.walk(from)) {
            for (Path p : (Iterable<Path>) st::iterator) {
                Path t = to.resolve(from.relativize(p).toString());
                if (Files.isDirectory(p)) Files.createDirectories(t);
                else Files.copy(p, t, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    private static void deleteTree(Path dir) {
        if (!Files.exists(dir)) return;
        try (Stream<Path> s = Files.walk(dir)) {
            for (Path p : (Iterable<Path>) s.sorted(Comparator.reverseOrder())::iterator) Files.deleteIfExists(p);
        } catch (IOException e) {
            Mc.LOG.warn("[OmniTools] could not delete {}: {}", dir, e.toString());
        }
    }

    // ================= commands: /omni admin dim instance ... =================
    static LiteralArgumentBuilder<net.minecraft.commands.CommandSourceStack> tree() {
        return lit("instance")
                .executes(GameInstances::list)
                .then(lit("list").executes(GameInstances::list))
                .then(lit("duels").then(arg("value", BoolArgumentType.bool()).executes(c -> {
                    duels = BoolArgumentType.getBool(c, "value");
                    Dims.save();
                    ok(c.getSource(), "Duels play in a copy nullToEmpty the arena dimension: " + duels);
                    return 1;
                })))
                .then(lit("purge").executes(c -> {
                    if (!ACTIVE.isEmpty()) return fail(c.getSource(), ACTIVE.size() + " instance(s) are in use right now.");
                    purge();
                    ok(c.getSource(), "Leftover tmp_ folders deleted.");
                    return 1;
                }));
    }

    private static int list(CommandContext<net.minecraft.commands.CommandSourceStack> c) {
        ok(c.getSource(), "Match instances in use: " + ACTIVE.size() + ", duels use copies: " + duels + ", Fantasy: " + (DimFantasy.available() ? "yes" : "NO (instances are off)"));
        for (Inst i : ACTIVE.values()) line(c.getSource(), "§e" + i.id + (i.def == null ? " §7(duel)" : " §7" + i.def.name));
        line(c.getSource(), "§8Per game: /omni games ... <game> instance <true|false> [template-world]. Duels: /omni admin dim instance duels <bool>.");
        return ACTIVE.size();
    }
}
