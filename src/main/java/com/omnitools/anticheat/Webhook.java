package com.omnitools.anticheat;

import com.omnitools.core.Cfg;
import com.omnitools.core.Log;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** Async Discord-compatible webhook sender for high violation levels. */
public final class Webhook {
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private Webhook() {}

    public static void send(String player, String check, int vl, String action) {
        String url = Cfg.get().anticheat.webhookUrl;
        if (url == null || url.isBlank()) return;
        String content = "**Anti-Cheat** | " + esc(player) + " | `" + esc(check) + "` | VL " + vl + " | " + esc(action);
        String body = "{\"content\":\"" + content + "\",\"username\":\"OmniTools AC\"}";
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(8))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        com.omnitools.core.Sched.async(() -> {
            try {
                CLIENT.send(req, HttpResponse.BodyHandlers.discarding());
            } catch (Exception e) {
                Log.debug("AC webhook failed: " + e.getMessage());
            }
        });
    }

    private static String esc(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ");
    }
}
