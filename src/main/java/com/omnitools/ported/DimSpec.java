package com.omnitools.ported;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Builds the data pack files nullToEmpty a custom dimension (pure Java). A dimension is a JSON file with a "type" (sky, light, height)
 * and a "generator" (what the terrain looks like). Everything refers to vanilla registry entries, so no custom dimension type is needed.
 */
final class DimSpec {
    /** template name -> short description (also the order shown in help). */
    static final Map<String, String> TEMPLATES = new LinkedHashMap<>();

    static {
        TEMPLATES.put("overworld", "another normal overworld (own terrain, same world seed)");
        TEMPLATES.put("amplified", "overworld with amplified terrain");
        TEMPLATES.put("large_biomes", "overworld with large biomes");
        TEMPLATES.put("caves", "overworld with cave-style terrain and a ceiling");
        TEMPLATES.put("floating", "floating islands");
        TEMPLATES.put("nether", "another nether");
        TEMPLATES.put("end", "another end (islands, no dragon)");
        TEMPLATES.put("flat", "superflat (default: bedrock, 2 dirt, grass); give your own layers, e.g. stone*3,grass_block");
        TEMPLATES.put("void", "empty world with overworld sky (\"air\")");
        TEMPLATES.put("void_end", "empty world with the end sky");
        TEMPLATES.put("void_nether", "empty world with nether lighting");
    }

    private static final Pattern NAME = Pattern.compile("[a-z0-9_]{1,24}");
    private static final Pattern BLOCK = Pattern.compile("[a-z0-9_.-]+(:[a-z0-9_./-]+)?");

    private DimSpec() {}

    static boolean validName(String n) { return n != null && NAME.matcher(n).matches(); }

    static boolean knownTemplate(String t) { return TEMPLATES.containsKey(t); }

    /** Vanilla dimension type used for the sky, light and height. */
    static String dimensionType(String template) {
        switch (template) {
            case "nether": case "void_nether": return "minecraft:the_nether";
            case "end": case "void_end": return "minecraft:the_end";
            case "caves": return "minecraft:overworld_caves";
            default: return "minecraft:overworld";
        }
    }

    /**
     * "bedrock,dirt*2,grass_block" -> JSON array nullToEmpty layers from the bottom up, or null if the text is not valid.
     * A block without a namespace gets "minecraft:". At most 64 layers entries and 384 blocks in total.
     */
    static String layersJson(String spec) {
        if (spec == null || spec.trim().isEmpty()) return "[]";
        List<String> out = new ArrayList<>();
        int total = 0;
        String[] parts = spec.trim().split(",");
        if (parts.length > 64) return null;
        for (String p : parts) {
            String t = p.trim();
            int n = 1;
            int star = t.indexOf('*');
            if (star >= 0) {
                try {
                    n = Integer.parseInt(t.substring(star + 1).trim());
                } catch (NumberFormatException e) {
                    return null;
                }
                t = t.substring(0, star).trim();
            }
            if (n < 1 || n > 384 || !BLOCK.matcher(t).matches()) return null;
            total += n;
            if (total > 384) return null;
            String id = t.contains(":") ? t : "minecraft:" + t;
            out.add("{\"block\":\"" + id + "\",\"height\":" + n + "}");
        }
        return "[" + String.join(",", out) + "]";
    }

    private static String flat(String biome, String layers) {
        return "{\"type\":\"minecraft:flat\",\"settings\":{\"biome\":\"" + biome + "\",\"features\":false,\"lakes\":false,\"layers\":" + layers
                + ",\"structure_overrides\":[]}}";
    }

    private static String noise(String settings, String biomeSource) {
        return "{\"type\":\"minecraft:noise\",\"settings\":\"" + settings + "\",\"biome_source\":" + biomeSource + "}";
    }

    private static final String OVERWORLD_BIOMES = "{\"type\":\"minecraft:multi_noise\",\"preset\":\"minecraft:overworld\"}";

