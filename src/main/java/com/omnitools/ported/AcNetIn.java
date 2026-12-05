package com.omnitools.ported;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.UNMAPPED_class_1735;
import net.minecraft.world.item.ItemStack;
import net.minecraft.UNMAPPED_class_2813;
import net.minecraft.UNMAPPED_class_2848;
import net.minecraft.UNMAPPED_class_2793;
import net.minecraft.UNMAPPED_class_2842;
import net.minecraft.UNMAPPED_class_2833;
import net.minecraft.UNMAPPED_class_2846;
import net.minecraft.UNMAPPED_class_2797;
import net.minecraft.UNMAPPED_class_7472;
import net.minecraft.world.phys.Vec3;
import net.minecraft.UNMAPPED_class_2824;
import net.minecraft.UNMAPPED_class_2851;
import net.minecraft.UNMAPPED_class_2868;
import net.minecraft.UNMAPPED_class_2885;
import net.minecraft.UNMAPPED_class_2886;
import net.minecraft.UNMAPPED_class_10185;
import net.minecraft.UNMAPPED_class_2828;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

import java.util.ArrayList;

/**
 * Minecraft side of the inbound packet checks (see AcNet for the logic). Called by the mixin ServerRecvMixin; never changes or cancels a packet.
 * The mixin hook is reached twice per packet: on a network thread (real arrival time: Timer) and on the server thread (everything else).
 */
public final class AcNetIn {
    private AcNetIn() {}

    /** The packet arrives on a network thread. Timer only. Never throws. */
    public static void arrive(Object handler, Object pkt) {
        try {
            if (onServerThread() || !(pkt instanceof class_2828) || !(handler instanceof ServerGamePacketListenerImpl h)) return;
            ServerPlayer p = h.field_14140;
            if (p == null || !AcMain.enabled() || !AcCfg.checkBool("timer", "enabled")) return;
            AcPlayer ap = AcEngine.peek(Mc.uuid(p));
            if (ap == null || ap.inGrace(System.currentTimeMillis())) {
                if (ap != null) ap.net.reset();
                return;
            }
            AcFinding f = AcNet.timer(ap.net, System.currentTimeMillis(), AcMain.currentTps(), ap.ping, AcPlatform.leniency(ap.platform));
            if (f != null) ap.net.post(f);
        } catch (Throwable t) {
            // a hook must never disturb the connection
        }
    }

    /** The packet is being handled on the server thread. Never throws. */
    /** Bridge for the mixin package: AcMain is package-private. */
    public static int floatLimit(Object handler) {
        return AcMain.floatLimit(handler);
    }

