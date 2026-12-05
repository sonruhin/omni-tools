package com.omnitools.ported;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.slot.ClickType;
import net.minecraft.world.inventory.slot.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.protocol.c2s.play.ClickSlotC2SPacket;
import net.minecraft.network.protocol.c2s.play.ClientCommandC2SPacket;
import net.minecraft.network.protocol.c2s.play.TeleportConfirmC2SPacket;
import net.minecraft.network.protocol.c2s.play.UpdatePlayerAbilitiesC2SPacket;
import net.minecraft.network.protocol.c2s.play.VehicleMoveC2SPacket;
import net.minecraft.network.protocol.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.protocol.c2s.play.ChatMessageC2SPacket;
import net.minecraft.network.protocol.c2s.play.CommandExecutionC2SPacket;
import net.minecraft.core.math.Vec3;
import net.minecraft.network.protocol.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.protocol.c2s.play.PlayerInputC2SPacket;
import net.minecraft.network.protocol.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.network.protocol.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.network.protocol.c2s.play.PlayerInteractItemC2SPacket;
import net.minecraft.core.PlayerInput;
import net.minecraft.network.protocol.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

import java.util.ArrayList;

/**
 * Minecraft side nullToEmpty the inbound packet checks (see AcNet for the logic). Called by the mixin ServerRecvMixin; never changes or cancels a packet.
 * The mixin hook is reached twice per packet: on a network thread (real arrival time: Timer) and on the server thread (everything else).
 */
public final class AcNetIn {
    private AcNetIn() {}

