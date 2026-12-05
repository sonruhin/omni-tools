package com.omnitools.anticheat;

import com.omnitools.core.Cfg;
import com.omnitools.core.Log;
import com.omnitools.core.Msg;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** Escalating punishment ladder, driven by violation level and config. */
public final class Punish {
    private Punish() {}

    public static void apply(ServerPlayer p, String check, int vl) {
        Cfg.AntiCheat ac = Cfg.get().anticheat;
        String[] steps = ac.punishLadder.split(",");
        int step = Math.max(0, Math.min(steps.length - 1, (vl - 1) / 10));
        String action = steps[step].trim().toLowerCase();
        Log.warn("AC " + p.getName().getString() + " " + check + " VL=" + vl + " -> " + action);
        switch (action) {
            case "alert" -> p.sendSystemMessage(Msg.c("&c&lAnti-Cheat &7» suspicious &f" + check));
            case "kick" -> p.connection.disconnect(Msg.c("&cAnti-Cheat: &f" + check));
            case "ban" -> {
                MinecraftServer server = p.level().getServer();
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(),
                        "ban " + p.getName().getString() + " Anti-Cheat: " + check);
            }
            case "none", "" -> {
            }
            default -> Log.warn("Unknown punishment step: " + action);
        }
        if (ac.webhookUrl != null && !ac.webhookUrl.isBlank() && vl >= ac.webhookMinVl) {
            Webhook.send(p.getName().getString(), check, vl, action);
        }
    }
}
