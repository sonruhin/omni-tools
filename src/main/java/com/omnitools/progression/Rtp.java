package com.omnitools.progression;

import com.omnitools.audio.Acoustic;
import com.omnitools.combat.Combat;
import com.omnitools.core.Cfg;
import com.omnitools.core.Data;
import com.omnitools.core.Log;
import com.omnitools.core.Msg;
import com.omnitools.core.Num;
import com.omnitools.core.Sched;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.Random;

/** Random teleport with a safe-surface search, warmup and a shared cooldown. */
public final class Rtp {
    private static final Random RNG = new Random();
    private static final long COOLDOWN_MS = 60_000L;

    private Rtp() {}

    public static void init() {
        Log.info("Random teleport armed");
    }

    public static String random(ServerPlayer p) {
        if (!Cfg.get().progression.rtp) return "RTP is disabled.";
        if (Combat.tagged(p)) return "You are in combat.";
        Data.PlayerData d = Data.get(p);
        if (!d.cooldownReady("rtp", COOLDOWN_MS)) {
            long left = COOLDOWN_MS - (System.currentTimeMillis() - d.cooldowns.getOrDefault("rtp", 0L));
            return "RTP cooldown: " + Num.duration(left / 1000);
        }
        ServerLevel level = p.level();
        int minY = level.getMinY();
        int maxY = level.getMaxY();
        p.sendSystemMessage(Msg.c("&7Searching for a safe spot..."));
        Sched.async(() -> {
            for (int attempt = 0; attempt < 24; attempt++) {
                int dx = RNG.nextInt(4001) - 2000;
                int dz = RNG.nextInt(4001) - 2000;
                int x = (int) p.getX() + dx;
                int z = (int) p.getZ() + dz;
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                if (y <= minY + 2 || y >= maxY - 2) continue;
                BlockPos pos = new BlockPos(x, y, z);
                BlockPos below = pos.below();
                var state = level.getBlockState(below);
                if (state.isAir() || state.is(Blocks.WATER) || state.is(Blocks.LAVA)) continue;
                var feet = level.getBlockState(pos);
                if (!feet.isAir()) continue;
                Sched.main(() -> {
                    p.teleportTo(level, x + 0.5, y, z + 0.5, java.util.Set.of(), RNG.nextFloat() * 360f, 0f, false);
                    d.markCooldown("rtp");
                    Data.markDirty();
                    p.sendSystemMessage(Msg.c("&aRandomly teleported to &f" + x + ", " + y + ", " + z + "&a."));
                    Acoustic.play(p, Acoustic.Cue.CHIME);
                });
                return;
            }
            Sched.main(() -> p.sendSystemMessage(Msg.c("&cCould not find a safe spot, try again.")));
        });
        return null;
    }
}
