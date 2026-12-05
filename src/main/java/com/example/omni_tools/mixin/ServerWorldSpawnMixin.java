package com.example.omni_tools.mixin;

import com.example.omni_tools.SpawnGate;
import net.minecraft.class_1297;
import net.minecraft.class_3218;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * No new monsters, last line of defence (class_3218 = ServerWorld, method_14175 = addEntity(Entity): every NEW entity of a world is added here,
 * entities that load from the disk are not). A monster that a natural spawner wants to add in a closed place is refused. See SpawnGate.blockFresh.
 * require = 0: a wrong name never stops the mod; /omni admin mobspawn shows whether this hook is reached.
 */
@Mixin(class_3218.class)
public abstract class ServerWorldSpawnMixin {
    @Inject(method = "method_14175(Lnet/minecraft/class_1297;)Z", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void omnitools$noFreshMonster(class_1297 entity, CallbackInfoReturnable<Boolean> cir) {
        if (SpawnGate.blockFresh((class_3218) (Object) this, entity)) cir.setReturnValue(false);
    }
}