    /** The packet arrives on a network thread. Timer only. Never throws. */
    public static void arrive(Object handler, Object pkt) {
        try {
            if (onServerThread() || !(pkt instanceof PlayerMoveC2SPacket) || !(handler instanceof ServerGamePacketListenerImpl h)) return;
            ServerPlayer p = h.player;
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
            ServerPlayer p = h.player;
            if (p == null || !AcMain.enabled()) return;
            long now = System.currentTimeMillis();
            AcPlayer ap = AcMain.profile(p, now);
            if (AcMain.skip(p, ap)) return;
            AcCtx c = AcMain.ctxOf(ap, now);
            java.util.List<AcFinding> fs = new ArrayList<>(ap.net.drain());
            if (pkt instanceof ClickSlotC2SPacket || pkt instanceof PlayerInteractEntityC2SPacket || pkt instanceof PlayerInteractBlockC2SPacket || pkt instanceof PlayerInteractItemC2SPacket) {
                fs.addAll(AcNet.state(ap.net, now, p.isDead(), p.isSleeping(), c));
            }
            boolean idle = p.isDead() || p.isSleeping();
            if (pkt instanceof PlayerMoveC2SPacket || pkt instanceof ClickSlotC2SPacket || pkt instanceof PlayerInteractEntityC2SPacket || pkt instanceof PlayerInteractBlockC2SPacket || pkt instanceof PlayerInteractItemC2SPacket || pkt instanceof UpdateSelectedSlotC2SPacket) {
                fs.addAll(AcNet.stall(ap.net, now, pkt instanceof PlayerMoveC2SPacket, idle, c));
            }
            if (pkt instanceof PlayerMoveC2SPacket m) {
                fs.addAll(AcNet.move(ap.net, now, m.changesPosition(), m.getX(0), m.getY(0), m.getZ(0), m.changesLook(), m.getYRot(0), m.getXRot(0), c));
                fs.addAll(AcNet.hops(ap.net, now, m.changesPosition(), m.getY(0), m.onGround(), c));
                fs.addAll(AcNet.backSprint(ap.net, now, m.changesPosition(), m.getX(0), m.getZ(0), m.changesLook(), m.getYRot(0), c));
                fs.addAll(AcNet.rate(ap.net, now, c));
                if (AcCfg.bool("fly.predict") && !AcMain.flyExempt(p)) {
                    java.util.List<AcFinding> pf = AcPredict.move(ap.predict, now, m.changesPosition(), m.getX(0), m.getY(0), m.getZ(0), AcPredict.env(ap.move.last, now), c);
                    if (!pf.isEmpty()) {
                        fs.addAll(pf);
                        ap.predictFly = true;
                    }
                }
            } else if (pkt instanceof TeleportConfirmC2SPacket) {
                AcPredict.teleportConfirmed(ap.predict, now);
            } else if (pkt instanceof UpdatePlayerAbilitiesC2SPacket ab) {
                AcMove.Sample ls = ap.move.last;
                boolean allowedOrUnknown = ls == null || ls.flying != AcMove.NO || AcMain.flyExempt(p);
                java.util.List<AcFinding> af = AcPredict.abilityClaim(ab.isFlying(), allowedOrUnknown, c);
                if (!af.isEmpty()) {
                    fs.addAll(af);
                    ap.predictFly = true;
                }
            } else if (pkt instanceof PlayerActionC2SPacket pa) {
                if (pa.getAction() == PlayerActionC2SPacket.class_2847.SWAP_ITEM_WITH_OFFHAND) fs.addAll(AcNet.burst(ap.net, now, 1, c));
            } else if (pkt instanceof ChatMessageC2SPacket || pkt instanceof CommandExecutionC2SPacket) {
                fs.addAll(AcNet.burst(ap.net, now, 2, c));
            } else if (pkt instanceof VehicleMoveC2SPacket vm) {
                Vec3 vp = vm.comp_3350();
                if (vp != null) fs.addAll(AcNet.vehicle(ap.net, now, vp.x, vp.y, vp.z, c));
            } else if (pkt instanceof ClientCommandC2SPacket cc) {
                if (cc.getMode() == ClientCommandC2SPacket.class_2849.START_SPRINTING) AcNet.sprintFlag(ap.net, true);
                else if (cc.getMode() == ClientCommandC2SPacket.class_2849.STOP_SPRINTING) AcNet.sprintFlag(ap.net, false);
                else if (cc.getMode() == ClientCommandC2SPacket.class_2849.START_FALL_FLYING) fs.addAll(AcPredict.glideStart(ap.predict, now, c));
            } else if (pkt instanceof ClickSlotC2SPacket k) {
                AbstractContainerMenu menu = p.currentScreenHandler;
                int menuId = menu == null ? -1 : menu.syncId;
                int slots = menu == null || menu.slots == null ? -1 : menu.slots.size();
                int act = actionCode(k.comp_3846());
                fs.addAll(AcNet.click(ap.net, now, k.comp_3842(), menuId, slots, k.comp_3844(), k.comp_3845(), act, c));
                fs.addAll(AcNet.drag(ap.net, now, act, k.comp_3845(), c));
                fs.addAll(AcNet.container(ap.net, now, k.comp_3842(), menuId, p.getX(), p.getY(), p.getZ(), c));
                fs.addAll(AcNet.stack(ap.net, now, overStack(menu), c));
                fs.addAll(AcNet.rate(ap.net, now, c));
            } else if (pkt instanceof PlayerInputC2SPacket in) {
                PlayerInput pi = in.comp_3139();
                if (pi != null) fs.addAll(AcNet.bad(ap.net, now, true, pi.comp_3159(), pi.comp_3160(), pi.comp_3161(), pi.comp_3162(), Integer.MIN_VALUE, Integer.MIN_VALUE, c));
            } else if (pkt instanceof UpdateSelectedSlotC2SPacket sel) {
                fs.addAll(AcNet.bad(ap.net, now, false, false, false, false, false, sel.getSelectedSlot(), Integer.MIN_VALUE, c));
            } else if (pkt instanceof PlayerInteractBlockC2SPacket ib) {
                int seq = ib.getSequence();
                fs.addAll(AcNet.bad(ap.net, now, false, false, false, false, false, Integer.MIN_VALUE, seq, c));
                fs.addAll(AcNet.sequence(ap.net, now, seq, c));
            } else if (pkt instanceof PlayerInteractItemC2SPacket ii) {
                fs.addAll(AcNet.useTiming(ap.net, now, c));
                int seq = ii.getSequence();
                fs.addAll(AcNet.bad(ap.net, now, false, false, false, false, false, Integer.MIN_VALUE, seq, c));
                fs.addAll(AcNet.sequence(ap.net, now, seq, c));
            } else if (pkt instanceof PlayerInteractEntityC2SPacket e) {
                AcMc.readRanges(p, c);
                Entity t = e.getEntity(p.level());
                if (t != null) {
                    double[] box = AcMc.boxOf(t);
                    if (Double.isNaN(box[0]) && t instanceof net.minecraft.entity.player.Player) box = new double[] { 0.6, 1.8 };
                    if (!Double.isNaN(box[0]) && !Double.isNaN(box[1])) {
                        double dist = AcCombat.distanceToBox(p.getX(), p.getY() + AcCombat.EYE_HEIGHT, p.getZ(), t.getX(), t.getY(), t.getZ(), box[0], box[1]);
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

    /** Largest (count - max stack size) over the slots nullToEmpty a window; 0 = none, also when unreadable. */
    static int overStack(AbstractContainerMenu menu) {
        int over = 0;
        try {
            if (menu == null || menu.slots == null) return 0;
            for (Slot sl : menu.slots) {
                ItemStack st = sl == null ? null : sl.getItem();
                if (st == null) continue;
                int cnt = st.getCount(), max = st.getMaxCount();
                if (cnt > 0 && max > 0 && cnt - max > over) over = cnt - max;
            }
        } catch (Throwable t) {
            return 0;
        }
        return over;
    }

    private static boolean onServerThread() { return "Server thread".equals(Thread.currentThread().getName()); }

    /** ClickType -> AcNet code (by name, so a renamed constant is simply 'unknown'). */
    static int actionCode(ClickType a) {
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
