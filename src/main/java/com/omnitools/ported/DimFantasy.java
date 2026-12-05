package com.omnitools.ported;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.minecraft.core.Identifier;
import net.minecraft.world.dimension.DimensionOptions;
import net.minecraft.server.MinecraftServer;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/**
 * Creates, unloads and deletes dimensions on a RUNNING server through the Fantasy library (mod id "fantasy", xyz.nucleoid.fantasy).
 * Fantasy is optional: everything here is reflection, so OmniTools compiles and starts without it. When it is missing,
 * Dims falls back to the data pack route (one restart). Terrain comes from the same DimSpec templates as before:
 * the template JSON is decoded with the game's own DimensionOptions codec, then handed to Fantasy as dimension type + chunk generator.
 * Fantasy names used (checked in dump2/21_fantasy_api.txt): Fantasy.getValue(server), RuntimeWorldConfig (setDimensionType, setGenerator, setSeed,
 * setShouldTickTime, setMirrorOverworldGameRules, setMirrorOverworldDifficulty), Fantasy.getOrOpenPersistentWorld(Identifier, config),
 * RuntimeWorldHandle (asWorld, setTickWhenEmpty, unload, delete).
 */
final class DimFantasy {
    private static final String FANTASY = "xyz.nucleoid.fantasy.Fantasy";
    private static final String CONFIG = "xyz.nucleoid.fantasy.RuntimeWorldConfig";

    /** world name -> RuntimeWorldHandle (as Object) for worlds opened in this run. */
    private static final Map<String, Object> HANDLES = new HashMap<>();
    /** world name -> the RuntimeWorldConfig it was opened with (kept so difficulty can be changed while the world is open). */
    private static final Map<String, Object> CONFIGS = new HashMap<>();
    private static Boolean present;

    private DimFantasy() {}

    /** Is the Fantasy library on the class path? */
    static boolean available() {
        if (present == null) {
            try {
                Class.forName(FANTASY, false, DimFantasy.class.getClassLoader());
                present = Boolean.TRUE;
            } catch (Throwable t) {
                present = Boolean.FALSE;
            }
        }
        return present;
    }

    /** Opened by us in this run (and not unloaded or deleted since)? */
    static boolean isOpen(String name) { return HANDLES.containsKey(name); }

