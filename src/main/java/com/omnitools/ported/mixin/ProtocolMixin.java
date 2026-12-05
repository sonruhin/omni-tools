package com.omnitools.ported.mixin;

import com.omnitools.ported.AcProtocolHook;
import net.minecraft.network.protocol.c2s.handshake.HandshakeC2SPacket;
import net.minecraft.server.network.ServerHandshakeNetworkHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * AntiCheat, handshake. ServerHandshakeNetworkHandler = ServerHandshakeNetworkHandler; login = login(HandshakeC2SPacket HandshakeC2SPacket, boolean). Selected by NAME only (no descriptor),
 * observe only. If the method does not return void the injection simply does not apply (require = 0) and Protocol Violations stays silent.
 * Never reference this class from other code.
 */
@Mixin(ServerHandshakeNetworkHandler.class)
public abstract class ProtocolMixin {
    @Inject(method = "login", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$handshake(HandshakeC2SPacket packet, boolean flag, CallbackInfo ci) {
        AcProtocolHook.handshake(this, packet);
    }
}
