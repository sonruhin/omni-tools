package com.omnitools.ported.mixin;

import com.omnitools.ported.AcXrayHook;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.network.protocol.s2c.play.ChunkData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Anti X-Ray. ChunkData = ChunkData; writeSections = writeSections(FriendlyByteBuf FriendlyByteBuf, LevelChunk LevelChunk) writes every ChunkSection (ChunkSection)
 * with toPacket toPacket(buf). The call is redirected so AcXrayHook can write a copy with enclosed ores replaced. Intermediary names, no refmap,
 * require = 0 (a missing target only means nothing is hidden). Off unless antixray.chunk.enabled. Never reference this class from other code.
 */
@Mixin(ChunkData.class)
public abstract class XrayChunkMixin {
    @Redirect(method = "writeSections(Lnet/minecraft/FriendlyByteBuf;Lnet/minecraft/LevelChunk;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/ChunkSection;toPacket(Lnet/minecraft/FriendlyByteBuf;)V"), require = 0, remap = false)
    private static void omnitools$xraySection(ChunkSection section, FriendlyByteBuf buf) {
        AcXrayHook.write(section, buf);
    }
}