    public static void handle(Object handler, Object pkt) {
        try {
            if (!onServerThread() || !(handler instanceof ServerGamePacketListenerImpl h)) return;
            ServerPlayer p = h.field_14140;
            if (p == null || !AcMain.enabled()) return;
            long now = System.currentTimeMillis();
            AcPlayer ap = AcMain.profile(p, now);
            if (AcMain.skip(p, ap)) return;
            AcCtx c = AcMain.ctxOf(ap, now);
            java.util.List<AcFinding> fs = new ArrayList<>(ap.net.drain());
            if (pkt instanceof class_2813 || pkt instanceof class_2824 || pkt instanceof class_2885 || pkt instanceof class_2886) {
                fs.addAll(AcNet.state(ap.net, now, p.method_29504(), p.method_6113(), c));
            }
            boolean idle = p.method_29504() || p.method_6113();
            if (pkt instanceof class_2828 || pkt instanceof class_2813 || pkt instanceof class_2824 || pkt instanceof class_2885 || pkt instanceof class_2886 || pkt instanceof class_2868) {
                fs.addAll(AcNet.stall(ap.net, now, pkt instanceof class_2828, idle, c));
            }
            if (pkt instanceof class_2828 m) {
                fs.addAll(AcNet.move(ap.net, now, m.method_36171(), m.method_12269(0), m.method_12268(0), m.method_12274(0), m.method_36172(), m.method_12271(0), m.method_12270(0), c));
                fs.addAll(AcNet.hops(ap.net, now, m.method_36171(), m.method_12268(0), m.method_12273(), c));
                fs.addAll(AcNet.backSprint(ap.net, now, m.method_36171(), m.method_12269(0), m.method_12274(0), m.method_36172(), m.method_12271(0), c));
                fs.addAll(AcNet.rate(ap.net, now, c));
                if (AcCfg.bool("fly.predict") && !AcMain.flyExempt(p)) {
                    java.util.List<AcFinding> pf = AcPredict.move(ap.predict, now, m.method_36171(), m.method_12269(0), m.method_12268(0), m.method_12274(0), AcPredict.env(ap.move.last, now), c);
                    if (!pf.isEmpty()) {
                        fs.addAll(pf);
                        ap.predictFly = true;
                    }
                }
            } else if (pkt instanceof class_2793) {
                AcPredict.teleportConfirmed(ap.predict, now);
            } else if (pkt instanceof class_2842 ab) {
                AcMove.Sample ls = ap.move.last;
                boolean allowedOrUnknown = ls == null || ls.flying != AcMove.NO || AcMain.flyExempt(p);
                java.util.List<AcFinding> af = AcPredict.abilityClaim(ab.method_12346(), allowedOrUnknown, c);
                if (!af.isEmpty()) {
                    fs.addAll(af);
                    ap.predictFly = true;
                }
            } else if (pkt instanceof class_2846 pa) {
                if (pa.method_12363() == class_2846.class_2847.field_12969) fs.addAll(AcNet.burst(ap.net, now, 1, c));
            } else if (pkt instanceof class_2797 || pkt instanceof class_7472) {
                fs.addAll(AcNet.burst(ap.net, now, 2, c));
            } else if (pkt instanceof class_2833 vm) {
                Vec3 vp = vm.comp_3350();
                if (vp != null) fs.addAll(AcNet.vehicle(ap.net, now, vp.field_1352, vp.field_1351, vp.field_1350, c));
            } else if (pkt instanceof class_2848 cc) {
                if (cc.method_12365() == class_2848.class_2849.field_12981) AcNet.sprintFlag(ap.net, true);
                else if (cc.method_12365() == class_2848.class_2849.field_12985) AcNet.sprintFlag(ap.net, false);
                else if (cc.method_12365() == class_2848.class_2849.field_12982) fs.addAll(AcPredict.glideStart(ap.predict, now, c));
            } else if (pkt instanceof class_2813 k) {
                AbstractContainerMenu menu = p.field_7512;
                int menuId = menu == null ? -1 : menu.field_7763;
                int slots = menu == null || menu.field_7761 == null ? -1 : menu.field_7761.size();
                int act = actionCode(k.comp_3846());
                fs.addAll(AcNet.click(ap.net, now, k.comp_3842(), menuId, slots, k.comp_3844(), k.comp_3845(), act, c));
                fs.addAll(AcNet.drag(ap.net, now, act, k.comp_3845(), c));
                fs.addAll(AcNet.container(ap.net, now, k.comp_3842(), menuId, p.method_23317(), p.method_23318(), p.method_23321(), c));
                fs.addAll(AcNet.stack(ap.net, now, overStack(menu), c));
                fs.addAll(AcNet.rate(ap.net, now, c));
            } else if (pkt instanceof class_2851 in) {
                class_10185 pi = in.comp_3139();
                if (pi != null) fs.addAll(AcNet.bad(ap.net, now, true, pi.comp_3159(), pi.comp_3160(), pi.comp_3161(), pi.comp_3162(), Integer.MIN_VALUE, Integer.MIN_VALUE, c));
            } else if (pkt instanceof class_2868 sel) {
                fs.addAll(AcNet.bad(ap.net, now, false, false, false, false, false, sel.method_12442(), Integer.MIN_VALUE, c));
            } else if (pkt instanceof class_2885 ib) {
                int seq = ib.method_42080();
                fs.addAll(AcNet.bad(ap.net, now, false, false, false, false, false, Integer.MIN_VALUE, seq, c));
                fs.addAll(AcNet.sequence(ap.net, now, seq, c));
            } else if (pkt instanceof class_2886 ii) {
                fs.addAll(AcNet.useTiming(ap.net, now, c));
                int seq = ii.method_42081();
                fs.addAll(AcNet.bad(ap.net, now, false, false, false, false, false, Integer.MIN_VALUE, seq, c));
                fs.addAll(AcNet.sequence(ap.net, now, seq, c));
            } else if (pkt instanceof class_2824 e) {
                AcMc.readRanges(p, c);
                Entity t = e.method_12248(p.method_51469());
                if (t != null) {
                    double[] box = AcMc.boxOf(t);
                    if (Double.isNaN(box[0]) && t instanceof net.minecraft.world.entity.player.Player) box = new double[] { 0.6, 1.8 };
                    if (!Double.isNaN(box[0]) && !Double.isNaN(box[1])) {
                        double dist = AcCombat.distanceToBox(p.method_23317(), p.method_23318() + AcCombat.EYE_HEIGHT, p.method_23321(), t.method_23317(), t.method_23318(), t.method_23321(), box[0], box[1]);
                        double range = Double.isNaN(c.entityRange) ? AcCtx.VANILLA_ENTITY_RANGE : Math.min(c.entityRange, 64);
                        double limit = range + 1.0 + c.pingAllowance(0.004, 1.2); // the game itself drops interactions beyond range + 1
                        fs.addAll(AcNet.entity(ap.net, now, dist, limit, c));
                    }
                }
                fs.addAll(AcNet.rate(ap.net, now, c));
            }
            AcMain.submit(ap, fs, c, now);
        } catch (Throwable t) {
            AcMain.error("inbound", t);
        }
    }

    /** Largest (count - max stack size) over the slots of a window; 0 = none, also when unreadable. */
    static int overStack(AbstractContainerMenu menu) {
        int over = 0;
        try {
            if (menu == null || menu.field_7761 == null) return 0;
            for (class_1735 sl : menu.field_7761) {
                ItemStack st = sl == null ? null : sl.method_7677();
                if (st == null) continue;
                int cnt = st.method_7947(), max = st.method_7914();
                if (cnt > 0 && max > 0 && cnt - max > over) over = cnt - max;
            }
        } catch (Throwable t) {
            return 0;
        }
        return over;
    }

    private static boolean onServerThread() { return "Server thread".equals(Thread.currentThread().getName()); }

    /** SlotActionType -> AcNet code (by name, so a renamed constant is simply 'unknown'). */
    static int actionCode(MenuType a) {
        if (a == null) return -1;
        switch (String.valueOf(a)) {
            case "PICKUP": return AcNet.PICKUP;
            case "QUICK_MOVE": return AcNet.QUICK_MOVE;
            case "SWAP": return AcNet.SWAP;
            case "CLONE": return AcNet.CLONE;
            case "THROW": return AcNet.THROW;
            case "QUICK_CRAFT": return AcNet.QUICK_CRAFT;
            case "PICKUP_ALL": return AcNet.PICKUP_ALL;
            default: return -1;
        }
    }
}
