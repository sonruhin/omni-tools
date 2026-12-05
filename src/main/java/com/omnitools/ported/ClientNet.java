package com.omnitools.ported;

import net.minecraft.UNMAPPED_class_11909;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.UNMAPPED_class_1735;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.chat.Component;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.UNMAPPED_class_465;
import net.minecraft.UNMAPPED_class_476;
import net.minecraft.UNMAPPED_class_8710;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

/**
 * The client half of OmniTools (CLIENT ONLY, loaded by OmniToolsClient). Two things:
 *
 * 1. Price in the item tooltip. When the mouse is over an item in an open container screen (own inventory, chests, shulker boxes,
 *    the Ender Chest, the sell chest ...) the client asks the server "what is slot N worth?" and adds the answer to the tooltip:
 *    "Sells for ...", "Shop price ...", "Market from ...". The server looks at its own copy of the item and uses the real economy
 *    (sell profile, enchantment bonus, your sell multiplier, inflation, the shop and the market), so the numbers are the same
 *    ones you get when you sell. Answers are cached for 5 seconds.
 *
 * 2. Search box in the Ender Chest. The server tells the client when the menu it opened is the Ender Chest; the client then adds
 *    a text box to the title row of that screen. Enter sends the text to the server.
 *
 * Everything from the Fabric API is reached by reflection (same as the rest of the mod), minecraft classes are used directly.
 */
final class ClientNet {
    private ClientNet() {}

    // ---------- state ----------
    private record Marker(int syncId, boolean self, boolean readOnly, String ownerName) {}

    private static final class Entry {
        final long at;
        final List<String> lines;

        Entry(long at, List<String> lines) {
            this.at = at;
            this.lines = lines;
        }
    }

    private static volatile Marker marker;
    private static final Map<String, Entry> CACHE = new HashMap<>();
    private static final Map<String, Long> PENDING = new HashMap<>();
    private static long windowStart;
    private static int windowCount;

    private static SearchField field;
    private static Screen fieldScreen;

    private static Method addChild;
    private static Method sendM;
    private static Method canSendM;

    // ================= start =================
    static void init() {
        Net.register(); // the client must know the payload types too
        try {
            Class<?> api = Class.forName("net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking");
            Class<?> handler = Class.forName("net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking$PlayPayloadHandler");
            Method add = api.getMethod("registerGlobalReceiver", class_8710.class_9154.class, handler);
            add.invoke(null, Net.PriceReply.ID, receiver(handler, p -> onReply((Net.PriceReply) p)));
            add.invoke(null, Net.EChestOpen.ID, receiver(handler, p -> marker = new Marker(((Net.EChestOpen) p).syncId(), ((Net.EChestOpen) p).self(),
                    ((Net.EChestOpen) p).readOnly(), ((Net.EChestOpen) p).ownerName())));
        } catch (Throwable t) {
            Mc.LOG.warn("[OmniTools] client receivers could not be installed: {}", t.toString());
        }
        String tick = "net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents";
        Hooks.install("client-tick", tick, tick + "$EndTick", "END_CLIENT_TICK", "onEndTick", null, a -> {
            tick();
            return null;
        });
        String tip = "net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback";
        Hooks.install("client-tooltip", tip, tip, "EVENT", "getTooltip", null, a -> {
            tooltip((ItemStack) a[0], castLines(a[3]));
            return null;
        });
        String con = "net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents";
        Hooks.install("client-disconnect", con, con + "$Disconnect", "DISCONNECT", "onPlayDisconnect", null, a -> {
            marker = null;
            CACHE.clear();
            PENDING.clear();
            field = null;
            fieldScreen = null;
            return null;
        });
    }

    @SuppressWarnings("unchecked")
    private static List<Component> castLines(Object o) { return (List<Component>) o; }

    private interface PayloadCb { void on(Object payload); }

