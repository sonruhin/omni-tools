package com.example.omni_tools.mixin;

import com.example.omni_tools.SpawnGate;
import net.minecraft.class_3769;
import net.minecraft.class_3218;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** No new mobs: class_3769 (PatrolSpawner).spawn(ServerWorld, boolean) is cancelled when the world blocks spawning. See SpawnHelperMixin. */
@Mixin(class_3769.class)
public abstract class PatrolSpawnerMixin {
    @Inject(method = "method_6445(Lnet/minecraft/class_3218;Z)V", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void omnitools$noSpawn(class_3218 world, boolean spawnMonsters, CallbackInfo ci) {
        if (SpawnGate.blockedSpecial(world)) ci.cancel();
    }
}
