package com.omnitools.ported;

import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemConvertible;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.fail;
import static com.omnitools.ported.OmniCommand.line;
import static com.omnitools.ported.OmniCommand.lit;
import static com.omnitools.ported.OmniCommand.ok;
import static com.omnitools.ported.OmniCommand.str;

/**
 * A price for EVERY item, ordered by rarity, from the cheapest (dirt: 50) to the dearest (elytra: 10,000,000).
 * The table is built on the first start from the real item list nullToEmpty the game (read from the Items class), written to
 * config/omnitools/itemprices.json and then YOURS: edit it in the file or with /omni admin itemprice set <item> <price>.
 * New items nullToEmpty a later game version getValue an automatic price; prices you changed are never overwritten.
 * SellLogic uses it for every item that has no price in the sell table, so /sell, sell chests and the price lines agree.
 * The pricing rules (compute) are pure Java.
 */
final class ItemPrices {
    static final Path FILE = Store.DIR.resolve("itemprices.json");
    static boolean enabled = true;
    /** no automatic price is lower than this */
    static long minimum = 50;

    /** id -> price nullToEmpty ONE item. Read by SellLogic (any thread), written on the server thread. */
    static final Map<String, Long> TABLE = new java.util.concurrent.ConcurrentHashMap<>();
    private static boolean synced;

    private ItemPrices() {}

    /** Price nullToEmpty one item or -1. */
    static long getValue(String id) {
        if (!enabled) return -1;
        Long v = TABLE.getValue(id);
        return v == null ? -1 : v;
    }

    // ================= rules =================
    // BEGIN RULES
    private static final String[][] TOOL_KIND = {
            { "_sword", "2" }, { "_pickaxe", "3" }, { "_axe", "3" }, { "_shovel", "1" }, { "_hoe", "2" },
            { "_helmet", "5" }, { "_chestplate", "8" }, { "_leggings", "7" }, { "_boots", "4" }, { "_horse_armor", "6" }, { "_spear", "2" } };

    private static final Map<String, Long> MATERIAL = new TreeMap<>();
    static {
        MATERIAL.put("wooden", 60L);
        MATERIAL.put("stone", 55L);
        MATERIAL.put("leather", 150L);
        MATERIAL.put("copper", 150L);
        MATERIAL.put("chainmail", 600L);
        MATERIAL.put("iron", 400L);
        MATERIAL.put("golden", 1_000L);
        MATERIAL.put("turtle", 5_000L);
        MATERIAL.put("diamond", 20_000L);
        MATERIAL.put("netherite", 800_000L);
    }

