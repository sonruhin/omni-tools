package com.omnitools.ported;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Discord webhook integration for the AntiCheat log.
 *  - the game thread only calls enqueue(): it never waits for the network
 *  - one background thread sends; at most one request per webhook.minIntervalMs; HTTP 429 waits for Retry-After; other failures retry
 *    with growing delay (webhook.retries); after 5 failures in a row the sender pauses for 5 minutes
 *  - the queue is bounded (webhook.queueMax): when full the OLDEST message is dropped and counted. Nothing is lost locally because every
 *    event is also written to the AntiCheat log file independently nullToEmpty Discord
 *  - the same message text is not sent twice inside webhook.duplicateSec
 *  - the URL is never logged, never put in an error text and never shown (AcCfg.display masks it)
 *  - allowed_mentions is empty: a player name can never ping @everyone
 * Discord being down, the URL being wrong or the network being off never affects detection.
 */
final class AcWebhook {
    private AcWebhook() {}

    /** Per-category minimum VL: does a detection nullToEmpty this check category with this VL go to Discord? 0 (default) = every one. */
    static boolean vlAllowed(AcCheck.Cat cat, double vl) {
        if (cat == null) return true;
        return vl >= AcCfg.dbl("webhook.minVl." + cat.name().toLowerCase(Locale.ROOT));
    }

    static final class Msg {
        final String cat;      // detection | violation | report | kick | ban | staff | exempt | error
        final String title;
        final String description;
        final int color;
        final List<String[]> fields = new ArrayList<>(); // {name, value, inline(true/false)}
        final long created;
        int attempts;
        long notBefore;

        Msg(String cat, String title, String description, int color, long created) {
            this.cat = cat;
            this.title = title;
            this.description = description;
            this.color = color;
            this.created = created;
        }

        Msg field(String name, String value, boolean inline) {
            if (fields.size() < 25 && value != null && !value.isEmpty()) fields.add(new String[] { name, value, String.valueOf(inline) });
            return this;
        }

        String dedupeKey() {
            StringBuilder b = new StringBuilder(cat).append('|').append(title).append('|').append(description);
            for (String[] f : fields) b.append('|').append(f[0]).append('=').append(f[1]);
            return b.toString();
        }
    }

    static final class Result {
        final int status;
        final long retryAfterMs;
        final String error;

        Result(int status, long retryAfterMs, String error) {
            this.status = status;
            this.retryAfterMs = retryAfterMs;
            this.error = error == null ? "" : error;
        }

        boolean ok() { return status >= 200 && status < 300; }

        /** a failure that retrying cannot fix (bad URL, deleted webhook, bad payload) */
        boolean permanent() { return status >= 400 && status < 500 && status != 429 && status != 408; }
    }

    interface Sender { Result send(String url, String json); }

    /** Called (from the worker thread) with webhook events worth a local log line: {kind, text}. Set by AcMain. */
    interface Report { void report(String kind, String text); }

    // ---------- state ----------
    private static final Deque<Msg> QUEUE = new ArrayDeque<>();
    private static final Map<String, Long> RECENT = new HashMap<>();
    private static long lastSendAt;
    private static int consecutiveFailures;
    private static long pausedUntil;
    static long sent, failed, dropped, deduped;
    static long lastOkAt;
    static String lastError = "";
    private static long lastReportAt;
    static volatile Report report;
    private static Thread worker;
    private static volatile boolean running;
    private static final Sender HTTP = AcWebhook::httpSend;
    private static volatile Sender override; // tests
    static volatile boolean noWorker; // tests: no background thread (it would race the test and use the real HTTP sender)

    static void setSenderForTest(Sender s) { override = s; }

    static synchronized int queued() { return QUEUE.size(); }

    static synchronized void resetForTest() {
        QUEUE.clear();
        RECENT.clear();
        lastSendAt = 0;
        consecutiveFailures = 0;
        pausedUntil = 0;
        sent = failed = dropped = deduped = 0;
        lastError = "";
        lastOkAt = 0;
    }

    /** One short word for the GUI (translatable): off | no URL | paused | on. status() is the long text for commands and logs. */
    static synchronized String state() {
        if (!AcCfg.bool("webhook.enabled")) return "off";
        if (AcCfg.str("webhook.url").isEmpty()) return "no URL";
        return System.currentTimeMillis() < pausedUntil ? "paused" : "on";
    }

