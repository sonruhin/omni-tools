package com.omnitools.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.item.ItemStack;

/** Lossless ItemStack <-> JSON (Base64 in strings) so auction, mail and per-dimension storage work. */
public final class ItemCodec {
    private ItemCodec() {}

    public static String encode(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return "";
        try {
            var server = com.omnitools.OmniTools.server();
            if (server == null) return "";
            RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, server.registryAccess());
            JsonElement json = ItemStack.CODEC.encodeStart(ops, stack).result().orElse(null);
            if (json == null) return "";
            return java.util.Base64.getEncoder().encodeToString(json.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (Throwable t) {
            Log.warn("Item encode failed: " + t.getMessage());
            return "";
        }
    }

    public static ItemStack decode(String data) {
        if (data == null || data.isBlank()) return ItemStack.EMPTY;
        try {
            var server = com.omnitools.OmniTools.server();
            if (server == null) return ItemStack.EMPTY;
            String json = new String(java.util.Base64.getDecoder().decode(data), java.nio.charset.StandardCharsets.UTF_8);
            RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, server.registryAccess());
            return ItemStack.CODEC.parse(ops, JsonParser.parseString(json)).result().orElse(ItemStack.EMPTY);
        } catch (Throwable t) {
            Log.warn("Item decode failed: " + t.getMessage());
            return ItemStack.EMPTY;
        }
    }
}
