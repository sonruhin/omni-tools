package com.omnitools.ported;

import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.network.protocol.Packet;
import net.minecraft.UNMAPPED_class_2649;
import net.minecraft.UNMAPPED_class_2653;
import net.minecraft.UNMAPPED_class_9834;
import net.minecraft.UNMAPPED_class_9835;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.UNMAPPED_class_3225;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.UnaryOperator;

/**
 * Called by the packet mixin (mixin.ServerSendMixin) for EVERY packet the server sends to a player.
 * For the item packets of a screen (one slot / the whole container / the cursor item / one slot of the player inventory) it swaps in a copy
 * that has the price lines in its lore.
 * The real items on the server are never touched: only the item inside the outgoing packet is a decorated copy.
 *
 * Nothing changes (the original packet goes out) when:
 *  - the feature is off (price.enabled / price.slotLore),
 *  - the player has the OmniTools client mod (the client draws the price lines itself),
 *  - the player is in creative mode (the client may send a lore item back to the server there),
 *  - the player is in a minigame session or a duel,
 *  - the packet belongs to another container than the one the player has open,
 *  - the open menu is a menu of this mod that has no PriceTag.Menu (all its slots are buttons). Menus with PriceTag.Menu (Ender Chest,
 *    shop screens) get price lines on the slots that hold real items (realSlot),
 *  - anything goes wrong (the error is logged once).
 * This class is public because the mixin class lives in another package. Mixin classes themselves are never referenced from the mod code.
 */
public final class SlotPrice {
    /** the packet we produced last on this thread: send(packet) calls send(packet, listener), the second pass must not decorate again */
    private static final ThreadLocal<Object> LAST = new ThreadLocal<>();
    private static boolean warned;

    private SlotPrice() {}

    public static Packet<?> filter(Object handler, Packet<?> pkt) {
        Object rewritten = PktText.filter(handler, pkt); // tab list names and per-viewer text (see PktText)
        if (rewritten != pkt) return (Packet<?>) rewritten;
        boolean slotPkt = pkt instanceof class_2653;
        boolean contentPkt = pkt instanceof class_2649;
        boolean cursorPkt = pkt instanceof class_9834;   // set cursor item (record: contents)
        boolean invPkt = pkt instanceof class_9835;      // set player inventory slot (record: slot, contents)
        if (!slotPkt && !contentPkt && !cursorPkt && !invPkt) return pkt; // fast exit for all the other packets
        if (!PriceTag.enabled || !PriceTag.slotLore) return pkt;
        if (pkt == LAST.get()) return pkt;
        try {
            if (!(handler instanceof ServerGamePacketListenerImpl h)) return pkt;
            ServerPlayer p = h.field_14140;
            if (p == null || !"Server thread".equals(Thread.currentThread().getName())) return pkt; // the price code is for the server thread only
            MinecraftServer sv = Ticker.server();
            if (sv == null) return pkt;
            class_3225 gm = p.field_13974;
            if (gm == null || gm.method_14257() == GameRules.field_9220) return pkt; // field_9220 = CREATIVE
            AbstractContainerMenu menu = p.field_7512;
            if (menu == null) return pkt;
            if (menu.getClass().getName().startsWith("com.omnitools.ported.") && !(menu instanceof PriceTag.Menu)) return pkt; // buttons only
            final UUID id = Mc.uuid(p);
            if (Session.of(id) != null || DuelCmd.inDuel(id) || Net.hasClient(p)) return pkt;

            Packet<?> out = pkt;
            if (pkt instanceof class_2653 s) {
                if (s.method_11452() != menu.field_7763) return pkt; // method_11452 = container id
                if (!PriceTag.realSlot(menu, s.method_11450())) return pkt; // method_11450 = slot
                ItemStack st = s.method_11449();
                ItemStack dec = PriceTag.decorateSlot(sv, st, id);
                if (dec != st) out = new class_2653(s.method_11452(), s.method_37439(), s.method_11450(), dec); // (container id, state id, slot, stack)
            } else if (pkt instanceof class_2649 c) {
                if (c.comp_3837() != menu.field_7763) return pkt; // comp_3837 = container id
                boolean changed = false;
                List<ItemStack> items = new ArrayList<>(c.comp_3839().size());
                int slot = 0;
                for (ItemStack st : c.comp_3839()) {
                    ItemStack dec = PriceTag.realSlot(menu, slot) ? PriceTag.decorateSlot(sv, st, id) : st;
                    if (dec != st) changed = true;
                    items.add(dec);
                    slot++;
                }
                ItemStack carried = c.comp_3840();
                ItemStack carriedDec = PriceTag.decorateSlot(sv, carried, id);
                if (carriedDec != carried) changed = true;
                if (changed) out = new class_2649(c.comp_3837(), c.comp_3838(), items, carriedDec); // (container id, state id, items, cursor item)
            } else {
                // the cursor item and a slot of the player inventory: records whose accessor names are not needed (found by type)
                Object rebuilt = mapStacks(pkt, st -> PriceTag.decorateSlot(sv, st, id));
                if (rebuilt != pkt) out = (Packet<?>) rebuilt;
            }
            if (out != pkt) LAST.set(out);
            return out;
        } catch (Throwable t) {
            if (!warned) {
                warned = true;
                Mc.LOG.warn("[OmniTools] slot price lines are skipped, the packet filter failed: {}", t.toString());
            }
            return pkt;
        }
    }

    /**
     * Rebuilds a record packet with every ItemStack component replaced by f(stack). Components are found by type, so no accessor name is needed.
     * Returns the same object when nothing changed.
     */
    private static Object mapStacks(Object rec, UnaryOperator<ItemStack> f) throws ReflectiveOperationException {
        Class<?> c = rec.getClass();
        java.lang.reflect.RecordComponent[] rc = c.getRecordComponents();
        if (rc == null || rc.length == 0) return rec;
        Object[] vals = new Object[rc.length];
        Class<?>[] types = new Class<?>[rc.length];
        boolean changed = false;
        for (int i = 0; i < rc.length; i++) {
            types[i] = rc[i].getType();
            java.lang.reflect.Method m = rc[i].getAccessor();
            m.setAccessible(true);
            Object v = m.invoke(rec);
            if (v instanceof ItemStack st) {
                ItemStack n = f.apply(st);
                if (n != st) {
                    changed = true;
                    v = n;
                }
            }
            vals[i] = v;
        }
        if (!changed) return rec;
        java.lang.reflect.Constructor<?> k = c.getDeclaredConstructor(types);
        k.setAccessible(true);
        return k.newInstance(vals);
    }
}
