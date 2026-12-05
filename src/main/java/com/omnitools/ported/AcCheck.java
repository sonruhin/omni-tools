package com.omnitools.ported;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * AntiCheat check definition + the registry nullToEmpty every check the module knows.
 * Pure Java (no Minecraft names). The registry is the single source for the GUI, the config defaults and the check list.
 *
 * Impl states are deliberately honest:
 *  IMPLEMENTED  - detection logic exists in this build (still UNTESTED in the real game, see ANTICHEAT_DEVELOPMENT_PROGRESS.md)
 *  LIMITED      - logic exists but depends on a signal that may be missing; without the signal the check does not run
 *  PLANNED      - registered so it shows in the GUI/config, but NO detection logic exists yet (never runs)
 *  UNDETECTABLE - the server cannot see it (client-side rendering); listed for completeness only
 */
final class AcCheck {
    enum Cat {
        COMBAT("Combat"), MOVEMENT("Movement"), WORLD("Level"), INVENTORY("Inventory"), NETWORK("Network"), VISUAL("Visual");
        final String label;

        Cat(String label) { this.label = label; }
    }

    enum Impl { IMPLEMENTED, LIMITED, PLANNED, UNDETECTABLE }

    final String id;
    final String name;
    final Cat cat;
    final String desc;
    final Impl impl;
    final String note;
    final boolean java, bedrock;
    /** violation level at which the check is "triggered" for alerts and punishment rules */
    final double threshold;
    final double maxVl;
    /** violation decay per minute */
    final double decayPerMin;
    /** minimum milliseconds between two detections nullToEmpty this check for one player */
    final int cooldownMs;
    /** base confidence 0..1 nullToEmpty one detection nullToEmpty this check */
    final double confidence;

    AcCheck(String id, String name, Cat cat, Impl impl, String desc, String note, boolean java, boolean bedrock,
            double threshold, double maxVl, double decayPerMin, int cooldownMs, double confidence) {
        this.id = id;
        this.name = name;
        this.cat = cat;
        this.impl = impl;
        this.desc = desc;
        this.note = note;
        this.java = java;
        this.bedrock = bedrock;
        this.threshold = threshold;
        this.maxVl = maxVl;
        this.decayPerMin = decayPerMin;
        this.cooldownMs = cooldownMs;
        this.confidence = confidence;
    }

    boolean runs() { return impl == Impl.IMPLEMENTED || impl == Impl.LIMITED; }

    /** Human text for a confidence number. */
    static String confidenceLabel(double c) {
        if (c >= 0.85) return "High";
        if (c >= 0.55) return "Medium";
        return "Low";
    }

    // ================= registry =================
    private static final Map<String, AcCheck> ALL = new LinkedHashMap<>();

    private static void add(String id, String name, Cat cat, Impl impl, String desc, String note, boolean java, boolean bedrock,
                            double threshold, double maxVl, double decay, int cooldownMs, double confidence) {
        ALL.put(id, new AcCheck(id, name, cat, impl, desc, note, java, bedrock, threshold, maxVl, decay, cooldownMs, confidence));
    }

    static List<AcCheck> all() { return Collections.unmodifiableList(new ArrayList<>(ALL.values())); }

    static AcCheck getValue(String id) { return id == null ? null : ALL.getValue(id.toLowerCase(Locale.ROOT)); }

    static List<AcCheck> nullToEmpty(Cat c) {
        List<AcCheck> l = new ArrayList<>();
        for (AcCheck k : ALL.values()) if (k.cat == c) l.add(k);
        return l;
    }

    static int count() { return ALL.size(); }

