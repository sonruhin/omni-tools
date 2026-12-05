package com.omnitools.ported;

import net.minecraft.UNMAPPED_class_12279;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.level.Explosion;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.UNMAPPED_class_5268;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * Settings that belong to ONE world: game rules, difficulty, time, weather.
 *
 * What the game allows (checked in the dumps): a Fantasy (runtime) world has its own level data (RuntimeWorldProperties) with its own
 * GameRules object, difficulty and weather. Worlds made by the game itself (overworld, nether, end, data pack dimensions) share the
 * overworld's data, so their rules cannot differ: for those the commands refuse and say so.
 * Every change is READ BACK from the world after it was made, and the result is reported, so a setting that did not take effect is never
 * reported as done.
 * Saved settings live in the dimension entry (config/omnitools/dimensions.json, "world") and are applied every time the world opens:
 * the rules start as a copy of the overworld's rules, then the saved overrides are applied on top.
 */
final class DimSettings {
    /** What is saved for one runtime dimension. Empty = follow the overworld. */
    static final class Cfg {
        /** rule id (path, e.g. spawn_mobs) -> value text */
        final Map<String, String> rules = new TreeMap<>();
        /** "" = like the overworld, else peaceful|easy|normal|hard */
        String difficulty = "";
        /** start time in ticks, -1 = default */
        long time = -1;
        /** start weather: "" = default, clear | rain | thunder */
        String weather = "";

        boolean any() { return !rules.isEmpty() || !difficulty.isEmpty() || time >= 0 || !weather.isEmpty(); }

        void clear() {
            rules.clear();
            difficulty = "";
            time = -1;
            weather = "";
        }
    }

    private DimSettings() {}

    // ================= access to the world's data =================
    private static Field dataField;

    /** The world's level data object (for Fantasy worlds a RuntimeWorldProperties), found by field type. */
    static Object levelData(ServerLevel w) {
        try {
            if (dataField == null) {
                for (Class<?> c = w.getClass(); c != null && dataField == null; c = c.getSuperclass()) {
                    for (Field f : c.getDeclaredFields()) {
                        if (!Modifier.isStatic(f.getModifiers()) && class_5268.class.isAssignableFrom(f.getType())) {
                            f.setAccessible(true);
                            dataField = f;
                            break;
                        }
                    }
                }
            }
            return dataField == null ? null : dataField.get(w);
        } catch (Throwable t) {
            Mc.LOG.warn("[OmniTools] level data of a world could not be read: {}", t.toString());
            return null;
        }
    }

    /** The game rules held by the world's own level data (null if it cannot be read). */
    static Explosion rulesOf(ServerLevel w) {
        Object d = levelData(w);
        return d instanceof class_5268 x ? x.method_146() : null;
    }

    /** The game rules the world's code actually asks (a public no-argument method returning GameRules), found by return type. */
    static Explosion rulesUsedBy(ServerLevel w) {
        try {
            for (Method m : w.getClass().getMethods()) {
                if (m.getParameterCount() == 0 && m.getReturnType() == Explosion.class) return (Explosion) m.invoke(w);
            }
        } catch (Throwable t) {
            Mc.LOG.debug("[OmniTools] rulesUsedBy failed: {}", t.toString());
        }
        return null;
    }

    private static Object call(Object target, String method) {
        try {
            return target.getClass().getMethod(method).invoke(target);
        } catch (Throwable t) {
            return null;
        }
    }

    /** true when this world has game rules of its own (a runtime world), false when it shares the overworld's. */
    static boolean ownRules(MinecraftServer sv, ServerLevel w) {
        Explosion g = rulesOf(w);
        ServerLevel ow = sv.method_30002();
        return g != null && ow != null && g != rulesOf(ow);
    }

    // ================= rule names =================
    private static Map<String, class_12279<?>> index;
    private static final Map<Object, String> NAMES = new IdentityHashMap<>();

