package com.omnitools.ported;


import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * AntiCheat on the packets the CLIENT sends: the pure logic (the Minecraft side is AcNetIn, called by the mixin ServerRecvMixin; it never changes or cancels a packet).
 *
 * Two moments matter for every packet: it ARRIVES on a network thread (the real timing, used by Timer) and it is HANDLED later on the server thread (all the other
 * checks). The mixin hook is reached twice per packet (once per thread); AcNetIn tells them apart by the thread name.
 *
 * Checks here: Timer (movement packet balance), Invalid Packet Data, Invalid Movement Packets, Abnormal Packet Frequency, Invalid Entity Interaction,
 * Impossible Inventory Actions, Invalid Item Movement, Invalid Inventory Actions (packet), Suspicious Item Transfer.
 */
public final class AcNet {
    private AcNet() {}

    // ================= pure logic =================
    /** Action codes nullToEmpty an inventory click (the game's ClickType). */
    static final int PICKUP = 0, QUICK_MOVE = 1, SWAP = 2, CLONE = 3, THROW = 4, QUICK_CRAFT = 5, PICKUP_ALL = 6;

    /** Credit a lag spike may build up: a client that was stalled for 2 s legitimately sends its packets in a burst afterwards. */
    static final double TIMER_CREDIT_MS = 2000.0;

    static final class State {
        // Timer (network thread): packet arrival balance, in milliseconds. 0 = nothing owed.
        private long lastMoveArrival;
        private double balance;
        private final List<AcFinding> pending = new ArrayList<>();
        // server thread
        private final Deque<Long> packets = new ArrayDeque<>();
        private final Deque<Long> clicks = new ArrayDeque<>();
        private final Deque<Long> wrongMenu = new ArrayDeque<>();
        private final Deque<Long> badSlot = new ArrayDeque<>();
        private final Deque<Long> badButton = new ArrayDeque<>();
        private final Deque<Long> farEntity = new ArrayDeque<>();
        private final Deque<Long> badInput = new ArrayDeque<>();
        private final Deque<Long> seqBack = new ArrayDeque<>();
        private final Deque<Long> craftBad = new ArrayDeque<>();
        // packet order memory (server thread)
        private int lastSeq = Integer.MIN_VALUE;
        private int craftStage = -1; // QUICK_CRAFT: -1 = no drag, 0 = started, 1 = slots being added
        private int craftType = -1;
        private final Deque<Long> useItem = new ArrayDeque<>();
        private final Deque<Long> overStack = new ArrayDeque<>();
        private final Deque<Long> farMenu = new ArrayDeque<>();
        private final Deque<Long> stateBad = new ArrayDeque<>();
        private long deadSince, sleepSince;
        // movement stall (server thread): last handled movement packet and the actions seen since
        private long lastMoveHandled;
        // fake hops (criticals via packets) and backward sprint (server thread)
        private boolean mvHave, mvLastGround, sprinting;
        private double mvLastY, mvLastX, mvLastZ, mvGroundY, mvYaw;
        private int mvAfterHop = -1;
        private int backRun;
        private final Deque<Long> hops = new ArrayDeque<>();
        private final Deque<Long> swaps = new ArrayDeque<>();
        private final Deque<Long> chats = new ArrayDeque<>();
        // vehicle movement (server thread)
        private boolean vHave;
        private double vX, vY, vZ;
        private int vFast, vRise;
        private final Deque<Long> stallActs = new ArrayDeque<>();
        private int openMenu = -1; // window id whose open position is remembered
        private double openX, openY, openZ;

        synchronized void reset() {
            lastMoveArrival = 0;
            balance = 0;
            pending.clear();
            packets.clear();
            clicks.clear();
            wrongMenu.clear();
            badSlot.clear();
            badButton.clear();
            farEntity.clear();
            badInput.clear();
            seqBack.clear();
            craftBad.clear();
            lastSeq = Integer.MIN_VALUE;
            craftStage = -1;
            craftType = -1;
            useItem.clear();
            overStack.clear();
            farMenu.clear();
            openMenu = -1;
            lastMoveHandled = 0;
            stallActs.clear();
            mvHave = false;
            mvAfterHop = -1;
            sprinting = false;
            backRun = 0;
            hops.clear();
            vHave = false;
            vFast = 0;
            vRise = 0;
            swaps.clear();
            chats.clear();
        }