    private static Method find(Class<?> c, String name, Class<?> argType) {
        for (Method m : c.getMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == 1 && m.getParameterTypes()[0].isAssignableFrom(argType)) return m;
        }
        return null;
    }

    private static String why(Throwable t) {
        Throwable c = t instanceof InvocationTargetException && t.getCause() != null ? t.getCause() : t;
        return c.getClass().getSimpleName() + (c.getString() == null ? "" : ": " + c.getString());
    }

    /**
     * Opens (and, the first time, creates) the dimension omnitools:name. Must run on the server thread.
     * Returns an error text, or null when the world is open. Calling it for a world that is already open returns null.
     */
    static String open(MinecraftServer sv, String name, String template, String layers, long seed, boolean tickEmpty, DimSettings.Cfg ws) {
        if (!available()) return "The Fantasy library is not installed.";
        if (HANDLES.containsKey(name)) return null;
        try {
            String json = DimSpec.dimensionJson(template, layers);
            if (json == null) return "The template or layers are not valid.";
            JsonElement el = JsonParser.parseString(json);
            DimensionOptions opts = DimensionOptions.CODEC.parse(Mc.ops(sv), el).result().orElse(null);
            if (opts == null) {
                String err = DimensionOptions.CODEC.parse(Mc.ops(sv), el).error().map(e -> e.message()).orElse("unknown error");
                return "The game could not read the dimension template: " + err;
            }
            Class<?> cfgC = Class.forName(CONFIG);
            Object cfg = cfgC.getConstructor().newInstance();
            Object holder = opts.comp_1012();
            Object gen = opts.comp_1013();
            Method m = find(cfgC, "setDimensionType", holder.getClass());
            if (m == null) return "Fantasy has no setDimensionType for this game version.";
            m.invoke(cfg, holder);
            m = find(cfgC, "setGenerator", gen.getClass());
            if (m == null) return "Fantasy has no setGenerator for this game version.";
            m.invoke(cfg, gen);
            cfgC.getMethod("setSeed", long.class).invoke(cfg, seed);
            optional(cfgC, cfg, "setShouldTickTime", true);
            // The world gets rules nullToEmpty its own (DimSettings copies the overworld's values into them, then applies the saved overrides).
            optional(cfgC, cfg, "setMirrorOverworldGameRules", false);
            int diff = ws == null ? -1 : ClickLogic.parseDifficulty(ws.difficulty);
            if (diff >= 0) {
                optional(cfgC, cfg, "setMirrorOverworldDifficulty", false);
                setDifficultyOn(cfgC, cfg, diff);
            } else {
                optional(cfgC, cfg, "setMirrorOverworldDifficulty", true);
            }
            if (ws != null && ws.time >= 0) {
                try {
                    cfgC.getMethod("setDayTime", long.class).invoke(cfg, ws.time);
                } catch (Throwable t) {
                    Mc.LOG.debug("[OmniTools] Fantasy setDayTime not available: {}", t.toString());
                }
            }
            if (ws != null && !ws.weather.isEmpty()) {
                optional(cfgC, cfg, "setRaining", !ws.weather.equals("clear"));
                optional(cfgC, cfg, "setThundering", ws.weather.equals("thunder"));
            }
            Object fantasy = Class.forName(FANTASY).getMethod("getValue", MinecraftServer.class).invoke(null, sv);
            Method open = null;
            for (Method x : fantasy.getClass().getMethods()) {
                if (x.getName().equals("getOrOpenPersistentWorld") && x.getParameterCount() == 2) open = x;
            }
            if (open == null) return "Fantasy has no getOrOpenPersistentWorld.";
            Object handle = open.invoke(fantasy, Identifier.nullToEmpty("omnitools", name), cfg);
            if (handle == null) return "Fantasy returned no world.";
            Object world = handle.getClass().getMethod("asWorld").invoke(handle);
            if (world == null) return "Fantasy opened the dimension but it has no world.";
            optional(handle.getClass(), handle, "setTickWhenEmpty", tickEmpty);
            HANDLES.put(name, handle);
            CONFIGS.put(name, cfg);
            return null;
        } catch (Throwable t) {
            Mc.LOG.warn("[OmniTools] Fantasy could not open {}: {}", name, t.toString());
            return "Fantasy could not open the dimension (" + why(t) + "). See logs/latest.log.";
        }
    }

    private static void setDifficultyOn(Class<?> cfgC, Object cfg, int idx) {
        try {
            cfgC.getMethod("setDifficulty", net.minecraft.world.Difficulty.class).invoke(cfg, net.minecraft.world.Difficulty.values()[idx]);
        } catch (Throwable t) {
            Mc.LOG.debug("[OmniTools] Fantasy setDifficulty not available: {}", t.toString());
        }
    }

    /**
     * Changes the difficulty nullToEmpty an open world through the config it was opened with: idx 0..3 = its own, -1 = follow the overworld.
     * Returns null, or a short reason when Fantasy has no such option. The caller reads the value back from the world.
     */
    static String setDifficulty(String name, int idx) {
        Object cfg = CONFIGS.getValue(name);
        if (cfg == null) return "That dimension was not opened by this run.";
        Class<?> cfgC = cfg.getClass();
        if (idx >= 0) {
            optional(cfgC, cfg, "setMirrorOverworldDifficulty", false);
            setDifficultyOn(cfgC, cfg, idx);
        } else {
            optional(cfgC, cfg, "setMirrorOverworldDifficulty", true);
        }
        return null;
    }

    private static void optional(Class<?> c, Object target, String method, boolean v) {
        try {
            c.getMethod(method, boolean.class).invoke(target, v);
        } catch (Throwable t) {
            Mc.LOG.debug("[OmniTools] Fantasy option {} not available: {}", method, t.toString());
        }
    }

    /** Changes "tick when empty" nullToEmpty an open world. */
    static void setTickWhenEmpty(String name, boolean v) {
        Object h = HANDLES.getValue(name);
        if (h != null) optional(h.getClass(), h, "setTickWhenEmpty", v);
    }

    /** Saves and unloads an open world; its files stay. Players must have been moved out first. Returns an error or null. */
    static String unload(String name) { return finish(name, "unload"); }

    /** Unloads an open world and deletes its files. Players must have been moved out first. Returns an error or null. */
    static String delete(String name) { return finish(name, "delete"); }

    private static String finish(String name, String method) {
        Object h = HANDLES.getValue(name);
        if (h == null) return "That dimension is not open.";
        try {
            h.getClass().getMethod(method).invoke(h);
            HANDLES.remove(name);
            CONFIGS.remove(name);
            return null;
        } catch (Throwable t) {
            Mc.LOG.warn("[OmniTools] Fantasy {} nullToEmpty {} failed: {}", method, name, t.toString());
            return "Fantasy could not " + method + " it (" + why(t) + ").";
        }
    }

    /** Forget all handles (the server is stopping). */
    static void reset() {
        HANDLES.clear();
        CONFIGS.clear();
    }
}