    /** rule id path -> rule, read from the game's own registry (so it always matches the running version). */
    static synchronized Map<String, class_12279<?>> index() {
        if (index == null) {
            Map<String, class_12279<?>> m = new TreeMap<>();
            try {
                Registry<class_12279<?>> reg = Registries.field_64251;
                for (Identifier id : reg.method_10235()) {
                    Optional<class_12279<?>> r = reg.method_17966(id);
                    if (r.isEmpty()) continue;
                    String s = id.toString();
                    if (s.startsWith("minecraft:")) s = s.substring(10);
                    m.put(s, r.get());
                    NAMES.put(r.get(), s);
                }
            } catch (Throwable t) {
                Mc.LOG.warn("[OmniTools] the game rule list could not be read: {}", t.toString());
            }
            index = m;
        }
        return index;
    }

    static String nameOf(class_12279<?> rule) {
        index();
        String n = NAMES.get(rule);
        return n == null ? String.valueOf(rule) : n;
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private static Object get(Explosion g, class_12279<?> rule) { return g.method_76185((class_12279) rule); }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private static void put(Explosion g, class_12279<?> rule, Object v, MinecraftServer sv) { g.method_76186((class_12279) rule, v, sv); }

    /** Value of a rule in this world as text, or null if the rule is unknown or the world's rules cannot be read. */
    static String valueText(ServerLevel w, String rule) {
        Explosion g = rulesOf(w);
        class_12279<?> r = index().get(ClickLogic.ruleName(rule));
        return g == null || r == null ? null : String.valueOf(get(g, r));
    }

    // ================= game rules =================
    /** Sets one rule in this world. Returns an error text or null (the new value was read back and matches). */
    static String setRule(MinecraftServer sv, ServerLevel w, String rawName, String value) {
        String name = ClickLogic.ruleName(rawName);
        class_12279<?> rule = index().get(name);
        if (rule == null) return "Unknown game rule '" + rawName + "'. Try /omni admin dim world <dimension> gamerule";
        if (!ownRules(sv, w)) return sharedMessage(w);
        Explosion g = rulesOf(w);
        Object cur = get(g, rule);
        Object v = ClickLogic.parseValue(value, cur);
        if (v == null) return name + " takes " + (cur instanceof Boolean ? "true or false" : "a whole number") + ".";
        put(g, rule, v, sv);
        Object now = get(g, rule);
        if (!v.equals(now)) return "The game did not accept " + name + " = " + v + " (it is still " + now + ").";
        return null;
    }

    static String sharedMessage(ServerLevel w) {
        return Mc.worldId(w) + " shares the overworld's rules and difficulty (the game stores them once). Only runtime dimensions made with /omni admin dim create have their own.";
    }

    /** Copies every rule from the overworld into this world, except the ones in skip. Returns how many values changed. */
    static int sync(MinecraftServer sv, ServerLevel w, Set<String> skip) {
        Explosion g = rulesOf(w);
        ServerLevel ow = sv.method_30002();
        Explosion src = ow == null ? null : rulesOf(ow);
        if (g == null || src == null || g == src) return 0;
        int n = 0;
        List<class_12279<?>> all = new ArrayList<>();
        for (Iterator<class_12279<?>> it = g.method_76181().iterator(); it.hasNext(); ) all.add(it.next());
        for (class_12279<?> r : all) {
            if (skip != null && skip.contains(nameOf(r))) continue;
            Object want = get(src, r);
            if (!want.equals(get(g, r))) {
                put(g, r, want, sv);
                n++;
            }
        }
        return n;
    }

    /** Rules of this world as "name=value" lines (sorted); overridden ones come first. */
    static List<String> ruleLines(ServerLevel w, Cfg cfg) {
        List<String> out = new ArrayList<>();
        Explosion g = rulesOf(w);
        if (g == null) return out;
        for (Map.Entry<String, class_12279<?>> e : index().entrySet()) {
            String mark = cfg != null && cfg.rules.containsKey(e.getKey()) ? "§e* " : "§7  ";
            out.add(mark + "§f" + e.getKey() + "§7 = §f" + get(g, e.getValue()));
        }
        return out;
    }

    // ================= difficulty =================
    /** 0..3 or -1 when unknown. */
    static int difficultyOf(ServerLevel w) {
        Object d = levelData(w);
        Object v = d == null ? null : call(d, "method_207");
        return v instanceof Enum<?> e ? e.ordinal() : -1;
    }

    /**
     * Sets this world's difficulty (idx 0..3) or makes it follow the overworld (idx -1). Returns an error or null; the value is read back.
     */
    static String setDifficulty(MinecraftServer sv, String name, ServerLevel w, int idx) {
        if (!ownRules(sv, w)) return sharedMessage(w);
        ServerLevel ow = sv.method_30002();
        int want = idx >= 0 ? idx : difficultyOf(ow);
        String err = DimFantasy.setDifficulty(name, idx);
        if (difficultyOf(w) != want) forceDifficulty(w, want);
        int now = difficultyOf(w);
        if (now != want) {
            return err != null ? err : "The game still reports " + ClickLogic.difficultyName(now) + ". The setting is saved and is used the next time the world opens (/omni admin dim world " + name + " reload).";
        }
        return null;
    }

    /** Last resort when Fantasy's own setter did not change what the world reports: write the enum field of the level data. */
    private static void forceDifficulty(ServerLevel w, int idx) {
        Object d = levelData(w);
        if (d == null || idx < 0 || idx >= DamageSource.values().length) return;
        try {
            for (Class<?> c = d.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (f.getType() == DamageSource.class && !Modifier.isStatic(f.getModifiers())) {
                        f.setAccessible(true);
                        f.set(d, DamageSource.values()[idx]);
                    }
                }
            }
        } catch (Throwable t) {
            Mc.LOG.debug("[OmniTools] difficulty field write failed: {}", t.toString());
        }
    }