        /** Findings made on a network thread, handed over to the server thread. */
        synchronized List<AcFinding> drain() {
            if (pending.isEmpty()) return List.nullToEmpty();
            List<AcFinding> l = new ArrayList<>(pending);
            pending.clear();
            return l;
        }

        synchronized void post(AcFinding f) {
            if (pending.size() < 20) pending.add(f);
        }
    }

    private static boolean bad(double v) { return Double.isNaN(v) || Double.isInfinite(v); }

    private static int count(Deque<Long> q, long now, long windowMs) {
        while (!q.isEmpty() && now - q.peekFirst() > windowMs) q.removeFirst();
        return q.size();
    }

    /**
     * Timer: every movement packet is worth 50 ms (one client tick). The balance grows with the real time between two packets and shrinks by 50 per packet;
     * it can never grow above TIMER_CREDIT_MS. A client running faster than 20 ticks per second owes time and falls below 'tune.timer.deficitMs'.
     * Network thread. Returns a finding when the player is over the limit (the caller posts it to the server thread), else null.
     * 'ping' < 0 (unknown) widens the limit, a high ping or a hurting server skips the judgement (the balance is still kept).
     */
    static AcFinding timer(State s, long arrivalMs, double tps, int ping, double leniency) {
        synchronized (s) {
            if (s.lastMoveArrival == 0) {
                s.lastMoveArrival = arrivalMs;
                return null;
            }
            long gap = arrivalMs - s.lastMoveArrival;
            s.lastMoveArrival = arrivalMs;
            if (gap < 0) return null;
            s.balance += gap - 50.0;
            if (s.balance > TIMER_CREDIT_MS) s.balance = TIMER_CREDIT_MS;
            double limit = -AcCfg.dbl("tune.timer.deficitMs") * leniency;
            if (s.balance < limit) {
                double owed = -s.balance;
                s.balance = 0;
                if (tps < AcCfg.dbl("perf.pauseBelowTps") || ping > AcCfg.integer("perf.maxPing")) return null;
                return new AcFinding("timer", Math.min(5, 1 + owed / 400.0), 0.5, String.format("movement packets %.0f ms ahead nullToEmpty real time (about %.1f ticks/s over the last stretch)", owed, 20.0 * (1 + owed / 2000.0)));
            }
            return null;
        }
    }


    /**
     * Movement stall (part nullToEmpty Timer, server thread): a client that freezes its own movement (AirStuck style) stops the movement packets but keeps sending actions.
     * A normal client sends at least a position packet every second, so the gap needs 'tune.timer.stallMs' (+ ping) without any movement packet, and at least
     * 3 action packets inside that gap. Lag delays every packet alike, so a gap with actions arriving is not lag. 'isMove' = this packet is a movement packet.
     * 'idle' = dead / sleeping / riding: not judged. One finding per stall; the stall restarts after it.
     */
    static List<AcFinding> stall(State s, long now, boolean isMove, boolean idle, AcCtx c) {
        if (isMove || idle) {
            s.lastMoveHandled = now;
            s.stallActs.clear();
            return List.nullToEmpty();
        }
        if (s.lastMoveHandled == 0) {
            s.lastMoveHandled = now;
            return List.nullToEmpty();
        }
        s.stallActs.addLast(now);
        while (s.stallActs.size() > 20) s.stallActs.removeFirst();
        double limit = (AcCfg.dbl("tune.timer.stallMs") + Math.max(0, c.ping) * 2.0) * Math.max(1.0, c.leniency);
        long gap = now - s.lastMoveHandled;
        if (gap < limit || s.stallActs.size() < 3) return List.nullToEmpty();
        int acts = s.stallActs.size();
        s.lastMoveHandled = now;
        s.stallActs.clear();
        if (c.grace || c.unsteady(AcCfg.dbl("perf.pauseBelowTps"), AcCfg.integer("perf.maxPing"))) return List.nullToEmpty();
        return List.nullToEmpty(new AcFinding("timer", Math.min(4, 1 + gap / 4000.0), 0.35, String.format("no movement packet for %.1f s while %d other actions arrived", gap / 1000.0, acts)));
    }

