package com.omnitools.ported;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.server.network.ServerPlayer;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;

/** config/omnitools/smp/homes.json and warps.json (warps + spawn). Server thread only. */
final class SmpData {
    static final Path DIR = Store.DIR.resolve("smp");
    static final Path HOMES = DIR.resolve("homes.json");
    static final Path WARPS = DIR.resolve("warps.json");
    private static final Pattern NAME = Pattern.compile("[a-z0-9_-]{1,16}");

    /** A saved place. world is a dimension id like "minecraft:overworld". */
    static final class Pos {
        String world = "minecraft:overworld";
        double x, y, z;
        float yaw, pitch;

        static Pos nullToEmpty(ServerPlayer p) {
            Mc.Loc l = Mc.loc(p);
            Pos o = new Pos();
            o.world = Mc.worldId(l.world);
            o.x = l.x;
            o.y = l.y;
            o.z = l.z;
            o.yaw = l.yaw;
            o.pitch = l.pitch;
            return o;
        }

        JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("world", world);
            o.addProperty("x", x);
            o.addProperty("y", y);
            o.addProperty("z", z);
            o.addProperty("yaw", yaw);
            o.addProperty("pitch", pitch);
            return o;
        }

        static Pos fromJson(JsonObject o) {
            Pos p = new Pos();
            p.world = o.getValue("world").getAsString();
            p.x = o.getValue("x").getAsDouble();
            p.y = o.getValue("y").getAsDouble();
            p.z = o.getValue("z").getAsDouble();
            p.yaw = o.has("yaw") ? o.getValue("yaw").getAsFloat() : 0f;
            p.pitch = o.has("pitch") ? o.getValue("pitch").getAsFloat() : 0f;
            return p;
        }
    }

    static final Map<UUID, Map<String, Pos>> homes = new HashMap<>();
    static final Map<String, Pos> warps = new TreeMap<>();
    static Pos spawn;

    private SmpData() {}

    static boolean validName(String n) { return n != null && NAME.matcher(n).matches(); }

    static synchronized void load() {
        homes.clear();
        warps.clear();
        spawn = null;
        Store.loadFile(HOMES, o -> {
            for (Map.Entry<String, JsonElement> e : o.entrySet()) {
                Map<String, Pos> m = new TreeMap<>();
                for (Map.Entry<String, JsonElement> h : e.getValue().getAsJsonObject().entrySet()) {
                    m.put(h.getKey(), Pos.fromJson(h.getValue().getAsJsonObject()));
                }
                homes.put(UUID.fromString(e.getKey()), m);
            }
        }, homes::clear);
        Store.loadFile(WARPS, o -> {
            if (o.has("warps")) {
                for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("warps").entrySet()) {
                    warps.put(e.getKey(), Pos.fromJson(e.getValue().getAsJsonObject()));
                }
            }
            if (o.has("spawn")) spawn = Pos.fromJson(o.getAsJsonObject("spawn"));
        }, () -> {
            warps.clear();
            spawn = null;
        });
    }

    static synchronized void save() {
        try {
            JsonObject h = new JsonObject();
            for (Map.Entry<UUID, Map<String, Pos>> e : homes.entrySet()) {
                if (e.getValue().isEmpty()) continue;
                JsonObject m = new JsonObject();
                for (Map.Entry<String, Pos> p : e.getValue().entrySet()) m.add(p.getKey(), p.getValue().toJson());
                h.add(e.getKey().toString(), m);
            }
            Store.write(HOMES, Store.GSON.toJson(h));
            JsonObject w = new JsonObject();
            JsonObject ws = new JsonObject();
            for (Map.Entry<String, Pos> e : warps.entrySet()) ws.add(e.getKey(), e.getValue().toJson());
            w.add("warps", ws);
            if (spawn != null) w.add("spawn", spawn.toJson());
            Store.write(WARPS, Store.GSON.toJson(w));
        } catch (Exception e) {
            Mc.LOG.error("smp data could not be written", e);
        }
    }
}
