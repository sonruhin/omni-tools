package com.omnitools.combat;

import com.omnitools.OmniTools;
import com.omnitools.core.JsonFile;
import com.omnitools.core.Log;
import com.omnitools.core.Msg;
import com.omnitools.core.Perm;
import com.omnitools.ui.Icons;
import com.omnitools.ui.Panel;
import com.omnitools.ui.UiService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Named duel arenas persisted to arenas.json; each has a centre, radius and two spawn points. */
public final class Arenas {
    public static final class Arena {
        public String name = "";
        public String world = "minecraft:overworld";
        public double x, y, z;
        public int radius = 20;
    }

    private static final Map<String, Arena> ARENAS = new LinkedHashMap<>();
    private static Path file;

    private Arenas() {}

    public static void init(Path dataDir) {
        file = dataDir.resolve("arenas.json");
        @SuppressWarnings("unchecked")
        Map<String, Arena> raw = JsonFile.load(file, Map.class, LinkedHashMap::new);
        if (raw != null) ARENAS.putAll(raw);
        if (ARENAS.isEmpty()) {
            Arena a = new Arena();
            a.name = "spawn";
            var overworld = OmniTools.server() == null ? null : OmniTools.server().overworld();
            if (overworld != null) {
                BlockPos sp = overworld.getRespawnData().pos();
                a.x = sp.getX() + 0.5;
                a.y = sp.getY() + 1;
                a.z = sp.getZ() + 0.5;
                a.world = overworld.dimension().identifier().toString();
            }
            ARENAS.put(a.name, a);
            save();
        }
        Log.info("Arenas: " + ARENAS.size());
    }

    public static Arena create(ServerPlayer p, String name) {
        Arena a = new Arena();
        a.name = name.toLowerCase();
        a.world = p.level().dimension().identifier().toString();
        a.x = p.getX();
        a.y = p.getY();
        a.z = p.getZ();
        a.radius = 20;
        ARENAS.put(a.name, a);
        save();
        return a;
    }

    public static Arena random() {
        List<Arena> list = new ArrayList<>(ARENAS.values());
        if (list.isEmpty()) return null;
        return list.get((int) (Math.random() * list.size()));
    }

    public static Arena get(String name) {
        return ARENAS.get(name == null ? "" : name.toLowerCase());
    }

    public static ServerLevel level(Arena a) {
        MinecraftServer server = OmniTools.server();
        if (server == null) return null;
        ServerLevel l = com.omnitools.world.Worlds.level(server, a.world);
        return l == null ? server.overworld() : l;
    }

    public static double[] spawn(Arena a, boolean first) {
        double dx = first ? -Math.min(8, a.radius / 2.0) : Math.min(8, a.radius / 2.0);
        return new double[]{a.x + dx, a.y, a.z};
    }

    public static void open(ServerPlayer p) {
        Panel panel = Panel.of("&8&lOmniTools &8» &7Arenas", 5);
        panel.fill(Icons.filler());
        int slot = 10;
        for (Arena a : ARENAS.values()) {
            panel.put(slot++, Icons.of(Items.MAP, "&b" + a.name,
                    "&7World: &f" + a.world,
                    "&7Centre: &f" + (int) a.x + ", " + (int) a.y + ", " + (int) a.z,
                    "&7Radius: &f" + a.radius));
            if ((slot - 10) % 7 == 0) slot += 2;
        }
        if (Perm.admin(p)) {
            panel.put(38, Icons.of(Items.GOLDEN_SHOVEL, "&a&lCreate arena here",
                    "&7Name: &farena" + (ARENAS.size() + 1)), p2 -> {
                Arena a = create(p2, "arena" + (ARENAS.size() + 1));
                p2.sendSystemMessage(Msg.c("&aArena &f" + a.name + " &acreated at your position."));
                open(p2);
            });
        }
        panel.put(36, Icons.back(), p2 -> UiService.close(p2));
        panel.put(44, Icons.close(), UiService::close);
        UiService.open(p, panel);
    }

    public static void save() {
        if (file != null) JsonFile.saveAsync(file, ARENAS);
    }

    public static Map<String, Arena> all() {
        return ARENAS;
    }
}
