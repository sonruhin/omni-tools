package com.omnitools.ported.mixin;

import com.omnitools.ported.SpawnGate;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.core.BlockPos;
import net.minecraft.UNMAPPED_class_2344;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Farmland (class_2344 = FarmlandBlock) is not trampled in protected places: crops and soil stay when somebody jumps on them.
 * method_9554 = onLandedUpon(World, BlockState, BlockPos, Entity, fallDistance). The fall distance is a double in new versions and was a float
 * before, so both forms are listed; the one that does not exist is simply skipped (require = 0), a wrong name never stops the mod.
 * The fall damage of that one landing is skipped too (the vanilla method also does the damage).
 */
@Mixin(class_2344.class)
public abstract class FarmlandBlockMixin {
    @Inject(method = "method_9554(Lnet/minecraft/Level;Lnet/minecraft/BlockState;Lnet/minecraft/BlockPos;Lnet/minecraft/Entity;D)V",
            at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void omnitools$noTrampleD(Level world, BlockState state, BlockPos pos, Entity entity, double fall, CallbackInfo ci) {
        if (SpawnGate.protectFarmland(world, pos, entity)) ci.cancel();
    }

    @Inject(method = "method_9554(Lnet/minecraft/Level;Lnet/minecraft/BlockState;Lnet/minecraft/BlockPos;Lnet/minecraft/Entity;F)V",
            at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void omnitools$noTrampleF(Level world, BlockState state, BlockPos pos, Entity entity, float fall, CallbackInfo ci) {
        if (SpawnGate.protectFarmland(world, pos, entity)) ci.cancel();
    }
}
