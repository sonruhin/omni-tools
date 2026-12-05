package com.example.omni_tools.mixin;

import com.example.omni_tools.AcMc;
import com.example.omni_tools.SlotPrice;
import net.minecraft.class_2596;
import net.minecraft.class_8609;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * class_8609 = ServerCommonPacketListenerImpl (the server side connection of a player; class_3244 extends it).
 * Every packet to a player goes through send(packet) -> send(packet, listener). The packet argument is passed to SlotPrice,
 * which returns the same packet or, for item packets, a copy with the price lines.
 *
 * Names are intermediary, no refmap is needed (the game runs in intermediary names on a server). require = 0: if a name is not
 * found the mod still starts and Mixin only writes a warning. Both methods are hooked on purpose (SlotPrice ignores the second pass).
 * Never reference this class from other code.
 */
@Mixin(class_8609.class)
public abstract class ServerSendMixin {
    @ModifyVariable(method = "method_14364(Lnet/minecraft/class_2596;)V", at = @At("HEAD"), argsOnly = true, require = 0, remap = false)
    private class_2596<?> omnitools$send(class_2596<?> packet) {
        return SlotPrice.filter(this, packet);
    }

    /** AntiCheat: observes (never changes) the packets that move the player by force. method_52391 is the one every send passes through. */
    @ModifyVariable(method = "method_52391(Lnet/minecraft/class_2596;Lio/netty/channel/ChannelFutureListener;)V", at = @At("HEAD"), argsOnly = true, require = 0, remap = false)
    private class_2596<?> omnitools$acForced(class_2596<?> packet) {
        AcMc.outbound(this, packet);
        return packet;
    }

    @ModifyVariable(method = "method_52391(Lnet/minecraft/class_2596;Lio/netty/channel/ChannelFutureListener;)V", at = @At("HEAD"), argsOnly = true, require = 0, remap = false)
    private class_2596<?> omnitools$sendWithListener(class_2596<?> packet) {
        return SlotPrice.filter(this, packet);
    }
}