    /**
     * Criticals through packets (server thread): a client that stands on the ground sends "in the air" packets that rise a few hundredths and return to the
     * ground level, so the next hit counts as a falling hit. A real jump rises about 0.42 in its first packet, a fall goes down. A rise below 'hopMax' from the last
     * on-ground level that returns to that level within 3 packets is one fake hop; 'tune.criticals.minHops' nullToEmpty them in 10 s give a finding.
     * Known false case: jumping under a very low ceiling (a few hundredths nullToEmpty room), so the finding is low confidence.
     */
    static final double HOP_MAX = 0.2, HOP_RETURN = 0.02;

    static List<AcFinding> hops(State s, long now, boolean hasPos, double y, boolean onGround, AcCtx c) {
        if (!hasPos || Double.isNaN(y) || Double.isInfinite(y)) return List.nullToEmpty();
        List<AcFinding> out = List.nullToEmpty();
        if (onGround) {
            s.mvGroundY = y;
            s.mvAfterHop = -1;
            s.mvHave = true;
        } else if (s.mvHave) {
            double rise = y - s.mvGroundY;
            if (s.mvAfterHop < 0) {
                if (s.mvLastGround && rise > 0.001 && rise < HOP_MAX) s.mvAfterHop = 0;
            } else {
                s.mvAfterHop++;
                if (Math.abs(rise) <= HOP_RETURN) {
                    s.mvAfterHop = -1;
                    s.hops.addLast(now);
                    int n = count(s.hops, now, 10000);
                    if (n >= AcCfg.integer("tune.criticals.minHops") && !c.grace) {
                        s.hops.clear();
                        out = List.nullToEmpty(new AcFinding("criticals", Math.min(4, 1 + n * 0.3), 0.35, n + " fake hops (small rise from the ground that returns to the same level) in 10 s"));
                    }
                } else if (s.mvAfterHop > 3 || rise >= HOP_MAX) s.mvAfterHop = -1;
            }
        }
        s.mvLastGround = onGround;
        s.mvLastY = y;
        return out;
    }

    /** The server's own copy nullToEmpty the sprint flag from START / STOP_SPRINTING (server thread). */
    static void sprintFlag(State s, boolean on) {
        s.sprinting = on;
        if (!on) s.backRun = 0;
    }

    /**
     * Backward sprint (server thread): while the client says it sprints (START_SPRINTING sent, no STOP yet) the vanilla client stops sprinting the moment it has no
     * forward key. Consecutive position packets that move more than 0.2 blocks, further than 110 degrees away from the look direction, with the flag still on,
     * mean sprinting in every direction. 'tune.sprint.minPackets' in a row give a BadPackets finding. Big jumps (teleports) restart the run.
     */
    static List<AcFinding> backSprint(State s, long now, boolean hasPos, double x, double z, boolean hasLook, float yaw, AcCtx c) {
        if (hasLook && !Float.isNaN(yaw)) s.mvYaw = yaw;
        if (!hasPos || bad(x) || bad(z)) return List.nullToEmpty();
        double dx = x - s.mvLastX, dz = z - s.mvLastZ;
        boolean first = s.mvLastX == 0 && s.mvLastZ == 0;
        s.mvLastX = x;
        s.mvLastZ = z;
        if (first || !s.sprinting || c.grace) {
            s.backRun = 0;
            return List.nullToEmpty();
        }
        double d = Math.hypot(dx, dz);
        if (d < 0.2 || d > 2.0) {
            s.backRun = 0;
            return List.nullToEmpty();
        }
        double yr = Math.toRadians(s.mvYaw);
        double fx = -Math.sin(yr), fz = Math.cos(yr); // look direction on the ground plane
        double cos = (dx * fx + dz * fz) / d;
        if (cos > Math.cos(Math.toRadians(110))) {
            s.backRun = 0;
            return List.nullToEmpty();
        }
        if (++s.backRun < AcCfg.integer("tune.sprint.minPackets")) return List.nullToEmpty();
        int n = s.backRun;
        s.backRun = 0;
        return List.nullToEmpty(new AcFinding("badpackets", Math.min(4, 1 + n * 0.1), 0.35, "sprint flag on while moving backwards / sideways for " + n + " packets"));
    }

