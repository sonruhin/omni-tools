package com.omnitools.combat;

import com.omnitools.audio.Acoustic;
import com.omnitools.core.Cfg;
import com.omnitools.core.Log;
import com.omnitools.core.Msg;
import com.omnitools.core.Sched;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/** Timed supply drops: a loot chest falls at a random spot near spawn and announces coordinates. */
public final class SupplyDrops {
    private static final Random RNG = new Random();
    private static final List<BlockPos> ACTIVE = new ArrayList<>();
    private static long lastDrop;

    private SupplyDrops() {}

    public static void init() {
        lastDrop = System.currentTimeMillis();
        Sched.mainEvery(SupplyDrops::tick, 1200, "supplydrop");
        Log.info("Supply drops armed");
    }

    private static void tick() {
        if (!Cfg.get().combat.supplyDrops) return;
        int minutes = 20;
        if (System.currentTimeMillis() - lastDrop < minutes * 60_000L) return;
        lastDrop = System.currentTimeMillis();
        MinecraftServer server = com.omnitools.OmniTools.server();
        if (server == null) return;
        ServerLevel level = server.overworld();
        BlockPos spawn = level.getRespawnData().pos();
        int dx = RNG.nextInt(161) - 80;
        int dz = RNG.nextInt(161) - 80;
        int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, spawn.getX() + dx, spawn.getZ() + dz);
        BlockPos pos = new BlockPos(spawn.getX() + dx, y, spawn.getZ() + dz);
        level.setBlock(pos, Blocks.CHEST.defaultBlockState(), 3);
        if (level.getBlockEntity(pos) instanceof ChestBlockEntity chest) {
            fill(chest);
        }
        ACTIVE.add(pos);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            p.sendSystemMessage(Msg.c("&6&lSupply drop! &7Coordinates: &f" + pos.getX() + ", " + pos.getY() + ", " + pos.getZ()));
            Acoustic.play(p, Acoustic.Cue.ALERT);
        }
    }

    private static void fill(ChestBlockEntity chest) {
        List<ItemStack> loot = new ArrayList<>();
        loot.add(new ItemStack(Items.DIAMOND, 8 + RNG.nextInt(9)));
        loot.add(new ItemStack(Items.GOLDEN_APPLE, 2 + RNG.nextInt(4)));
        loot.add(new ItemStack(Items.IRON_INGOT, 16 + RNG.nextInt(17)));
        loot.add(new ItemStack(Items.ENDER_PEARL, 2 + RNG.nextInt(4)));
        loot.add(new ItemStack(Items.EXPERIENCE_BOTTLE, 8 + RNG.nextInt(9)));
        loot.add(new ItemStack(Items.NETHERITE_SCRAP, 1 + RNG.nextInt(2)));
        for (ItemStack s : loot) {
            int slot;
            int guard = 0;
            do {
                slot = RNG.nextInt(chest.getContainerSize());
                guard++;
            } while (!chest.getItem(slot).isEmpty() && guard < 40);
            chest.setItem(slot, s);
        }
    }

    public static void force() {
        lastDrop = 0;
        tick();
    }

    public static int active() {
        return ACTIVE.size();
    }

    public static void open(ServerPlayer p) {
        p.sendSystemMessage(Msg.c("&6Supply drops &7: every ~20 minutes near spawn. Active chests: &f" + ACTIVE.size()));
    }
}
