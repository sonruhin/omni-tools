package com.example.omni_tools;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Session 8: setting levels (AcPreset) and per-check punishment rules. Pure logic; proves the decisions, not the game behaviour. */
public final class AcTests12 {
    static int pass, fail;
    static final List<String> FAILED = new ArrayList<>();

    static void check(String name, boolean ok) {
        if (ok) pass++;
        else { fail++; FAILED.add(name); }
        System.out.println((ok ? "PASS  " : "FAIL  ") + name);
    }

    static void levels() {
        AcCfg.resetAll();
        double reach = AcCfg.dbl("tune.reach.max"), cps = AcCfg.dbl("tune.autoclicker.maxCps");
        check("preset: medium = the built-in defaults", AcCfg.dbl("tune.reach.max") == 3.4 && AcCfg.integer("punish.kickVl") == 40 && AcCfg.dbl("punish.minConfidence") == 0.75);
        check("preset: set level", AcCfg.set(AcPreset.KEY, "heavy") == null && AcCfg.str(AcPreset.KEY).equals("heavy"));
        check("preset: heavy tightens a limit", AcCfg.dbl("tune.autoclicker.maxCps") < cps);
        check("preset: heavy tightens the ladder", AcCfg.integer("punish.kickVl") < 40 && AcCfg.dbl("punish.minConfidence") < 0.75 && AcCfg.integer("punish.minDetections") < 5);
        check("preset: heavy lowers the per-check threshold", AcCfg.checkDbl("fly", "threshold") < AcCheck.get("fly").threshold);
        check("preset: values stay inside the allowed range", AcCfg.set(AcPreset.KEY, "super_heavy") == null && AcCfg.dbl("tune.reach.max") >= 3.0 && AcCfg.checkDbl("fly", "threshold") >= 1);
        check("preset: super heavy is stricter than heavy", AcCfg.integer("punish.kickVl") <= 28 && AcCfg.integer("punish.tempbanMinutes") == 720);
        AcCfg.set(AcPreset.KEY, "very_light");
        check("preset: very light loosens", AcCfg.dbl("tune.autoclicker.maxCps") > cps && AcCfg.integer("punish.kickVl") > 40 && AcCfg.dbl("punish.minConfidence") > 0.75);
        check("preset: monotone ladder at every level", ladderOrdered());
        // switches are never moved
        boolean untouched = true;
        for (String lv : AcPreset.LEVELS) {
            AcCfg.set(AcPreset.KEY, lv);
            untouched &= AcCfg.bool("general.monitorOnly") && !AcCfg.bool("punish.auto") && !AcCfg.bool("punish.permban") && !AcCfg.bool("punish.freeze") && AcCfg.bool("general.enabled");
        }
        check("preset: no level touches monitor-only / auto-punish / permban / freeze", untouched);
        // manual wins
        AcCfg.set(AcPreset.KEY, "heavy");
        check("preset: manual value is stored", AcCfg.set("tune.autoclicker.maxCps", "40") == null && AcCfg.dbl("tune.autoclicker.maxCps") == 40.0);
        AcCfg.set(AcPreset.KEY, "light");
        check("preset: manual value survives a level change", AcCfg.dbl("tune.autoclicker.maxCps") == 40.0);
        check("preset: other keys follow the new level", AcCfg.dbl("tune.reach.max") > reach);
        AcCfg.reset("tune.autoclicker.maxCps");
        check("preset: reset returns to the level's value", AcCfg.dbl("tune.autoclicker.maxCps") > cps && AcCfg.dbl("tune.autoclicker.maxCps") < 40.0);
        // a manual value equal to the built-in default under a stricter level is kept
        AcCfg.set(AcPreset.KEY, "heavy");
        AcCfg.set("tune.reach.max", "3.6");
        AcCfg.set(AcPreset.KEY, "light");
        check("preset: a manual value equal to the default is kept", AcCfg.dbl("tune.reach.max") == 3.6 && AcCfg.changedKeys().contains("tune.reach.max"));
        // saving a displayed (level) value does not pin it
        AcCfg.resetAll();
        AcCfg.set(AcPreset.KEY, "heavy");
        String shown = AcCfg.raw("punish.kickVl");
        AcCfg.set("punish.kickVl", shown);
        check("preset: saving the level's own value does not pin it", !AcCfg.changedKeys().contains("punish.kickVl"));
        check("preset: bad level refused", AcCfg.set(AcPreset.KEY, "insane") != null);
        AcCfg.resetAll();
        check("preset: reset all returns to medium", AcCfg.str(AcPreset.KEY).equals("medium") && AcCfg.integer("punish.kickVl") == 40);
    }