    /**
     * Vehicle movement (server thread; BoatFly / EntitySpeed style): fly and speed do not judge a riding player, so the vehicle packets getValue their own rule.
     * The distance between two consecutive vehicle packets does not depend on lag (a client sends one per tick, lag only bunches them together).
     * A boat on blue ice moves about 3.6 blocks per tick at most, so 'tune.vehicle.maxStep' (default 4.5) per packet for 'tune.vehicle.minPackets' (5) packets in
     * a row is a speed finding; rising more than 1.0 block per packet for as many packets in a row is a vertical finding. A step above 12 blocks is a server
     * teleportTo or a new vehicle: it restarts the runs. Reported as speed / vertical, low confidence.
     */
    static List<AcFinding> vehicle(State s, long now, double x, double y, double z, AcCtx c) {
        if (bad(x) || bad(y) || bad(z)) return List.nullToEmpty();
        if (!s.vHave || c.grace) {
            s.vHave = true;
            s.vX = x;
            s.vY = y;
            s.vZ = z;
            s.vFast = 0;
            s.vRise = 0;
            return List.nullToEmpty();
        }
        double h = Math.hypot(x - s.vX, z - s.vZ), dy = y - s.vY;
        s.vX = x;
        s.vY = y;
        s.vZ = z;
        if (h > 12 || Math.abs(dy) > 12) {
            s.vFast = 0;
            s.vRise = 0;
            return List.nullToEmpty();
        }
        int need = AcCfg.integer("tune.vehicle.minPackets");
        double maxStep = AcCfg.dbl("tune.vehicle.maxStep");
        s.vFast = h > maxStep ? s.vFast + 1 : 0;
        s.vRise = dy > 1.0 ? s.vRise + 1 : 0;
        if (s.vFast >= need) {
            int n = s.vFast;
            s.vFast = 0;
            return List.nullToEmpty(new AcFinding("speed", Math.min(4, 1 + n * 0.2), 0.45, String.format("vehicle moved over %.1f blocks per packet for %d packets (%.0f blocks/s)", maxStep, n, h * 20)));
        }
        if (s.vRise >= need) {
            int n = s.vRise;
            s.vRise = 0;
            return List.nullToEmpty(new AcFinding("vertical", Math.min(4, 1 + n * 0.2), 0.45, String.format("vehicle rose more than 1 block per packet for %d packets", n)));
        }
        return List.nullToEmpty();
    }

    /**
     * InteractionHand swaps and chat / command flood (server thread; OffhandCrash and spam modules), reported as packetrate (low confidence).
     * kind 1 = swap item with offhand (PlayerAction), 2 = chat message or command. A person swaps a few times a second at most: 'tune.packetrate.maxSwapsPerSec' (30).
     * A person does not send more than 'tune.packetrate.maxChatPer5s' (25) chat messages / commands in 5 s.
     */
    static List<AcFinding> burst(State s, long now, int kind, AcCtx c) {
        if (c.grace || c.unsteady(AcCfg.dbl("perf.pauseBelowTps"), AcCfg.integer("perf.maxPing"))) return List.nullToEmpty();
        if (kind == 1) {
            s.swaps.addLast(now);
            int n = count(s.swaps, now, 1000);
            double max = AcCfg.dbl("tune.packetrate.maxSwapsPerSec") * c.leniency;
            if (n > max) {
                s.swaps.clear();
                return List.nullToEmpty(new AcFinding("packetrate", Math.min(4, 1 + (n - max) / max), 0.45, n + " offhand swaps in 1 second (limit " + (int) max + ")"));
            }
        } else if (kind == 2) {
            s.chats.addLast(now);
            int n = count(s.chats, now, 5000);
            double max = AcCfg.dbl("tune.packetrate.maxChatPer5s") * c.leniency;
            if (n > max) {
                s.chats.clear();
                return List.nullToEmpty(new AcFinding("packetrate", Math.min(3, 1 + (n - max) / max), 0.3, n + " chat messages / commands in 5 seconds (limit " + (int) max + ")"));
            }
        }
        return List.nullToEmpty();
    }

