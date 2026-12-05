package com.omnitools.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSyntaxException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.function.Supplier;

/** Atomic JSON persistence with .tmp + .bak safety and schema-friendly loading. */
public final class JsonFile {
    public static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private JsonFile() {}

    public static <T> T load(Path path, Class<T> type, Supplier<T> def) {
        try {
            if (Files.exists(path)) {
                String s = Files.readString(path, StandardCharsets.UTF_8);
                T v = GSON.fromJson(s, type);
                if (v != null) return v;
            } else if (Files.exists(backup(path))) {
                String s = Files.readString(backup(path), StandardCharsets.UTF_8);
                T v = GSON.fromJson(s, type);
                if (v != null) {
                    Log.warn("Recovered " + path.getFileName() + " from backup");
                    return v;
                }
            }
        } catch (JsonSyntaxException e) {
            Log.warn("Corrupt JSON " + path + ": " + e.getMessage());
        } catch (IOException e) {
            Log.warn("Cannot read " + path + ": " + e.getMessage());
        }
        return def.get();
    }

    public static void save(Path path, Object value) {
        try {
            Path parent = path.getParent();
            if (parent != null) Files.createDirectories(parent);
            Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(value), StandardCharsets.UTF_8);
            if (Files.exists(path)) {
                Files.copy(path, backup(path), StandardCopyOption.REPLACE_EXISTING);
            }
            Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            Log.warn("Cannot write " + path + ": " + e.getMessage());
        }
    }

    public static void saveAsync(Path path, Object value) {
        Sched.async(() -> save(path, value));
    }

    private static Path backup(Path path) {
        return path.resolveSibling(path.getFileName() + ".bak");
    }
}
