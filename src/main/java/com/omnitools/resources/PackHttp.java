package com.omnitools.resources;

import com.omnitools.core.Cfg;
import com.omnitools.core.Log;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.concurrent.Executors;

/**
 * Tiny embedded HTTP server for the auto resource pack. Only /pack/<sha1>.zip is served; there is
 * no directory traversal and no user input reaches the file system.
 */
public final class PackHttp {
    private static HttpServer server;
    private static Path current;
    private static String currentSha = "";
    private static int port;

    private PackHttp() {}

    public static synchronized void start(Path packZip, String sha1) {
        current = packZip;
        currentSha = sha1;
        int wanted = Cfg.get().pack.port;
        if (server != null && port == wanted) return;
        stop();
        try {
            server = HttpServer.create(new InetSocketAddress("0.0.0.0", wanted), 0);
            server.setExecutor(Executors.newFixedThreadPool(2, r -> {
                Thread t = new Thread(r, "OmniTools-PackHttp");
                t.setDaemon(true);
                return t;
            }));
            server.createContext("/", PackHttp::handle);
            server.start();
            port = wanted;
            Log.info("Pack HTTP server on 0.0.0.0:" + wanted + " (url " + publicUrl() + ")");
        } catch (IOException e) {
            Log.warn("Pack HTTP server failed on port " + wanted + ": " + e.getMessage());
            server = null;
        }
    }

    public static synchronized void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
            Log.info("Pack HTTP server stopped");
        }
    }

    public static boolean running() { return server != null; }

    public static String publicUrl() {
        String cfg = Cfg.get().pack.publicUrl;
        if (cfg != null && !cfg.isBlank()) return cfg.replaceAll("/+$", "");
        return "http://" + lanIp() + ":" + (port == 0 ? Cfg.get().pack.port : port);
    }

    public static String packUrl(String sha1) {
        return publicUrl() + "/pack/" + sha1 + ".zip";
    }

    private static void handle(HttpExchange ex) throws IOException {
        try {
            String path = ex.getRequestURI().getPath();
            if (path.equals("/") || path.equals("/status")) {
                String body = "OmniTools pack server\nsha1=" + currentSha + "\nfiles=" + (current == null ? 0 : 1) + "\n";
                byte[] b = body.getBytes();
                ex.getResponseHeaders().add("Content-Type", "text/plain; charset=utf-8");
                ex.sendResponseHeaders(200, b.length);
                try (OutputStream os = ex.getResponseBody()) { os.write(b); }
                return;
            }
            if (path.startsWith("/pack/") && path.endsWith(".zip") && current != null && Files.exists(current)) {
                byte[] data = Files.readAllBytes(current);
                ex.getResponseHeaders().add("Content-Type", "application/zip");
                ex.getResponseHeaders().add("ETag", "\"" + currentSha + "\"");
                ex.getResponseHeaders().add("Cache-Control", "public, max-age=3600");
                ex.sendResponseHeaders(200, data.length);
                try (OutputStream os = ex.getResponseBody()) { os.write(data); }
                return;
            }
            ex.sendResponseHeaders(404, -1);
        } catch (Throwable t) {
            Log.debug("Pack HTTP: " + t.getMessage());
            try { ex.sendResponseHeaders(500, -1); } catch (Throwable ignored) {}
        } finally {
            ex.close();
        }
    }

    public static String lanIp() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address && !a.isLoopbackAddress() && a.isSiteLocalAddress()) {
                        return a.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return "127.0.0.1";
    }
}