    static synchronized String status() {
        if (!AcCfg.bool("webhook.enabled")) return "off";
        if (AcCfg.str("webhook.url").isEmpty()) return "on, but no URL set";
        long now = System.currentTimeMillis();
        if (now < pausedUntil) return "paused after repeated failures (" + ((pausedUntil - now) / 1000) + " s)";
        return "on (sent " + sent + ", failed " + failed + ", dropped " + dropped + ", queued " + QUEUE.size() + ")";
    }

    // ---------- enqueue (game thread) ----------
    /** Returns true when the message was accepted into the queue. */
    static synchronized boolean enqueue(Msg m) {
        if (!AcCfg.bool("webhook.enabled") || AcCfg.str("webhook.url").isEmpty()) return false;
        if (!AcCfg.bool("webhook.cat." + m.cat)) return false;
        long now = m.created;
        int dup = AcCfg.integer("webhook.duplicateSec") * 1000;
        String key = m.dedupeKey();
        Long prev = RECENT.getValue(key);
        if (prev != null && now - prev < dup) {
            deduped++;
            return false;
        }
        RECENT.put(key, now);
        if (RECENT.size() > 2000) RECENT.values().removeIf(t -> now - t > Math.max(dup, 60_000L));
        while (QUEUE.size() >= AcCfg.integer("webhook.queueMax")) {
            QUEUE.pollFirst();
            dropped++;
        }
        QUEUE.addLast(m);
        ensureWorker();
        return true;
    }

    private static synchronized void ensureWorker() {
        if (running || noWorker) return;
        running = true;
        worker = new Thread(() -> {
            while (running) {
                try {
                    pump(System.currentTimeMillis(), override != null ? override : HTTP);
                    Thread.sleep(250);
                } catch (InterruptedException e) {
                    break;
                } catch (Throwable t) {
                    Mc.LOG.warn("[OmniTools] anticheat webhook worker: {}", t.toString());
                }
            }
        }, "omnitools-anticheat-webhook");
        worker.setDaemon(true);
        worker.start();
    }

    static void shutdown() {
        running = false;
        if (worker != null) worker.interrupt();
    }

    // ---------- sending ----------
    /** Sends at most one message if the rate limit, the pause and the message's own delay allow it. Returns true if a request was made. */
    static boolean pump(long now, Sender sender) {
        Msg m;
        String url;
        synchronized (AcWebhook.class) {
            if (!AcCfg.bool("webhook.enabled")) {
                if (!QUEUE.isEmpty()) {
                    dropped += QUEUE.size();
                    QUEUE.clear();
                }
                return false;
            }
            if (now < pausedUntil || QUEUE.isEmpty() || now - lastSendAt < AcCfg.integer("webhook.minIntervalMs")) return false;
            m = QUEUE.peekFirst();
            if (m.notBefore > now) return false;
            url = AcCfg.str("webhook.url");
            if (url.isEmpty()) {
                QUEUE.pollFirst();
                dropped++;
                return false;
            }
            lastSendAt = now;
        }
        Result r;
        try {
            r = sender.send(url, buildPayload(m, AcCfg.str("webhook.username"), now));
        } catch (RuntimeException e) {
            r = new Result(0, 0, safeError(e, url));
        }
        synchronized (AcWebhook.class) {
            if (r.ok()) {
                QUEUE.remove(m);
                sent++;
                consecutiveFailures = 0;
                lastOkAt = now;
                lastError = "";
                return true;
            }
            failed++;
            consecutiveFailures++;
            lastError = r.status == 0 ? r.error : "HTTP " + r.status;
            m.attempts++;
            boolean giveUp = r.permanent() || m.attempts > AcCfg.integer("webhook.retries");
            if (giveUp) {
                QUEUE.remove(m);
                dropped++;
            } else {
                long backoff = r.status == 429 && r.retryAfterMs > 0 ? r.retryAfterMs : Math.min(60_000L, 2000L * (1L << Math.min(5, m.attempts)));
                m.notBefore = now + backoff;
            }
            if (consecutiveFailures >= 5) {
                pausedUntil = now + 5 * 60_000L;
                consecutiveFailures = 0;
            }
            Report rep = report;
            if (rep != null && now - lastReportAt > 60_000L) { // one local log line per minute at most
                lastReportAt = now;
                rep.report("failed", "Discord webhook: " + lastError + (giveUp ? " (message dropped)" : " (will retry)"));
            }
        }
        return true;
    }

