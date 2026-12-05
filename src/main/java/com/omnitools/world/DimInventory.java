package com.omnitools.world;

import com.omnitools.OmniTools;
import com.omnitools.core.Cfg;
import com.omnitools.core.ItemCodec;
import com.omnitools.core.JsonFile;
import com.omnitools.core.Log;
import com.omnitools.core.Msg;
import net.minecraft.core.NonNullList;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Optional per-dimension inventory and XP separation. Inactive by default; when enabled each
 * dimension keeps its own 36 hotbar/main slots and experience values, swapped on dimension change.
 */
public final class DimInventory {
    public static final class DimState {
        public List<String> items = new ArrayList<>();
        public int level;
        public float progress;
        public int total;
    }

    private static final Map<String, DimState> DATA = new LinkedHashMap<>();
    private static Path file;

    private DimInventory() {}

    public static void init() {
        Path dir = OmniTools.data();
        if (dir == null) return;
        file = dir.resolve("dim_inventory.json");
        @SuppressWarnings("unchecked")
        Map<String, DimState> raw = JsonFile.load(file, Map.class, LinkedHashMap::new);
        if (raw != null) {
            DATA.clear();
            DATA.putAll(raw);
        }
        Log.info("Dimension storage: " + DATA.size() + " profiles");
    }

    private static String key(UUID id, ResourceKey<Level> dim) {
        return id + "|" + dim.identifier();
    }

    public static void switchDimension(ServerPlayer player, ResourceKey<Level> from, ResourceKey<Level> to) {
        Cfg.Worlds w = Cfg.get().worlds;
        if (!w.perDimensionInventory && !w.separateXp) return;
        if (w.perDimensionInventory) {
            saveItems(player, from);
            clear(player);
            loadItems(player, to);
        }
        if (w.separateXp) {
            saveXp(player, from);
            loadXp(player, to);
        }
        player.sendSystemMessage(Msg.c("&8Dimension storage: &f" + to.identifier()));
        saveAsync();
    }

    private static void saveItems(ServerPlayer player, ResourceKey<Level> dim) {
        DimState st = DATA.computeIfAbsent(key(player.getUUID(), dim), k -> new DimState());
        st.items.clear();
        NonNullList<ItemStack> items = player.getInventory().getNonEquipmentItems();
        for (int i = 0; i < items.size(); i++) {
            st.items.add(ItemCodec.encode(items.get(i)));
        }
    }

    private static void loadItems(ServerPlayer player, ResourceKey<Level> dim) {
        DimState st = DATA.get(key(player.getUUID(), dim));
        if (st == null) return;
        NonNullList<ItemStack> items = player.getInventory().getNonEquipmentItems();
        for (int i = 0; i < items.size() && i < st.items.size(); i++) {
            items.set(i, ItemCodec.decode(st.items.get(i)));
        }
    }

    private static void saveXp(ServerPlayer player, ResourceKey<Level> dim) {
        DimState st = DATA.computeIfAbsent(key(player.getUUID(), dim), k -> new DimState());
        st.level = player.experienceLevel;
        st.progress = player.experienceProgress;
        st.total = player.totalExperience;
    }

    private static void loadXp(ServerPlayer player, ResourceKey<Level> dim) {
        DimState st = DATA.get(key(player.getUUID(), dim));
        if (st == null) {
            player.experienceLevel = 0;
            player.experienceProgress = 0;
            player.totalExperience = 0;
            return;
        }
        player.experienceLevel = st.level;
        player.experienceProgress = st.progress;
        player.totalExperience = st.total;
    }

    private static void clear(ServerPlayer player) {
        NonNullList<ItemStack> items = player.getInventory().getNonEquipmentItems();
        for (int i = 0; i < items.size(); i++) items.set(i, ItemStack.EMPTY);
    }

    public static void saveAsync() {
        if (file == null) return;
        Map<String, DimState> copy = new LinkedHashMap<>(DATA);
        com.omnitools.core.Sched.async(() -> JsonFile.save(file, copy));
    }

    public static void saveNow() {
        if (file != null) JsonFile.save(file, DATA);
    }
}