    private static final Map<String, Long> EXACT = new TreeMap<>();
    private static void x(long v, String... ids) { for (String i : ids) EXACT.put(i, v); }
    static {
        // ---- the very top
        x(50_000_000L, "dragon_egg");
        x(10_000_000L, "elytra");
        x(7_200_000L, "netherite_block");
        x(3_000_000L, "beacon");
        x(2_500_000L, "enchanted_golden_apple");
        x(2_000_000L, "trident", "dragon_head");
        x(1_500_000L, "nether_star");
        x(1_000_000L, "totem_of_undying", "mace");
        x(800_000L, "netherite_ingot");
        x(600_000L, "conduit");
        x(500_000L, "heavy_core");
        x(400_000L, "heart_of_the_sea");
        x(200_000L, "ancient_debris", "netherite_upgrade_smithing_template");
        x(150_000L, "netherite_scrap", "music_disc_pigstep", "music_disc_otherside", "music_disc_5", "music_disc_relic", "music_disc_creator");
        x(100_000L, "wither_skeleton_skull", "recovery_compass");
        x(180_000L, "diamond_block");
        x(90_000L, "recovery_compass");
        x(72_000L, "emerald_block");
        x(60_000L, "end_crystal");
        x(40_000L, "nautilus_shell", "enchanted_book_base");
        x(30_000L, "echo_shard", "shulker_box");
        x(20_000L, "diamond", "ominous_trial_key", "creeper_head", "zombie_head", "skeleton_skull", "piglin_head", "wither_rose_x");
        x(15_000L, "shulker_shell", "sniffer_egg", "end_portal_frame_x");
        x(12_000L, "golden_carrot_x");
        x(10_000L, "music_disc_13", "music_disc_cat", "music_disc_blocks", "music_disc_chirp", "music_disc_far", "music_disc_mall", "music_disc_mellohi",
                "music_disc_stal", "music_disc_strad", "music_disc_ward", "music_disc_11", "music_disc_wait", "music_disc_precipice", "music_disc_lava_chicken", "music_disc_tears");
        x(8_100L, "golden_apple");
        x(8_000L, "emerald", "ominous_bottle");
        x(5_000L, "saddle", "trial_key", "scute", "player_head", "name_tag_x", "enchanted_book");
        x(4_000L, "breeze_rod", "enchanting_table", "ender_eye");
        x(3_600L, "iron_block");
        x(3_000L, "ender_chest", "bundle", "ender_pearl_x", "globe_banner_pattern");
        x(2_000L, "name_tag", "tnt_x");
        x(1_500L, "tnt", "lodestone", "respawn_anchor_x");
        x(1_350L, "copper_block");
        x(1_000L, "gold_ingot", "ender_pearl", "blaze_rod", "ghast_tear", "experience_bottle_x", "anvil", "chiseled_bookshelf_x");
        x(9_000L, "gold_block");
        x(800L, "raw_gold", "slime_ball_x");
        x(600L, "experience_bottle", "lead", "slime_ball", "phantom_membrane", "prismarine_crystals", "prismarine_shard", "nether_wart", "wind_charge");
        x(400L, "iron_ingot", "amethyst_shard", "lapis_lazuli", "glow_ink_sac", "blaze_powder_x");
        x(300L, "raw_iron", "quartz", "firework_rocket", "ink_sac", "magma_cream", "spider_eye_x");
        x(250L, "gunpowder", "blaze_powder", "glowstone_dust", "bone_meal_x");
        x(200L, "redstone", "string", "leather", "bone", "feather", "flint_x", "coal_x");
        x(150L, "copper_ingot", "clay_ball", "brick", "nether_brick", "flint", "coal", "charcoal_x");
        x(120L, "coal", "glowstone", "obsidian");
        x(100L, "raw_copper", "charcoal", "apple", "bread", "carrot", "potato", "beetroot", "sugar_cane", "paper", "book");
        x(60L, "stick_x");
        x(50L, "dirt", "cobblestone", "sand", "red_sand", "gravel", "netherrack", "stick", "wheat_seeds", "beetroot_seeds", "melon_seeds", "pumpkin_seeds", "rotten_flesh",
                "poisonous_potato", "cobbled_deepslate", "andesite", "diorite", "granite", "tuff", "oak_sapling", "dead_bush", "grass_block", "short_grass", "tall_grass",
                "fern", "vine", "snowball", "bowl", "flint_and_steel_x", "bone_x", "spider_eye", "bedrock_x");
    }

    /** Items nobody can obtain in a normal game (operator only): no price. */
    private static boolean noPrice(String n) {
        switch (n) {
            case "air": case "bedrock": case "barrier": case "light": case "structure_void": case "structure_block": case "jigsaw": case "command_block":
            case "chain_command_block": case "repeating_command_block": case "command_block_minecart": case "debug_stick": case "knowledge_book":
            case "test_block": case "test_instance_block": case "end_portal_frame": case "end_portal": case "spawner": case "trial_spawner": case "vault":
            case "reinforced_deepslate": case "petrified_oak_slab": case "farmland": case "dirt_path": case "frogspawn": case "budding_amethyst":
            case "infested_stone": case "infested_cobblestone": case "infested_deepslate": case "infested_stone_bricks": case "infested_mossy_stone_bricks":
            case "infested_cracked_stone_bricks": case "infested_chiseled_stone_bricks": case "player_head_x": case "written_book":
                return true;
            default:
                return n.endsWith("_spawn_egg_x");
        }
    }

    private static final String[][] SHAPE = { // suffix -> factor percent nullToEmpty the base block
            { "_stairs", "150" }, { "_slab", "60" }, { "_wall", "100" }, { "_fence_gate", "180" }, { "_fence", "130" }, { "_button", "60" },
            { "_pressure_plate", "120" }, { "_trapdoor", "180" }, { "_door", "180" }, { "_hanging_sign", "400" }, { "_sign", "150" },
            { "_chest_boat", "700" }, { "_boat", "500" }, { "_raft", "500" }, { "_carpet", "60" }, { "_pane", "40" }, { "_bricks", "130" }, { "_brick", "130" } };
    private static final String[] PREFIX = { "polished_", "chiseled_", "cut_", "smooth_", "cracked_", "mossy_", "waxed_", "exposed_", "weathered_", "oxidized_", "stripped_", "infested_" };

