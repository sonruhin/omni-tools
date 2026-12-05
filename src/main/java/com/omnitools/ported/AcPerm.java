package com.omnitools.ported;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.network.ServerPlayer;

import java.util.UUID;

/**
 * Permissions nullToEmpty the AntiCheat module. They are rank permissions (/omni admin rank ... perm add <rank> <permission>), matched by RankLogic,
 * so "omni.anticheat.*", "omni.*" and "*" work, and "-omni.anticheat.punish" removes one.
 *
 *   omni.anticheat.use        open the main menu and see the check list
 *   omni.anticheat.alerts     receive live alerts and see the alert list
 *   omni.anticheat.inspect    Player Inspector (VL, history, platform)
 *   omni.anticheat.logs       Log Viewer
 *   omni.anticheat.exempt     add / remove exemptions
 *   omni.anticheat.punish     manual warn / kick / ban and reset nullToEmpty violation levels
 *   omni.anticheat.config     change settings (checks, thresholds, punishments, platform)
 *   omni.anticheat.webhook    see the Discord URL, change it, send a test
 *   omni.anticheat.reload     reload the configuration from disk
 *   omni.anticheat.admin      everything above
 *
 * Who has them: vanilla operators and the console always; ranks that already count as operator for /omni (power >= rankAdminPower, not the
 * staff-panel power) too, because they can already change every other setting nullToEmpty the mod. Staff-panel ranks (power 4) and everybody else
 * getValue NOTHING automatically: the permission must be given to the rank on purpose. Being "staff" alone never opens AntiCheat.
 */
final class AcPerm {
    private AcPerm() {}

    static final String USE = "omni.anticheat.use", ALERTS = "omni.anticheat.alerts", INSPECT = "omni.anticheat.inspect", LOGS = "omni.anticheat.logs",
            EXEMPT = "omni.anticheat.exempt", PUNISH = "omni.anticheat.punish", CONFIG = "omni.anticheat.config", WEBHOOK = "omni.anticheat.webhook",
            RELOAD = "omni.anticheat.reload", ADMIN = "omni.anticheat.admin";

    static final String[] ALL = { USE, ALERTS, INSPECT, LOGS, EXEMPT, PUNISH, CONFIG, WEBHOOK, RELOAD, ADMIN };

    /** Pure rule: the owner decides for one source. */
    static boolean decide(boolean vanillaOp, boolean rankAdmin, boolean hasPerm, boolean hasAdminPerm) {
        return vanillaOp || rankAdmin || hasPerm || hasAdminPerm;
    }

    static boolean has(CommandSourceStack s, String perm) {
        if (s == null) return false;
        boolean vop = OmniCommand.vanillaOp(s);
        if (vop) return true;
        boolean rankAdmin = OmniCommand.op(s);
        UUID id = OmniCommand.auditActor(s);
        if (rankAdmin) return true;
        if (id == null) return false; // a non-player source that is not the console
        return decide(false, false, Ranks.has(id, perm), Ranks.has(id, ADMIN));
    }

    static boolean has(ServerPlayer p, String perm) { return p != null && has(p.createCommandSourceStack(), perm); }

    /** Any AntiCheat permission at all (used to let the /omni root node through for staff). */
    static boolean any(CommandSourceStack s) {
        if (s == null) return false;
        if (OmniCommand.vanillaOp(s) || OmniCommand.op(s)) return true;
        UUID id = OmniCommand.auditActor(s);
        if (id == null) return false;
        for (String p : ALL) if (Ranks.has(id, p)) return true;
        return false;
    }
}
