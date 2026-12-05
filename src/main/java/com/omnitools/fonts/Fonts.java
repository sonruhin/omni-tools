package com.omnitools.fonts;

import com.omnitools.core.Cfg;
import com.omnitools.resources.PackDistributor;
import com.omnitools.core.Msg;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Per-surface font routing. Text that OmniTools itself sends (chat prefix, titles, action bars,
 * boss bars, holograms, GUI titles) gets the configured font only for players that actually
 * loaded the pack, so nobody ever sees a missing-glyph box.
 */
public final class Fonts {
    public static final String[] SURFACES = {
            "chat", "scoreboard", "tablist", "bossbar", "actionbar", "holograms",
            "npcs", "chestTitles", "dialogs", "itemLore", "titles"
    };

    public static final Map<String, String> BUILTIN = new LinkedHashMap<>();

    static {
        BUILTIN.put("omnitools:smooth", "Smooth (Poppins TTF)");
        BUILTIN.put("omnitools:smooth3d", "Smooth 3D (bitmap atlas)");
        BUILTIN.put("omnitools:mono", "Mono (telemetry)");
        BUILTIN.put("omnitools:pixel_clean", "Pixel Clean (HUD)");
        BUILTIN.put("omnitools:festive", "Festive (winter glyphs)");
        BUILTIN.put("omnitools:ui_icons", "UI icons");
        BUILTIN.put("minecraft:default", "Vanilla");
    }

    private Fonts() {}

    public static void init() {
        if (Cfg.get().fonts.surfaces == null) Cfg.get().fonts.surfaces = new LinkedHashMap<>(new Cfg.Fonts().surfaces);
    }

    public static String active(ServerPlayer player, String surface) {
        if (!Cfg.get().fonts.enabled) return "minecraft:default";
        if (!PackDistributor.hasResources(player)) return "minecraft:default";
        return Cfg.get().fonts.forSurface(surface);
    }

    public static Style style(ServerPlayer player, String surface) {
        String id = active(player, surface);
        if ("minecraft:default".equals(id)) return Style.EMPTY;
        try {
            return Style.EMPTY.withFont(new FontDescription.Resource(Identifier.parse(id)));
        } catch (Exception e) {
            return Style.EMPTY;
        }
    }

    public static Component apply(ServerPlayer player, String surface, String raw) {
        return Msg.c(raw).withStyle(style(player, surface));
    }

    public static Component apply(ServerPlayer player, String surface, Component c) {
        return c.copy().withStyle(style(player, surface));
    }

    /** Sends a live sample of every surface so admins can eyeball the routing. */
    public static void preview(ServerPlayer player) {
        player.sendSystemMessage(Msg.c("&8&m                                        "));
        player.sendSystemMessage(Msg.c("&b&lFont Studio &7- live preview"));
        for (String surface : SURFACES) {
            String font = active(player, surface);
            player.sendSystemMessage(Msg.c("&7" + surface + " &8» &f" + font + " &7| ")
                    .append(apply(player, surface, "Aa Bb 0123 ə ğ ı ş ü ç ★ ❄")));
        }
        player.sendSystemMessage(Msg.c("&8&m                                        "));
    }
}
