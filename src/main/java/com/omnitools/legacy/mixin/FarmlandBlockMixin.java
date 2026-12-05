package com.example.omni_tools.mixin;

import com.example.omni_tools.SpawnGate;
import net.minecraft.class_1297;
import net.minecraft.class_1937;
import net.minecraft.class_2338;
import net.minecraft.class_2344;
import net.minecraft.class_2680;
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
    @Inject(method = "method_9554(Lnet/minecraft/class_1937;Lnet/minecraft/class_2680;Lnet/minecraft/class_2338;Lnet/minecraft/class_1297;D)V",
            at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void omnitools$noTrampleD(class_1937 world, class_2680 state, class_2338 pos, class_1297 entity, double fall, CallbackInfo ci) {
        if (SpawnGate.protectFarmland(world, pos, entity)) ci.cancel();
    }

    @Inject(method = "method_9554(Lnet/minecraft/class_1937;Lnet/minecraft/class_2680;Lnet/minecraft/class_2338;Lnet/minecraft/class_1297;F)V",
            at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void omnitools$noTrampleF(class_1937 world, class_2680 state, class_2338 pos, class_1297 entity, float fall, CallbackInfo ci) {
        if (SpawnGate.protectFarmland(world, pos, entity)) ci.cancel();
    }
}
