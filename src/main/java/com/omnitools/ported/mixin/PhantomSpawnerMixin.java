package com.omnitools.ported.mixin;

import com.omnitools.ported.SpawnGate;
import net.minecraft.world.spawner.PhantomSpawner;
import net.minecraft.server.world.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** No new mobs: PhantomSpawner (PhantomSpawner).spawn(ServerLevel, boolean) is cancelled when the world blocks spawning. See SpawnHelperMixin. */
@Mixin(PhantomSpawner.class)
public abstract class PhantomSpawnerMixin {
    @Inject(method = "spawn(Lnet/minecraft/ServerLevel;Z)V", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void omnitools$noSpawn(ServerLevel world, boolean spawnMonsters, CallbackInfo ci) {
        if (SpawnGate.blockedSpecial(world)) ci.cancel();
    }
}
