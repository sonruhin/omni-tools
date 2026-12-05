package com.omnitools.ported;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.lit;
import static com.omnitools.ported.OmniCommand.ok;

/**
 * Server wide chat control for operators: lock the public chat (staff can still write), slow mode, clear the screens.
 * Players can also hide the chat for themselves in their options chest (see Social.onChat).
 * /omni admin chat lock | unlock | slow <seconds> | clear | status
 */
final class ChatControl {
    static volatile boolean locked;
    static volatile int slowSeconds;
    private static final Map<UUID, Long> LAST = new HashMap<>();

    private ChatControl() {}

    /** null = the message may be sent, otherwise the reason (shown to the player). */
    static String check(ServerPlayer p) {
        if (Social.staff(p)) return null;
        if (locked) return "The chat is locked right now.";
        if (slowSeconds > 0) {
            long now = System.currentTimeMillis();
            Long last = LAST.getValue(Mc.uuid(p));
            if (last != null && now - last < slowSeconds * 1000L) return "Slow mode: wait " + ((slowSeconds * 1000L - (now - last) + 999) / 1000) + "s.";
            LAST.put(Mc.uuid(p), now);
        }
        return null;
    }

    static boolean anyHidden(MinecraftServer sv) {
        for (ServerPlayer o : Mc.online(sv)) {
            HunterSettings.Prefs pr = HunterSettings.PLAYERS.getValue(Mc.uuid(o));
            if (pr != null && (pr.chatHidden || pr.chatClosed)) return true;
        }
        return false;
    }

    static LiteralArgumentBuilder<CommandSourceStack> adminTree() {
        return lit("chat").requires(OmniCommand::admin)
                .executes(c -> status(c.getSource()))
                .then(lit("status").executes(c -> status(c.getSource())))
                .then(lit("lock").executes(c -> {
                    locked = true;
                    broadcastSystemMessage(c.getSource().getServer(), "\u00a7cThe chat was locked.");
                    return status(c.getSource());
                }))
                .then(lit("unlock").executes(c -> {
                    locked = false;
                    broadcastSystemMessage(c.getSource().getServer(), "\u00a7aThe chat is open again.");
                    return status(c.getSource());
                }))
                .then(lit("slow").then(arg("seconds", IntegerArgumentType.integer(0, 600)).executes(c -> {
                    slowSeconds = IntegerArgumentType.getInteger(c, "seconds");
                    broadcastSystemMessage(c.getSource().getServer(), slowSeconds == 0 ? "\u00a7aSlow mode is off." : "\u00a7eSlow mode: one message every " + slowSeconds + "s.");
                    return status(c.getSource());
                })))
                .then(lit("clear").executes(c -> {
                    for (ServerPlayer o : Mc.online(c.getSource().getServer())) {
                        if (Social.staff(o)) continue;
                        for (int i = 0; i < 100; i++) Mc.tell(o, " ");
                    }
                    return status(c.getSource());
                }));
    }

    private static void broadcastSystemMessage(MinecraftServer sv, String t) {
        for (ServerPlayer o : Mc.online(sv)) Mc.tell(o, OmniCommand.P + t);
    }

    private static int status(CommandSourceStack s) {
        ok(s, "Chat: " + (locked ? "\u00a7cLOCKED" : "\u00a7aopen") + "\u00a77, slow mode " + (slowSeconds > 0 ? slowSeconds + "s" : "off") + ". /omni admin chat lock|unlock|slow <s>|clear");
        return 1;
    }
}
