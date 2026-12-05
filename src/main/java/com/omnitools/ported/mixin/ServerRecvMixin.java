package com.omnitools.ported.mixin;

import com.omnitools.ported.AcNetIn;
import net.minecraft.network.protocol.c2s.play.ClickSlotC2SPacket;
import net.minecraft.network.protocol.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.protocol.c2s.play.PlayerInputC2SPacket;
import net.minecraft.network.protocol.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.network.protocol.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.network.protocol.c2s.play.PlayerInteractItemC2SPacket;
import net.minecraft.network.protocol.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.protocol.c2s.play.ClientCommandC2SPacket;
import net.minecraft.network.protocol.c2s.play.VehicleMoveC2SPacket;
import net.minecraft.network.protocol.c2s.play.TeleportConfirmC2SPacket;
import net.minecraft.network.protocol.c2s.play.UpdatePlayerAbilitiesC2SPacket;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.network.protocol.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.protocol.c2s.play.ChatMessageC2SPacket;
import net.minecraft.network.protocol.c2s.play.CommandExecutionC2SPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * AntiCheat, inbound packets. ServerGamePacketListenerImpl = ServerGamePacketListenerImpl. The handlers nullToEmpty the packets the client sends are reached TWICE per packet:
 * first on the network thread (real arrival time, used by Timer) and again on the server thread (all other checks); AcNet tells the two apart.
 * onPlayerMove = onPlayerMove (PlayerMoveC2SPacket), onClickSlot = onClickSlot (ClickSlotC2SPacket), onPlayerInteractEntity = onPlayerInteractEntity (PlayerInteractEntityC2SPacket).
 * The hooks only OBSERVE: nothing is cancelled or changed. Intermediary names, no refmap, require = 0 (a missing target only means those checks stay silent;
 * the Signals / Performance screen shows how many inbound packets were seen). Never reference this class from other code.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerRecvMixin {
    @Inject(method = "onPlayerMove(Lnet/minecraft/PlayerMoveC2SPacket;)V", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$acMove(PlayerMoveC2SPacket packet, CallbackInfo ci) {
        AcNetIn.arrive(this, packet);
        AcNetIn.handle(this, packet);
    }

    @Inject(method = "onClickSlot(Lnet/minecraft/ClickSlotC2SPacket;)V", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$acClick(ClickSlotC2SPacket packet, CallbackInfo ci) {
        AcNetIn.handle(this, packet);
    }

    @Inject(method = "onPlayerInteractEntity(Lnet/minecraft/PlayerInteractEntityC2SPacket;)V", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$acEntity(PlayerInteractEntityC2SPacket packet, CallbackInfo ci) {
        AcNetIn.handle(this, packet);
    }

    // onPlayerInput = onPlayerInput (PlayerInputC2SPacket), onUpdateSelectedSlot = onUpdateSelectedSlot (UpdateSelectedSlotC2SPacket), onPlayerInteractBlock = onPlayerInteractBlock (PlayerInteractBlockC2SPacket), onPlayerInteractItem = onPlayerInteractItem (PlayerInteractItemC2SPacket)
    @Inject(method = "onPlayerInput(Lnet/minecraft/PlayerInputC2SPacket;)V", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$acInput(PlayerInputC2SPacket packet, CallbackInfo ci) {
        AcNetIn.handle(this, packet);
    }

    @Inject(method = "onUpdateSelectedSlot(Lnet/minecraft/UpdateSelectedSlotC2SPacket;)V", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$acSlot(UpdateSelectedSlotC2SPacket packet, CallbackInfo ci) {
        AcNetIn.handle(this, packet);
    }

    @Inject(method = "onPlayerInteractBlock(Lnet/minecraft/PlayerInteractBlockC2SPacket;)V", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$acBlock(PlayerInteractBlockC2SPacket packet, CallbackInfo ci) {
        AcNetIn.handle(this, packet);
    }

    @Inject(method = "onPlayerInteractItem(Lnet/minecraft/PlayerInteractItemC2SPacket;)V", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$acItem(PlayerInteractItemC2SPacket packet, CallbackInfo ci) {
        AcNetIn.handle(this, packet);
    }

    // onClientCommand = onClientCommand (ClientCommandC2SPacket: START / STOP_SPRINTING ...), name read from the dump
    @Inject(method = "onClientCommand(Lnet/minecraft/ClientCommandC2SPacket;)V", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$acCommand(ClientCommandC2SPacket packet, CallbackInfo ci) {
        AcNetIn.handle(this, packet);
    }

    // onVehicleMove = onVehicleMove (VehicleMoveC2SPacket), name read from the dump
    @Inject(method = "onVehicleMove(Lnet/minecraft/VehicleMoveC2SPacket;)V", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$acVehicle(VehicleMoveC2SPacket packet, CallbackInfo ci) {
        AcNetIn.handle(this, packet);
    }

    // onPlayerAction = onPlayerAction (PlayerActionC2SPacket), onChatMessage = onChatMessage (ChatMessageC2SPacket), onCommandExecution = onCommandExecution (CommandExecutionC2SPacket), names read from the dump
    @Inject(method = "onPlayerAction(Lnet/minecraft/PlayerActionC2SPacket;)V", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$acAction(PlayerActionC2SPacket packet, CallbackInfo ci) {
        AcNetIn.handle(this, packet);
    }

    @Inject(method = "onChatMessage(Lnet/minecraft/ChatMessageC2SPacket;)V", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$acChat(ChatMessageC2SPacket packet, CallbackInfo ci) {
        AcNetIn.handle(this, packet);
    }

    @Inject(method = "onCommandExecution(Lnet/minecraft/CommandExecutionC2SPacket;)V", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$acCommand2(CommandExecutionC2SPacket packet, CallbackInfo ci) {
        AcNetIn.handle(this, packet);
    }

    // onTeleportConfirm = onTeleportConfirm (TeleportConfirmC2SPacket), onUpdatePlayerAbilities = onUpdatePlayerAbilities (UpdatePlayerAbilitiesC2SPacket), names read from the dump
    @Inject(method = "onTeleportConfirm(Lnet/minecraft/TeleportConfirmC2SPacket;)V", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$acConfirm(TeleportConfirmC2SPacket packet, CallbackInfo ci) {
        AcNetIn.handle(this, packet);
    }

    @Inject(method = "onUpdatePlayerAbilities(Lnet/minecraft/UpdatePlayerAbilitiesC2SPacket;)V", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$acAbilities(UpdatePlayerAbilitiesC2SPacket packet, CallbackInfo ci) {
        AcNetIn.handle(this, packet);
    }

    // getMaxAllowedFloatingTicks = getMaxAllowedFloatingTicks(Entity): vanilla's own "flying is not enabled" kick limit (80). Lowered only when fly.block.floatTicks > 0.
    @Inject(method = "getMaxAllowedFloatingTicks(Lnet/minecraft/Entity;)I", at = @At("RETURN"), cancellable = true, require = 0, remap = false)
    private void omnitools$floatLimit(Entity entity, CallbackInfoReturnable<Integer> cir) {
        int lim = AcNetIn.floatLimit(this);
        if (lim > 0 && cir.getReturnValue() != null && cir.getReturnValue() > lim) cir.setReturnValue(lim);
    }
}
