package com.omnitools.ported.mixin;

import com.omnitools.ported.AcXrayHook;
import net.minecraft.UNMAPPED_class_2540;
import net.minecraft.UNMAPPED_class_2826;
import net.minecraft.UNMAPPED_class_6603;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Anti X-Ray. class_6603 = ChunkData; method_38591 = writeSections(PacketByteBuf class_2540, WorldChunk class_2818) writes every ChunkSection (class_2826)
 * with method_12257 toPacket(buf). The call is redirected so AcXrayHook can write a copy with enclosed ores replaced. Intermediary names, no refmap,
 * require = 0 (a missing target only means nothing is hidden). Off unless antixray.chunk.enabled. Never reference this class from other code.
 */
@Mixin(class_6603.class)
public abstract class XrayChunkMixin {
    @Redirect(method = "method_38591(Lnet/minecraft/class_2540;Lnet/minecraft/class_2818;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/class_2826;method_12257(Lnet/minecraft/class_2540;)V"), require = 0, remap = false)
    private static void omnitools$xraySection(class_2826 section, class_2540 buf) {
        AcXrayHook.write(section, buf);
    }
}