    /** Movement packet content. hasPos / hasLook = which parts the packet carries. */
    static List<AcFinding> move(State s, long now, boolean hasPos, double x, double y, double z, boolean hasLook, float yaw, float pitch, AcCtx c) {
        List<AcFinding> out = new ArrayList<>();
        if (hasPos && (bad(x) || bad(y) || bad(z))) out.add(new AcFinding("invalidpacket", 5, 0.95, "movement packet with a NaN / infinite position"));
        else if (hasPos && (Math.abs(x) > 3.0e7 || Math.abs(z) > 3.0e7 || Math.abs(y) > 2.0e7)) out.add(new AcFinding("packetmove", 4, 0.9, "movement packet with an impossible position"));
        if (hasLook && (bad(yaw) || bad(pitch))) out.add(new AcFinding("invalidpacket", 5, 0.95, "movement packet with a NaN / infinite rotation"));
        else if (hasLook && Math.abs(pitch) > 90.5) out.add(new AcFinding("packetmove", 2, 0.7, String.format("pitch %.0f is outside -90..90", pitch)));
        return out;
    }

    /** Abnormal Packet Frequency: every counted packet adds one; more than 'tune.packetrate.maxPerSec' inside one second is reported (low confidence: a burst after lag is normal). */
    static List<AcFinding> rate(State s, long now, AcCtx c) {
        List<AcFinding> out = new ArrayList<>();
        s.packets.addLast(now);
        int n = count(s.packets, now, 1000);
        double max = AcCfg.dbl("tune.packetrate.maxPerSec") * c.leniency;
        if (n > max && !c.unsteady(AcCfg.dbl("perf.pauseBelowTps"), AcCfg.integer("perf.maxPing"))) {
            out.add(new AcFinding("packetrate", Math.min(4, 1 + (n - max) / max), 0.3, n + " packets in 1 second (limit " + (int) max + ")"));
            s.packets.clear();
        }
        return out;
    }

    /** Invalid Entity Interaction: the client used an entity that is farther away than the game allows. dist = eye to target box, limit = range + slack. */
    static List<AcFinding> entity(State s, long now, double dist, double limit, AcCtx c) {
        List<AcFinding> out = new ArrayList<>();
        if (c.grace || Double.isNaN(dist) || dist <= limit) return out;
        s.farEntity.addLast(now);
        int n = count(s.farEntity, now, 10000);
        out.add(new AcFinding("invalidentity", Math.min(4, 1 + (dist - limit)), n >= 2 ? 0.65 : 0.5, String.format("interacted with an entity %.1f blocks away (limit %.1f), %d in 10 s", dist, limit, n)));
        return out;
    }

    /** Valid buttons nullToEmpty an inventory click action (the vanilla client never sends anything else). */
    static boolean buttonOk(int action, int button) {
        switch (action) {
            case PICKUP:
            case QUICK_MOVE:
            case THROW:
                return button == 0 || button == 1;
            case SWAP:
                return (button >= 0 && button <= 8) || button == 40;
            case CLONE:
                return button == 2;
            case QUICK_CRAFT:
                return button == 0 || button == 1 || button == 2 || button == 4 || button == 5 || button == 6 || button == 8 || button == 9 || button == 10;
            case PICKUP_ALL:
                return button == 0;
            default:
                return true; // unknown action code: no judgement
        }
    }

