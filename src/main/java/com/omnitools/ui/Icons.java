package com.omnitools.ui;

import com.omnitools.core.Msg;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;

/** ItemStack building helpers shared by every GUI. */
public final class Icons {
    /** Smooth Poppins face shipped in the forced OmniTools pack. */
    public static final Identifier UI_FONT = Identifier.fromNamespaceAndPath("omnitools", "smooth");

    private Icons() {}

    /** Text styled with the pack's UI font (falls back to vanilla glyphs when the pack is absent). */
    public static net.minecraft.network.chat.MutableComponent ui(String raw) {
        return Msg.c(raw).withStyle(style -> style.withFont(new FontDescription.Resource(UI_FONT)));
    }

    public static ItemStack of(Item item, String name, String... lore) {
        return of(new ItemStack(item), name, lore);
    }

    /**
     * A button icon from the forced OmniTools pack ({@code assets/omnitools/...}).
     * Falls back to paper when the client has not loaded the pack, so nothing ever breaks.
     */
    public static ItemStack icon(String model, String name, String... lore) {
        ItemStack stack = new ItemStack(Items.PAPER);
        stack.set(DataComponents.CUSTOM_MODEL_DATA,
                new CustomModelData(List.of(), List.of(), List.of(model), List.of()));
        return of(stack, name, lore);
    }

    public static ItemStack of(ItemStack stack, String name, String... lore) {
        stack.set(DataComponents.CUSTOM_NAME, ui(name));
        if (lore.length > 0) {
            List<Component> lines = new ArrayList<>();
            for (String l : lore) lines.add(l == null ? Component.empty() : ui(l));
            stack.set(DataComponents.LORE, new ItemLore(lines));
        }
        return stack;
    }

    public static ItemStack glow(ItemStack stack) {
        stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        return stack;
    }

    public static ItemStack filler() {
        return of(Items.BLACK_STAINED_GLASS_PANE, "&8 ");
    }

    public static ItemStack fillerColored(Item pane) {
        return of(pane, "&8");
    }

    public static ItemStack back() {
        return icon("back", "&c&lBack", "&7Click to go back");
    }

    public static ItemStack close() {
        return icon("close", "&c&lClose", "&7Click to close");
    }

    public static ItemStack next() {
        return icon("next", "&a&lNext", "&7Next page");
    }

    public static ItemStack prev() {
        return icon("prev", "&a&lPrevious", "&7Previous page");
    }

    public static ItemStack info(String title, String... lore) {
        return icon("info", title, lore);
    }

    public static ItemStack stat(String name, String value) {
        return icon("book", "&b" + name, "&f" + value);
    }

    public static ItemStack toggle(String name, boolean on, String... extra) {
        ItemStack s = icon(on ? "toggle_on" : "toggle_off", name, prepend(extra, on ? "&aEnabled" : "&cDisabled"));
        return on ? glow(s) : s;
    }

    public static ItemStack playerHead(ServerPlayer p, String name, String... lore) {
        return of(Items.PLAYER_HEAD, name, prepend(lore, "&8" + p.getUUID()));
    }

    private static String[] prepend(String[] arr, String first) {
        String[] out = new String[arr.length + 1];
        out[0] = first;
        System.arraycopy(arr, 0, out, 1, arr.length);
        return out;
    }
}
