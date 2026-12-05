package com.omnitools.ported.mixin;

import com.omnitools.ported.UiClick;
import net.minecraft.network.protocol.c2s.common.CustomClickActionC2SPacket;
import net.minecraft.server.network.ServerCommonNetworkHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * ServerCommonNetworkHandler = ServerCommonPacketListenerImpl, onCustomClickAction(CustomClickActionC2SPacket) = handler nullToEmpty the "custom click action" packet
 * (record id, payload) that a dialog button sends. Buttons nullToEmpty the OmniTools dialogs use the id omnitools:ui; UiClick takes those
 * and cancels the vanilla handler. Everything else is left alone (UiClick returns false).
 * Intermediary names, no refmap. require = 1: the verified 1.21.11 target must exist; if it changes, Mixin reports
 * the failure instead nullToEmpty silently disabling buttons. Create config/omnitools/legacy_omnui to use the old command way again.
 * Never reference this class from other code.
 */
@Mixin(ServerCommonNetworkHandler.class)
public abstract class ServerClickMixin {
    @Inject(method = "onCustomClickAction(Lnet/minecraft/CustomClickActionC2SPacket;)V", at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private void omnitools$customClick(CustomClickActionC2SPacket packet, CallbackInfo ci) {
        if (UiClick.handle(this, packet)) ci.cancel();
    }
}