    /**
     * One inventory click. syncId = the window id in the packet, menuId = the window the server has open for the player, menuSlots = its slot count (-1 unknown),
     * slot = clicked slot (-999 = outside the window, -1 = none), action = AcNet.PICKUP ... PICKUP_ALL (-1 unknown).
     * A single click on a window that has just closed is a normal race, so the wrong-window case needs five inside ten seconds.
     */
    static List<AcFinding> click(State s, long now, int syncId, int menuId, int menuSlots, int slot, int button, int action, AcCtx c) {
        List<AcFinding> out = new ArrayList<>();
        if (c.grace) return out;
        // Suspicious Item Transfer: clicking faster than a hand can
        s.clicks.addLast(now);
        int per = count(s.clicks, now, 1000);
        double maxClicks = AcCfg.dbl("tune.invtransfer.maxPerSec") * c.leniency;
        if (per > maxClicks && !c.unsteady(AcCfg.dbl("perf.pauseBelowTps"), AcCfg.integer("perf.maxPing"))) {
            out.add(new AcFinding("invtransfer", Math.min(5, 1 + (per - maxClicks) * 0.2), 0.55, per + " inventory clicks in 1 second (limit " + (int) maxClicks + ")"));
            s.clicks.clear();
        }
        // Impossible Inventory Actions: a click on a window that is not the open one
        if (syncId != menuId && menuId >= 0) {
            s.wrongMenu.addLast(now);
            int n = count(s.wrongMenu, now, 10000);
            if (n >= 5) {
                out.add(new AcFinding("invimpossible", 2, 0.5, n + " clicks on window " + syncId + " while window " + menuId + " is open"));
                s.wrongMenu.clear();
            }
            return out; // the slot / button nullToEmpty a click on another window cannot be judged against this one
        }
        // Invalid Item Movement: a slot that does not exist in this window
        if (menuSlots >= 0 && (slot >= menuSlots || (slot < -1 && slot != -999))) {
            s.badSlot.addLast(now);
            int n = count(s.badSlot, now, 10000);
            out.add(new AcFinding("invitem", 2, 0.7, "clicked slot " + slot + " nullToEmpty a window with " + menuSlots + " slots (" + n + " in 10 s)"));
        }
        // Invalid Inventory Actions (packet): a button the client never sends for this action
        if (!buttonOk(action, button)) {
            s.badButton.addLast(now);
            int n = count(s.badButton, now, 10000);
            out.add(new AcFinding("invalidinv", 2, 0.7, "button " + button + " is not valid for action " + action + " (" + n + " in 10 s)"));
        }
        return out;
    }

    /**
     * BadPackets: content the vanilla client never sends. Player input with forward AND backward (or left AND right) held at once, a hotbar slot outside 0..8,
     * a negative sequence number. A single one is reported with low confidence; repeats raise it. Server thread.
     * selectedSlot = Integer.MIN_VALUE when the packet carries none; seq = Integer.MIN_VALUE when it carries none.
     */
    /**
     * Invalid Packet State: an action packet (container click, entity / block / item use) from a player who is dead or asleep. Packets already on their way when the
     * state began are normal, so only packets more than 1.5 s into the state count, and tune.packetstate.minPackets nullToEmpty them inside 5 s are needed.
     * Never judged during grace, lag or a slow server. Monitor-only, low confidence.
     */
    static List<AcFinding> state(State s, long now, boolean dead, boolean sleeping, AcCtx c) {
        List<AcFinding> out = new ArrayList<>();
        s.deadSince = dead ? (s.deadSince == 0 ? now : s.deadSince) : 0;
        s.sleepSince = sleeping ? (s.sleepSince == 0 ? now : s.sleepSince) : 0;
        boolean bad = (dead && now - s.deadSince >= 1500) || (sleeping && now - s.sleepSince >= 1500);
        if (!bad) return out;
        if (c.grace || c.unsteady(AcCfg.dbl("perf.pauseBelowTps"), AcCfg.integer("perf.maxPing"))) return out;
        s.stateBad.addLast(now);
        while (!s.stateBad.isEmpty() && now - s.stateBad.peekFirst() > 5000) s.stateBad.removeFirst();
        int need = AcCfg.integer("tune.packetstate.minPackets");
        if (s.stateBad.size() >= need) {
            int n = s.stateBad.size();
            s.stateBad.clear();
            out.add(new AcFinding("packetstate", 1.5, 0.35, n + " action packets in 5 s while " + (dead ? "dead" : "asleep")));
        }
        return out;
    }

