package com.omnitools.ported.mixin;

import com.omnitools.ported.AcXrayHook;
import net.minecraft.core.math.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.server.world.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Anti X-Ray, part 2. ServerLevel = ServerLevel, updateListeners = updateListeners(pos, old, new, flags): when a block stops being opaque, ores next to it
 * (which may have been sent as plain stone) are re-sent with their real state. Observes only. Intermediary names, require = 0.
 */
@Mixin(ServerLevel.class)
public abstract class XrayWorldMixin {
    @Inject(method = "updateListeners(Lnet/minecraft/BlockPos;Lnet/minecraft/BlockState;Lnet/minecraft/BlockState;I)V", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$xrayBlock(BlockPos pos, BlockState oldState, BlockState newState, int flags, CallbackInfo ci) {
        AcXrayHook.blockChanged((ServerLevel) (Object) this, pos, oldState, newState);
    }
}
