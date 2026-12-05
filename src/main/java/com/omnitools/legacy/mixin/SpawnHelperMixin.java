package com.example.omni_tools.mixin;

import com.example.omni_tools.SpawnGate;
import net.minecraft.class_1948;
import net.minecraft.class_3218;
import net.minecraft.class_5425;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * No new mobs (setting mobspawn.blockAll, or the world flag "mobspawn false"). class_1948 = SpawnHelper.
 *   method_27821 spawn(ServerWorld, WorldChunk, Info, List)      natural spawning of every chunk, every tick
 *   method_8661  populateEntities(ServerWorldAccess, ...)         animals that come with a NEW chunk
 * Cancelled at the head, so mobs that already exist are untouched. Names from the build 27 dump (intermediary, no refmap);
 * require = 0: a wrong name never stops the mod, Mixin only warns. Never reference this class from other code.
 */
@Mixin(class_1948.class)
public abstract class SpawnHelperMixin {
    @Inject(method = "method_27821(Lnet/minecraft/class_3218;Lnet/minecraft/class_2818;Lnet/minecraft/class_1948$class_5262;Ljava/util/List;)V",
            at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void omnitools$noNaturalSpawn(class_3218 world, net.minecraft.class_2818 chunk, class_1948.class_5262 info,
                                                 java.util.List<?> groups, CallbackInfo ci) {
        if (SpawnGate.blocked(world)) ci.cancel();
    }

    /** spawnEntitiesInChunk(SpawnGroup, ServerWorld, WorldChunk, Checker, Runner): the spawn of one group in one chunk (a second hook on the same path, in case the first name is wrong). */
    @Inject(method = "method_8663(Lnet/minecraft/class_1311;Lnet/minecraft/class_3218;Lnet/minecraft/class_2818;Lnet/minecraft/class_1948$class_5261;Lnet/minecraft/class_1948$class_5259;)V",
            at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void omnitools$noGroupSpawn(net.minecraft.class_1311 group, class_3218 world, net.minecraft.class_2818 chunk, class_1948.class_5261 checker,
                                                class_1948.class_5259 runner, CallbackInfo ci) {
        if (SpawnGate.blockedGroup(world)) ci.cancel();
    }

    /** isAcceptableSpawnPosition(ServerWorld, Chunk, BlockPos.Mutable, double): every natural spawn attempt asks it, so one area can be closed. */
    @Inject(method = "method_24933(Lnet/minecraft/class_3218;Lnet/minecraft/class_2791;Lnet/minecraft/class_2338$class_2339;D)Z",
            at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void omnitools$noSpawnHere(class_3218 world, net.minecraft.class_2791 chunk, net.minecraft.class_2338.class_2339 pos, double squaredDistance,
                                              org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
        if (SpawnGate.blockedAt(world, pos.method_10263(), pos.method_10264(), pos.method_10260())) cir.setReturnValue(false);
    }

    @Inject(method = "method_8661(Lnet/minecraft/class_5425;Lnet/minecraft/class_6880;Lnet/minecraft/class_1923;Lnet/minecraft/class_5819;)V",
            at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void omnitools$noChunkAnimals(class_5425 world, net.minecraft.class_6880<?> biome, net.minecraft.class_1923 pos,
                                                 net.minecraft.class_5819 random, CallbackInfo ci) {
        try {
            if (SpawnGate.blocked(world.method_8410())) ci.cancel();
        } catch (Throwable ignored) { }
    }
}
