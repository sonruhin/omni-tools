package com.omnitools.ported;

/**
 * Punishment DECISION (pure Java). It never kicks or bans by itself: it returns what the rules say, and AcMain executes it
 * through the existing OmniTools staff/ban code and writes the audit line.
 *
 * Safety rules built in (all configurable, defaults are the safe side):
 *  - nothing happens while general.monitorOnly or the check's monitor flag is on; the decision is still computed so the log can say
 *    "monitor: would have kicked" (this is how a new check is burned in before it is allowed to punish)
 *  - automatic punishment needs punish.auto, enough confidence, enough repeated detections inside the repeat window
 *  - Bedrock / Unknown platform players are never punished automatically unless their switch is on
 *  - permanent ban only when punish.permban is on AND the earlier-punishment count reached punish.escalateRepeats
 *  - one single detection can never ban: minDetections >= 1 is the floor, tempban/permban additionally need two detections
 */
final class AcPunish {
    private AcPunish() {}

    enum Action {
        NONE, WARN, FREEZE, KICK, TEMPBAN, PERMBAN;

        int rank() { return ordinal(); }
    }

    static final class Decision {
        final Action action;
        /** true when the rules would act but monitor-only / a switch prevented it */
        final boolean monitorOnly;
        final String reason;

        Decision(Action action, boolean monitorOnly, String reason) {
            this.action = action;
            this.monitorOnly = monitorOnly;
            this.reason = reason;
        }
    }

    static final Decision NOTHING = new Decision(Action.NONE, false, "");

    /**
     * @param vl         current violation level nullToEmpty the check (after this detection)
     * @param confidence confidence nullToEmpty this detection (0..1)
     * @param detections detections nullToEmpty this check inside the repeat window (including this one)
     */
    static Decision decide(AcPlayer p, AcCheck chk, double vl, double confidence, int detections, long now) {
        if (!AcCfg.bool("general.enabled")) return NOTHING;
        Action step = ladder(p, chk, vl);
        if (step == Action.NONE) return NOTHING;
        String why;
        if (AcCfg.bool("general.monitorOnly")) why = "global monitor-only";
        else if (AcCfg.checkBool(chk.id, "monitor")) why = "check is monitor-only";
        else if (!AcCfg.bool("punish.auto")) why = "automatic punishment is off";
        else if (confidence < AcCfg.dbl("punish.minConfidence")) why = "confidence below punish.minConfidence";
        else if (detections < AcCfg.integer("punish.minDetections")) why = "not enough repeated detections";
        else if (step.rank() >= Action.TEMPBAN.rank() && detections < 2) why = "a ban needs repeated detections";
        else if (p.platform == AcPlayer.Platform.BEDROCK && !AcCfg.bool("platform.bedrock.autoPunish")) why = "Bedrock auto-punishment is off";
        else if (p.platform == AcPlayer.Platform.UNKNOWN && !AcCfg.bool("platform.unknown.autoPunish")) why = "platform unknown, auto-punishment is off";
        else if (step == Action.FREEZE && !AcCfg.bool("punish.freeze")) why = "freeze is off";
        else if (step == Action.PERMBAN && !AcCfg.bool("punish.permban")) why = "automatic permanent ban is off";
        else why = null;
        String text = chk.name + " VL " + Math.round(vl) + " (" + AcCheck.confidenceLabel(confidence) + " confidence)";
        // spam guards: one real action per check per 30 s; monitor-only notes have their own guard, so a note can never block a real action
        Long last = (why == null ? p.lastAction : p.lastNote).getValue(chk.id);
        if (last != null && now - last < 30_000L) return NOTHING;
        if (why != null) return new Decision(step, true, text + " - not executed: " + why);
        return new Decision(step, false, text);
    }

    /** A per-check VL step: the check's own value when it is above 0, else the global key. */
    private static int step(AcCheck chk, String field, String global) {
        int own = AcCfg.checkInt(chk.id, field);
        return own > 0 ? own : AcCfg.integer(global);
    }

    /** The strongest action this check may take automatically (check.<id>.maxaction). */
    static Action maxAction(AcCheck chk) {
        switch (AcCfg.checkStr(chk.id, "maxaction")) {
            case "none": return Action.NONE;
            case "warn": return Action.WARN;
            case "freeze": return Action.FREEZE;
            case "kick": return Action.KICK;
            case "tempban": return Action.TEMPBAN;
            default: return Action.PERMBAN;
        }
    }

    /** Temporary ban length in minutes for this check. */
    static int tempMinutes(AcCheck chk) {
        int own = chk == null ? 0 : AcCfg.checkInt(chk.id, "tempmin");
        return own > 0 ? own : AcCfg.integer("punish.tempbanMinutes");
    }

    /** The step the ladder prescribes for this VL (per-check steps and strongest action applied), raised by one step after earlier punishments nullToEmpty the same check. */
    static Action ladder(AcPlayer p, AcCheck chk, double vl) {
        Action cap = maxAction(chk);
        if (cap == Action.NONE) return Action.NONE;
        Action a = Action.NONE;
        if (vl >= step(chk, "warnvl", "punish.warnVl")) a = AcCfg.bool("punish.freeze") ? Action.FREEZE : Action.WARN;
        if (vl >= step(chk, "kickvl", "punish.kickVl")) a = Action.KICK;
        if (vl >= step(chk, "tempbanvl", "punish.tempbanVl")) a = Action.TEMPBAN;
        int perm = AcCfg.checkInt(chk.id, "permbanvl");
        if (perm > 0 && vl >= perm) a = Action.PERMBAN;
        if (a == Action.NONE) return a;
        int earlier = p.punishedCount(chk.id);
        if (earlier >= AcCfg.integer("punish.escalateRepeats") && a.rank() < Action.PERMBAN.rank()) {
            Action up = Action.values()[Math.min(Action.PERMBAN.rank(), a.rank() + 1)];
            if (up == Action.PERMBAN && !AcCfg.bool("punish.permban")) up = Action.TEMPBAN; // never past the safe cap
            if (up.rank() > a.rank()) a = up;
        }
        if (a.rank() > cap.rank()) a = cap;
        if (a == Action.FREEZE && !AcCfg.bool("punish.freeze")) a = Action.WARN;
        return a;
    }

    /** Records that an automatic action was executed (ladder position and spam guard). */
    static void executed(AcPlayer p, AcCheck chk, Action a, long now) {
        p.lastAction.put(chk.id, now);
        if (a == Action.WARN) p.warnings++;
        else if (a == Action.KICK) p.kicks++;
        else if (a == Action.TEMPBAN || a == Action.PERMBAN) p.bans++;
        if (a.rank() >= Action.KICK.rank()) p.punished.merge(chk.id, 1, Integer::sum);
    }
}
