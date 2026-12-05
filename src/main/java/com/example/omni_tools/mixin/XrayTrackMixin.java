package com.example.omni_tools.mixin;

import com.example.omni_tools.AcXrayHook;
import net.minecraft.class_1297;
import net.minecraft.class_3222;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Anti ESP. class_3898$class_3208 = ServerChunkLoadingManager.EntityTracker; method_18736 = updateTrackedStatus(ServerPlayerEntity viewer),
 * method_18733 = stopTracking(viewer), field_18247 = the tracked entity. When AcXrayHook says the viewer must not see this entity, tracking is stopped and the
 * vanilla update is skipped; otherwise nothing changes. Intermediary names, require = 0. Never reference this class from other code.
 */
@Mixin(targets = "net.minecraft.class_3898$class_3208")
public abstract class XrayTrackMixin {
    @Shadow(remap = false)
    @org.spongepowered.asm.mixin.Final
    private class_1297 field_18247;

    @Shadow(remap = false)
    public abstract void method_18733(class_3222 viewer);

    @Inject(method = "method_18736(Lnet/minecraft/class_3222;)V", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void omnitools$xrayTrack(class_3222 viewer, CallbackInfo ci) {
        if (AcXrayHook.hidden(field_18247, viewer)) {
            method_18733(viewer);
            ci.cancel();
        }
    }
}
