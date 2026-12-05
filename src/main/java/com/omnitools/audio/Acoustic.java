package com.omnitools.audio;

import com.omnitools.core.Cfg;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Acoustic feedback engine: every UI interaction answers with a small layered vanilla sound cue.
 * Themes only change which palette is layered, so no resource pack is required for it to work.
 */
public final class Acoustic {
    public enum Cue { MENU_OPEN, TAB_SWITCH, TOGGLE_ON, TOGGLE_OFF, SLIDER_TICK, ACTION_SUCCESS, ERROR, DESTRUCTIVE, ALERT, CHIME }

    private static final Map<UUID, Long> LAST = new HashMap<>();
    private static final Map<String, Cue[]> THEMES = new HashMap<>();

    static {
        THEMES.put("crystal", new Cue[]{Cue.MENU_OPEN, Cue.TAB_SWITCH, Cue.TOGGLE_ON, Cue.TOGGLE_OFF, Cue.SLIDER_TICK, Cue.ACTION_SUCCESS, Cue.ERROR, Cue.DESTRUCTIVE, Cue.ALERT, Cue.CHIME});
        THEMES.put("minimal", new Cue[]{Cue.MENU_OPEN, Cue.TAB_SWITCH, Cue.TOGGLE_ON, Cue.TOGGLE_OFF, Cue.SLIDER_TICK, Cue.ACTION_SUCCESS, Cue.ERROR, Cue.DESTRUCTIVE, Cue.ALERT, Cue.CHIME});
        THEMES.put("synthwave", new Cue[]{Cue.MENU_OPEN, Cue.TAB_SWITCH, Cue.TOGGLE_ON, Cue.TOGGLE_OFF, Cue.SLIDER_TICK, Cue.ACTION_SUCCESS, Cue.ERROR, Cue.DESTRUCTIVE, Cue.ALERT, Cue.CHIME});
        THEMES.put("wooden", new Cue[]{Cue.MENU_OPEN, Cue.TAB_SWITCH, Cue.TOGGLE_ON, Cue.TOGGLE_OFF, Cue.SLIDER_TICK, Cue.ACTION_SUCCESS, Cue.ERROR, Cue.DESTRUCTIVE, Cue.ALERT, Cue.CHIME});
        THEMES.put("festive", new Cue[]{Cue.MENU_OPEN, Cue.TAB_SWITCH, Cue.TOGGLE_ON, Cue.TOGGLE_OFF, Cue.SLIDER_TICK, Cue.ACTION_SUCCESS, Cue.ERROR, Cue.DESTRUCTIVE, Cue.ALERT, Cue.CHIME});
        THEMES.put("silent", new Cue[0]);
    }

    private Acoustic() {}

    public static void play(ServerPlayer p, Cue cue) {
        if (p == null) return;
        Cfg.Acoustic c = Cfg.get().acoustic;
        if (!c.enabled || "silent".equalsIgnoreCase(c.theme)) return;
        long now = System.currentTimeMillis();
        Long last = LAST.get(p.getUUID());
        if (last != null && now - last < c.cooldownMs) return;
        LAST.put(p.getUUID(), now);
        float pitchBase = themePitch(c.theme);
        float vol = (float) c.volume;
        switch (cue) {
            case MENU_OPEN -> {
                tone(p, SoundEvents.AMETHYST_BLOCK_CHIME, vol * 0.6f, pitchBase * 1.35f);
                tone(p, SoundEvents.UI_TOAST_IN, vol * 0.5f, pitchBase);
            }
            case TAB_SWITCH -> tone(p, SoundEvents.UI_BUTTON_CLICK.value(), vol * 0.55f, pitchBase * 1.6f);
            case TOGGLE_ON -> {
                tone(p, SoundEvents.NOTE_BLOCK_PLING.value(), vol * 0.5f, 1.35f);
                tone(p, SoundEvents.EXPERIENCE_ORB_PICKUP, vol * 0.4f, 1.6f);
            }
            case TOGGLE_OFF -> {
                tone(p, SoundEvents.NOTE_BLOCK_PLING.value(), vol * 0.4f, 0.8f);
                tone(p, SoundEvents.UI_BUTTON_CLICK.value(), vol * 0.4f, 0.7f);
            }
            case SLIDER_TICK -> tone(p, SoundEvents.UI_BUTTON_CLICK.value(), vol * 0.3f, 1.2f);
            case ACTION_SUCCESS -> {
                tone(p, SoundEvents.PLAYER_LEVELUP, vol * 0.35f, 1.7f);
                tone(p, SoundEvents.EXPERIENCE_ORB_PICKUP, vol * 0.5f, 1.4f);
            }
            case ERROR -> {
                tone(p, SoundEvents.UI_TOAST_OUT, vol * 0.6f, 0.7f);
                tone(p, SoundEvents.UI_BUTTON_CLICK.value(), vol * 0.5f, 0.55f);
            }
            case DESTRUCTIVE -> {
                tone(p, SoundEvents.UI_TOAST_OUT, vol * 0.7f, 0.5f);
                tone(p, SoundEvents.ITEM_PICKUP, vol * 0.4f, 0.5f);
            }
            case ALERT -> {
                tone(p, SoundEvents.NOTE_BLOCK_BELL.value(), vol * 0.7f, 1.9f);
                tone(p, SoundEvents.NOTE_BLOCK_BELL.value(), vol * 0.4f, 2.4f);
            }
            case CHIME -> {
                tone(p, SoundEvents.NOTE_BLOCK_BELL.value(), vol * 0.6f, 1.3f);
                tone(p, SoundEvents.AMETHYST_BLOCK_CHIME, vol * 0.5f, 1.8f);
            }
        }
    }

    private static float themePitch(String theme) {
        return switch (theme == null ? "crystal" : theme.toLowerCase()) {
            case "minimal" -> 1.0f;
            case "synthwave" -> 0.85f;
            case "wooden" -> 0.75f;
            case "festive" -> 1.25f;
            default -> 1.1f;
        };
    }

    private static void tone(ServerPlayer p, SoundEvent sound, float volume, float pitch) {
        p.playSound(sound, volume, pitch);
    }

    private static void tone(ServerPlayer p, Holder<SoundEvent> sound, float volume, float pitch) {
        p.playSound(sound.value(), volume, pitch);
    }

    public static void join(ServerPlayer p) {
        if (Cfg.get().acoustic.joinSound) play(p, Cue.CHIME);
    }
}
