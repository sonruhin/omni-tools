package com.omnitools.social;

import com.omnitools.audio.Acoustic;
import com.omnitools.core.Cfg;
import com.omnitools.core.Data;
import com.omnitools.core.JsonFile;
import com.omnitools.core.Log;
import com.omnitools.core.Msg;
import com.omnitools.core.Perm;
import com.omnitools.economy.Economy;
import com.omnitools.ui.Icons;
import com.omnitools.ui.Panel;
import com.omnitools.ui.UiService;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Chunk claims with trust lists, protection hooks and a claim map GUI. */
public final class Claims {
    public static final class Claim {
        public String key = "";
        public String ownerId = "";
        public String ownerName = "";
        public String dim = "minecraft:overworld";
        public int x;
        public int z;
        public final List<String> trusted = new ArrayList<>();
        public long created = System.currentTimeMillis();
    }

    private static final Map<String, Claim> CLAIMS = new LinkedHashMap<>();
    private static Path file;

    private Claims() {}

    public static void init(Path dataDir) {
        file = dataDir.resolve("claims.json");
        @SuppressWarnings("unchecked")
        Map<String, Claim> raw = JsonFile.load(file, Map.class, LinkedHashMap::new);
        if (raw != null) CLAIMS.putAll(raw);
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, be) -> {
            if (!(player instanceof ServerPlayer sp)) return true;
            return canModify(sp, pos);
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (!(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
            return canModify(sp, hit.getBlockPos()) ? InteractionResult.PASS : InteractionResult.FAIL;
        });
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (!(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
            if (!(entity instanceof ServerPlayer victim)) return InteractionResult.PASS;
            Claim c = at(victim.level().dimension().identifier().toString(),
                    victim.chunkPosition().x, victim.chunkPosition().z);
            if (c == null) return InteractionResult.PASS;
            if (!c.ownerId.equals(sp.getUUID().toString()) && !c.trusted.contains(sp.getUUID().toString())) {
                sp.sendSystemMessage(Msg.c("&cThat player is protected by a claim."));
                return InteractionResult.FAIL;
            }
            return InteractionResult.PASS;
        });
        Log.info("Claims armed: " + CLAIMS.size());
    }

    private static String key(String dim, int x, int z) {
        return dim + "|" + x + "|" + z;
    }

    public static Claim at(String dim, int x, int z) {
        return CLAIMS.get(key(dim, x, z));
    }

    public static Claim ownedBy(UUID id) {
        for (Claim c : CLAIMS.values()) if (c.ownerId.equals(id.toString())) return c;
        return null;
    }

    public static boolean canModify(ServerPlayer p, BlockPos pos) {
        if (!Cfg.get().social.claims) return true;
        if (Perm.admin(p) || p.isCreative()) return true;
        Claim c = at(p.level().dimension().identifier().toString(), pos.getX() >> 4, pos.getZ() >> 4);
        if (c == null) return true;
        String id = p.getUUID().toString();
        if (c.ownerId.equals(id) || c.trusted.contains(id)) return true;
        p.sendSystemMessage(Msg.c("&cThis chunk belongs to &f" + c.ownerName + "&c."));
        Acoustic.play(p, Acoustic.Cue.ERROR);
        return false;
    }

    public static String claim(ServerPlayer p) {
        if (!Cfg.get().social.claims) return "Claims are disabled.";
        ChunkPos cp = p.chunkPosition();
        String dim = p.level().dimension().identifier().toString();
        if (at(dim, cp.x, cp.z) != null) return "This chunk is already claimed.";
        Data.PlayerData d = Data.get(p);
        Claim mine = ownedBy(p.getUUID());
        int owned = 0;
        for (Claim c : CLAIMS.values()) if (c.ownerId.equals(p.getUUID().toString())) owned++;
        int max = Cfg.get().social.claimBlocksPerPlayer / 16;
        if (owned >= max) return "Claim limit reached (" + max + " chunks).";
        double cost = 250;
        if (!Economy.take(d, cost)) return "Claiming costs " + cost + " coins.";
        Claim c = new Claim();
        c.key = key(dim, cp.x, cp.z);
        c.ownerId = p.getUUID().toString();
        c.ownerName = p.getName().getString();
        c.dim = dim;
        c.x = cp.x;
        c.z = cp.z;
        CLAIMS.put(c.key, c);
        save();
        return null;
    }

