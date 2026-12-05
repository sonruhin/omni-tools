package com.example.omni_tools;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Kill farming guard: same victim again within 30 s counts nothing, within 60 s counts half. Pure Java. */
final class AntiFarm {
    static final long ZERO_MS = 30_000L, HALF_MS = 60_000L;
    private final Map<String, Long> last = new HashMap<>();

    /** Returns 1.0, 0.5 or 0.0 and records this kill. */
    synchronized double multiplier(UUID killer, UUID victim, long now) {
        String k = killer + ">" + victim;
        Long t = last.put(k, now);
        if (last.size() > 5000) last.values().removeIf(v -> now - v > HALF_MS);
        if (t == null) return 1.0;
        long d = now - t;
        if (d < ZERO_MS) return 0.0;
        if (d < HALF_MS) return 0.5;
        return 1.0;
    }
}
