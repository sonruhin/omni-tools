package com.omnitools.ported.mixin;

import com.omnitools.ported.AcXrayHook;
import net.minecraft.world.entity.Entity;
import net.minecraft.server.level.ServerPlayer;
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
@Mixin(targets = "net.minecraft.UNMAPPED_class_3898$class_3208")
public abstract class XrayTrackMixin {
    @Shadow(remap = false)
    @org.spongepowered.asm.mixin.Final
    private Entity field_18247;

    @Shadow(remap = false)
    public abstract void method_18733(ServerPlayer viewer);

    @Inject(method = "method_18736(Lnet/minecraft/ServerPlayer;)V", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void omnitools$xrayTrack(ServerPlayer viewer, CallbackInfo ci) {
        if (AcXrayHook.hidden(field_18247, viewer)) {
            method_18733(viewer);
            ci.cancel();
        }
    }
}
