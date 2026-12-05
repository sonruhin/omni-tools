package com.omnitools.combat;

import com.omnitools.core.ItemCodec;
import net.minecraft.core.NonNullList;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Exact inventory + XP snapshot used by duels, tournaments and arenas. */
public final class Loadout {
    private final List<String> items = new ArrayList<>();
    private final Map<String, String> equipment = new LinkedHashMap<>();
    private int level;
    private float progress;
    private int total;

    public static Loadout capture(ServerPlayer p) {
        Loadout l = new Loadout();
        NonNullList<ItemStack> inv = p.getInventory().getNonEquipmentItems();
        for (ItemStack s : inv) l.items.add(ItemCodec.encode(s));
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST,
                EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.OFFHAND}) {
            l.equipment.put(slot.name(), ItemCodec.encode(p.getItemBySlot(slot)));
        }
        l.level = p.experienceLevel;
        l.progress = p.experienceProgress;
        l.total = p.totalExperience;
        return l;
    }

    public void restore(ServerPlayer p) {
        NonNullList<ItemStack> inv = p.getInventory().getNonEquipmentItems();
        for (int i = 0; i < inv.size(); i++) {
            inv.set(i, i < items.size() ? ItemCodec.decode(items.get(i)) : ItemStack.EMPTY);
        }
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST,
                EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.OFFHAND}) {
            String data = equipment.get(slot.name());
            p.setItemSlot(slot, data == null ? ItemStack.EMPTY : ItemCodec.decode(data));
        }
        p.experienceLevel = level;
        p.experienceProgress = progress;
        p.totalExperience = total;
    }
}
