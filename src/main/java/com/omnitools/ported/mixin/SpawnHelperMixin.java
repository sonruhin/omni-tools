package com.omnitools.ported.mixin;

import com.omnitools.ported.SpawnGate;
import net.minecraft.world.SpawnHelper;
import net.minecraft.server.world.ServerLevel;
import net.minecraft.world.ServerWorldAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * No new mobs (setting mobspawn.blockAll, or the world flag "mobspawn false"). SpawnHelper = SpawnHelper.
 *   spawn spawn(ServerLevel, LevelChunk, Info, List)      natural spawning nullToEmpty every chunk, every tick
 *   populateEntities  populateEntities(ServerWorldAccess, ...)         animals that come with a NEW chunk
 * Cancelled at the head, so mobs that already exist are untouched. Names from the build 27 dump (intermediary, no refmap);
 * require = 0: a wrong name never stops the mod, Mixin only warns. Never reference this class from other code.
 */
@Mixin(SpawnHelper.class)
public abstract class SpawnHelperMixin {
    @Inject(method = "spawn(Lnet/minecraft/ServerLevel;Lnet/minecraft/LevelChunk;Lnet/minecraft/SpawnHelper$class_5262;Ljava/util/List;)V",
            at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void omnitools$noNaturalSpawn(ServerLevel world, net.minecraft.world.chunk.LevelChunk chunk, SpawnHelper.class_5262 info,
                                                 java.util.List<?> groups, CallbackInfo ci) {
        if (SpawnGate.blocked(world)) ci.cancel();
    }

    /** spawnEntitiesInChunk(MobCategory, ServerLevel, LevelChunk, Checker, Runner): the spawn nullToEmpty one group in one chunk (a second hook on the same path, in case the first name is wrong). */
    @Inject(method = "spawnEntitiesInChunk(Lnet/minecraft/MobCategory;Lnet/minecraft/ServerLevel;Lnet/minecraft/LevelChunk;Lnet/minecraft/SpawnHelper$class_5261;Lnet/minecraft/SpawnHelper$class_5259;)V",
            at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void omnitools$noGroupSpawn(net.minecraft.entity.MobCategory group, ServerLevel world, net.minecraft.world.chunk.LevelChunk chunk, SpawnHelper.class_5261 checker,
                                                SpawnHelper.class_5259 runner, CallbackInfo ci) {
        if (SpawnGate.blockedGroup(world)) ci.cancel();
    }

    /** isAcceptableSpawnPosition(ServerLevel, LevelChunk, BlockPos.Mutable, double): every natural spawn attempt asks it, so one area can be closed. */
    @Inject(method = "isAcceptableSpawnPosition(Lnet/minecraft/ServerLevel;Lnet/minecraft/LevelChunk;Lnet/minecraft/BlockPos$class_2339;D)Z",
            at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void omnitools$noSpawnHere(ServerLevel world, net.minecraft.world.chunk.LevelChunk chunk, net.minecraft.core.math.BlockPos.class_2339 pos, double squaredDistance,
                                              org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
        if (SpawnGate.blockedAt(world, pos.getX(), pos.getY(), pos.getZ())) cir.setReturnValue(false);
    }

    @Inject(method = "populateEntities(Lnet/minecraft/ServerWorldAccess;Lnet/minecraft/RegistryEntry;Lnet/minecraft/ChunkPos;Lnet/minecraft/Random;)V",
            at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void omnitools$noChunkAnimals(ServerWorldAccess world, net.minecraft.registry.entry.RegistryEntry<?> biome, net.minecraft.core.math.ChunkPos pos,
                                                 net.minecraft.core.math.random.Random random, CallbackInfo ci) {
        try {
            if (SpawnGate.blocked(world.toServerWorld())) ci.cancel();
        } catch (Throwable ignored) { }
    }
}
