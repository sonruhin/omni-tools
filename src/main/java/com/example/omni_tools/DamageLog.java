package com.example.omni_tools;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Who hurt whom recently: used for assists. Pure Java. */
final class DamageLog {
    private static final class Hit {
        double amount;
        long time;
    }

    private final Map<UUID, Map<UUID, Hit>> log = new HashMap<>();

    synchronized void hit(UUID victim, UUID attacker, double amount, long now) {
        if (victim.equals(attacker) || amount <= 0) return;
        Map<UUID, Hit> m = log.computeIfAbsent(victim, k -> new HashMap<>());
        Hit h = m.computeIfAbsent(attacker, k -> new Hit());
        if (now - h.time > 30_000L) h.amount = 0; // an old fight does not count
        h.amount += amount;
        h.time = now;
    }

    /** Players (not the killer) who did at least minAmount damage to victim within windowMs. The victim's entry is cleared. */
    synchronized List<UUID> assists(UUID victim, UUID killer, long now, long windowMs, double minAmount) {
        List<UUID> out = new ArrayList<>();
        Map<UUID, Hit> m = log.remove(victim);
        if (m == null) return out;
        for (Map.Entry<UUID, Hit> e : m.entrySet()) {
            if (e.getKey().equals(killer)) continue;
            if (now - e.getValue().time <= windowMs && e.getValue().amount >= minAmount) out.add(e.getKey());
        }
        return out;
    }

    synchronized void forget(UUID victim) { log.remove(victim); }
}