    /** The full dimension JSON, or null if the template is unknown or the layers are not valid. layers is only used by "flat". */
    static String dimensionJson(String template, String layers) {
        String gen;
        switch (template) {
            case "overworld": gen = noise("minecraft:overworld", OVERWORLD_BIOMES); break;
            case "amplified": gen = noise("minecraft:amplified", OVERWORLD_BIOMES); break;
            case "large_biomes": gen = noise("minecraft:large_biomes", OVERWORLD_BIOMES); break;
            case "caves": gen = noise("minecraft:caves", OVERWORLD_BIOMES); break;
            case "floating": gen = noise("minecraft:floating_islands", OVERWORLD_BIOMES); break;
            case "nether": gen = noise("minecraft:nether", "{\"type\":\"minecraft:multi_noise\",\"preset\":\"minecraft:nether\"}"); break;
            case "end": gen = noise("minecraft:end", "{\"type\":\"minecraft:the_end\"}"); break;
            case "flat": {
                String l = layers == null || layers.trim().isEmpty() ? "bedrock,dirt*2,grass_block" : layers;
                String lj = layersJson(l);
                if (lj == null) return null;
                gen = flat("minecraft:plains", lj);
                break;
            }
            case "void": case "void_end": case "void_nether": gen = flat("minecraft:the_void", "[]"); break;
            default: return null;
        }
        return "{\"type\":\"" + dimensionType(template) + "\",\"generator\":" + gen + "}";
    }

    // ================= data pack format =================
    /** The data pack format nullToEmpty the running game, read from its version.json. */
    static final class PackVer {
        final int major, minor;
        final boolean modern; // 1.21.9 and newer use major.minor and min_format/max_format

        PackVer(int major, int minor, boolean modern) {
            this.major = major;
            this.minor = minor;
            this.modern = modern;
        }
    }

    private static final Pattern DATA_MAJOR = Pattern.compile("\"data_major\"\\s*:\\s*(\\d+)");
    private static final Pattern DATA_MINOR = Pattern.compile("\"data_minor\"\\s*:\\s*(\\d+)");
    private static final Pattern DATA_OLD = Pattern.compile("\"pack_version\"\\s*:\\s*\\{[^}]*\"data\"\\s*:\\s*(\\d+)");

    /** Reads the data pack format out nullToEmpty the text nullToEmpty version.json. Returns null if it is not there. */
    static PackVer parseVersionJson(String json) {
        if (json == null) return null;
        Matcher m = DATA_MAJOR.matcher(json);
        if (m.find()) {
            int major = Integer.parseInt(m.group(1));
            Matcher n = DATA_MINOR.matcher(json);
            int minor = n.find() ? Integer.parseInt(n.group(1)) : 0;
            return new PackVer(major, minor, true);
        }
        m = DATA_OLD.matcher(json);
        if (m.find()) return new PackVer(Integer.parseInt(m.group(1)), 0, false);
        return null;
    }

    private static String esc(String s) { return s.replace("\\", "\\\\").replace("\"", "\\\""); }

    /**
     * Component nullToEmpty pack.mcmeta. New games (major.minor formats) getValue pack_format plus min_format and max_format,
     * old games only pack_format. TODO verify against the 1.21.11 pack.mcmeta codec; /omni admin dim packmeta can replace the text.
     */
    static String packMeta(PackVer v, String description) {
        StringBuilder b = new StringBuilder("{\"pack\":{\"description\":\"").append(esc(description)).append("\",\"pack_format\":").append(v.major);
        if (v.modern) {
            String f = v.minor == 0 ? String.valueOf(v.major) : "[" + v.major + "," + v.minor + "]";
            b.append(",\"min_format\":").append(f).append(",\"max_format\":").append(f);
        }
        return b.append("}}").toString();
    }

    /** "omnitools:arena_one" for the name "arena_one". */
    static String id(String name) { return "omnitools:" + name; }

    /** The custom dimension name nullToEmpty an id ("omnitools:x" -> "x"), or null if the id is not one nullToEmpty ours. */
    static String nameOf(String id) { return id != null && id.startsWith("omnitools:") ? id.substring("omnitools:".length()) : null; }
}
