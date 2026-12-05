package com.omnitools.resources;

import com.omnitools.core.Cfg;
import com.omnitools.core.Log;
import com.omnitools.core.Msg;
import com.omnitools.net.Net;
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket;
import net.minecraft.network.protocol.common.ServerboundResourcePackPacket;
import net.minecraft.server.level.ServerPlayer;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Builds, serves and pushes the pack, and remembers each player's live pack state. */
public final class PackDistributor {
    private static PackBuilder.Built built;
    private static final Map<UUID, ServerboundResourcePackPacket.Action> STATES = new ConcurrentHashMap<>();

    private PackDistributor() {}

    public static PackBuilder.Built built() { return built; }

    public static void rebuild() {
        if (!Cfg.get().pack.enabled) return;
        try {
            built = PackBuilder.build(com.omnitools.OmniTools.data());
            PackBuilder.writeState(com.omnitools.OmniTools.data(), built);
            PackHttp.start(built.zip(), built.sha1());
            Log.info("Pack rebuilt: " + built.files() + " files, " + built.bytes() + " bytes, sha1 " + built.sha1());
        } catch (Throwable t) {
            Log.error("Pack rebuild failed", t);
        }
    }

    public static void push(ServerPlayer player) {
        if (!Cfg.get().pack.enabled) return;
        if (built == null) rebuild();
        if (built == null) return;
        STATES.put(player.getUUID(), null);
        String url = PackHttp.packUrl(built.sha1());
        Optional<net.minecraft.network.chat.Component> prompt = Cfg.get().pack.prompt.isBlank()
                ? Optional.empty() : Optional.of(Msg.c(Cfg.get().pack.prompt));
        // A loopback address can never be downloaded by another device: never hard-kick in that case.
        boolean required = Cfg.get().pack.force && !url.contains("127.0.0.1") && !url.contains("localhost");
        ClientboundResourcePackPushPacket packet = new ClientboundResourcePackPushPacket(
                built.id(), url, built.sha1(), required, prompt);
        player.connection.send(packet);
        Log.debug("Pushed pack to " + player.getName().getString() + " -> " + url + (required ? " (required)" : ""));
    }

    /** Called from the packet mixin for every resource pack status the client reports. */
    public static void onStatus(ServerPlayer player, ServerboundResourcePackPacket.Action action) {
        if (player == null || action == null) return;
        STATES.put(player.getUUID(), action);
        if (action == ServerboundResourcePackPacket.Action.DECLINED
                || action == ServerboundResourcePackPacket.Action.FAILED_DOWNLOAD
                || action == ServerboundResourcePackPacket.Action.INVALID_URL) {
            Log.info("Pack " + action + " for " + player.getName().getString());
            if (Cfg.get().pack.force) {
                player.sendSystemMessage(Msg.c("&cPlease accept the OmniTools resource pack to play."));
                com.omnitools.core.Sched.mainLater(() -> push(player), 40);
            }
        }
    }

    public static boolean hasResources(ServerPlayer player) {
        if (player == null) return false;
        if (Net.hasClientMod(player)) return true;
        ServerboundResourcePackPacket.Action a = STATES.get(player.getUUID());
        return a == ServerboundResourcePackPacket.Action.SUCCESSFULLY_LOADED;
    }

    public static String stateName(ServerPlayer player) {
        ServerboundResourcePackPacket.Action a = STATES.get(player.getUUID());
        return a == null ? "UNKNOWN" : a.name();
    }

    public static void forget(UUID id) { STATES.remove(id); }

    public static String url() { return PackHttp.publicUrl(); }

    public static String sha1() { return built == null ? "-" : built.sha1(); }

    public static int fileCount() { return built == null ? 0 : built.files(); }

    public static long bytes() { return built == null ? 0 : built.bytes(); }

    public static Path zipPath() { return built == null ? null : built.zip(); }
}
