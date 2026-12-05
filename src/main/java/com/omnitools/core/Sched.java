package com.omnitools.core;

import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Two-lane scheduler: {@link #async} for file/HTTP work, {@link #main} for anything that touches
 * server state, drained once per server tick. Never blocks the main thread with I/O.
 */
public final class Sched {
    private static final ThreadFactory TF = r -> {
        Thread t = new Thread(r, "OmniTools-Worker");
        t.setDaemon(true);
        return t;
    };
    private static final ScheduledExecutorService POOL = Executors.newScheduledThreadPool(3, TF);
    private static final ConcurrentLinkedQueue<Runnable> MAIN = new ConcurrentLinkedQueue<>();
    private static final AtomicInteger TICKS = new AtomicInteger();
    private static final java.util.List<TickTask> TASKS = new java.util.concurrent.CopyOnWriteArrayList<>();

    private Sched() {}

    public record TickTask(Runnable run, int periodTicks, long nextTick, String name) {}

    private static boolean open() {
        return !POOL.isShutdown() && !POOL.isTerminated();
    }

    public static void async(Runnable r) {
        if (!open()) return;
        try {
            POOL.execute(() -> {
                try {
                    r.run();
                } catch (Throwable t) {
                    Log.error("Async task failed", t);
                }
            });
        } catch (RejectedExecutionException ignored) {
            // scheduler is shutting down: nothing to schedule onto
        }
    }

    public static ScheduledFuture<?> later(Runnable r, long ms) {
        if (!open()) return null;
        try {
            return POOL.schedule(() -> {
                try {
                    r.run();
                } catch (Throwable t) {
                    Log.error("Delayed task failed", t);
                }
            }, ms, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException ignored) {
            return null;
        }
    }

    public static void everySeconds(Runnable r, long seconds) {
        if (!open()) return;
        try {
            POOL.scheduleAtFixedRate(() -> {
                try {
                    r.run();
                } catch (Throwable t) {
                    Log.error("Periodic task failed", t);
                }
            }, seconds, seconds, TimeUnit.SECONDS);
        } catch (RejectedExecutionException ignored) {
            // scheduler is shutting down: nothing to schedule onto
        }
    }

    /** Run on the next server tick (main thread). */
    public static void main(Runnable r) {
        MAIN.add(r);
    }

    /** Run on the main thread after {@code ticks} ticks. */
    public static void mainLater(Runnable r, int ticks) {
        DELAYED.add(new Delayed(r, ticks));
    }

    /** Repeating task on the main thread, measured in ticks. */
    public static void mainEvery(Runnable r, int periodTicks, String name) {
        TASKS.add(new TickTask(r, Math.max(1, periodTicks), tick() + periodTicks, name));
    }

    public static void remove(String name) {
        TASKS.removeIf(t -> t.name().equals(name));
    }

    public static int tick() {
        return TICKS.get();
    }

    private record Delayed(Runnable run, int ticksLeft) {}

    private static final java.util.List<Delayed> DELAYED = new java.util.concurrent.CopyOnWriteArrayList<>();

    static {
        // move mainLater entries into DELAYED when scheduled
    }

    /** Called from the server tick event. */
    public static void drain() {
        int t = TICKS.incrementAndGet();
        Runnable r;
        while ((r = MAIN.poll()) != null) {
            safe(r);
        }
        for (Delayed d : DELAYED) {
            if (d.ticksLeft() <= 1) {
                DELAYED.remove(d);
                safe(d.run());
            } else {
                int idx = DELAYED.indexOf(d);
                if (idx >= 0) DELAYED.set(idx, new Delayed(d.run(), d.ticksLeft() - 1));
            }
        }
        for (TickTask task : TASKS) {
            if (t >= task.nextTick()) {
                int idx = TASKS.indexOf(task);
                if (idx >= 0) TASKS.set(idx, new TickTask(task.run(), task.periodTicks(), t + task.periodTicks(), task.name()));
                safe(task.run());
            }
        }
    }

    private static void safe(Runnable r) {
        try {
            r.run();
        } catch (Throwable t) {
            Log.error("Main task failed", t);
        }
    }

    public static void shutdown() {
        POOL.shutdownNow();
        MAIN.clear();
        TASKS.clear();
    }

    /** Hook used by mainLater so the queue above stays simple. */
    public static void scheduleLaterMain(Runnable r, int ticks) {
        DELAYED.add(new Delayed(r, ticks));
    }
}
