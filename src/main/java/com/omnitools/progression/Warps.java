package com.omnitools.progression;

import com.omnitools.audio.Acoustic;
import com.omnitools.core.Cfg;
import com.omnitools.core.JsonFile;
import com.omnitools.core.Log;
import com.omnitools.core.Msg;
import com.omnitools.core.Perm;
import com.omnitools.ui.Icons;
import com.omnitools.ui.Panel;
import com.omnitools.ui.UiService;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/** Admin-defined warps with permission gating and a clickable warp menu. */
public final class Warps {
    public static final class Warp {
        public String world = "minecraft:overworld";
        public double x, y, z;
        public float yaw;
        public boolean adminOnly;
    }

    private static final Map<String, Warp> WARPS = new LinkedHashMap<>();
    private static Path file;

    private Warps() {}

    public static void init(Path dataDir) {
        file = dataDir.resolve("warps.json");
        @SuppressWarnings("unchecked")
        Map<String, Warp> raw = JsonFile.load(file, Map.class, LinkedHashMap::new);
        if (raw != null) WARPS.putAll(raw);
        if (WARPS.isEmpty()) {
            MinecraftServer server = com.omnitools.OmniTools.server();
            if (server != null) {
                ServerLevel level = server.overworld();
                Warp spawn = new Warp();
                spawn.world = level.dimension().identifier().toString();
                var sp = level.getRespawnData().pos();
                spawn.x = sp.getX() + 0.5;
                spawn.y = sp.getY() + 1;
                spawn.z = sp.getZ() + 0.5;
                WARPS.put("spawn", spawn);
                save();
            }
        }
        Log.info("Warps: " + WARPS.size());
    }

    public static String set(ServerPlayer p, String name) {
        Warp w = new Warp();
        w.world = p.level().dimension().identifier().toString();
        w.x = p.getX();
        w.y = p.getY();
        w.z = p.getZ();
        w.yaw = p.getYRot();
        WARPS.put(name.toLowerCase(), w);
        save();
        return null;
    }

    public static String remove(String name) {
        return WARPS.remove(name.toLowerCase()) == null ? "No such warp." : null;
    }

    public static String teleport(ServerPlayer p, String name) {
        if (!Cfg.get().progression.warps) return "Warps are disabled.";
        Warp w = WARPS.get(name.toLowerCase());
        if (w == null) return "No warp named " + name + ".";
        if (w.adminOnly && !Perm.admin(p)) return "That warp is staff only.";
        ServerLevel level = com.omnitools.world.Worlds.level(p.level().getServer(), w.world);
        if (level == null) return "Warp world is missing.";
        p.teleportTo(level, w.x, w.y, w.z, java.util.Set.of(), w.yaw, 0f, false);
        p.sendSystemMessage(Msg.c("&aWarpped to &f" + name + "&a."));
        Acoustic.play(p, Acoustic.Cue.CHIME);
        return null;
    }

    public static void open(ServerPlayer p) {
        Panel panel = Panel.of("&8&lOmniTools &8» &7Warps", 5);
        panel.fill(Icons.filler());
        int slot = 10;
        for (Map.Entry<String, Warp> e : WARPS.entrySet()) {
            if (e.getValue().adminOnly && !Perm.admin(p)) continue;
            if (slot > 43) break;
            panel.put(slot++, Icons.of(Items.ENDER_PEARL, "&b" + e.getKey(),
                    "&7World: &f" + e.getValue().world,
                    "&8Click to teleport"), p2 -> {
                        String err = teleport(p2, e.getKey());
                        if (err != null) p2.sendSystemMessage(Msg.c("&c" + err));
                        else UiService.close(p2);
                    });
        }
        panel.put(36, Icons.back(), UiService::close);
        panel.put(44, Icons.close(), UiService::close);
        UiService.open(p, panel);
    }

    public static Map<String, Warp> all() {
        return WARPS;
    }

    public static void save() {
        if (file != null) JsonFile.saveAsync(file, WARPS);
    }
}
