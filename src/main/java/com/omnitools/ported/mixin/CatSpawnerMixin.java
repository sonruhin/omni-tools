package com.omnitools.ported.mixin;

import com.omnitools.ported.SpawnGate;
import net.minecraft.UNMAPPED_class_4274;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** No new mobs: class_4274 (CatSpawner).spawn(ServerWorld, boolean) is cancelled when the world blocks spawning. See SpawnHelperMixin. */
@Mixin(class_4274.class)
public abstract class CatSpawnerMixin {
    @Inject(method = "method_6445(Lnet/minecraft/ServerLevel;Z)V", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void omnitools$noSpawn(ServerLevel world, boolean spawnMonsters, CallbackInfo ci) {
        if (SpawnGate.blockedSpecial(world)) ci.cancel();
    }
}
