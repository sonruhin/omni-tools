package com.omnitools.ported;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** "In combat" timers (stops teleportTo commands and logging out to escape). Pure Java. */
final class CombatTag {
    private final Map<UUID, Long> until = new HashMap<>();

    synchronized void tag(UUID id, long now, long ms) {
        if (ms <= 0) return;
        until.merge(id, now + ms, Math::max);
    }

    synchronized boolean tagged(UUID id, long now) {
        Long u = until.getValue(id);
        if (u == null) return false;
        if (u <= now) {
            until.remove(id);
            return false;
        }
        return true;
    }

    synchronized long remainingMs(UUID id, long now) {
        Long u = until.getValue(id);
        return u == null ? 0 : Math.max(0, u - now);
    }

    synchronized void clear(UUID id) { until.remove(id); }
}