    public static String unclaim(ServerPlayer p) {
        ChunkPos cp = p.chunkPosition();
        String dim = p.level().dimension().identifier().toString();
        Claim c = at(dim, cp.x, cp.z);
        if (c == null) return "This chunk is not claimed.";
        if (!c.ownerId.equals(p.getUUID().toString()) && !Perm.admin(p)) return "Not your claim.";
        CLAIMS.remove(c.key);
        save();
        return null;
    }

    public static String trust(ServerPlayer p, String name) {
        ChunkPos cp = p.chunkPosition();
        Claim c = at(p.level().dimension().identifier().toString(), cp.x, cp.z);
        if (c == null) return "Stand in your claim first.";
        if (!c.ownerId.equals(p.getUUID().toString())) return "Not your claim.";
        UUID id = Data.uuidByName(p.level().getServer(), name);
        if (id == null) return "Unknown player.";
        if (!c.trusted.contains(id.toString())) c.trusted.add(id.toString());
        save();
        return null;
    }

    public static String untrust(ServerPlayer p, String name) {
        ChunkPos cp = p.chunkPosition();
        Claim c = at(p.level().dimension().identifier().toString(), cp.x, cp.z);
        if (c == null || !c.ownerId.equals(p.getUUID().toString())) return "Not your claim.";
        UUID id = Data.uuidByName(p.level().getServer(), name);
        if (id != null) c.trusted.remove(id.toString());
        save();
        return null;
    }

    public static void open(ServerPlayer p) {
        Panel panel = Panel.of("&f&lOMNITOOLS &8» &bYour claims", 6);
        panel.fill(Icons.filler());
        ChunkPos cp = p.chunkPosition();
        Claim here = at(p.level().dimension().identifier().toString(), cp.x, cp.z);
        panel.put(4, Icons.of(here == null ? Items.GRASS_BLOCK : Items.DIRT,
                here == null ? "&a&lUnclaimed chunk" : "&b&lClaimed by &f" + here.ownerName,
                "&7Chunk: &f" + cp.x + ", " + cp.z,
                "&7Dimension: &f" + p.level().dimension().identifier(),
                "&7Claim cost: &6250 coins"));
        panel.put(2, Icons.of(Items.GOLDEN_SHOVEL, "&a&lClaim this chunk", "&7Click to claim"),
                p2 -> {
                    String err = claim(p2);
                    p2.sendSystemMessage(Msg.c(err == null ? "&aChunk claimed." : "&c" + err));
                    if (err == null) {
                        Acoustic.play(p2, Acoustic.Cue.ACTION_SUCCESS);
                        open(p2);
                    }
                });
        panel.put(6, Icons.of(Items.BARRIER, "&c&lUnclaim this chunk", "&7Click to remove"), p2 -> {
            String err = unclaim(p2);
            p2.sendSystemMessage(Msg.c(err == null ? "&7Chunk unclaimed." : "&c" + err));
            if (err == null) open(p2);
        });
        List<Claim> mine = new ArrayList<>();
        for (Claim c : CLAIMS.values()) if (c.ownerId.equals(p.getUUID().toString())) mine.add(c);
        int slot = 10;
        for (Claim c : mine) {
            if (slot > 43) break;
            panel.put(slot++, Icons.of(Items.MAP, "&b" + c.dim + " &f" + c.x + ", " + c.z,
                    "&7Trusted: &f" + c.trusted.size(),
                    "&8Use /claim trust <player> while standing there"));
        }
        panel.put(45, Icons.back(), p2 -> UiService.close(p2));
        panel.put(53, Icons.close(), UiService::close);
        UiService.open(p, panel);
    }

    public static void save() {
        if (file != null) JsonFile.saveAsync(file, CLAIMS);
    }

    public static Map<String, Claim> all() {
        return CLAIMS;
    }

    public static int count(UUID id) {
        int n = 0;
        for (Claim c : CLAIMS.values()) if (c.ownerId.equals(id.toString())) n++;
        return n;
    }
}
