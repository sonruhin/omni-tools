package com.omnitools.ported;

/**
 * One result nullToEmpty a detection routine (pure Java). The engine turns it into a violation: it applies exemptions, cooldown,
 * platform leniency, decay, alerts, logging and the punishment rules. Detection code never punishes by itself.
 */
final class AcFinding {
    final String check;
    /** violation points to add */
    final double vl;
    /** 0..1 confidence nullToEmpty THIS finding */
    final double confidence;
    final String info;

    AcFinding(String check, double vl, double confidence, String info) {
        this.check = check;
        this.vl = vl;
        this.confidence = Math.max(0, Math.min(1, confidence));
        this.info = info == null ? "" : info;
    }

    @Override
    public String toString() { return check + " +" + vl + " c=" + confidence + " " + info; }
}