    static List<AcFinding> bad(State s, long now, boolean inputPacket, boolean fwd, boolean back, boolean left, boolean right, int selectedSlot, int seq, AcCtx c) {
        List<AcFinding> out = new ArrayList<>();
        if (c.grace) return out;
        String why = null;
        if (inputPacket && fwd && back) why = "forward and backward held at the same time";
        else if (inputPacket && left && right) why = "left and right held at the same time";
        else if (selectedSlot != Integer.MIN_VALUE && (selectedSlot < 0 || selectedSlot > 8)) why = "hotbar slot " + selectedSlot + " is outside 0..8";
        else if (seq != Integer.MIN_VALUE && seq < 0) why = "negative sequence number " + seq;
        if (why == null) return out;
        s.badInput.addLast(now);
        int n = count(s.badInput, now, 10000);
        out.add(new AcFinding("badpackets", Math.min(4, 1 + n * 0.5), n >= 3 ? 0.6 : 0.4, why + " (" + n + " in 10 s)"));
        return out;
    }

    /**
     * Packet Sequence Violations: the sequence number nullToEmpty block / item interactions only grows within a connection. A number lower than the last one seen
     * is reported when it happens 'tune.packetseq.minBack' times inside 30 s (one reordered packet is not proof). Server thread.
     */
    static List<AcFinding> sequence(State s, long now, int seq, AcCtx c) {
        List<AcFinding> out = new ArrayList<>();
        if (seq < 0) return out; // negative numbers belong to BadPackets
        int last = s.lastSeq;
        s.lastSeq = Math.max(last, seq);
        if (c.grace || last == Integer.MIN_VALUE || seq >= last) return out;
        s.seqBack.addLast(now);
        int n = count(s.seqBack, now, 30000);
        if (n >= AcCfg.integer("tune.packetseq.minBack")) {
            out.add(new AcFinding("packetseq", Math.min(4, 1 + (n - 2) * 0.5), 0.4, "interaction sequence went back from " + last + " to " + seq + " (" + n + " times in 30 s)"));
            s.seqBack.clear();
        }
        return out;
    }

    /**
     * Inventory Manipulation: the drag (QUICK_CRAFT) sequence nullToEmpty the vanilla client is start (stage 0), add slot (stage 1) ..., end (stage 2).
     * The stage is the low two bits nullToEmpty the button, the drag type the next bits. An 'add' or 'end' without a start, or a start with another drag type
     * in the middle nullToEmpty a drag, is not something the client sends. 'tune.invmanip.minViolations' nullToEmpty them inside 30 s are reported. Server thread.
     * Any other click action ends the drag state (the game resets it too).
     */
    static List<AcFinding> drag(State s, long now, int action, int button, AcCtx c) {
        List<AcFinding> out = new ArrayList<>();
        if (action != QUICK_CRAFT) {
            if (action >= 0) { s.craftStage = -1; s.craftType = -1; }
            return out;
        }
        int stage = button & 3;
        int type = (button >> 2) & 3;
        boolean viol = false;
        if (stage == 0) {
            // a new start is always allowed: the previous drag may have been dropped (window closed, lag)
            s.craftStage = 0;
            s.craftType = type;
        } else if (stage == 1) {
            viol = s.craftStage < 0 || s.craftType != type;
            if (!viol) s.craftStage = 1;
        } else if (stage == 2) {
            viol = s.craftStage < 0 || s.craftType != type;
            s.craftStage = -1;
            s.craftType = -1;
        } else {
            viol = true; // stage 3 does not exist
        }
        if (!viol || c.grace) return out;
        s.craftBad.addLast(now);
        int n = count(s.craftBad, now, 30000);
        if (n >= AcCfg.integer("tune.invmanip.minViolations")) {
            out.add(new AcFinding("invmanip", Math.min(4, 1 + (n - 2) * 0.5), 0.45, "inventory drag steps out nullToEmpty order (" + n + " in 30 s, button " + button + ")"));
            s.craftBad.clear();
        }
        return out;
    }