    static boolean ladderOrdered() {
        for (String lv : AcPreset.LEVELS) {
            AcCfg.set(AcPreset.KEY, lv);
            if (!(AcCfg.integer("punish.warnVl") <= AcCfg.integer("punish.kickVl") && AcCfg.integer("punish.kickVl") <= AcCfg.integer("punish.tempbanVl"))) return false;
        }
        return true;
    }

    static void rules() {
        AcCfg.resetAll();
        AcCheck fly = AcCheck.get("fly");
        AcPlayer p = new AcPlayer(UUID.randomUUID(), "Tester");
        check("rules: global ladder (warn 20, kick 40, tempban 80)", AcPunish.ladder(p, fly, 25) == AcPunish.Action.WARN && AcPunish.ladder(p, fly, 45) == AcPunish.Action.KICK && AcPunish.ladder(p, fly, 90) == AcPunish.Action.TEMPBAN);
        AcCfg.set("check.fly.kickvl", "10");
        check("rules: own kick step", AcPunish.ladder(p, fly, 12) == AcPunish.Action.KICK && AcPunish.ladder(p, AcCheck.get("speed"), 12) == AcPunish.Action.NONE);
        AcCfg.set("check.fly.maxaction", "warn");
        check("rules: strongest action caps the ladder", AcPunish.ladder(p, fly, 500) == AcPunish.Action.WARN);
        AcCfg.set("check.fly.maxaction", "none");
        check("rules: none = never automatic", AcPunish.ladder(p, fly, 500) == AcPunish.Action.NONE);
        AcCfg.set("check.fly.maxaction", "kick");
        check("rules: kick cap stops a ban step", AcPunish.ladder(p, fly, 500) == AcPunish.Action.KICK);
        AcCfg.set("check.fly.maxaction", "permban");
        AcCfg.set("check.fly.permbanvl", "150");
        check("rules: permban by VL step", AcPunish.ladder(p, fly, 160) == AcPunish.Action.PERMBAN && AcPunish.ladder(p, fly, 100) == AcPunish.Action.TEMPBAN);
        AcCfg.set("check.fly.maxaction", "freeze");
        check("rules: freeze cap without punish.freeze falls back to a warning", AcPunish.ladder(p, fly, 500) == AcPunish.Action.WARN);
        AcCfg.set("punish.freeze", "true");
        check("rules: freeze cap with punish.freeze", AcPunish.ladder(p, fly, 500) == AcPunish.Action.FREEZE);
        check("rules: ban minutes default and own", AcPunish.tempMinutes(fly) == 60 && AcCfg.set("check.fly.tempmin", "15") == null && AcPunish.tempMinutes(fly) == 15);
        check("rules: bad action refused", AcCfg.set("check.fly.maxaction", "explode") != null);
        // decide still honours monitor-only and the permban switch
        AcCfg.resetAll();
        AcCfg.set("check.fly.permbanvl", "100");
        AcCfg.set("general.monitorOnly", "false");
        AcCfg.set("punish.auto", "true");
        AcCfg.set("check.fly.monitor", "false");
        p.platform = AcPlayer.Platform.JAVA;
        AcPunish.Decision d = AcPunish.decide(p, fly, 120, 0.9, 5, System.currentTimeMillis());
        check("rules: permban step is still blocked by punish.permban", d.monitorOnly && d.action == AcPunish.Action.PERMBAN && d.reason.contains("permanent"));
        AcCfg.resetAll();
    }

    public static void main(String[] a) {
        levels();
        rules();
        System.out.println("\nRESULT: " + pass + " passed, " + fail + " failed");
        if (fail > 0) {
            System.out.println("FAILED: " + FAILED);
            System.exit(1);
        }
    }
}
