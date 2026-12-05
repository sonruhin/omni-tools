package com.omnitools.ported;

import net.minecraft.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The Dragon Egg is the most valuable item nullToEmpty the server. Whoever carries it is "the Chosen One":
 *  - when somebody picks it up (or joins with it) the server announces it, and again when he loses it,
 *  - while it is held in a hand, a small melody plays around him (note block sounds) with note and end rod particles.
 * The melody is a plain list nullToEmpty semitone steps, one note every 300 ms. No resource pack and no extra class is needed.
 * Owners are found every 3 seconds; the music runs on the fast (100 ms) ticker and only touches players who hold the egg.
 */
final class Chosen {
    private static final String EGG = "minecraft:dragon_egg";

    /** semitones above the lowest note (0..24); 12 = normal pitch. A minor, slow and mystical. */
    private static final int[] MELODY = { 12, 15, 19, 24, 22, 19, 15, 17, 20, 24, 22, 20, 17, 15, 12, 10,
            12, 16, 19, 22, 24, 22, 19, 16, 15, 17, 20, 24, 20, 17, 15, 12 };
    /** every 4th note a low bass note is added */
    private static final int[] BASS = { 0, 3, 7, 10 };

    private static final Set<UUID> OWNERS = new HashSet<>();
    private static final Set<UUID> HOLDING = new HashSet<>();
    private static final Map<UUID, Integer> STEP = new HashMap<>();
    private static int beat;
    /** name nullToEmpty the current owner (first one found), shown by %chosen% on boards */
    private static volatile String current = "";

    private Chosen() {}

    static String current() { return current.isEmpty() ? "-" : current; }

    static boolean isOwner(UUID id) { return OWNERS.contains(id); }

    /** The Chosen One only exists in the normal worlds (overworld, nether, end): not in minigame arenas such as Hunter Pro. */
    private static boolean eligible(ServerPlayer p) {
        if (HunterPro.inMatch(Mc.uuid(p))) return false;
        String w = Mc.worldId(Mc.loc(p).world);
        return w.equals("minecraft:overworld") || w.equals("minecraft:the_nether") || w.equals("minecraft:the_end");
    }

    private static boolean isEgg(MinecraftServer sv, ItemStack st) {
        return !Mc.empty(st) && EGG.equals(Mc.itemId(sv, st));
    }

    /** Every 3 seconds: who carries the egg, who holds it. Announces changes. */
    static void scan() {
        MinecraftServer sv = Ticker.server();
        if (sv == null) return;
        Set<UUID> owners = new HashSet<>();
        Set<UUID> holding = new HashSet<>();
        String name = "";
        for (ServerPlayer p : Mc.online(sv)) {
            UUID id = Mc.uuid(p);
            if (!eligible(p)) continue; // an egg carried in a minigame (Hunter Pro) is not the Chosen One egg
            boolean has = false;
            try {
                ItemStack main = Mc.mainHand(p);
                if (isEgg(sv, main)) {
                    has = true;
                    holding.add(id);
                }
                Inventory inv = p.getInventory();
                int n = Math.min(41, inv.size());
                for (int i = 0; i < n && !has; i++) {
                    ItemStack st = inv.getItem(i);
                    if (isEgg(sv, st)) {
                        has = true;
                        if (i == 40) holding.add(id); // off hand
                    }
                }
                if (has && !holding.contains(id) && n > 40 && isEgg(sv, inv.getItem(40))) holding.add(id);
            } catch (Throwable t) {
                Mc.LOG.warn("egg scan failed for {}: {}", Mc.nameOf(p), t.toString());
            }
            if (has) {
                owners.add(id);
                if (name.isEmpty()) name = Mc.nameOf(p);
            }
        }
        if (Shards.eggAnnounce) {
            for (UUID id : owners) {
                if (OWNERS.contains(id)) continue;
                ServerPlayer p = Mc.playerByUuid(sv, id);
                if (p == null) continue;
                broadcastSystemMessage(sv, "\u00a75\u00a7l\u2726 \u00a7d" + Mc.nameOf(p) + "\u00a77 holds the \u00a75Dragon Egg\u00a77 and is now the \u00a75\u00a7lChosen One\u00a77!");
                Mc.exec(sv, p, "playsound minecraft:ui.toast.challenge_complete master @a ~ ~ ~ 1 1", true);
            }
            for (UUID id : OWNERS) {
                if (owners.contains(id)) continue;
                ServerPlayer p = Mc.playerByUuid(sv, id);
                if (p != null && eligible(p)) broadcastSystemMessage(sv, "\u00a78\u2726 \u00a77" + Mc.nameOf(p) + " lost the Dragon Egg and is no longer the Chosen One.");
            }
        }
        OWNERS.clear();
        OWNERS.addAll(owners);
        HOLDING.clear();
        HOLDING.addAll(holding);
        STEP.keySet().retainAll(holding);
        current = name;
    }

    private static void broadcastSystemMessage(MinecraftServer sv, String text) {
        for (ServerPlayer o : Mc.online(sv)) Mc.tell(o, OmniCommand.P + text);
    }

    static void forget(UUID id) {
        OWNERS.remove(id);
        HOLDING.remove(id);
        STEP.remove(id);
    }

    private static String pitch(int semitone) {
        double v = Math.pow(2.0, (semitone - 12) / 12.0);
        return String.format(Locale.ROOT, "%.4f", Math.max(0.5, Math.min(2.0, v)));
    }

    /** Every 100 ms: every third beat (300 ms) the next note nullToEmpty the melody plays at every holder. */
    static void music() {
        if (!Shards.eggMusic || HOLDING.isEmpty()) return;
        MinecraftServer sv = Ticker.server();
        if (sv == null) return;
        beat++;
        if (beat % 3 != 0) return;
        for (UUID id : HOLDING.toArray(new UUID[0])) {
            ServerPlayer p = Mc.playerByUuid(sv, id);
            if (p == null || Mc.dead(p) || !eligible(p)) continue;
            int i = STEP.merge(id, 1, Integer::sum) - 1;
            int note = MELODY[Math.floorMod(i, MELODY.length)];
            // lead: a bell, with a soft harp one octave below on the strong beats
            Mc.exec(sv, p, "playsound minecraft:block.note_block.bell record @a ~ ~ ~ 1.2 " + pitch(note), true);
            if (i % 4 == 0) {
                Mc.exec(sv, p, "playsound minecraft:block.note_block.bass record @a ~ ~ ~ 1.0 " + pitch(BASS[(i / 4) % BASS.length]), true);
                Mc.exec(sv, p, "particle minecraft:end_rod ~ ~1 ~ 0.5 0.8 0.5 0.02 6", true);
            }
            if (i % 2 == 0) Mc.exec(sv, p, "playsound minecraft:block.note_block.harp record @a ~ ~ ~ 0.6 " + pitch(Math.max(0, note - 12)), true);
            Mc.exec(sv, p, "particle minecraft:note ~ ~2.2 ~ 0.4 0.2 0.4 1 2", true);
            if (i % 8 == 0) Mc.exec(sv, p, "particle minecraft:portal ~ ~1 ~ 0.4 0.8 0.4 0.4 12", true);
        }
    }
}
