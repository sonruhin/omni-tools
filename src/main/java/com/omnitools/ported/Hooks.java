package com.omnitools.ported;

import net.minecraft.world.InteractionResult;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.TreeMap;

/**
 * Fabric API event hooks installed by reflection (the mod has no compile-time dependency on Fabric API).
 * If one hook cannot be installed the mod logs it and keeps working without that feature; /omni hooks shows the state.
 * All class and method names below are Fabric API names, NOT intermediary names. TODO verify against the
 * installed Fabric API jar (the sandbox did not have it). A handler that throws returns the "allow" default.
 */
final class Hooks {
    interface Cb { Object run(Object[] a) throws Throwable; }

    private static final Map<String, String> STATUS = new TreeMap<>();

    private Hooks() {}

    static Map<String, String> status() { return STATUS; }

    static boolean ok(String what) { return "installed".equals(STATUS.get(what)); }

    static synchronized void install(String what, String holder, String cbClass, String field, String method, Object dflt, Cb cb) {
        if ("installed".equals(STATUS.get(what))) return; // reload/re-entry must not add the same proxy twice
        STATUS.put(what, "installing");
        try {
            Class<?> h = Class.forName(holder);
            Class<?> c = Class.forName(cbClass);
            if (!c.isInterface()) throw new IllegalStateException("callback type is not an interface: " + cbClass);
            boolean callbackFound = false;
            for (Method candidate : c.getMethods()) {
                if (candidate.getName().equals(method)) {
                    callbackFound = true;
                    break;
                }
            }
            if (!callbackFound) throw new NoSuchMethodException(cbClass + "." + method);
            Object event = h.getField(field).get(null);
            Method reg = Class.forName("net.fabricmc.fabric.api.event.Event").getMethod("register", Object.class);
            InvocationHandler ih = (proxy, m, args) -> {
                String n = m.getName();
                if (n.equals(method)) {
                    try {
                        return cb.run(args == null ? new Object[0] : args);
                    } catch (Throwable t) {
                        Mc.LOG.error("[OmniTools] error in the " + what + " hook", t);
                        return dflt;
                    }
                }
                if (n.equals("toString") && m.getParameterCount() == 0) return "OmniTools-" + what;
                if (n.equals("hashCode") && m.getParameterCount() == 0) return System.identityHashCode(proxy);
                if (n.equals("equals") && m.getParameterCount() == 1) return proxy == args[0];
                return null;
            };
            reg.invoke(event, Proxy.newProxyInstance(c.getClassLoader(), new Class<?>[] { c }, ih));
            STATUS.put(what, "installed");
        } catch (Throwable t) {
            STATUS.put(what, "unavailable (" + t.getClass().getSimpleName() + ")");
            Mc.LOG.warn("[OmniTools] hook '{}' ({}, field {}, callback {}.{}) is not available; the feature that needs it is off:",
                    what, holder, field, cbClass, method, t);
        }
    }

    static void installAll() {
        String l = "net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents";
        install("death", l, l + "$AllowDeath", "ALLOW_DEATH", "allowDeath", Boolean.TRUE, a -> Events.allowDeath(a[0], a[1]));
        install("damage", l, l + "$AllowDamage", "ALLOW_DAMAGE", "allowDamage", Boolean.TRUE, a -> Events.allowDamage(a[0], a[1], a[2]));
        install("after-death", l, l + "$AfterDeath", "AFTER_DEATH", "afterDeath", null, a -> {
            Events.afterDeath(a[0], a[1]);
            return null;
        });
        String c = "net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents";
        install("join", c, c + "$Join", "JOIN", "onPlayReady", null, a -> {
            Events.onJoin(a[0]);
            return null;
        });
        install("leave", c, c + "$Disconnect", "DISCONNECT", "onPlayDisconnect", null, a -> {
            Events.onLeave(a[0]);
            return null;
        });
        NetGuard.install();
        String b = "net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents";
        install("block-break", b, b + "$Before", "BEFORE", "beforeBlockBreak", Boolean.TRUE, a -> Events.allowBreak(a[0], a[1], a[2]));
        String u = "net.fabricmc.fabric.api.event.player.UseBlockCallback";
        install("use-block", u, u, "EVENT", "interact", InteractionResult.field_5811, a -> Events.use(a[0], a[1], a[2], a[3]));
        String ue = "net.fabricmc.fabric.api.event.player.UseEntityCallback";
        install("use-entity", ue, ue, "EVENT", "interact", InteractionResult.field_5811, a -> Events.useEntity(a[0], a[1], a[3]));
        String ae = "net.fabricmc.fabric.api.event.player.AttackEntityCallback";
        install("attack-entity", ae, ae, "EVENT", "interact", InteractionResult.field_5811, a -> Events.attackEntity(a[0], a[1], a[3]));
        String ui = "net.fabricmc.fabric.api.event.player.UseItemCallback";
        install("use-item", ui, ui, "EVENT", "interact", InteractionResult.field_5811, a -> Events.useItem(a[0], a[1], a[2]));
        String ab = "net.fabricmc.fabric.api.event.player.AttackBlockCallback";
        install("attack-block", ab, ab, "EVENT", "interact", InteractionResult.field_5811, a -> Events.attackBlock(a[0], a[1], a[3]));
        String m = "net.fabricmc.fabric.api.message.v1.ServerMessageEvents";
        install("chat", m, m + "$AllowChatMessage", "ALLOW_CHAT_MESSAGE", "allowChatMessage", Boolean.TRUE, a -> Events.allowChat(a[0], a[1]));
    }
}
