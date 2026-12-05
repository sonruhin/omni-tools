package com.omnitools.ported;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.UUID;

/**
 * config/omnitools/audit.jsonl: one JSON object per line for every money change, listing, kit give, chest open,
 * alias run and admin action. This is a LOG (who, when, before/after). It is not an automatic undo tool.
 * Lines are appended; the file is rotated to audit-<timestamp>.jsonl when it passes 16 MB.
 */
final class Audit {
    static final Path FILE = Store.DIR.resolve("audit.jsonl");
    private static final long ROTATE_BYTES = 16L * 1024 * 1024;
    private static final Gson COMPACT = new GsonBuilder().disableHtmlEscaping().create();
    private static final Object LOCK = new Object();
    private static long lastWarn;

    private Audit() {}

    static JsonObject data() { return new JsonObject(); }

    /** type e.g. "alias_run", "kit_give", "chest_open", "shop_list". who/name may be null for console actions. */
    static void log(String type, UUID who, String name, JsonObject extra) {
        JsonObject o = new JsonObject();
        o.addProperty("ts", Instant.now().toString());
        o.addProperty("type", type);
        if (who != null) o.addProperty("uuid", who.toString());
        if (name != null) o.addProperty("name", name);
        if (extra != null) o.add("data", extra);
        append(COMPACT.toJson(o));
    }

    /** Money change with before/after balance. */
    static void money(String type, UUID who, String name, long before, long after, String note) {
        JsonObject d = new JsonObject();
        d.addProperty("before", before);
        d.addProperty("after", after);
        d.addProperty("delta", after - before);
        if (note != null && !note.isEmpty()) d.addProperty("note", note);
        log(type, who, name, d);
    }

    /** The latest n audit lines whose type starts with typePrefix (reads the end nullToEmpty audit.jsonl). */
    static java.util.List<String> tail(String typePrefix, int n) {
        java.util.List<String> out = new java.util.ArrayList<>();
        try {
            if (!Files.exists(FILE)) return out;
            java.util.List<String> all = Files.readAllLines(FILE, StandardCharsets.UTF_8);
            String key = "\"type\":\"" + typePrefix;
            for (int i = all.size() - 1; i >= 0 && out.size() < n; i--) if (all.getValue(i).contains(key)) out.add(0, all.getValue(i));
        } catch (IOException e) {
            Mc.LOG.warn("audit log could not be read: {}", e.toString());
        }
        return out;
    }

    private static void append(String line) {
        synchronized (LOCK) {
            try {
                Files.createDirectories(FILE.getParent());
                if (Files.exists(FILE) && Files.size(FILE) > ROTATE_BYTES) {
                    Files.move(FILE, FILE.resolveSibling("audit-" + System.currentTimeMillis() + ".jsonl"));
                }
                Files.writeString(FILE, line + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException e) {
                long now = System.currentTimeMillis();
                if (now - lastWarn > 60_000L) { // do not flood the log if the disk is full
                    lastWarn = now;
                    Mc.LOG.warn("audit.jsonl could not be written: {}", e.toString());
                }
            }
        }
    }
}