    /** A Fabric client payload handler (proxy). The payload is handled on the client thread. */
    private static Object receiver(Class<?> handler, PayloadCb cb) {
        InvocationHandler ih = (proxy, m, args) -> {
            if (m.getName().equals("receive") && args != null && args.length >= 1) {
                final Object payload = args[0];
                ((Executor) Minecraft.method_1551()).execute(() -> {
                    try {
                        cb.on(payload);
                    } catch (RuntimeException e) {
                        Mc.LOG.warn("[OmniTools] server message failed: {}", e.toString());
                    }
                });
                return null;
            }
            if (m.getName().equals("toString") && m.getParameterCount() == 0) return "OmniTools-client-receiver";
            if (m.getName().equals("hashCode") && m.getParameterCount() == 0) return System.identityHashCode(proxy);
            if (m.getName().equals("equals") && m.getParameterCount() == 1) return proxy == args[0];
            return null;
        };
        return Proxy.newProxyInstance(handler.getClassLoader(), new Class<?>[] { handler }, ih);
    }

    // ================= sending =================
    /** True if the server we play on has the OmniTools channels (a vanilla or a mod-less server: false, nothing is sent). */
    private static boolean serverHasMod() {
        try {
            if (canSendM == null) {
                canSendM = Class.forName("net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking")
                        .getMethod("canSend", class_8710.class_9154.class);
            }
            return (Boolean) canSendM.invoke(null, Net.PriceQuery.ID);
        } catch (Throwable t) {
            return false;
        }
    }

    private static void send(class_8710 payload) {
        try {
            if (sendM == null) {
                sendM = Class.forName("net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking").getMethod("send", class_8710.class);
            }
            sendM.invoke(null, payload);
        } catch (Throwable t) {
            Mc.LOG.warn("[OmniTools] could not send a message to the server: {}", t.toString());
        }
    }

    // ================= price tooltip =================
    private static Field focusedSlotField;

    private static class_1735 focusedSlot(class_465<?> screen) {
        try {
            if (focusedSlotField == null) {
                focusedSlotField = class_465.class.getDeclaredField("field_2787"); // focusedSlot
                focusedSlotField.setAccessible(true);
            }
            return (class_1735) focusedSlotField.get(screen);
        } catch (Throwable t) {
            return null;
        }
    }

    /** ItemTooltipCallback: runs every frame while an item tooltip is built. Adds the cached price lines, asks for them if needed. */
    private static void tooltip(ItemStack stack, List<Component> lines) {
        Screen scr = Minecraft.method_1551().field_1755;
        if (!(scr instanceof class_465<?> hs) || stack == null || stack.method_7960()) return;
        class_1735 slot = focusedSlot(hs);
        if (slot == null || slot.method_7677() != stack) return; // only the tooltip of the slot under the mouse
        AbstractContainerMenu h = hs.method_17577();
        int idx = h.field_7761.indexOf(slot);
        if (idx < 0) return;
        int hash = ItemStack.method_57355(stack);
        String key = h.field_7763 + ":" + idx + ":" + hash;
        long now = System.currentTimeMillis();
        Entry e = CACHE.get(key);
        if (e == null || now - e.at > 5000L) ask(h.field_7763, idx, hash, key, now);
        if (e != null) {
            for (String l : e.lines) lines.add(Component.method_43470(l));
        }
    }

    private static void ask(int syncId, int slot, int hash, String key, long now) {
        Long p = PENDING.get(key);
        if (p != null && now - p < 1500L) return;                 // the answer is on its way
        if (now - windowStart > 1000L) {
            windowStart = now;
            windowCount = 0;
        }
        if (windowCount >= 12) return;                            // at most 12 questions per second
        if (!serverHasMod()) return;
        windowCount++;
        PENDING.put(key, now);
        send(new Net.PriceQuery(syncId, slot, hash));
    }

    private static void onReply(Net.PriceReply r) {
        String key = r.syncId() + ":" + r.slot() + ":" + r.hash();
        PENDING.remove(key);
        if (CACHE.size() > 2000) CACHE.clear();
        CACHE.put(key, new Entry(System.currentTimeMillis(), new ArrayList<>(r.lines())));
    }

