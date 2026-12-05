package com.omnitools.ported.mixin;

import com.omnitools.ported.AcNetIn;
import net.minecraft.UNMAPPED_class_2813;
import net.minecraft.UNMAPPED_class_2824;
import net.minecraft.UNMAPPED_class_2851;
import net.minecraft.UNMAPPED_class_2868;
import net.minecraft.UNMAPPED_class_2885;
import net.minecraft.UNMAPPED_class_2886;
import net.minecraft.UNMAPPED_class_2828;
import net.minecraft.UNMAPPED_class_2848;
import net.minecraft.UNMAPPED_class_2833;
import net.minecraft.UNMAPPED_class_2793;
import net.minecraft.UNMAPPED_class_2842;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.UNMAPPED_class_2846;
import net.minecraft.UNMAPPED_class_2797;
import net.minecraft.UNMAPPED_class_7472;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * AntiCheat, inbound packets. ServerGamePacketListenerImpl = ServerPlayNetworkHandler. The handlers of the packets the client sends are reached TWICE per packet:
 * first on the network thread (real arrival time, used by Timer) and again on the server thread (all other checks); AcNet tells the two apart.
 * method_12063 = onPlayerMove (class_2828), method_12076 = onClickSlot (class_2813), method_12062 = onPlayerInteractEntity (class_2824).
 * The hooks only OBSERVE: nothing is cancelled or changed. Intermediary names, no refmap, require = 0 (a missing target only means those checks stay silent;
 * the Signals / Performance screen shows how many inbound packets were seen). Never reference this class from other code.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerRecvMixin {
    @Inject(method = "method_12063(Lnet/minecraft/class_2828;)V", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$acMove(class_2828 packet, CallbackInfo ci) {
        AcNetIn.arrive(this, packet);
        AcNetIn.handle(this, packet);
    }

    @Inject(method = "method_12076(Lnet/minecraft/class_2813;)V", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$acClick(class_2813 packet, CallbackInfo ci) {
        AcNetIn.handle(this, packet);
    }

    @Inject(method = "method_12062(Lnet/minecraft/class_2824;)V", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$acEntity(class_2824 packet, CallbackInfo ci) {
        AcNetIn.handle(this, packet);
    }

    // method_12067 = onPlayerInput (class_2851), method_12056 = onUpdateSelectedSlot (class_2868), method_12046 = onPlayerInteractBlock (class_2885), method_12065 = onPlayerInteractItem (class_2886)
    @Inject(method = "method_12067(Lnet/minecraft/class_2851;)V", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$acInput(class_2851 packet, CallbackInfo ci) {
        AcNetIn.handle(this, packet);
    }

    @Inject(method = "method_12056(Lnet/minecraft/class_2868;)V", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$acSlot(class_2868 packet, CallbackInfo ci) {
        AcNetIn.handle(this, packet);
    }

    @Inject(method = "method_12046(Lnet/minecraft/class_2885;)V", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$acBlock(class_2885 packet, CallbackInfo ci) {
        AcNetIn.handle(this, packet);
    }

    @Inject(method = "method_12065(Lnet/minecraft/class_2886;)V", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$acItem(class_2886 packet, CallbackInfo ci) {
        AcNetIn.handle(this, packet);
    }

    // method_12045 = onClientCommand (class_2848: START / STOP_SPRINTING ...), name read from the dump
    @Inject(method = "method_12045(Lnet/minecraft/class_2848;)V", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$acCommand(class_2848 packet, CallbackInfo ci) {
        AcNetIn.handle(this, packet);
    }

    // method_12078 = onVehicleMove (class_2833), name read from the dump
    @Inject(method = "method_12078(Lnet/minecraft/class_2833;)V", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$acVehicle(class_2833 packet, CallbackInfo ci) {
        AcNetIn.handle(this, packet);
    }

    // method_12066 = onPlayerAction (class_2846), method_12048 = onChatMessage (class_2797), method_43667 = onCommandExecution (class_7472), names read from the dump
    @Inject(method = "method_12066(Lnet/minecraft/class_2846;)V", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$acAction(class_2846 packet, CallbackInfo ci) {
        AcNetIn.handle(this, packet);
    }

    @Inject(method = "method_12048(Lnet/minecraft/class_2797;)V", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$acChat(class_2797 packet, CallbackInfo ci) {
        AcNetIn.handle(this, packet);
    }

    @Inject(method = "method_43667(Lnet/minecraft/class_7472;)V", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$acCommand2(class_7472 packet, CallbackInfo ci) {
        AcNetIn.handle(this, packet);
    }

    // method_12050 = onTeleportConfirm (class_2793), method_12083 = onUpdatePlayerAbilities (class_2842), names read from the dump
    @Inject(method = "method_12050(Lnet/minecraft/class_2793;)V", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$acConfirm(class_2793 packet, CallbackInfo ci) {
        AcNetIn.handle(this, packet);
    }

    @Inject(method = "method_12083(Lnet/minecraft/class_2842;)V", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$acAbilities(class_2842 packet, CallbackInfo ci) {
        AcNetIn.handle(this, packet);
    }

    // method_56922 = getMaxAllowedFloatingTicks(Entity): vanilla's own "flying is not enabled" kick limit (80). Lowered only when fly.block.floatTicks > 0.
    @Inject(method = "method_56922(Lnet/minecraft/Entity;)I", at = @At("RETURN"), cancellable = true, require = 0, remap = false)
    private void omnitools$floatLimit(Entity entity, CallbackInfoReturnable<Integer> cir) {
        int lim = AcNetIn.floatLimit(this);
        if (lim > 0 && cir.getReturnValue() != null && cir.getReturnValue() > lim) cir.setReturnValue(lim);
    }
}
