package com.example.omni_tools;

import com.google.gson.JsonElement;
import net.minecraft.class_1657;
import net.minecraft.class_1661;
import net.minecraft.class_1799;
import net.minecraft.class_3222;
import net.minecraft.server.MinecraftServer;

import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/** Kit helpers. A kit itself is stored in Store.kits as JSON. */
final class Kit {
    private Kit() {}

    /** Takes the player's whole inventory (armor and offhand included) as a kit. */
    static Map<Integer, JsonElement> snapshot(MinecraftServer sv, class_1657 p) {
        Map<Integer, JsonElement> m = new TreeMap<>();
        class_1661 inv = p.method_31548();
        for (int i = 0; i < inv.method_5439(); i++) {
            class_1799 st = inv.method_5438(i);
            if (Mc.empty(st)) continue;
            JsonElement j = Mc.encode(sv, st);
            if (j != null) m.put(i, j);
        }
        return m;
    }

    /**
     * Gives a kit to a player.
     * clear=true: inventory is cleared and every item is written DIRECTLY to its own slot number, including
     *   36..39 (boots, leggings, chestplate, helmet) and 40 (offhand). No merge, no rule checks: what the kit says is what you get.
     * clear=false: items are added to free space, EXCEPT that an item saved in slot 36..40 goes to that armor/offhand slot
     *   if it is empty (see Mc.insert with a preferred slot). If nothing fits, the item is not lost: it goes to the
     *   player's shop claim box.
     * pct<100: each item is given only with pct% chance.
     */
    static int apply(MinecraftServer sv, Map<Integer, JsonElement> kit, class_3222 p, int pct, Random rnd, boolean clear) {
        class_1661 inv = p.method_31548();
        if (clear) inv.method_5448();
        int given = 0;
        for (Map.Entry<Integer, JsonElement> e : kit.entrySet()) {
            if (pct < 100 && rnd.nextInt(100) >= pct) continue;
            class_1799 st = Mc.decode(sv, e.getValue());
            if (Mc.empty(st)) continue;
            int slot = e.getKey();
            if (clear && slot < inv.method_5439()) {
                inv.method_5447(slot, st);
            } else {
                class_1799 rest = Mc.insert(p, st, slot);
                if (!Mc.empty(rest)) {
                    JsonElement j = Mc.encode(sv, rest);
                    if (j != null) {
                        Shop.addClaim(Mc.uuid(p), Mc.nameOf(p), j, "Kit item (inventory was full)");
                        Shop.save();
                    }
                }
            }
            given++;
        }
        Mc.sync(p);
        com.google.gson.JsonObject ad = Audit.data();
        ad.addProperty("items", given);
        ad.addProperty("clear", clear);
        ad.addProperty("pct", pct);
        Audit.log("kit_apply", Mc.uuid(p), Mc.nameOf(p), ad);
        return given;
    }
}
