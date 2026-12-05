package com.omnitools.ported;

/**
 * Setting levels (presets): very light, light, medium (= the built-in defaults), heavy, super heavy. PURE logic.
 * A level does NOT write any value. AcCfg asks derive() for the fallback nullToEmpty a key that has no manual value, so:
 *  - every value the staff changed by hand always wins and survives a level change;
 *  - resetting a key returns it to the level's value, resetting everything returns to "medium".
 * Which keys a level moves: all tune.* limits and check.*.threshold (bigger = more lenient), the punishment ladder (VL steps, minimum confidence,
 * minimum detections, escalation, ban length) and the alert confidence floor. It NEVER changes switches: general.*, punish.auto, punish.permban,
 * punish.freeze, monitor flags, platform and webhook settings stay as they are, so a level can never switch automatic punishment on.
 */
final class AcPreset {
    private AcPreset() {}

    static final String KEY = "preset.level";
    static final String[] LEVELS = { "very_light", "light", "medium", "heavy", "super_heavy" };
    /** limit multiplier per level: above 1 = more lenient */
    private static final double[] MULT = { 1.5, 1.25, 1.0, 0.85, 0.7 };
    private static final double[] MIN_CONF = { 0.90, 0.82, 0.75, 0.65, 0.55 };
    private static final int[] MIN_DET = { 8, 6, 5, 4, 3 };
    private static final int[] ESCALATE = { 5, 4, 3, 2, 1 };
    private static final int[] BAN_MIN = { 15, 30, 60, 180, 720 };
    private static final double[] ALERT_CONF = { 0.30, 0.15, 0.0, 0.0, 0.0 };

    static int index(String level) {
        for (int i = 0; i < LEVELS.length; i++) if (LEVELS[i].equals(level)) return i;
        return -1;
    }

    /** True when some level can move this key (used so a manual value equal to the default is still kept). */
    static boolean governs(AcCfg.Def d) {
        String k = d.key;
        if (k.startsWith("tune.") && (d.type == AcCfg.Type.INT || d.type == AcCfg.Type.DOUBLE)) return true;
        if (k.startsWith("check.") && k.endsWith(".threshold")) return true;
        switch (k) {
            case "punish.warnVl": case "punish.kickVl": case "punish.tempbanVl": case "punish.minConfidence": case "punish.minDetections":
            case "punish.escalateRepeats": case "punish.tempbanMinutes": case "alert.minConfidence":
                return true;
            default:
                return false;
        }
    }

    /** The level's value for this key, or null when the level leaves it at the default (medium, unknown level, ungoverned key). */
    static String derive(String level, AcCfg.Def d) {
        int i = index(level);
        if (i < 0 || i == 2 || !governs(d)) return null;
        switch (d.key) {
            case "punish.minConfidence": return String.valueOf(MIN_CONF[i]);
            case "punish.minDetections": return String.valueOf(MIN_DET[i]);
            case "punish.escalateRepeats": return String.valueOf(ESCALATE[i]);
            case "punish.tempbanMinutes": return String.valueOf(BAN_MIN[i]);
            case "alert.minConfidence": return String.valueOf(ALERT_CONF[i]);
            default: return scale(d, MULT[i]);
        }
    }

    private static String scale(AcCfg.Def d, double m) {
        try {
            double v = Double.parseDouble(d.def) * m;
            v = Math.max(d.min, Math.min(d.max, v));
            if (d.type == AcCfg.Type.INT) return String.valueOf(Math.max((long) d.min, Math.min((long) d.max, Math.round(v))));
            return String.valueOf(Math.round(v * 100.0) / 100.0);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