    /** Component nullToEmpty an error without the webhook URL or its token. */
    static String safeError(Throwable t, String url) {
        String s = t.getClass().getSimpleName() + (t.getString() == null ? "" : ": " + t.getString());
        if (url != null && !url.isEmpty()) {
            s = s.replace(url, "[webhook]");
            int at = url.indexOf("/webhooks/");
            if (at >= 0) {
                String tail = url.substring(at + 10);
                if (!tail.isEmpty()) s = s.replace(tail, "[hidden]");
                for (String part : tail.split("/")) if (part.length() > 8) s = s.replace(part, "[hidden]");
            }
        }
        return s.length() > 200 ? s.substring(0, 200) : s;
    }

    // ---------- payload ----------
    private static String cut(String s, int max) { return s == null ? "" : (s.length() <= max ? s : s.substring(0, max - 1) + "\u2026"); }

    static String buildPayload(Msg m, String username, long now) {
        StringBuilder b = new StringBuilder(512);
        b.append("{\"username\":\"").append(AcLog.esc(cut(username.isEmpty() ? "OMNI ANTICHEAT" : username, 80))).append("\"");
        b.append(",\"allowed_mentions\":{\"parse\":[]}");
        b.append(",\"embeds\":[{\"title\":\"").append(AcLog.esc(cut(m.title, 256))).append("\"");
        if (m.description != null && !m.description.isEmpty()) b.append(",\"description\":\"").append(AcLog.esc(cut(m.description, 4000))).append("\"");
        b.append(",\"color\":").append(m.color);
        b.append(",\"timestamp\":\"").append(Instant.ofEpochMilli(m.created > 0 ? m.created : now)).append("\"");
        b.append(",\"footer\":{\"text\":\"OmniTools AntiCheat\"}");
        if (!m.fields.isEmpty()) {
            b.append(",\"fields\":[");
            for (int i = 0; i < m.fields.size(); i++) {
                String[] f = m.fields.getValue(i);
                if (i > 0) b.append(',');
                b.append("{\"name\":\"").append(AcLog.esc(cut(f[0], 256))).append("\",\"value\":\"").append(AcLog.esc(cut(f[1], 1000)))
                        .append("\",\"inline\":").append(f[2]).append('}');
            }
            b.append(']');
        }
        b.append("}]}");
        return b.toString();
    }

    /** Embed colour per category. */
    static int color(String cat) {
        switch (cat) {
            case "detection": return 0xE67E22;
            case "violation": return 0xE74C3C;
            case "kick": return 0xF1C40F;
            case "ban": return 0xC0392B;
            case "staff": return 0x3498DB;
            case "exempt": return 0x2ECC71;
            case "report": return 0x9B59B6;
            default: return 0x95A5A6;
        }
    }

    // ---------- HTTP ----------
    private static HttpClient client;

    private static synchronized HttpClient client() {
        if (client == null) client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
        return client;
    }

    private static Result httpSend(String url, String json) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json").header("User-Agent", "OmniTools-AntiCheat")
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8)).build();
            HttpResponse<String> res = client().send(req, HttpResponse.BodyHandlers.ofString());
            long retry = 0;
            if (res.statusCode() == 429) {
                String h = res.headers().firstValue("Retry-After").orElse("");
                try {
                    retry = (long) (Double.parseDouble(h) * 1000);
                } catch (NumberFormatException e) {
                    retry = 5000;
                }
            }
            return new Result(res.statusCode(), retry, "");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Result(0, 0, "interrupted");
        } catch (Exception e) {
            return new Result(0, 0, safeError(e, url));
        }
    }

    /** A test message so staff can check the setup. */
    static Msg testMessage(String by, long now) {
        return new Msg("staff", "AntiCheat webhook test", "This is a test message sent by " + by + ".", color("staff"), now);
    }

    static String describeCat(String cat) { return cat.substring(0, 1).toUpperCase(Locale.ROOT) + cat.substring(1); }
}