    // ================= ender chest search box =================
    private static void tick() {
        Minecraft mc = Minecraft.method_1551();
        Screen scr = mc.field_1755;
        Marker m = marker;
        if (!(scr instanceof class_476 gs)) {
            marker = null;
            field = null;
            fieldScreen = null;
            return;
        }
        if (m == null || gs.method_17577().field_7763 != m.syncId()) return;
        try {
            if (fieldScreen != gs || field == null) {
                Font font = mc.field_1772;
                field = new SearchField(font, 0, 0, 80, 12, ClientNet::submit);
                fieldScreen = gs;
                watchClicks(gs);
            }
            layout(mc, gs, m);
            if (!gs.method_25396().contains(field)) { // the screen was rebuilt (window resize): the box is added again
                if (addChild == null) {
                    addChild = Screen.class.getDeclaredMethod("method_37063", Button.class); // addDrawableChild
                    addChild.setAccessible(true);
                }
                addChild.invoke(gs, field);
            }
        } catch (Throwable t) {
            marker = null; // never retry every tick when something is wrong
            Mc.LOG.warn("[OmniTools] the Ender Chest search box could not be added: {}", t.toString());
        }
    }

    private static int intField(Field[] cache, int i, String name, Object o) throws Exception {
        if (cache[i] == null) {
            cache[i] = class_465.class.getDeclaredField(name);
            cache[i].setAccessible(true);
        }
        return cache[i].getInt(o);
    }

    private static final Field[] FIELDS = new Field[3];

    /** Right of the title, in the title row. A long title ("SomeLongName's Ender Chest") leaves too little room: the box goes above the window. */
    private static void layout(Minecraft mc, class_476 gs, Marker m) throws Exception {
        int gx = intField(FIELDS, 0, "field_2776", gs); // x of the window
        int gy = intField(FIELDS, 1, "field_2800", gs); // y of the window
        int gw = intField(FIELDS, 2, "field_2792", gs); // width of the window (176)
        int titleW = mc.field_1772.method_27525(gs.method_25440());
        int x = gx + 8 + titleW + 8;
        int w = gx + gw - 7 - x;
        int y = gy + 4;
        if (w < 56) {
            x = gx;
            w = gw;
            y = Math.max(2, gy - 15);
        }
        field.method_46421(x);
        field.method_46419(y);
        field.method_25358(w);
    }

    /** Enter in the box. */
    private static void submit(String text) {
        send(new Net.EChestSearch(text == null ? "" : text.trim()));
        if (field != null) {
            field.method_1852("");
            field.method_25365(false);
        }
        Screen s = fieldScreen;
        if (s != null) s.method_25395(null); // no element has the focus: the normal keys work again
    }

    /**
     * A click outside the box takes the focus away from it (the screen alone keeps the focus on the box, and then "e" would not
     * close the chest). Registered for the screen instance through the Fabric screen events; if that fails the box still works.
     */
    private static void watchClicks(Screen screen) {
        try {
            Method ev = Class.forName("net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents").getMethod("allowMouseClick", Screen.class);
            Object event = ev.invoke(null, screen);
            Class<?> cb = Class.forName("net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents$AllowMouseClick");
            InvocationHandler ih = (proxy, mm, args) -> {
                if (mm.getName().equals("allowMouseClick")) {
                    try {
                        SearchField f = field;
                        if (f != null && args != null && args.length >= 2 && args[1] instanceof class_11909 c) {
                            double mx = c.comp_4798(), my = c.comp_4799();
                            boolean inside = mx >= f.method_46426() && mx < f.method_46426() + f.method_25368()
                                    && my >= f.method_46427() && my < f.method_46427() + f.method_25364();
                            if (!inside && f.method_25370()) {
                                f.method_25365(false);
                                screen.method_25395(null);
                            }
                        }
                    } catch (RuntimeException ignored) {
                        // never block a click because of the box
                    }
                    return Boolean.TRUE; // the click goes on as usual
                }
                if (mm.getName().equals("toString") && mm.getParameterCount() == 0) return "OmniTools-click-watch";
                if (mm.getName().equals("hashCode") && mm.getParameterCount() == 0) return System.identityHashCode(proxy);
                if (mm.getName().equals("equals") && mm.getParameterCount() == 1) return proxy == args[0];
                return null;
            };
            Object listener = Proxy.newProxyInstance(cb.getClassLoader(), new Class<?>[] { cb }, ih);
            Class.forName("net.fabricmc.fabric.api.event.Event").getMethod("register", Object.class).invoke(event, listener);
        } catch (Throwable t) {
            Mc.LOG.warn("[OmniTools] click watch for the search box is not available: {}", t.toString());
        }
    }
}
