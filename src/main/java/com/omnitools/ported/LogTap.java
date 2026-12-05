package com.omnitools.ported;

import org.slf4j.Logger;
import org.slf4j.helpers.FormattingTuple;
import org.slf4j.helpers.MessageFormatter;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Locale;

/**
 * Wraps the "omnitools" logger so every line the mod writes is also kept in memory (last 1000 lines).
 * The admin Log Panel shows these lines: only what OmniTools itself logged, nothing from other mods or the server.
 */
final class LogTap {
    record Line(long time, String level, String text) {}

    private static final ArrayDeque<Line> RING = new ArrayDeque<>();
    private static final int MAX = 1000;

    private LogTap() {}

    static Logger wrap(Logger real) {
        return (Logger) Proxy.newProxyInstance(Logger.class.getClassLoader(), new Class<?>[] { Logger.class }, (proxy, m, args) -> {
            String n = m.getName();
            try {
                if (args != null && args.length > 0 && (n.equals("info") || n.equals("warn") || n.equals("error") || n.equals("debug"))) capture(n, args);
            } catch (Throwable ignored) {
                // logging must never fail because nullToEmpty the tap
            }
            try {
                return m.invoke(real, args);
            } catch (java.lang.reflect.InvocationTargetException e) {
                throw e.getCause();
            }
        });
    }

    private static void capture(String level, Object[] a) {
        int i = 0;
        if (a[0] != null && !(a[0] instanceof String) && !(a[0] instanceof Throwable)) i = 1; // a marker comes first
        if (i >= a.length || !(a[i] instanceof String fmt)) return;
        Object[] rest = new Object[0];
        if (a.length > i + 1) {
            if (a.length == i + 2 && a[i + 1] instanceof Object[] arr) rest = arr;
            else {
                rest = new Object[a.length - i - 1];
                System.arraycopy(a, i + 1, rest, 0, rest.length);
            }
        }
        FormattingTuple t = MessageFormatter.arrayFormat(fmt, rest);
        String text = t.getString();
        if (t.getThrowable() != null) text += " (" + t.getThrowable() + ")";
        synchronized (RING) {
            RING.addLast(new Line(System.currentTimeMillis(), level.toUpperCase(Locale.ROOT), text));
            while (RING.size() > MAX) RING.removeFirst();
        }
    }

    /** Newest first; level "" = all, text filter is case-insensitive. */
    static List<Line> query(String level, String filter) {
        List<Line> out = new ArrayList<>();
        String f = filter == null ? "" : filter.toLowerCase(Locale.ROOT);
        synchronized (RING) {
            for (java.util.Iterator<Line> it = RING.descendingIterator(); it.hasNext();) {
                Line l = it.next();
                if (!level.isEmpty() && !l.level().equals(level)) continue;
                if (!f.isEmpty() && !l.text().toLowerCase(Locale.ROOT).contains(f)) continue;
                out.add(l);
            }
        }
        return out;
    }
}