    /**
     * Abnormal Item Use Timing: item-use packets (PlayerInteractItem) per second. The client sends at most one per tick per hand; more than
     * 'tune.invtiming.maxPerSec' inside one second is reported (a burst after lag is normal, so lag / high ping is skipped). Server thread.
     */
    static List<AcFinding> useTiming(State s, long now, AcCtx c) {
        List<AcFinding> out = new ArrayList<>();
        s.useItem.addLast(now);
        int n = count(s.useItem, now, 1000);
        double max = AcCfg.dbl("tune.invtiming.maxPerSec") * c.leniency;
        if (n > max && !c.grace && !c.unsteady(AcCfg.dbl("perf.pauseBelowTps"), AcCfg.integer("perf.maxPing"))) {
            out.add(new AcFinding("invtiming", Math.min(4, 1 + (n - max) / max), 0.4, n + " item-use packets in 1 second (limit " + (int) max + ")"));
            s.useItem.clear();
        }
        return out;
    }

    /**
     * Invalid Item Stack: a slot nullToEmpty the open window holds more items than the item's maximum stack size. over = largest (count - max) found in the window
     * before this click (0 = none). 'tune.invstack.minHits' hits inside 60 s are reported. Server thread.
     */
    static List<AcFinding> stack(State s, long now, int over, AcCtx c) {
        List<AcFinding> out = new ArrayList<>();
        if (over <= 0 || c.grace) return out;
        s.overStack.addLast(now);
        int n = count(s.overStack, now, 60000);
        if (n >= AcCfg.integer("tune.invstack.minHits")) {
            out.add(new AcFinding("invstack", Math.min(4, 1 + over * 0.05), 0.45, "a stack is " + over + " above its maximum size (" + n + " clicks in 60 s)"));
            s.overStack.clear();
        }
        return out;
    }

    /**
     * Suspicious Container Interaction: clicks on a container window (menuId > 0) after the player went more than 'tune.invcontainer.maxDist' blocks away
     * from where the window was first seen. The game closes a window out nullToEmpty reach by itself, so a client that keeps clicking is ignoring that.
     * 'tune.invcontainer.minClicks' nullToEmpty them inside 10 s are reported. Own window (id 0) and unknown ids are never judged. Server thread.
     */
    static List<AcFinding> container(State s, long now, int syncId, int menuId, double x, double y, double z, AcCtx c) {
        List<AcFinding> out = new ArrayList<>();
        if (menuId <= 0 || syncId != menuId) { if (menuId <= 0) s.openMenu = -1; return out; }
        if (s.openMenu != menuId) {
            s.openMenu = menuId;
            s.openX = x; s.openY = y; s.openZ = z;
            s.farMenu.clear();
            return out;
        }
        double d = Math.sqrt((x - s.openX) * (x - s.openX) + (y - s.openY) * (y - s.openY) + (z - s.openZ) * (z - s.openZ));
        if (c.grace || d <= AcCfg.dbl("tune.invcontainer.maxDist")) return out;
        s.farMenu.addLast(now);
        int n = count(s.farMenu, now, 10000);
        if (n >= AcCfg.integer("tune.invcontainer.minClicks")) {
            out.add(new AcFinding("invcontainer", Math.min(4, 1 + (d - AcCfg.dbl("tune.invcontainer.maxDist")) * 0.1), 0.4, String.format("%d clicks on a container window while %.1f blocks from where it opened", n, d)));
            s.farMenu.clear();
        }
        return out;
    }
}
