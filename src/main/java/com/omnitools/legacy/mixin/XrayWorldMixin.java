package com.example.omni_tools.mixin;

import com.example.omni_tools.AcXrayHook;
import net.minecraft.class_2338;
import net.minecraft.class_2680;
import net.minecraft.class_3218;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Anti X-Ray, part 2. class_3218 = ServerWorld, method_8413 = updateListeners(pos, old, new, flags): when a block stops being opaque, ores next to it
 * (which may have been sent as plain stone) are re-sent with their real state. Observes only. Intermediary names, require = 0.
 */
@Mixin(class_3218.class)
public abstract class XrayWorldMixin {
    @Inject(method = "method_8413(Lnet/minecraft/class_2338;Lnet/minecraft/class_2680;Lnet/minecraft/class_2680;I)V", at = @At("HEAD"), require = 0, remap = false)
    private void omnitools$xrayBlock(class_2338 pos, class_2680 oldState, class_2680 newState, int flags, CallbackInfo ci) {
        AcXrayHook.blockChanged((class_3218) (Object) this, pos, oldState, newState);
    }
}
