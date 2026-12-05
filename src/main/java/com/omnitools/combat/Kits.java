package com.omnitools.combat;

import com.omnitools.audio.Acoustic;
import com.omnitools.core.Cfg;
import com.omnitools.core.Data;
import com.omnitools.core.ItemCodec;
import com.omnitools.core.Log;
import com.omnitools.core.Msg;
import com.omnitools.ui.Icons;
import com.omnitools.ui.Panel;
import com.omnitools.ui.UiService;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.item.enchantment.Enchantments;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** PvP kits with enchantments, armour, cooldowns and a clickable kit selector. */
public final class Kits {
    public static final class Kit {
        public final String id;
        public final String name;
        public final String icon;
        public final long cooldownMs;
        public final List<ItemStack> items = new ArrayList<>();
        public final Map<EquipmentSlot, ItemStack> armor = new LinkedHashMap<>();

        Kit(String id, String name, String icon, long cooldownMs) {
            this.id = id;
            this.name = name;
            this.icon = icon;
            this.cooldownMs = cooldownMs;
        }
    }

    private static final Map<String, Kit> KITS = new LinkedHashMap<>();

    private Kits() {}

    public static void init() {
        KITS.clear();
        Kit pvp = new Kit("pvp", "PvP", "minecraft:diamond_sword", 60_000);
        pvp.armor.put(EquipmentSlot.HEAD, stack(Items.DIAMOND_HELMET, 4));
        pvp.armor.put(EquipmentSlot.CHEST, stack(Items.DIAMOND_CHESTPLATE, 4));
        pvp.armor.put(EquipmentSlot.LEGS, stack(Items.DIAMOND_LEGGINGS, 4));
        pvp.armor.put(EquipmentSlot.FEET, stack(Items.DIAMOND_BOOTS, 4));
        pvp.items.add(stack(Items.DIAMOND_SWORD, 5));
        pvp.items.add(new ItemStack(Items.GOLDEN_APPLE, 8));
        pvp.items.add(new ItemStack(Items.COOKED_BEEF, 16));
        KITS.put(pvp.id, pvp);

        Kit archer = new Kit("archer", "Archer", "minecraft:bow", 60_000);
        archer.armor.put(EquipmentSlot.HEAD, stack(Items.CHAINMAIL_HELMET, 2));
        archer.armor.put(EquipmentSlot.CHEST, stack(Items.CHAINMAIL_CHESTPLATE, 2));
        archer.armor.put(EquipmentSlot.LEGS, stack(Items.CHAINMAIL_LEGGINGS, 2));
        archer.armor.put(EquipmentSlot.FEET, stack(Items.CHAINMAIL_BOOTS, 2));
        archer.items.add(stack(Items.BOW, 3));
        archer.items.add(new ItemStack(Items.ARROW, 64));
        archer.items.add(new ItemStack(Items.ARROW, 64));
        archer.items.add(stack(Items.DIAMOND_SWORD, 2));
        archer.items.add(new ItemStack(Items.GOLDEN_APPLE, 4));
        KITS.put(archer.id, archer);

        Kit tank = new Kit("tank", "Tank", "minecraft:netherite_chestplate", 120_000);
        tank.armor.put(EquipmentSlot.HEAD, stack(Items.NETHERITE_HELMET, 3));
        tank.armor.put(EquipmentSlot.CHEST, stack(Items.NETHERITE_CHESTPLATE, 3));
        tank.armor.put(EquipmentSlot.LEGS, stack(Items.NETHERITE_LEGGINGS, 3));
        tank.armor.put(EquipmentSlot.FEET, stack(Items.NETHERITE_BOOTS, 3));
        tank.items.add(stack(Items.IRON_AXE, 3));
        tank.items.add(new ItemStack(Items.GOLDEN_APPLE, 16));
        tank.items.add(new ItemStack(Items.SHIELD));
        KITS.put(tank.id, tank);

        Kit miner = new Kit("miner", "Miner", "minecraft:diamond_pickaxe", 30_000);
        miner.items.add(stack(Items.DIAMOND_PICKAXE, 3));
        miner.items.add(stack(Items.DIAMOND_SHOVEL, 2));
        miner.items.add(new ItemStack(Items.TORCH, 64));
        miner.items.add(new ItemStack(Items.COOKED_BEEF, 32));
        KITS.put(miner.id, miner);

        Kit speed = new Kit("speed", "Speed", "minecraft:feather", 90_000);
        speed.armor.put(EquipmentSlot.HEAD, stack(Items.LEATHER_HELMET, 2));
        speed.armor.put(EquipmentSlot.CHEST, stack(Items.LEATHER_CHESTPLATE, 2));
        speed.items.add(stack(Items.DIAMOND_SWORD, 3));
        speed.items.add(new ItemStack(Items.ENDER_PEARL, 8));
        speed.items.add(new ItemStack(Items.GOLDEN_APPLE, 4));
        KITS.put(speed.id, speed);
        Log.info("Kits registered: " + KITS.size());
    }