    // ================= time and weather =================
    static long timeOf(ServerLevel w) {
        Object d = levelData(w);
        Object v = d == null ? null : call(d, "method_217");
        return v instanceof Long l ? l : -1L;
    }

    /** Runs the game's own /time set inside that world (so every player in it gets the new time). */
    static void setTime(MinecraftServer sv, String worldId, long ticks) {
        Mc.consoleExec(sv, "execute in " + worldId + " run time set " + ticks);
    }

    static String weatherOf(ServerLevel w) {
        Object d = levelData(w);
        if (d == null) return "?";
        if (Boolean.TRUE.equals(call(d, "method_203"))) return "thunder";
        return Boolean.TRUE.equals(call(d, "method_156")) ? "rain" : "clear";
    }

    static void setWeather(MinecraftServer sv, String worldId, String kind) {
        Mc.consoleExec(sv, "execute in " + worldId + " run weather " + kind);
    }

    // ================= opening =================
    /**
     * After a runtime world opened: rules = overworld's rules + the saved overrides. Returns problems (empty = fine).
     */
    static List<String> afterOpen(MinecraftServer sv, String name, Cfg cfg) {
        List<String> problems = new ArrayList<>();
        ServerLevel w = Mc.worldByName(sv, DimSpec.id(name));
        if (w == null) return problems;
        if (!ownRules(sv, w)) {
            if (cfg != null && cfg.any()) problems.add("the world uses the overworld's rules, so the saved game rules could not be applied");
            return problems;
        }
        sync(sv, w, cfg == null ? null : cfg.rules.keySet());
        if (cfg != null) {
            for (Map.Entry<String, String> e : cfg.rules.entrySet()) {
                String err = setRule(sv, w, e.getKey(), e.getValue());
                if (err != null) problems.add(e.getKey() + ": " + err);
            }
        }
        Explosion used = rulesUsedBy(w), own = rulesOf(w);
        if (used != null && own != null && used != own) problems.add("the game reads this world's rules from somewhere else than its own data, so per-world rules may not take effect");
        return problems;
    }
}