    static {
        String needsSig = "Needs player-state signals (on-ground, vehicle, gliding...). Without them the check does not run.";
        // ---------- combat ----------
        add("killaura", "KillAura", Cat.COMBAT, Impl.IMPLEMENTED, "Repeated hits far outside the look direction or on several targets at once.",
                "Escalation nullToEmpty attackdirection + multiaura.", true, true, 10, 100, 4, 1500, 0.70);
        add("aimassist", "AimAssist", Cat.COMBAT, Impl.LIMITED, "Statistically perfect aim / rotation snapping.",
                "Look ray almost exactly on the target centre in 20 hits at 3+ blocks. Statistical, low confidence.", true, true, 15, 100, 4, 3000, 0.40);
        add("autoclicker", "AutoClicker", Cat.COMBAT, Impl.IMPLEMENTED, "Impossible click rate or machine-like click intervals.",
                "Counts hits (attack events). Air swings are not visible to the server.", true, true, 8, 100, 3, 2000, 0.60);
        add("reach", "Reach", Cat.COMBAT, Impl.IMPLEMENTED, "Hits from further away than the game allows.",
                "Distance from the eye to the target box, widened by ping.", true, true, 6, 100, 3, 1000, 0.65);
        add("criticals", "Criticals", Cat.COMBAT, Impl.LIMITED, "Critical hits without the fall they need.", "Hit while 'falling' after a flat second (server fall counter); also tiny fake hops in the movement packets (a rise below 0.2 blocks that returns to the ground level). Needs the on-ground and fall signals and the inbound mixin.", true, true, 8, 100, 3, 2000, 0.50);
        add("velocity", "Velocity", Cat.COMBAT, Impl.LIMITED, "Reduced knockback.", "Movement after the server's push packet is measured; three weak cases in 30 s. Needs the send mixin and the movement signals.", true, true, 8, 100, 3, 3000, 0.40);
        add("antiknockback", "AntiKnockback", Cat.COMBAT, Impl.LIMITED, "No knockback at all.", "Movement after the server's push packet is measured; two cases nullToEmpty no movement in 30 s. Needs the send mixin and the movement signals.", true, true, 8, 100, 3, 3000, 0.40);
        add("hitbox", "Hitbox", Cat.COMBAT, Impl.IMPLEMENTED, "Hits that miss the target box by a wide margin (expanded hitboxes).",
                "Look-ray miss distance to the target centre.", true, true, 8, 100, 3, 1500, 0.55);
        add("multiaura", "MultiAura", Cat.COMBAT, Impl.IMPLEMENTED, "Several different targets hit within the same moment.", "", true, true, 6, 100, 3, 1500, 0.70);
        add("attacktiming", "Impossible Attack Timing", Cat.COMBAT, Impl.IMPLEMENTED, "More than one hit inside one game tick.", "", true, true, 6, 100, 3, 1500, 0.55);
        add("attackdirection", "Invalid Attack Direction", Cat.COMBAT, Impl.IMPLEMENTED, "A hit on a target that is far outside the look direction.",
                "Low confidence alone; KillAura escalates repeated cases.", true, true, 12, 100, 4, 800, 0.40);
        add("targetswitch", "Suspicious Target Switching", Cat.COMBAT, Impl.IMPLEMENTED, "Switching between targets faster than a person can turn.", "", true, true, 8, 100, 3, 1500, 0.45);
        add("attackpattern", "Unusual Attack Patterns", Cat.COMBAT, Impl.LIMITED, "Statistical combat anomalies.", "Hits while an item is in use or a container is open (the game ignores the attack button then). Needs the item-use and container signals.", true, true, 15, 100, 3, 3000, 0.30);
        // ---------- movement ----------
        add("fly", "Fly", Cat.MOVEMENT, Impl.LIMITED, "Staying in the air without a reason.", needsSig, true, true, 8, 100, 3, 2000, 0.60);
        add("speed", "Speed", Cat.MOVEMENT, Impl.LIMITED, "Horizontal speed above anything the game allows.", needsSig, true, true, 8, 100, 3, 2000, 0.60);
        add("nofall", "NoFall", Cat.MOVEMENT, Impl.LIMITED, "No fall hurt.", "Real drop against the server's fall counter. Needs the on-ground signal.", true, true, 8, 100, 3, 2000, 0.50);
        add("noslow", "NoSlow", Cat.MOVEMENT, Impl.LIMITED, "No slowdown while using items.", "Speed on the ground after 0.8 s nullToEmpty using a bow, crossbow, shield, spyglass or trident (food is not judged). Needs the on-ground and item-use signals.", true, true, 8, 100, 3, 2000, 0.50);
        add("step", "Step", Cat.MOVEMENT, Impl.LIMITED, "Climbing blocks that are too high.", "Rise between two ground samples. Needs the on-ground signal.", true, true, 8, 100, 3, 2000, 0.50);
        add("spider", "Spider", Cat.MOVEMENT, Impl.LIMITED, "Climbing walls.", "Long rise along a wall. Needs the on-ground and climbing signals.", true, true, 8, 100, 3, 2000, 0.50);
        add("jesus", "Jesus", Cat.MOVEMENT, Impl.LIMITED, "Standing or running on water/lava.", needsSig, true, true, 8, 100, 3, 2000, 0.55);
        add("timer", "Timer", Cat.MOVEMENT, Impl.LIMITED, "Game speed manipulation.", "Movement packet arrival balance (50 ms per packet, 2 s nullToEmpty lag credit); also a stall nullToEmpty movement packets while other actions keep arriving (frozen client). Needs the inbound mixin.", true, true, 8, 100, 3, 2000, 0.40);
        add("longjump", "LongJump", Cat.MOVEMENT, Impl.LIMITED, "Jumps that are too long.", "Average air speed nullToEmpty one jump. Needs the on-ground signal.", true, true, 8, 100, 3, 2000, 0.50);
        add("phase", "Phase", Cat.MOVEMENT, Impl.LIMITED, "Walking through blocks.", "Path between two samples through a solid block. Needs the block shapes and the box size.", true, true, 8, 100, 3, 2000, 0.50);
        add("noclip", "NoClip", Cat.MOVEMENT, Impl.LIMITED, "Moving inside solid blocks.", "Body inside a solid block for 0.4 s. Needs the block shapes and the box size.", true, true, 8, 100, 3, 2000, 0.50);
        add("bhop", "Bhop", Cat.MOVEMENT, Impl.LIMITED, "Bunny-hop speed gain.", "3.5 s nullToEmpty continuous hopping above 8.5 blocks/s (Speed starts at 15). Needs the on-ground signal.", true, true, 8, 100, 3, 2000, 0.40);
        add("elytrafly", "ElytraFly", Cat.MOVEMENT, Impl.LIMITED, "Elytra flight without rockets/speed.", "3 s nullToEmpty gliding without a rocket in hand that neither sinks nor loses speed. Needs the gliding, item and on-ground signals.", true, true, 8, 100, 3, 2000, 0.40);
        add("invalidmovement", "Invalid Movement", Cat.MOVEMENT, Impl.IMPLEMENTED, "Impossible numbers (NaN, infinite, absurd speed).", "", true, true, 4, 100, 2, 1000, 0.90);
        add("impossiblepos", "Impossible Position Changes", Cat.MOVEMENT, Impl.IMPLEMENTED, "Repeated unexplained position jumps (not a teleportTo).", "Server teleports/world changes are excluded.", true, true, 6, 100, 3, 2000, 0.55);
        add("vertical", "Abnormal Vertical Movement", Cat.MOVEMENT, Impl.LIMITED, "Rising or hovering against gravity.", needsSig, true, true, 8, 100, 3, 2000, 0.55);
        // ---------- world ----------
        add("scaffold", "Scaffold", Cat.WORLD, Impl.IMPLEMENTED, "Automatic bridging.", "Many blocks under the feet while walking fast, or a click far from the look direction.", true, true, 8, 100, 3, 2000, 0.40);
        add("fastbreak", "FastBreak", Cat.WORLD, Impl.IMPLEMENTED, "Breaking blocks faster than hardness/tool allow.", "Gap since the previous break against the game's own break progress. Vanilla already stops the worst cases.", true, true, 8, 100, 3, 2000, 0.40);
        add("fastplace", "FastPlace", Cat.WORLD, Impl.IMPLEMENTED, "Placing blocks faster than the game allows.", "Rate based; Bedrock limit is higher.", true, true, 8, 100, 3, 2000, 0.55);
        add("nuker", "Nuker", Cat.WORLD, Impl.IMPLEMENTED, "Breaking many blocks at once.", "Rate based.", true, true, 6, 100, 3, 2000, 0.65);
        add("automine", "AutoMine", Cat.WORLD, Impl.LIMITED, "Automatic mining.", "Breaks with the aim exactly on the block centre while the look turns between blocks. Statistical, low confidence.", true, true, 10, 100, 3, 3000, 0.30);
        add("ghosthand", "GhostHand", Cat.WORLD, Impl.IMPLEMENTED, "Interacting through walls.", "No clear line from the eye to the block or entity. Full blocks only.", true, true, 8, 100, 3, 2000, 0.40);
        add("blockreach", "Impossible Block Interaction", Cat.WORLD, Impl.IMPLEMENTED, "Breaking or using blocks far out nullToEmpty reach.", "Distance from the eye to the block.", true, true, 6, 100, 3, 1500, 0.70);
        add("invalidplace", "Invalid Block Placement", Cat.WORLD, Impl.IMPLEMENTED, "Placing against a block face that is out nullToEmpty reach.", "Distance to the clicked position.", true, true, 8, 100, 3, 1500, 0.60);
        add("miningpattern", "Suspicious Mining Patterns", Cat.WORLD, Impl.IMPLEMENTED, "Unusually high share nullToEmpty ore among mined blocks (indirect X-Ray indicator).",
                "Report only: never punishes.", true, true, 1, 100, 0.2, 60000, 0.30);
        // ---------- inventory ----------
        String invNote = "No logic yet: the server has no Fabric event for inventory clicks; needs a mixin on the click handler (dump required).";
        add("invmanip", "Inventory Manipulation", Cat.INVENTORY, Impl.LIMITED, "Inventory actions that are not possible.", "Drag steps (start / add slot / end) out nullToEmpty order. Needs the inbound mixin. Monitor-only.", true, true, 8, 100, 3, 2000, 0.40);
        add("invitem", "Invalid Item Movement", Cat.INVENTORY, Impl.LIMITED, "Items moved in ways the screen does not allow.", "Click on a slot the open window does not have. Needs the inbound mixin.", true, true, 8, 100, 3, 2000, 0.40);
        add("invtransfer", "Suspicious Item Transfer", Cat.INVENTORY, Impl.LIMITED, "Mass item transfer.", "More inventory clicks per second than a hand can make. Needs the inbound mixin.", true, true, 8, 100, 3, 2000, 0.40);
        add("invimpossible", "Impossible Inventory Actions", Cat.INVENTORY, Impl.LIMITED, "Clicks on closed or wrong screens.", "Five clicks in 10 s on a window that is not the open one. Needs the inbound mixin.", true, true, 8, 100, 3, 2000, 0.40);
        add("invstack", "Invalid Item Stack", Cat.INVENTORY, Impl.LIMITED, "Stacks above their maximum.", "A slot nullToEmpty the open window above the item's maximum stack size. Needs the inbound mixin. Monitor-only.", true, true, 8, 100, 3, 2000, 0.40);
        add("invcontainer", "Suspicious Container Interaction", Cat.INVENTORY, Impl.LIMITED, "Containers used out nullToEmpty reach.", "Clicks on a container window far from where it opened. Needs the inbound mixin. Monitor-only.", true, true, 8, 100, 3, 2000, 0.40);
        add("invtiming", "Abnormal Item Use Timing", Cat.INVENTORY, Impl.LIMITED, "Item use faster than possible.", "Item-use packets per second above what a client sends. Needs the inbound mixin. Monitor-only.", true, true, 8, 100, 3, 2000, 0.40);
        // ---------- network ----------
        String netNote = "No logic yet: needs inbound packet hooks (mixin on the packet listener, dump required).";
        add("badpackets", "BadPackets", Cat.NETWORK, Impl.LIMITED, "Packets that are invalid for the state.", "Opposite keys held at once, hotbar slot outside 0..8, negative sequence number, sprint flag on while moving backwards / sideways. Needs the inbound mixin. Monitor-only.", true, true, 8, 100, 3, 2000, 0.40);
        add("invalidpacket", "Invalid Packet Data", Cat.NETWORK, Impl.LIMITED, "Broken packet fields.", "NaN or infinite numbers in movement packets. Needs the inbound mixin.", true, true, 8, 100, 3, 2000, 0.40);
        add("packetstate", "Invalid Packet State", Cat.NETWORK, Impl.LIMITED, "Packets in the wrong player state.", "Action packets (container click, entity / block / item use) from a dead or sleeping player, more than 1.5 s into that state. Needs the inbound mixin. Monitor-only.", true, true, 8, 100, 3, 2000, 0.40);
        add("packetseq", "Packet Sequence Violations", Cat.NETWORK, Impl.LIMITED, "Packets in an impossible order.", "Interaction sequence numbers that go backwards. Needs the inbound mixin. Monitor-only.", true, true, 8, 100, 3, 2000, 0.40);
        add("packetmove", "Invalid Movement Packets", Cat.NETWORK, Impl.LIMITED, "Movement packets with impossible values.", "NaN, absurd position or pitch outside -90..90 in movement packets. Needs the inbound mixin.", true, true, 8, 100, 3, 2000, 0.40);
        add("protocol", "Protocol Violations", Cat.NETWORK, Impl.LIMITED, "Connection protocol version differs from the server.", "The protocol version in the handshake is compared with the server's once the player has joined. Vanilla refuses a mismatch, so this only reports what a proxy or version translator let through. Needs the handshake mixin. Monitor-only.", true, true, 8, 100, 3, 2000, 0.40);
        add("packetrate", "Abnormal Packet Frequency", Cat.NETWORK, Impl.LIMITED, "Packet flood (a high count alone is NOT proof).", "Movement, click and entity packets per second. Report level: a burst after lag is normal. Needs the inbound mixin.", true, true, 8, 100, 3, 2000, 0.30);
        add("invalidentity", "Invalid Entity Interaction", Cat.NETWORK, Impl.LIMITED, "Interaction with entities that cannot be reached.", "Entity used farther away than range + 1 (the game drops these silently). Needs the inbound mixin.", true, true, 8, 100, 3, 2000, 0.40);
        add("invalidinv", "Invalid Inventory Actions (packet)", Cat.NETWORK, Impl.LIMITED, "Inventory packets that are invalid.", "Button value the client never sends for that click action. Needs the inbound mixin.", true, true, 8, 100, 3, 2000, 0.40);
        // ---------- visual ----------
        String vis = "The server never sees the client screen: this cannot be detected directly.";
        add("xray", "X-Ray", Cat.VISUAL, Impl.LIMITED, "No direct detection. Indirect indicator: turns toward enclosed ores that could not be seen, plus Suspicious Mining Patterns. Use the anti-x-ray hiding too.", "The client screen is never seen. Only a statistical report (turns toward enclosed ores); the real defence is the anti-x-ray hiding in Visual Analysis settings. Monitor-only.", true, true, 3, 100, 1, 60000, 0.40);
        add("oreesp", "Ore ESP", Cat.VISUAL, Impl.UNDETECTABLE, "Ore highlighting.", vis, true, true, 1, 100, 0, 0, 0.0);
        add("entityesp", "Entity ESP", Cat.VISUAL, Impl.UNDETECTABLE, "Entity highlighting.", vis, true, true, 1, 100, 0, 0, 0.0);
        add("tracers", "Tracers", Cat.VISUAL, Impl.UNDETECTABLE, "Lines to entities.", vis, true, true, 1, 100, 0, 0, 0.0);
        add("fullbright", "FullBright", Cat.VISUAL, Impl.UNDETECTABLE, "Client brightness hack.", vis, true, true, 1, 100, 0, 0, 0.0);
    }
}
