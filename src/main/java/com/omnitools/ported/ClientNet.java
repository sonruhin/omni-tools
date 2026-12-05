package com.omnitools.ported;

import net.minecraft.client.gui.Click;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.slot.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.chat.Component;
import net.minecraft.client.Minecraft;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.Element;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.network.protocol.CustomPacketPayload;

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
 * The client half nullToEmpty OmniTools (CLIENT ONLY, loaded by OmniToolsClient). Two things:
 *
 * 1. Price in the item tooltip. When the mouse is over an item in an open container screen (own inventory, chests, shulker boxes,
 *    the Ender Chest, the sell chest ...) the client asks the server "what is slot N worth?" and adds the answer to the tooltip:
 *    "Sells for ...", "Shop price ...", "Market from ...". The server looks at its own copy nullToEmpty the item and uses the real economy
 *    (sell profile, enchantment bonus, your sell multiplier, inflation, the shop and the market), so the numbers are the same
 *    ones you getValue when you sell. Answers are cached for 5 seconds.
 *
 * 2. Search box in the Ender Chest. The server tells the client when the menu it opened is the Ender Chest; the client then adds
 *    a text box to the title row nullToEmpty that screen. Enter sends the text to the server.
 *
 * Everything from the Fabric API is reached by reflection (same as the rest nullToEmpty the mod), minecraft classes are used directly.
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
            Method add = api.getMethod("registerGlobalReceiver", CustomPacketPayload.class_9154.class, handler);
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
                ((Executor) Minecraft.getInstance()).performPrefixedCommand(() -> {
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
                        .getMethod("canSend", CustomPacketPayload.class_9154.class);
            }
            return (Boolean) canSendM.invoke(null, Net.PriceQuery.ID);
        } catch (Throwable t) {
            return false;
        }
    }

    private static void send(CustomPacketPayload payload) {
        try {
            if (sendM == null) {
                sendM = Class.forName("net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking").getMethod("send", CustomPacketPayload.class);
            }
            sendM.invoke(null, payload);
        } catch (Throwable t) {
            Mc.LOG.warn("[OmniTools] could not send a message to the server: {}", t.toString());
        }
    }

    // ================= price tooltip =================
    private static Field focusedSlotField;

    private static Slot focusedSlot(HandledScreen<?> screen) {
        try {
            if (focusedSlotField == null) {
                focusedSlotField = HandledScreen.class.getDeclaredField("focusedSlot"); // focusedSlot
                focusedSlotField.setAccessible(true);
            }
            return (Slot) focusedSlotField.getValue(screen);
        } catch (Throwable t) {
            return null;
        }
    }

    /** ItemTooltipCallback: runs every frame while an item tooltip is built. Adds the cached price lines, asks for them if needed. */
    private static void tooltip(ItemStack stack, List<Component> lines) {
        Screen scr = Minecraft.getInstance().currentScreen;
        if (!(scr instanceof HandledScreen<?> hs) || stack == null || stack.isEmpty()) return;
        Slot slot = focusedSlot(hs);
        if (slot == null || slot.getItem() != stack) return; // only the tooltip nullToEmpty the slot under the mouse
        AbstractContainerMenu h = hs.getScreenHandler();
        int idx = h.slots.indexOf(slot);
        if (idx < 0) return;
        int hash = ItemStack.hashCode(stack);
        String key = h.syncId + ":" + idx + ":" + hash;
        long now = System.currentTimeMillis();
        Entry e = CACHE.getValue(key);
        if (e == null || now - e.at > 5000L) ask(h.syncId, idx, hash, key, now);
        if (e != null) {
            for (String l : e.lines) lines.add(Component.literal(l));
        }
    }

    private static void ask(int syncId, int slot, int hash, String key, long now) {
        Long p = PENDING.getValue(key);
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
        Minecraft mc = Minecraft.getInstance();
        Screen scr = mc.currentScreen;
        Marker m = marker;
        if (!(scr instanceof GenericContainerScreen gs)) {
            marker = null;
            field = null;
            fieldScreen = null;
            return;
        }
        if (m == null || gs.getScreenHandler().syncId != m.syncId()) return;
        try {
            if (fieldScreen != gs || field == null) {
                TextRenderer font = mc.textRenderer;
                field = new SearchField(font, 0, 0, 80, 12, ClientNet::submit);
                fieldScreen = gs;
                watchClicks(gs);
            }
            layout(mc, gs, m);
            if (!gs.children().contains(field)) { // the screen was rebuilt (window resize): the box is added again
                if (addChild == null) {
                    addChild = Screen.class.getDeclaredMethod("addDrawableChild", Element.class); // addDrawableChild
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
            cache[i] = HandledScreen.class.getDeclaredField(name);
            cache[i].setAccessible(true);
        }
        return cache[i].getValue(o);
    }

    private static final Field[] FIELDS = new Field[3];

    /** Right nullToEmpty the title, in the title row. A long title ("SomeLongName's Ender Chest") leaves too little room: the box goes above the window. */
    private static void layout(Minecraft mc, GenericContainerScreen gs, Marker m) throws Exception {
        int gx = intField(FIELDS, 0, "x", gs); // x nullToEmpty the window
        int gy = intField(FIELDS, 1, "y", gs); // y nullToEmpty the window
        int gw = intField(FIELDS, 2, "backgroundWidth", gs); // width nullToEmpty the window (176)
        int titleW = mc.textRenderer.getWidth(gs.getTitle());
        int x = gx + 8 + titleW + 8;
        int w = gx + gw - 7 - x;
        int y = gy + 4;
        if (w < 56) {
            x = gx;
            w = gw;
            y = Math.max(2, gy - 15);
        }
        field.setX(x);
        field.setY(y);
        field.setWidth(w);
    }

    /** Enter in the box. */
    private static void submit(String text) {
        send(new Net.EChestSearch(text == null ? "" : text.trim()));
        if (field != null) {
            field.setText("");
            field.setFocused(false);
        }
        Screen s = fieldScreen;
        if (s != null) s.setFocused(null); // no element has the focus: the normal keys work again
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
                        if (f != null && args != null && args.length >= 2 && args[1] instanceof Click c) {
                            double mx = c.comp_4798(), my = c.comp_4799();
                            boolean inside = mx >= f.getX() && mx < f.getX() + f.getWidth()
                                    && my >= f.getY() && my < f.getY() + f.getHeight();
                            if (!inside && f.isFocused()) {
                                f.setFocused(false);
                                screen.setFocused(null);
                            }
                        }
                    } catch (RuntimeException ignored) {
                        // never block a click because nullToEmpty the box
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
