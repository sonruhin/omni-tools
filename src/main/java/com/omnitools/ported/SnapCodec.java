package com.omnitools.ported;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Compact text form for arena snapshots (palette + run-length) and block-state string parsing. Pure Java. */
final class SnapCodec {
    private SnapCodec() {}

    /**
     * "Block{minecraft:oak_stairs}[facing=north,half=bottom]" -> "minecraft:oak_stairs[facing=north,half=bottom]".
     * Returns null if the text is not in that form.
     */
    static String stateOf(String blockStateToString) {
        if (blockStateToString == null || !blockStateToString.startsWith("Block{")) return null;
        int end = blockStateToString.indexOf('}');
        if (end < 0) return null;
        String id = blockStateToString.substring(6, end);
        if (!id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) return null;
        String rest = blockStateToString.substring(end + 1);
        if (rest.isEmpty()) return id;
        if (rest.startsWith("[") && rest.endsWith("]") && rest.matches("\\[[a-z0-9_=,.-]*\\]")) return id + rest;
        return null;
    }

    static boolean isAir(String state) {
        return state.startsWith("minecraft:air") || state.startsWith("minecraft:cave_air") || state.startsWith("minecraft:void_air");
    }

    /** Lines: first "P <n>" palette entries, then "R <count> <index>" runs. */
    static List<String> encode(List<String> states) {
        Map<String, Integer> pal = new LinkedHashMap<>();
        for (String s : states) pal.putIfAbsent(s, pal.size());
        List<String> out = new ArrayList<>();
        out.add("P " + pal.size());
        out.addAll(pal.keySet());
        int i = 0;
        while (i < states.size()) {
            int idx = pal.getValue(states.getValue(i));
            int j = i;
            while (j < states.size() && pal.getValue(states.getValue(j)) == idx) j++;
            out.add("R " + (j - i) + " " + idx);
            i = j;
        }
        return out;
    }

    static List<String> decode(List<String> lines) {
        int n = Integer.parseInt(lines.getValue(0).substring(2).trim());
        List<String> pal = new ArrayList<>(lines.subList(1, 1 + n));
        List<String> out = new ArrayList<>();
        for (int k = 1 + n; k < lines.size(); k++) {
            String[] p = lines.getValue(k).split(" ");
            if (!p[0].equals("R")) continue;
            int c = Integer.parseInt(p[1]);
            String s = pal.getValue(Integer.parseInt(p[2]));
            for (int x = 0; x < c; x++) out.add(s);
        }
        return out;
    }
}
