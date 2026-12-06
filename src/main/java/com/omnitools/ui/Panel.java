package com.omnitools.ui;

import net.minecraft.world.item.ItemStack;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Declarative OmniTools panel: a sparse map of slots with real ItemStacks. The server never opens
 * a container; the client companion turns this description into its own screen.
 */
public final class Panel {
    public record Btn(ItemStack icon, Consumer<ServerPlayer> action) {}

    private final String title;
    private final int rows;
    private final Map<Integer, Btn> slots = new LinkedHashMap<>();

    public Panel(String title, int rows) {
        this.title = title;
        this.rows = Math.max(1, Math.min(6, rows));
    }

    public static Panel of(String title) { return new Panel(title, 6); }
    public static Panel of(String title, int rows) { return new Panel(title, rows); }

    public Panel put(int slot, ItemStack icon, Consumer<ServerPlayer> action) {
        slots.put(slot, new Btn(icon, action));
        return this;
    }

    public Panel put(int slot, ItemStack icon) {
        return put(slot, icon, p -> {});
    }

    public Panel fill(ItemStack filler) {
        for (int i = 0; i < rows * 9; i++) slots.putIfAbsent(i, new Btn(filler.copy(), p -> {}));
        return this;
    }

    public Panel border(ItemStack filler) {
        for (int i = 0; i < 9; i++) {
            slots.put(i, new Btn(filler.copy(), p -> {}));
            slots.put((rows - 1) * 9 + i, new Btn(filler.copy(), p -> {}));
        }
        for (int r = 1; r < rows - 1; r++) {
            slots.put(r * 9, new Btn(filler.copy(), p -> {}));
            slots.put(r * 9 + 8, new Btn(filler.copy(), p -> {}));
        }
        return this;
    }

    public String title() { return title; }
    public int rows() { return rows; }
    public Btn btn(int slot) { return slots.get(slot); }
    public Map<Integer, Btn> slots() { return slots; }
}
