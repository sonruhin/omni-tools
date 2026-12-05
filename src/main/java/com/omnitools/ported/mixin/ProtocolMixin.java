package com.omnitools.ported.mixin;

import com.omnitools.ported.AcProtocolHook;
import net.minecraft.UNMAPPED_class_2889;
import net.minecraft.UNMAPPED_class_3246;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * AntiCheat, handshake. class_3246 = ServerHandshakeNetworkHandler; method_56048 = login(HandshakeC2SPacket class_2889, boolean). Selected by NAME only (no descriptor),
 * observe only. If the method does not return void the injection simply does not apply (require = 0) and Protocol Violations stays silent.
 * Never reference this class from other code.
 */
@Mixin(class_3246.class)
public abstract class ProtocolMixin {
    @Inject(method = "method_56048", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$handshake(class_2889 packet, boolean flag, CallbackInfo ci) {
        AcProtocolHook.handshake(this, packet);
    }
}
