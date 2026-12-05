package com.omnitools.ported.mixin;

import com.omnitools.ported.AcMc;
import com.omnitools.ported.SlotPrice;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.network.ServerCommonNetworkHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * ServerCommonNetworkHandler = ServerCommonPacketListenerImpl (the server side connection nullToEmpty a player; ServerGamePacketListenerImpl extends it).
 * Every packet to a player goes through send(packet) -> send(packet, listener). The packet argument is passed to SlotPrice,
 * which returns the same packet or, for item packets, a copy with the price lines.
 *
 * Names are intermediary, no refmap is needed (the game runs in intermediary names on a server). require = 0: if a name is not
 * found the mod still starts and Mixin only writes a warning. Both methods are hooked on purpose (SlotPrice ignores the second pass).
 * Never reference this class from other code.
 */
@Mixin(ServerCommonNetworkHandler.class)
public abstract class ServerSendMixin {
    @ModifyVariable(method = "send(Lnet/minecraft/Packet;)V", at = @At("HEAD"), argsOnly = true, require = 0, remap = false)
    private Packet<?> omnitools$send(Packet<?> packet) {
        return SlotPrice.filter(this, packet);
    }

    /** AntiCheat: observes (never changes) the packets that move the player by force. send is the one every send passes through. */
    @ModifyVariable(method = "send(Lnet/minecraft/Packet;Lio/netty/channel/ChannelFutureListener;)V", at = @At("HEAD"), argsOnly = true, require = 0, remap = false)
    private Packet<?> omnitools$acForced(Packet<?> packet) {
        AcMc.outbound(this, packet);
        return packet;
    }

    @ModifyVariable(method = "send(Lnet/minecraft/Packet;Lio/netty/channel/ChannelFutureListener;)V", at = @At("HEAD"), argsOnly = true, require = 0, remap = false)
    private Packet<?> omnitools$sendWithListener(Packet<?> packet) {
        return SlotPrice.filter(this, packet);
    }
}
