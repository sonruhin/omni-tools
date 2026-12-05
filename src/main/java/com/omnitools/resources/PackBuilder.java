package com.omnitools.resources;

import com.omnitools.OmniTools;
import com.omnitools.core.JsonFile;
import com.omnitools.core.Log;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Builds the automatic server resource pack: everything under assets/omnitools/ inside the mod jar
 * plus any admin overrides in config/omnitools/custom_resources/. Deterministic (fixed timestamps,
 * sorted entries) so the SHA-1 only changes when the content changes.
 */
public final class PackBuilder {
    public record Built(Path zip, String sha1, UUID id, long bytes, int files) {}

    /** Known assets: used as a fallback when the mod jar cannot be inspected. */
    private static final List<String> KNOWN = List.of(
            "assets/omnitools/icon_128.png",
            "assets/omnitools/icon_512.png",
            "assets/omnitools/font/smooth.json",
            "assets/omnitools/font/smooth3d.json",
            "assets/omnitools/font/mono.json",
            "assets/omnitools/font/pixel_clean.json",
            "assets/omnitools/font/festive.json",
            "assets/omnitools/font/ui_icons.json",
            "assets/omnitools/font/poppins-medium.ttf",
            "assets/omnitools/textures/font/smooth3d.png",
            "assets/omnitools/sounds.json",
            "assets/omnitools/sounds/ui/open.ogg",
            "assets/omnitools/sounds/ui/close.ogg",
            "assets/omnitools/sounds/ui/toggle.ogg",
            "assets/omnitools/sounds/ui/success.ogg",
            "assets/omnitools/lang/en_us.json",
            "assets/minecraft/textures/gui/container/generic_54.png"
    );

    private static final long FIXED_TIME = 315532800000L; // 1980-01-01

    private PackBuilder() {}

    public static Built build(Path dataDir) throws IOException {
        Path cache = dataDir.resolve("cache");
        Files.createDirectories(cache);
        Path out = cache.resolve("omnitools-server-pack.zip");

        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("pack.mcmeta", mcmeta().getBytes(StandardCharsets.UTF_8));

        int fromJar = collectFromJar(entries);
        if (fromJar == 0) collectKnown(entries);

        Path overrides = dataDir.resolve("custom_resources");
        int fromOverrides = collectDirectory(overrides, entries);
        Log.info("Resource pack: " + fromJar + " jar assets, " + fromOverrides + " overrides");

        byte[] zipBytes = zip(entries);
        Files.write(out, zipBytes);
        String sha1 = sha1(zipBytes);
        UUID id = UUID.nameUUIDFromBytes(("omnitools:" + sha1).getBytes(StandardCharsets.UTF_8));
        return new Built(out, sha1, id, zipBytes.length, entries.size());
    }

    public static String mcmeta() {
        // supported_formats makes one pack valid across a wide 1.21.x range, including 1.21.11.
        return "{\n" +
                "  \"pack\": {\n" +
                "    \"pack_format\": 75,\n" +
                "    \"supported_formats\": { \"min_inclusive\": 55, \"max_inclusive\": 120 },\n" +
                "    \"description\": \"OmniTools UI: dark menus, smooth font, icons and acoustic cues\"\n" +
                "  }\n" +
                "}\n";
    }

    private static int collectFromJar(Map<String, byte[]> entries) {
        Path self = selfJar();
        if (self == null) return 0;
        int n = 0;
        try {
            if (Files.isDirectory(self)) {
                for (String prefix : new String[]{"assets/omnitools", "assets/minecraft"}) {
                    Path root = self.resolve(prefix);
                    if (!Files.isDirectory(root)) continue;
                    try (Stream<Path> walk = Files.walk(root)) {
                        for (Path p : walk.toList()) {
                            if (!Files.isRegularFile(p)) continue;
                            String rel = self.relativize(p).toString().replace('\\', '/');
                            entries.put(rel, Files.readAllBytes(p));
                            n++;
                        }
                    }
                }
                return n;
            }
            try (ZipFile zip = new ZipFile(self.toFile())) {
                var en = zip.entries();
                while (en.hasMoreElements()) {
                    ZipEntry e = en.nextElement();
                    if (e.isDirectory()) continue;
                    String name = e.getName();
                    if (!name.startsWith("assets/omnitools/") && !name.startsWith("assets/minecraft/")) continue;
                    try (InputStream in = zip.getInputStream(e)) {
                        entries.put(e.getName(), in.readAllBytes());
                        n++;
                    }
                }
            }
        } catch (Throwable t) {
            Log.warn("Pack: cannot inspect mod jar: " + t.getMessage());
        }
        return n;
    }

    private static Path selfJar() {
        try {
            return Path.of(OmniTools.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        } catch (Throwable t) {
            return null;
        }
    }

    private static void collectKnown(Map<String, byte[]> entries) {
        for (String path : KNOWN) {
            try (InputStream in = PackBuilder.class.getClassLoader().getResourceAsStream(path)) {
                if (in != null) entries.put(path, in.readAllBytes());
            } catch (IOException ignored) {
            }
        }
    }

    /** Overrides are copied over jar assets, so admins can swap any file. */
    private static int collectDirectory(Path dir, Map<String, byte[]> entries) {
        if (!Files.isDirectory(dir)) return 0;
        int n = 0;
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path p : walk.toList()) {
                if (!Files.isRegularFile(p)) continue;
                String rel = dir.relativize(p).toString().replace('\\', '/');
                if (rel.equals("pack.mcmeta")) continue;
                entries.put(rel, Files.readAllBytes(p));
                n++;
            }
        } catch (IOException e) {
            Log.warn("Pack: override scan failed: " + e.getMessage());
        }
        return n;
    }

    static byte[] zip(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(bos)) {
            for (Map.Entry<String, byte[]> e : entries.entrySet()) {
                ZipEntry ze = new ZipEntry(e.getKey());
                ze.setTime(FIXED_TIME);
                zos.putNextEntry(ze);
                zos.write(e.getValue());
                zos.closeEntry();
            }
        }
        return bos.toByteArray();
    }

    public static String sha1(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] hash = md.digest(data);
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-1 unavailable", e);
        }
    }

    /** Reads pack metadata for /omni pack status. */
    public static JsonObject readMeta(Path zipPath) {
        try (ZipFile zip = new ZipFile(zipPath.toFile())) {
            ZipEntry e = zip.getEntry("pack.mcmeta");
            if (e == null) return new JsonObject();
            try (InputStream in = zip.getInputStream(e)) {
                return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            }
        } catch (Exception e) {
            return new JsonObject();
        }
    }

    /** Writes the last built descriptor so restarts can serve the same pack instantly. */
    public static void writeState(Path dataDir, Built built) {
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("sha1", built.sha1());
        state.put("uuid", built.id().toString());
        state.put("bytes", built.bytes());
        state.put("files", built.files());
        state.put("builtAt", new Date().toString());
        JsonFile.save(dataDir.resolve("cache").resolve("pack-state.json"), state);
    }
}