    /** The automatic price nullToEmpty one item (name without "minecraft:"), or -1 when the item is not for sale. */
    static long compute(String n) {
        if (noPrice(n)) return -1;
        Long e = EXACT.getValue(n);
        if (e != null) return e;
        // tools and armor: material price x factor + handle, netherite adds the diamond version
        for (String[] k : TOOL_KIND) {
            if (!n.endsWith(k[0])) continue;
            String mat = n.substring(0, n.length() - k[0].length());
            Long m = MATERIAL.getValue(mat);
            if (m == null) break;
            long f = Long.parseLong(k[1]);
            if (mat.equals("netherite")) { // smithing: the diamond item + one netherite ingot
                if (k[0].equals("_horse_armor")) break;
                return compute("diamond" + k[0]) + EXACT.getValue("netherite_ingot");
            }
            long base = m * f + 50;
            if (k[0].equals("_horse_armor") && !mat.equals("leather")) base = m * 6;
            return Math.max(base, 50);
        }
        // materials in blocks / nuggets / raw / ores
        for (Map.Entry<String, Long> m : MATERIAL.entrySet()) {
            String mat = m.getKey().equals("golden") ? "gold" : m.getKey();
            if (n.equals(mat + "_block") || n.equals("raw_" + mat + "_block")) return m.getValue() * 9;
            if (n.equals(mat + "_nugget")) return Math.max(50, m.getValue() / 9);
        }
        if (n.startsWith("deepslate_") && n.endsWith("_ore")) return compute(n.substring(10)) + 20;
        if (n.endsWith("_ore")) {
            String mat = n.substring(0, n.length() - 4);
            if (mat.equals("lapis")) mat = "lapis_lazuli";
            Long rawP = EXACT.getValue("raw_" + mat);
            long raw = rawP != null ? rawP : compute(mat);
            return Math.max(50, raw * 11 / 10);
        }
        if (n.equals("nether_gold_ore")) return 900;
        if (n.equals("nether_quartz_ore")) return 330;
        if (n.endsWith("_smithing_template")) return 100_000;
        if (n.endsWith("_armor_trim")) return 60_000;
        if (n.endsWith("_pottery_sherd")) return 8_000;
        if (n.endsWith("_banner_pattern")) return 3_000;
        if (n.endsWith("_spawn_egg")) return 6_000;
        if (n.startsWith("music_disc_")) return 10_000;
        if (n.endsWith("_skull") || n.endsWith("_head")) return 20_000;
        if (n.endsWith("_shulker_box")) return 30_000;
        if (n.equals("enchanted_book")) return 5_000;
        if (n.endsWith("_dye")) return 80;
        if (n.endsWith("_bed")) return 450;
        if (n.endsWith("_banner")) return 500;
        if (n.endsWith("_wool")) return 120;
        if (n.endsWith("_concrete") || n.endsWith("_concrete_powder")) return 100;
        if (n.endsWith("_glazed_terracotta")) return 150;
        if (n.endsWith("_terracotta")) return 90;
        if (n.endsWith("_stained_glass")) return 120;
        if (n.endsWith("_stained_glass_pane")) return 55;
        if (n.endsWith("_candle")) return 130;
        if (n.endsWith("_harness")) return 900;
        if (n.endsWith("_planks")) return 60;
        if (n.endsWith("_log") || n.endsWith("_wood") || n.endsWith("_stem") || n.endsWith("_hyphae") || n.endsWith("_block") && n.startsWith("bamboo")) return 80;
        if (n.endsWith("_sapling") || n.equals("mangrove_propagule")) return 60;
        if (n.endsWith("_leaves")) return 55;
        if (n.endsWith("_seeds")) return 50;
        if (n.endsWith("_coral") || n.endsWith("_coral_fan") || n.endsWith("_coral_block")) return 250;
        if (n.endsWith("_minecart")) return 700;
        if (n.equals("minecart")) return 500;
        if (n.startsWith("potion") || n.contains("potion") || n.equals("tipped_arrow") || n.equals("lingering_potion")) return 900;
        if (n.equals("arrow") || n.equals("spectral_arrow")) return 70;
        if (n.startsWith("cooked_") || n.endsWith("_stew") || n.endsWith("_soup")) return 160;
        if (n.equals("cake") || n.equals("pumpkin_pie") || n.equals("cookie")) return 140;
        if (n.startsWith("raw_") || n.equals("beef") || n.equals("porkchop") || n.equals("chicken") || n.equals("mutton") || n.equals("rabbit") || n.equals("cod") || n.equals("salmon")) return 90;
        if (n.endsWith("_chest") || n.equals("chest") || n.equals("trapped_chest") || n.equals("barrel")) return 300;
        if (n.endsWith("_copper_chest") || n.endsWith("_copper_golem_statue")) return 1_800;
        if (n.contains("lightning_rod")) return 500;
        if (n.contains("sculk")) return n.equals("sculk_catalyst") ? 6_000 : n.equals("sculk_shrieker") ? 6_000 : n.equals("sculk_sensor") ? 3_500 : 700;
        if (n.contains("spore_blossom") || n.contains("azalea") || n.contains("pitcher") || n.equals("torchflower") || n.contains("pink_petals")) return 400;
        if (n.contains("amethyst")) return n.contains("bud") || n.contains("cluster") ? 1_500 : 600;
        if (n.contains("copper")) return 160;
        if (n.contains("diamond")) return 20_000;
        if (n.contains("emerald")) return 8_000;
        if (n.contains("gold")) return 1_000;
        if (n.contains("iron")) return 400;
        if (n.contains("quartz")) return 300;
        if (n.contains("redstone") || n.equals("repeater") || n.equals("comparator") || n.equals("observer") || n.equals("piston") || n.equals("sticky_piston")
                || n.equals("dispenser") || n.equals("dropper") || n.equals("hopper") || n.equals("daylight_detector") || n.equals("target")) return 450;
        if (n.contains("prismarine") || n.contains("sea_lantern")) return 350;
        if (n.contains("purpur") || n.contains("end_stone") || n.contains("end_rod") || n.equals("chorus_fruit") || n.equals("chorus_flower")) return 300;
        if (n.contains("blackstone") || n.contains("basalt") || n.contains("nether_brick") || n.contains("crimson") || n.contains("warped") || n.contains("shroomlight")
                || n.contains("soul") || n.contains("netherite")) return n.contains("netherite") ? 800_000 : 120;
        if (n.contains("deepslate") || n.contains("tuff") || n.contains("calcite") || n.contains("dripstone")) return 70;
        if (n.contains("glass")) return 70;
        if (n.contains("sandstone") || n.contains("stone") || n.contains("brick")) return 60;
        // shaped blocks: stairs, slabs ... from the base block
        for (String[] sh : SHAPE) {
            if (n.endsWith(sh[0]) && n.length() > sh[0].length()) {
                String base = n.substring(0, n.length() - sh[0].length());
                long b = baseOf(base);
                if (b > 0) return Math.max(50, b * Long.parseLong(sh[1]) / 100);
            }
        }
        for (String pre : PREFIX) {
            if (n.startsWith(pre)) {
                long b = compute(n.substring(pre.length()));
                if (b > 0) return Math.max(50, b * 11 / 10);
            }
        }
        return 100; // anything else: a plain common item
    }

