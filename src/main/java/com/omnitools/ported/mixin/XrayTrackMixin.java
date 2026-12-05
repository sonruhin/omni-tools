package com.omnitools.ported.mixin;

import com.omnitools.ported.AcXrayHook;
import net.minecraft.world.entity.Entity;
import net.minecraft.server.network.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Anti ESP. ServerChunkLoadingManager$class_3208 = ServerChunkLoadingManager.EntityTracker; updateTrackedStatus = updateTrackedStatus(ServerPlayer viewer),
 * stopTracking = stopTracking(viewer), entity = the tracked entity. When AcXrayHook says the viewer must not see this entity, tracking is stopped and the
 * vanilla update is skipped; otherwise nothing changes. Intermediary names, require = 0. Never reference this class from other code.
 */
@Mixin(targets = "net.minecraft.server.world.ServerChunkLoadingManager$class_3208")
public abstract class XrayTrackMixin {
    @Shadow(remap = false)
    @org.spongepowered.asm.mixin.Final
    private Entity entity;

    @Shadow(remap = false)
    public abstract void stopTracking(ServerPlayer viewer);

    @Inject(method = "updateTrackedStatus(Lnet/minecraft/ServerPlayer;)V", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void omnitools$xrayTrack(ServerPlayer viewer, CallbackInfo ci) {
        if (AcXrayHook.hidden(entity, viewer)) {
            stopTracking(viewer);
            ci.cancel();
        }
    }
}