    private static ItemStack stack(net.minecraft.world.item.Item item, int level) {
        return new ItemStack(item);
    }

    private static void enchant(ServerPlayer p, ItemStack stack, int level) {
        if (level <= 0) return;
        try {
            var reg = p.level().registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT);
            ItemEnchantments.Mutable m = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
            m.set(reg.getOrThrow(Enchantments.PROTECTION), level);
            stack.set(DataComponents.ENCHANTMENTS, m.toImmutable());
        } catch (Throwable ignored) {
        }
    }

    public static String give(ServerPlayer p, String id) {
        if (!Cfg.get().combat.kits) return "Kits are disabled.";
        Kit kit = KITS.get(id.toLowerCase());
        if (kit == null) return "Unknown kit. Try pvp, archer, tank, miner or speed.";
        Data.PlayerData d = Data.get(p);
        String key = "kit:" + kit.id;
        if (!d.cooldownReady(key, kit.cooldownMs)) {
            long left = kit.cooldownMs - (System.currentTimeMillis() - d.cooldowns.getOrDefault(key, 0L));
            return "Kit cooldown: " + Math.max(1, left / 1000) + "s.";
        }
        d.markCooldown(key);
        Data.markDirty();
        p.getInventory().clearContent();
        for (ItemStack s : kit.items) p.getInventory().add(s.copy());
        for (Map.Entry<EquipmentSlot, ItemStack> e : kit.armor.entrySet()) {
            ItemStack armor = e.getValue().copy();
            enchant(p, armor, 3);
            p.setItemSlot(e.getKey(), armor);
        }
        p.sendSystemMessage(Msg.c("&aKit &f" + kit.name + " &7equipped."));
        Acoustic.play(p, Acoustic.Cue.ACTION_SUCCESS);
        return null;
    }

    public static void open(ServerPlayer p) {
        Panel panel = Panel.of("&f&lOMNITOOLS &8» &bKits", 5);
        panel.fill(Icons.filler());
        int slot = 10;
        for (Kit kit : KITS.values()) {
            List<String> lore = new ArrayList<>();
            lore.add("&7Cooldown: &f" + (kit.cooldownMs / 1000) + "s");
            lore.add("&7Items: &f" + (kit.items.size() + kit.armor.size()));
            Data.PlayerData d = Data.get(p);
            String key = "kit:" + kit.id;
            if (!d.cooldownReady(key, kit.cooldownMs)) {
                long left = kit.cooldownMs - (System.currentTimeMillis() - d.cooldowns.getOrDefault(key, 0L));
                lore.add("&cReady in " + Math.max(1, left / 1000) + "s");
            } else {
                lore.add("&aClick to equip");
            }
            panel.put(slot++, Icons.of(net.minecraft.core.registries.BuiltInRegistries.ITEM
                            .getValue(net.minecraft.resources.Identifier.parse(kit.icon)),
                    "&b&l" + kit.name, lore.toArray(new String[0])), p2 -> give(p2, kit.id));
            if ((slot - 10) % 7 == 0) slot += 2;
        }
        panel.put(36, Icons.back(), p2 -> UiService.close(p2));
        panel.put(44, Icons.close(), UiService::close);
        UiService.open(p, panel);
    }

    public static List<Kit> all() {
        return new ArrayList<>(KITS.values());
    }
}
