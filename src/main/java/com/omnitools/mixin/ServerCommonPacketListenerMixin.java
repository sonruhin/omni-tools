package com.omnitools.mixin;

import com.omnitools.net.PackStatusBridge;
import net.minecraft.network.protocol.common.ServerboundResourcePackPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tracks real resource-pack status packets, which Fabric API does not expose. */
@Mixin(ServerCommonPacketListenerImpl.class)
public class ServerCommonPacketListenerMixin {
    @Inject(method = "handleResourcePackResponse", at = @At("TAIL"), require = 0)
    private void omni$onPackResponse(ServerboundResourcePackPacket packet, CallbackInfo ci) {
        if (!((Object) this instanceof ServerGamePacketListenerImpl)) return;
        try {
            ServerPlayer player = ((PlayerAccessor) this).omni$player();
            PackStatusBridge.fire(player, packet.action());
        } catch (Throwable ignored) {
        }
    }
}
