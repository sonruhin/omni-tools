package com.omnitools.admin;

import com.omnitools.core.Cfg;
import com.omnitools.core.JsonFile;
import com.omnitools.core.Log;
import com.omnitools.core.Sched;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Append-only admin action log: who did what, when, with what result. Never blocks the tick. */
public final class Audit {
    private static final List<Map<String, Object>> RECENT = new ArrayList<>();
    private static Path file;

    private Audit() {}

    public static synchronized void init(Path dataDir) {
        file = dataDir.resolve("logs").resolve("audit.jsonl");
        try {
            Files.createDirectories(file.getParent());
            if (Files.exists(file)) {
                List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                for (int i = Math.max(0, lines.size() - 200); i < lines.size(); i++) {
                    try {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> m = JsonFile.GSON.fromJson(lines.get(i), Map.class);
                        if (m != null && RECENT.size() < 200) RECENT.add(m);
                    } catch (Exception ignored) {
                    }
                }
            }
        } catch (Exception e) {
            Log.warn("Audit init failed: " + e.getMessage());
        }
    }

    public static void log(String actor, String action, String detail) {
        if (!Cfg.get().admin.auditLog) return;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("at", Instant.now().toString());
        m.put("actor", actor);
        m.put("action", action);
        m.put("detail", detail);
        synchronized (RECENT) {
            RECENT.add(m);
            while (RECENT.size() > 200) RECENT.remove(0);
        }
        Sched.async(() -> {
            try {
                if (file == null) return;
                Files.createDirectories(file.getParent());
                Files.writeString(file, JsonFile.GSON.toJson(m) + "\n", StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (Exception e) {
                Log.warn("Audit write failed: " + e.getMessage());
            }
        });
    }

    public static List<Map<String, Object>> recent(int n) {
        synchronized (RECENT) {
            int from = Math.max(0, RECENT.size() - n);
            return new ArrayList<>(RECENT.subList(from, RECENT.size()));
        }
    }

    public static int size() {
        synchronized (RECENT) {
            return RECENT.size();
        }
    }
}
