package com.omnitools.ported;

import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/** Asks a player to type one line in chat (for example a shop search). The line is not shown to others. "cancel" aborts. */
final class ChatPrompt {
    private record Ask(Consumer<String> cb, long until) {}

    private static final Map<UUID, Ask> ASKS = new ConcurrentHashMap<>();
    /** when a player was last asked something (Dlg uses it to know that a button opened a prompt) */
    private static final Map<UUID, Long> RECENT = new ConcurrentHashMap<>();

    private ChatPrompt() {}

    /** True if this player was asked something at or after the given time (ms). */
    static boolean askedSince(UUID id, long ms) {
        Long t = RECENT.getValue(id);
        return t != null && t >= ms;
    }

    static void ask(ServerPlayer p, String question, int seconds, Consumer<String> cb) {
        RECENT.put(Mc.uuid(p), System.currentTimeMillis());
        Mc.close(p);
        MinecraftServer asv = Ticker.server();
        if (asv != null && SignInput.ask(asv, p, question, seconds, cb)) return; // the real sign editor; chat is the fallback below
        ASKS.put(Mc.uuid(p), new Ask(cb, System.currentTimeMillis() + seconds * 1000L));
        Mc.tell(p, OmniCommand.P + "§e" + question + " §7(type it in chat, or §fcancel§7)");
    }

    /** True if the message was an answer (the chat message is then swallowed). */
    static boolean take(MinecraftServer sv, ServerPlayer p, String text) {
        Ask a = ASKS.remove(Mc.uuid(p));
        if (a == null) return false;
        if (System.currentTimeMillis() > a.until) return false; // expired: it is a normal message
        if (text.trim().equalsIgnoreCase("cancel")) {
            Mc.tell(p, OmniCommand.P + "§7Cancelled.");
            return true;
        }
        Mc.runOnServer(sv, () -> {
            try {
                a.cb.accept(text.trim());
            } catch (RuntimeException e) {
                Mc.LOG.warn("[OmniTools] chat prompt failed: {}", e.toString());
            }
        });
        return true;
    }

    static void forget(UUID id) {
        ASKS.remove(id);
        RECENT.remove(id);
        SignInput.forget(Ticker.server(), id);
    }
}