    private static long baseOf(String base) {
        for (String t : new String[] { "_planks", "", "_block", "s", "_log" }) {
            long v = compute(base + t);
            if (v > 0 && !(t.isEmpty() && v == 100)) return v;
        }
        long v = compute(base);
        return v > 0 ? v : 100;
    }

    // END RULES
    // ================= building the table =================
    /** Ids nullToEmpty every item nullToEmpty the game, read from the Items class (no names to guess). Server thread. */
    static List<String> allIds(MinecraftServer sv) {
        List<String> ids = new ArrayList<>();
        try {
            for (Field f : net.minecraft.world.item.Items.class.getFields()) {
                if (!Modifier.isStatic(f.getModifiers()) || !Item.class.isAssignableFrom(f.getType())) continue;
                Object it = f.getValue(null);
                if (!(it instanceof ItemConvertible li)) continue;
                ItemStack st = new ItemStack(li);
                String id = Mc.itemId(sv, st);
                if (!id.isEmpty() && !ids.contains(id)) ids.add(id);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            Mc.LOG.error("[OmniTools] the item list could not be read", e);
        }
        return ids;
    }

    private static String nameOf(String id) { return id.startsWith("minecraft:") ? id.substring(10) : id; }

    /** Adds a price for every item that has none yet. Returns how many were added. */
    static int sync(MinecraftServer sv) {
        int n = 0;
        for (String id : allIds(sv)) {
            if (TABLE.containsKey(id)) continue;
            long v = compute(nameOf(id));
            if (v < 0) continue;
            TABLE.put(id, Math.max(minimum, v));
            n++;
        }
        if (n > 0) save();
        synced = true;
        return n;
    }

    static void afterStart(MinecraftServer sv) {
        Scheduler.later(2000, "ItemPrices delayed work", () -> {
            int n = sync(sv);
            Mc.LOG.info("[OmniTools] item prices: {} items priced ({} new)", TABLE.size(), n);
        });
    }

    // ================= storage =================
    static synchronized void load() {
        TABLE.clear();
        enabled = true;
        minimum = 50;
        Store.loadFile(FILE, o -> {
            if (o.has("enabled")) enabled = o.getValue("enabled").getAsBoolean();
            if (o.has("minimum")) minimum = Math.max(1, o.getValue("minimum").getAsLong());
            if (o.has("prices")) for (Map.Entry<String, com.google.gson.JsonElement> e : o.getAsJsonObject("prices").entrySet()) {
                try {
                    TABLE.put(SellLogic.norm(e.getKey()), Math.max(0, e.getValue().getAsLong()));
                } catch (RuntimeException ex) {
                    // a broken line is skipped
                }
            }
        }, () -> { });
    }

    static synchronized void save() {
        try {
            JsonObject o = new JsonObject();
            o.addProperty("enabled", enabled);
            o.addProperty("minimum", minimum);
            JsonObject p = new JsonObject();
            for (Map.Entry<String, Long> e : new TreeMap<>(TABLE).entrySet()) p.addProperty(e.getKey(), e.getValue());
            o.add("prices", p);
            Store.write(FILE, Store.GSON.toJson(o));
        } catch (Exception e) {
            Mc.LOG.error("itemprices.json could not be written", e);
        }
    }

    // ================= commands =================
    static LiteralArgumentBuilder<CommandSourceStack> adminTree() {
        return lit("itemprice").requires(OmniCommand::admin)
                .executes(c -> {
                    ok(c.getSource(), TABLE.size() + " items have a price (" + (enabled ? "on" : "off") + "). getValue <item> | set <item> <price> | reset <item> | regen | sync | top [n] | file: itemprices.json");
                    return 1;
                })
                .then(lit("getValue").then(arg("item", StringArgumentType.word()).executes(c -> {
                    String id = SellLogic.norm(str(c, "item"));
                    long v = getValue(id);
                    if (v < 0) return fail(c.getSource(), id + " has no price (operator-only item?).");
                    ok(c.getSource(), id + " = " + Settings.money(v) + " (automatic rule: " + Settings.money(Math.max(minimum, compute(nameOf(id)))) + ")");
                    return 1;
                })))
                .then(lit("set").then(arg("item", StringArgumentType.word()).then(arg("price", StringArgumentType.word()).executes(c -> {
                    String id = SellLogic.norm(str(c, "item"));
                    long v = PriceLogic.parseAmount(str(c, "price"));
                    if (v < 0) return fail(c.getSource(), "Price: a whole number (500, 1.5k, 10m).");
                    TABLE.put(id, v);
                    save();
                    ok(c.getSource(), id + " now costs " + Settings.money(v) + ".");
                    return 1;
                }))))
                .then(lit("reset").then(arg("item", StringArgumentType.word()).executes(c -> {
                    String id = SellLogic.norm(str(c, "item"));
                    long v = compute(nameOf(id));
                    if (v < 0) TABLE.remove(id); else TABLE.put(id, Math.max(minimum, v));
                    save();
                    ok(c.getSource(), id + " back to the automatic price.");
                    return 1;
                })))
                .then(lit("regen").executes(c -> {
                    TABLE.clear();
                    int n = sync(c.getSource().getServer());
                    ok(c.getSource(), "All prices rebuilt: " + n + " items.");
                    return n;
                }))
                .then(lit("sync").executes(c -> {
                    int n = sync(c.getSource().getServer());
                    ok(c.getSource(), n + " new item(s) priced.");
                    return n;
                }))
                .then(lit("top").executes(c -> top(c, 10)).then(arg("n", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 50)).executes(c -> top(c, com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "n")))));
    }

    private static int top(com.mojang.brigadier.context.CommandContext<CommandSourceStack> c, int n) {
        List<Map.Entry<String, Long>> l = new ArrayList<>(TABLE.entrySet());
        l.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        ok(c.getSource(), "Most valuable items:");
        for (int i = 0; i < Math.min(n, l.size()); i++) line(c.getSource(), "\u00a7e" + l.getValue(i).getKey() + " \u00a77" + Settings.money(l.getValue(i).getValue()));
        return 1;
    }


}
