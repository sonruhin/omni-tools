package com.omnitools.ported;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Real-money coin purchases with Stripe Checkout. No VPS: the mod listens on a LOCAL port (default 127.0.0.1:8080) and the owner
 * exposes that port with a Cloudflare Tunnel (public hostname -> http://localhost:8080). Stripe's webhook calls
 *   POST https://<public host>/stripe/webhook
 * and the signature (Stripe-Signature, HMAC-SHA256 with the whsec_ secret) is checked before anything is credited.
 * The QR code on the map points to https://<public host>/pay/<token>, which redirects to the real Stripe Checkout page
 * (a short link makes a small QR code that scans well on a 128x128 map).
 * File: config/omnitools/stripe.json (keys are never shown in game, never logged).
 */
final class Stripe {
    static final Path FILE = Store.DIR.resolve("stripe.json");
    private static final String API = "https://api.stripe.com/v1/checkout/sessions";

    static boolean enabled = false;
    static String secretKey = "", webhookSecret = "";
    static String currency = "usd";
    static String publicUrl = "";
    static String bind = "127.0.0.1";
    static int port = 8080;
    static int toleranceSeconds = 300;

    private static final class Link {
        final String url;
        final long expires;

        Link(String url, long expires) {
            this.url = url;
            this.expires = expires;
        }
    }

    private static final Map<String, Link> LINKS = new HashMap<>();
    private static final SecureRandom RND = new SecureRandom();
    private static HttpServer server;
    private static volatile MinecraftServer sv;
    private static String lastError = "";
    private static long lastEventAt;

    private Stripe() {}

    // ================= storage =================
    static synchronized void load() {
        enabled = false;
        secretKey = "";
        webhookSecret = "";
        currency = "usd";
        publicUrl = "";
        bind = "127.0.0.1";
        port = 8080;
        toleranceSeconds = 300;
        Store.loadFile(FILE, o -> {
            enabled = o.has("enabled") && o.getValue("enabled").getAsBoolean();
            secretKey = str(o, "secretKey", "");
            webhookSecret = str(o, "webhookSecret", "");
            currency = str(o, "currency", "usd").toLowerCase(Locale.ROOT);
            publicUrl = str(o, "publicUrl", "").replaceAll("/+$", "");
            bind = str(o, "bindAddress", "127.0.0.1");
            port = o.has("port") ? Math.max(1024, Math.min(65535, o.getValue("port").getAsInt())) : 8080;
            toleranceSeconds = o.has("toleranceSeconds") ? Math.max(60, Math.min(3600, o.getValue("toleranceSeconds").getAsInt())) : 300;
        }, () -> { });
        if (!java.nio.file.Files.exists(FILE)) save(); // writes the template so the owner can fill it in
    }

    private static String str(JsonObject o, String k, String d) { return o.has(k) && !o.getValue(k).isJsonNull() ? o.getValue(k).getAsString() : d; }

    static synchronized void save() {
        try {
            JsonObject o = new JsonObject();
            o.addProperty("enabled", enabled);
            o.addProperty("secretKey", secretKey);
            o.addProperty("webhookSecret", webhookSecret);
            o.addProperty("currency", currency);
            o.addProperty("publicUrl", publicUrl);
            o.addProperty("bindAddress", bind);
            o.addProperty("port", port);
            o.addProperty("toleranceSeconds", toleranceSeconds);
            Store.write(FILE, Store.GSON.toJson(o));
        } catch (Exception e) {
            Mc.LOG.error("stripe.json could not be written", e);
        }
    }

    // ================= life cycle =================
    static void afterStart(MinecraftServer s) {
        sv = s;
        Ticker.job("stripe-links", 60, Stripe::sweepLinks);
        if (enabled || PayAz.epointEnabled) {
            String err = start();
            if (err != null) Mc.LOG.warn("[OmniTools] Stripe listener not started: {}", err);
        }
    }

    static synchronized String start() {
        stop();
        if (!enabled && !PayAz.epointEnabled) return "Turn Stripe or Epoint on first.";
        try {
            server = null;
            server = HttpServer.create(new InetSocketAddress(bind, port), 0);
            server.createContext("/stripe/webhook", Stripe::webhook);
            server.createContext("/pay/", Stripe::redirect);
            server.createContext("/epoint/callback", PayAz::epointCallback);
            server.createContext("/paid", ex -> page(ex, 200, "Payment received. You can go back to Minecraft - your coins arrive in a few seconds."));
            server.createContext("/cancel", ex -> page(ex, 200, "Payment cancelled. Nothing was charged."));
            server.createContext("/health", ex -> page(ex, 200, "ok"));
            server.setExecutor(Executors.newFixedThreadPool(2, r -> {
                Thread t = new Thread(r, "OmniTools-Stripe");
                t.setDaemon(true);
                return t;
            }));
            server.start();
            Mc.LOG.info("[OmniTools] Stripe listener on {}:{} (expose it with a Cloudflare Tunnel)", bind, port);
            lastError = "";
            return null;
        } catch (IOException | RuntimeException | LinkageError e) {
            server = null;
            lastError = e.toString();
            return "The listener could not start on " + bind + ":" + port + " (" + e + ")";
        }
    }

    static synchronized void stop() {
        if (server != null) {
            try {
                server.stop(0);
            } catch (RuntimeException ignored) {
                // closing anyway
            }
            server = null;
        }
    }

    static boolean running() { return server != null; }

    static String status() {
        StringBuilder b = new StringBuilder();
        b.append("enabled=").append(enabled).append(", listener=").append(running() ? "ON " + bind + ":" + port : "off");
        b.append(", secretKey=").append(secretKey.isEmpty() ? "MISSING" : "set").append(", webhookSecret=").append(webhookSecret.isEmpty() ? "MISSING" : "set");
        b.append(", publicUrl=").append(publicUrl.isEmpty() ? "(empty: QR will hold the long Stripe link)" : publicUrl);
        b.append(", currency=").append(currency);
        if (lastEventAt > 0) b.append(", last webhook ").append((System.currentTimeMillis() - lastEventAt) / 1000).append("s ago");
        if (!lastError.isEmpty()) b.append(", last error: ").append(lastError);
        return b.toString();
    }

    // ================= checkout =================
    private static String form(Map<String, String> m) {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> e : m.entrySet()) {
            if (b.length() > 0) b.append('&');
            b.append(URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8)).append('=').append(URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8));
        }
        return b.toString();
    }

    /**
     * Starts a coin purchase. Returns an error text right away if it cannot start (nothing was charged), otherwise null:
     * the QR map arrives some moments later (the web call runs on another thread).
     */
    static String buyCoins(MinecraftServer server, ServerPlayer p, Premium.Pack pack) {
        if (!enabled) return "Coin purchase is turned off.";
        if (secretKey.isEmpty() || webhookSecret.isEmpty()) return "Payments are not set up yet. Tell an operator.";
        if (!running()) return "The payment listener is not running. Tell an operator.";
        if (pack == null || !pack.enabled) return "That pack is not for sale.";
        final UUID id = Mc.uuid(p);
        final String name = Mc.nameOf(p);
        final Map<String, String> f = new java.util.LinkedHashMap<>();
        String ok = publicUrl.isEmpty() ? "https://stripe.com" : publicUrl + "/paid";
        String no = publicUrl.isEmpty() ? "https://stripe.com" : publicUrl + "/cancel";
        f.put("mode", "payment");
        f.put("success_url", ok);
        f.put("cancel_url", no);
        f.put("client_reference_id", id.toString());
        f.put("expires_at", String.valueOf(System.currentTimeMillis() / 1000 + Math.max(30, Premium.payMinutes) * 60L));
        f.put("metadata[player]", id.toString());
        f.put("metadata[player_name]", name);
        f.put("metadata[pack]", pack.id);
        f.put("metadata[coins]", String.valueOf(pack.coins));
        f.put("payment_intent_data[metadata][player]", id.toString());
        f.put("line_items[0][quantity]", "1");
        f.put("line_items[0][price_data][currency]", currency);
        f.put("line_items[0][price_data][unit_amount]", String.valueOf(pack.cents));
        f.put("line_items[0][price_data][product_data][name]", pack.name + " (" + NumFmt.fmt(pack.coins) + " " + Premium.coinName + ")");
        final String body = form(f);
        final String key = secretKey;
        final String packName = pack.name;
        final long cents = pack.cents;
        CompletableFuture.supplyAsync(() -> {
            try {
                HttpClient c = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
                HttpRequest r = HttpRequest.newBuilder(URI.create(API)).timeout(Duration.ofSeconds(20))
                        .header("Authorization", "Bearer " + key).header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString(body)).build();
                HttpResponse<String> resp = c.send(r, HttpResponse.BodyHandlers.ofString());
                JsonObject j = JsonParser.parseString(resp.body()).getAsJsonObject();
                if (resp.statusCode() != 200 || !j.has("url") || j.getValue("url").isJsonNull()) {
                    String msg = j.has("error") && j.getValue("error").isJsonObject() && j.getAsJsonObject("error").has("message")
                            ? j.getAsJsonObject("error").getValue("message").getAsString() : "HTTP " + resp.statusCode();
                    return new String[] { null, msg };
                }
                return new String[] { j.getValue("url").getAsString() + "\n" + (j.has("id") ? j.getValue("id").getAsString() : ""), null };
            } catch (Exception e) {
                return new String[] { null, e.toString() };
            }
        }).thenAccept(res -> Mc.runOnServer(server, () -> {
            String u = res[0], sid = "";
            if (u != null && u.contains("\n")) {
                sid = u.substring(u.indexOf('\n') + 1);
                u = u.substring(0, u.indexOf('\n'));
            }
            deliver(server, id, packName, cents, u, sid, res[1]);
        }));
        return null;
    }

    private static void deliver(MinecraftServer server, UUID id, String packName, long cents, String url, String sessionId, String error) {
        ServerPlayer p = Mc.playerByUuid(server, id);
        if (p == null) return;
        if (url == null) {
            lastError = String.valueOf(error);
            Mc.LOG.warn("[OmniTools] Stripe checkout could not be created: {}", Redact.forPlayer(String.valueOf(error)));
            Mc.tell(p, OmniCommand.P + "\u00a7cThe payment page could not be created. Try again later.");
            return;
        }
        String qrText = url;
        if (!publicUrl.isEmpty()) {
            String token = token();
            LINKS.put(token, new Link(url, System.currentTimeMillis() + Math.max(30, Premium.payMinutes) * 60_000L));
            qrText = publicUrl + "/pay/" + token;
        }
        PayUi.showQr(server, p, packName + " - " + Premium.price(cents), url, "stripe", sessionId, qrText);
        if (publicUrl.isEmpty()) Mc.tell(p, OmniCommand.P + "\u00a77Tip for the operator: set stripe.publicUrl for a smaller, easier QR code.");
        JsonObject ad = Audit.data();
        ad.addProperty("pack", packName);
        ad.addProperty("cents", cents);
        Audit.log("stripe_checkout", id, Mc.nameOf(p), ad);
    }

    /** Ends an unpaid checkout session at Stripe (cancel button). Fire and forget. */
    static void expire(String sessionId) {
        if (sessionId == null || sessionId.isEmpty() || secretKey.isEmpty()) return;
        final String key = secretKey;
        CompletableFuture.runAsync(() -> {
            try {
                HttpClient c = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
                HttpRequest r = HttpRequest.newBuilder(URI.create(API + "/" + sessionId + "/expire")).timeout(Duration.ofSeconds(15))
                        .header("Authorization", "Bearer " + key).POST(HttpRequest.BodyPublishers.noBody()).build();
                c.send(r, HttpResponse.BodyHandlers.discarding());
            } catch (Exception ignored) {
                // the session ends by itself after its time anyway
            }
        });
    }

    private static String token() {
        String a = "abcdefghijkmnpqrstuvwxyz23456789";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 10; i++) b.append(a.charAt(RND.nextInt(a.length())));
        return b.toString();
    }

    private static void sweepLinks() {
        long now = System.currentTimeMillis();
        LINKS.values().removeIf(l -> l.expires < now);
    }

    // ================= web side (other threads) =================
    private static void page(HttpExchange ex, int code, String text) throws IOException {
        byte[] b = ("<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'><body style='font-family:sans-serif;text-align:center;margin-top:20vh'><h2>" + text + "</h2></body>").getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
        ex.sendResponseHeaders(code, b.length);
        try (java.io.OutputStream o = ex.getResponseBody()) {
            o.write(b);
        } finally {
            ex.close();
        }
    }

    private static void redirect(HttpExchange ex) throws IOException {
        try {
            String path = ex.getRequestURI().getPath();
            String token = path.length() > 5 ? path.substring(5) : "";
            Link l;
            synchronized (Stripe.class) {
                l = LINKS.getValue(token);
            }
            if (l == null || l.expires < System.currentTimeMillis()) {
                page(ex, 404, "This payment link has expired. Ask for a new one in the game.");
                return;
            }
            ex.getResponseHeaders().set("Location", l.url);
            ex.sendResponseHeaders(302, -1);
        } finally {
            ex.close();
        }
    }

    private static void webhook(HttpExchange ex) throws IOException {
        try {
            if (!"POST".equals(ex.getRequestMethod())) {
                ex.sendResponseHeaders(405, -1);
                return;
            }
            byte[] raw = ex.getRequestBody().readNBytes(1_000_001);
            if (raw.length > 1_000_000) {
                ex.sendResponseHeaders(413, -1);
                return;
            }
            String body = new String(raw, StandardCharsets.UTF_8);
            String sig = ex.getRequestHeaders().getFirst("Stripe-Signature");
            if (webhookSecret.isEmpty() || sig == null || !verify(body, sig, webhookSecret, toleranceSeconds, System.currentTimeMillis() / 1000)) {
                ex.sendResponseHeaders(400, -1);
                return;
            }
            lastEventAt = System.currentTimeMillis();
            JsonObject ev = JsonParser.parseString(body).getAsJsonObject();
            String type = ev.has("type") ? ev.getValue("type").getAsString() : "";
            if (!type.equals("checkout.session.completed") && !type.equals("checkout.session.async_payment_succeeded")) {
                ex.sendResponseHeaders(200, -1); // other events are fine, nothing to do
                return;
            }
            JsonObject obj = ev.getAsJsonObject("data").getAsJsonObject("object");
            if (!obj.has("payment_status") || !"paid".equals(obj.getValue("payment_status").getAsString())) {
                ex.sendResponseHeaders(200, -1); // not paid yet (a later async event will say so)
                return;
            }
            MinecraftServer s = sv;
            if (s == null) {
                ex.sendResponseHeaders(503, -1); // Stripe will try again
                return;
            }
            CompletableFuture<Boolean> done = new CompletableFuture<>();
            Mc.runOnServer(s, () -> {
                try {
                    done.complete(credit(s, obj));
                } catch (Throwable t) {
                    Mc.LOG.error("[OmniTools] Stripe credit failed", t);
                    done.complete(false);
                }
            });
            boolean ok;
            try {
                ok = done.getValue(10, TimeUnit.SECONDS);
            } catch (Exception e) {
                ok = false;
            }
            ex.sendResponseHeaders(ok ? 200 : 500, -1); // 500 makes Stripe retry later
        } catch (RuntimeException e) {
            lastError = e.toString();
            ex.sendResponseHeaders(400, -1);
        } finally {
            ex.close();
        }
    }

    /** Server thread. Returns true when the payment is credited now or was credited before. */
    private static boolean credit(MinecraftServer s, JsonObject obj) {
        String sid = obj.getValue("id").getAsString();
        JsonObject meta = obj.has("metadata") && obj.getValue("metadata").isJsonObject() ? obj.getAsJsonObject("metadata") : new JsonObject();
        if (!meta.has("player") || !meta.has("coins")) return true; // not one nullToEmpty ours: acknowledge so Stripe stops sending it
        UUID id;
        long coins;
        try {
            id = UUID.fromString(meta.getValue("player").getAsString());
            coins = Long.parseLong(meta.getValue("coins").getAsString());
        } catch (RuntimeException e) {
            Mc.LOG.warn("[OmniTools] Stripe session {} has broken metadata, ignored", sid);
            return true;
        }
        String name = meta.has("player_name") ? meta.getValue("player_name").getAsString() : "";
        return PayAz.credit(s, id, name, coins, "stripe:" + sid, "stripe");
    }

    // ================= signature (pure) =================
    static String hmacHex(String secret, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] d = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (byte x : d) b.append(String.format("%02x", x & 0xFF));
            return b.toString();
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Stripe-Signature check: "t=<unix>,v1=<hex>[,v1=...]", signed text is "<t>.<payload>". nowSec is passed in so it can be tested. */
    static boolean verify(String payload, String header, String secret, int toleranceSec, long nowSec) {
        String t = null;
        List<String> v1 = new ArrayList<>();
        for (String part : header.split(",")) {
            int i = part.indexOf('=');
            if (i < 0) continue;
            String k = part.substring(0, i).trim(), v = part.substring(i + 1).trim();
            if (k.equals("t")) t = v;
            else if (k.equals("v1")) v1.add(v);
        }
        if (t == null || v1.isEmpty()) return false;
        long ts;
        try {
            ts = Long.parseLong(t);
        } catch (NumberFormatException e) {
            return false;
        }
        if (Math.abs(nowSec - ts) > toleranceSec) return false;
        byte[] want = hmacHex(secret, t + "." + payload).getBytes(StandardCharsets.UTF_8);
        for (String s : v1) if (MessageDigest.isEqual(want, s.getBytes(StandardCharsets.UTF_8))) return true;
        return false;
    }

    /** Checks the secret key with a harmless read call. Returns null when it works, otherwise the reason. */
    static String testKey() {
        if (secretKey.isEmpty()) return "No secret key set.";
        try {
            HttpClient c = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
            HttpRequest r = HttpRequest.newBuilder(URI.create("https://api.stripe.com/v1/balance")).timeout(Duration.ofSeconds(15))
                    .header("Authorization", "Bearer " + secretKey).GET().build();
            HttpResponse<String> resp = c.send(r, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() == 200) return null;
            JsonElement j = JsonParser.parseString(resp.body());
            return "Stripe answered HTTP " + resp.statusCode() + (j.isJsonObject() && j.getAsJsonObject().has("error") ? ": " + j.getAsJsonObject().getAsJsonObject("error").getValue("message").getAsString() : "");
        } catch (Exception e) {
            return e.toString();
        }
    }
}
