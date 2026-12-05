package com.omnitools.ported.mixin;

import com.omnitools.ported.UiClick;
import net.minecraft.UNMAPPED_class_11411;
import net.minecraft.UNMAPPED_class_8609;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * class_8609 = ServerCommonPacketListenerImpl, method_71953(class_11411) = handler of the "custom click action" packet
 * (record id, payload) that a dialog button sends. Buttons of the OmniTools dialogs use the id omnitools:ui; UiClick takes those
 * and cancels the vanilla handler. Everything else is left alone (UiClick returns false).
 * Intermediary names, no refmap. require = 1: the verified 1.21.11 target must exist; if it changes, Mixin reports
 * the failure instead of silently disabling buttons. Create config/omnitools/legacy_omnui to use the old command way again.
 * Never reference this class from other code.
 */
@Mixin(class_8609.class)
public abstract class ServerClickMixin {
    @Inject(method = "method_71953(Lnet/minecraft/class_11411;)V", at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private void omnitools$customClick(class_11411 packet, CallbackInfo ci) {
        if (UiClick.handle(this, packet)) ci.cancel();
    }
}
