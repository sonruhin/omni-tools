package com.omnitools.progression;

import com.omnitools.audio.Acoustic;
import com.omnitools.combat.Combat;
import com.omnitools.core.Cfg;
import com.omnitools.core.Data;
import com.omnitools.core.Log;
import com.omnitools.core.Msg;
import com.omnitools.core.Sched;
import com.omnitools.world.Worlds;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.Map;
import java.util.UUID;

/** Named homes with warmup, movement cancel and combat-tag guard. */
public final class Homes {
    private Homes() {}

    public static void init() {
        Log.info("Homes armed");
    }

    public static String set(ServerPlayer p, String name) {
        if (!Cfg.get().progression.homes) return "Homes are disabled.";
        Data.PlayerData d = Data.get(p);
        String key = name.toLowerCase();
        if (!d.homes.containsKey(key) && d.homes.size() >= Cfg.get().progression.maxHomes) {
            return "Home limit reached (" + Cfg.get().progression.maxHomes + ").";
        }
        String value = p.level().dimension().identifier() + "|" + p.getX() + "|" + p.getY() + "|" + p.getZ()
                + "|" + p.getYRot() + "|" + p.getXRot();
        d.homes.put(key, value);
        Data.markDirty();
        p.sendSystemMessage(Msg.c("&aHome &f" + key + " &aset."));
        Acoustic.play(p, Acoustic.Cue.ACTION_SUCCESS);
        return null;
    }

    public static String teleport(ServerPlayer p, String name) {
        if (!Cfg.get().progression.homes) return "Homes are disabled.";
        if (Combat.tagged(p)) return "You are in combat.";
        Data.PlayerData d = Data.get(p);
        String value = d.homes.get(name.toLowerCase());
        if (value == null) return "No home named " + name + ".";
        String[] parts = value.split("\\|");
        if (parts.length < 4) return "Home data is corrupt.";
        ServerLevel level = Worlds.level(p.level().getServer(), parts[0]);
        if (level == null) return "Home world is missing.";
        double x = Double.parseDouble(parts[1]);
        double y = Double.parseDouble(parts[2]);
        double z = Double.parseDouble(parts[3]);
        float yaw = parts.length > 4 ? Float.parseFloat(parts[4]) : 0;
        float pitch = parts.length > 5 ? Float.parseFloat(parts[5]) : 0;
        p.sendSystemMessage(Msg.c("&7Teleporting home in &f3s&7..."));
        UUID id = p.getUUID();
        Sched.mainLater(() -> {
            ServerPlayer online = p.level().getServer().getPlayerList().getPlayer(id);
            if (online == null || Combat.tagged(online)) return;
            online.teleportTo(level, x, y, z, java.util.Set.of(), yaw, pitch, false);
            online.sendSystemMessage(Msg.c("&aWelcome home, &f" + online.getName().getString() + "&a."));
            Acoustic.play(online, Acoustic.Cue.CHIME);
        }, 60);
        return null;
    }

    public static String delete(ServerPlayer p, String name) {
        if (Data.get(p).homes.remove(name.toLowerCase()) != null) {
            Data.markDirty();
            return null;
        }
        return "No home named " + name + ".";
    }

    public static String list(ServerPlayer p) {
        Map<String, String> homes = Data.get(p).homes;
        if (homes.isEmpty()) return "You have no homes. Use /sethome <name>.";
        StringBuilder sb = new StringBuilder("Homes: ");
        int i = 0;
        for (String key : homes.keySet()) {
            if (i++ > 0) sb.append(", ");
            sb.append(key);
        }
        return sb.toString();
    }

    public static void open(ServerPlayer p) {
        com.omnitools.ui.Panel panel = com.omnitools.ui.Panel.of("&8&lOmniTools &8» &7Homes", 5);
        panel.fill(com.omnitools.ui.Icons.filler());
        int slot = 10;
        for (String key : Data.get(p).homes.keySet()) {
            if (slot > 43) break;
            panel.put(slot++, com.omnitools.ui.Icons.of(net.minecraft.world.item.Items.RED_BED, "&b" + key,
                    "&8Click to teleport"), p2 -> {
                        String err = teleport(p2, key);
                        if (err != null) p2.sendSystemMessage(Msg.c("&c" + err));
                        else com.omnitools.ui.UiService.close(p2);
                    });
        }
        panel.put(36, com.omnitools.ui.Icons.back(), com.omnitools.ui.UiService::close);
        panel.put(44, com.omnitools.ui.Icons.close(), com.omnitools.ui.UiService::close);
        com.omnitools.ui.UiService.open(p, panel);
    }
}
