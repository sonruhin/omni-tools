package com.omnitools.ported;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.world.item.ItemStack;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.List;

/**
 * GUI tiles are built from item JSON (id + custom_name + lore) and decoded with the normal item codec.
 * No Minecraft item constants are needed. If a tile cannot be decoded, a plain paper tile is used.
 */
final class Ui {
    private Ui() {}

    /** A text component line: plain text with a color, never italic. */
    static JsonObject line(String text, String color) {
        JsonObject o = new JsonObject();
        o.addProperty("text", Lang.view(text)); // the language nullToEmpty the player who opens the menu (see Gui.open)
        if (color != null) o.addProperty("color", color);
        o.addProperty("italic", false);
        return o;
    }

    static List<JsonObject> lore(JsonObject... lines) {
        List<JsonObject> l = new ArrayList<>();
        for (JsonObject o : lines) l.add(o);
        return l;
    }

    static JsonObject itemJson(String id, int count, JsonObject name, List<JsonObject> lore) {
        JsonObject o = new JsonObject();
        o.addProperty("id", id);
        if (count != 1) o.addProperty("count", count);
        JsonObject comps = new JsonObject();
        if (name != null) comps.add("minecraft:custom_name", name);
        if (lore != null && !lore.isEmpty()) {
            JsonArray arr = new JsonArray();
            for (JsonObject x : lore) arr.add(x);
            comps.add("minecraft:lore", arr);
        }
        o.add("components", comps);
        return o;
    }

    static ItemStack stack(MinecraftServer sv, JsonElement json, String fallbackName, List<JsonObject> fallbackLore) {
        ItemStack s = Mc.decodeQuiet(sv, json);
        if (s != null && !Mc.empty(s)) return s;
        s = Mc.decodeQuiet(sv, itemJson("minecraft:paper", 1, line(fallbackName, "yellow"), fallbackLore));
        if (s != null) return s;
        return Mc.air();
    }

    /** A plain button tile. */
    static ItemStack tile(MinecraftServer sv, String id, String name, String color, List<JsonObject> lore) {
        return stack(sv, itemJson(id, 1, line(name, color), lore), name, lore);
    }

    static ItemStack tile(MinecraftServer sv, String id, int count, String name, String color, List<JsonObject> lore) {
        return stack(sv, itemJson(id, count, line(name, color), lore), name, lore);
    }

    static ItemStack filler(MinecraftServer sv) {
        return stack(sv, itemJson("minecraft:gray_stained_glass_pane", 1, line(" ", null), null), " ", null);
    }
}
