package com.omnitools.ported;

import java.util.ArrayDeque;

/**
 * Fly enforcement decision (pure Java). A confirmed fly / vertical finding is answered with a setback to the last safe ground position nullToEmpty the SAME world;
 * repeated setbacks inside a window escalate to a kick. The real teleportTo / kick is executed by AcMain; nothing here touches the game.
 * Every part has a switch: fly.block.setback, fly.block.kickAfter (0 = never kick).
 */
final class AcFlyGuard {
    private AcFlyGuard() {}

    enum Act { NONE, SETBACK, KICK }

    static final class State {
        boolean hasSafe;
        double x, y, z;
        int world;
        final ArrayDeque<Long> setbacks = new ArrayDeque<>();
    }

    static final class Result {
        final Act act;
        final double x, y, z;

        Result(Act act, double x, double y, double z) {
            this.act = act;
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    static final Result NOTHING = new Result(Act.NONE, 0, 0, 0);

    /** Remembers a trustworthy ground position: on the ground (a collision shape counts), not in liquid, no vehicle, no climbing, no special block. */
    static void noteGround(State s, AcMove.Sample cur) {
        if (cur == null || cur.onGround != AcMove.YES || cur.inLiquid != AcMove.NO || cur.vehicle != AcMove.NO || cur.climbing != AcMove.NO || cur.special != AcMove.NO) return;
        s.hasSafe = true;
        s.x = cur.x;
        s.y = cur.y;
        s.z = cur.z;
        s.world = cur.worldKey;
    }

    /**
     * @param kickAfter setbacks inside windowSec that lead to a kick (0 = never kick)
     * @return what to do now; a setback needs a remembered safe position in the same world, otherwise NONE (a kick does not need one)
     */
    static Result onFly(State s, long now, int world, boolean setbackOn, int kickAfter, int windowSec) {
        if (!setbackOn) return NOTHING;
        while (!s.setbacks.isEmpty() && now - s.setbacks.peekFirst() > windowSec * 1000L) s.setbacks.pollFirst();
        s.setbacks.addLast(now);
        if (kickAfter > 0 && s.setbacks.size() >= kickAfter) {
            s.setbacks.clear();
            return new Result(Act.KICK, 0, 0, 0);
        }
        if (!s.hasSafe || s.world != world) return NOTHING;
        return new Result(Act.SETBACK, s.x, s.y, s.z);
    }
}
