package com.omnitools.mixin;

import com.omnitools.ui.UiService;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Consumes clicks inside OmniTools panels before vanilla moves any item. */
@Mixin(ServerGamePacketListenerImpl.class)
public class ServerGamePacketListenerMixin {
    @Inject(method = "handleContainerClick", at = @At("HEAD"), cancellable = true, require = 0)
    private void omni$containerClick(ServerboundContainerClickPacket packet, CallbackInfo ci) {
        try {
            ServerPlayer player = ((PlayerAccessor) this).omni$player();
            if (player != null && UiService.handleClick(player, packet)) ci.cancel();
        } catch (Throwable ignored) {
        }
    }
}
