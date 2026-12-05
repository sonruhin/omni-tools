package com.omnitools.ported;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.world.item.ItemStack;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Payment screens: choose a method, show the QR code ON THE SCREEN (a dialog), cancel button, card transfer screen.
 * QR modes (payaz.json qrMode): dialogmap = a map shown inside the dialog (sharp, needs no inventory slot), dialogtext = colored blocks as text
 * (works even if the map body does not show), item = the old map item in the inventory.
 */
final class PayUi {
    /** The payment a player has open right now (so the screen can be shown again and cancelled). */
    static final class Active {
        String title = "", url = "", provider = "", ref = "", qrText = "";
        long at = System.currentTimeMillis();
    }

    static final Map<UUID, Active> ACTIVE = new HashMap<>();
    static int qrSize = 192;

    private PayUi() {}

    private static String plain(String s) { return LegacyText.strip(LegacyText.normalize(s)); }

    // ================= choose a method =================
    static void methods(MinecraftServer sv, ServerPlayer p, Premium.Pack pk) {
        List<Runnable> opts = new ArrayList<>();
        Dlg.Spec s = new Dlg.Spec(pk.name);
        s.columns = 1;
        s.everyone = true;
        s.line("Pick how you want to pay for " + pk.name + " (" + NumFmt.fmt(pk.coins) + " " + plain(Premium.coinName) + "s).");
        if (Stripe.enabled && Stripe.running()) {
            opts.add(() -> { });
            Dlg.plain(s.button("International card (Stripe) - " + Premium.price(pk.cents), "Visa / Mastercard abroad, QR code", "light_purple", false, (v, pl, x) -> start(v, pl, pk, "stripe"))).width = 300;
        }
        if (PayAz.epointEnabled && Premium.aznOf(pk) > 0) {
            opts.add(() -> { });
            Dlg.plain(s.button("Epoint (Azerbaijan card) - " + Premium.aznPrice(Premium.aznOf(pk)), "Pay with a local bank card, QR code", "green", false, (v, pl, x) -> start(v, pl, pk, "epoint"))).width = 300;
        }
        if (PayAz.manualEnabled && Premium.aznOf(pk) > 0) {
            opts.add(() -> { });
            Dlg.plain(s.button("Card transfer - " + Premium.aznPrice(Premium.aznOf(pk)), "Send money to a card, an operator confirms", "yellow", false, (v, pl, x) -> start(v, pl, pk, "manual"))).width = 300;
        }
        if (opts.isEmpty()) {
            Dlg.notice(sv, p, "Payment", "No payment method is open for this pack yet. Tell an operator.", (v, pl, x) -> PremiumUi.packs(v, pl));
            return;
        }
        if (opts.size() == 1) { // only one way: go straight to it
            if (Stripe.enabled && Stripe.running()) start(sv, p, pk, "stripe");
            else if (PayAz.epointEnabled && Premium.aznOf(pk) > 0) start(sv, p, pk, "epoint");
            else start(sv, p, pk, "manual");
            return;
        }
        s.exit("Back", (v, pl, x) -> PremiumUi.packs(v, pl));
        Dlg.show(sv, p, s);
    }

    private static void start(MinecraftServer sv, ServerPlayer p, Premium.Pack pk, String how) {
        cancelQuiet(sv, p); // a new payment replaces an unfinished one
        String err = how.equals("stripe") ? Stripe.buyCoins(sv, p, pk) : how.equals("epoint") ? PayAz.startEpoint(sv, p, pk) : PayAz.startManual(sv, p, pk);
        if (err != null) {
            Dlg.notice(sv, p, "Payment", err, (v, pl, x) -> PremiumUi.packs(v, pl));
            return;
        }
        if (!how.equals("manual")) Dlg.notice(sv, p, "Payment", "Creating your payment page... the QR code opens in a moment.", null);
    }

    // ================= the QR screen =================
    /** Opens the QR screen. qrText = what the QR holds (null = the url itself). */
    static void showQr(MinecraftServer sv, ServerPlayer p, String title, String url, String provider, String ref, String qrText) {
        Active a = new Active();
        a.title = title;
        a.url = url;
        a.provider = provider;
        a.ref = ref;
        a.qrText = qrText == null ? url : qrText;
        ACTIVE.put(Mc.uuid(p), a);
        MapQr.removeAll(sv, p);
        screen(sv, p, a);
        if (Bedrock.is(p)) Mc.tell(p, OmniCommand.P + "\u00a7ePay here (copy this link into your phone browser): \u00a7f" + url);
        JsonObject click = new JsonObject();
        click.addProperty("action", "open_url");
        click.addProperty("url", url);
        JsonObject t = new JsonObject();
        t.addProperty("text", "[ Open payment page ]");
        t.addProperty("color", "aqua");
        t.addProperty("underlined", true);
        t.add("click_event", click);
        Mc.consoleExec(sv, "tellraw " + Mc.nameOf(p) + " " + Snbt.nullToEmpty(t));
    }

    static void screen(MinecraftServer sv, ServerPlayer p, Active a) {
        Dlg.Spec s = new Dlg.Spec("Payment");
        s.columns = 1;
        s.everyone = true;
        s.line("\u00a7e" + a.title);
        s.line("Scan the code with your phone camera. The window can stay open: your " + plain(Premium.coinName) + "s arrive by themselves.");
        String mode = PayAz.qrMode.equals("item") ? "item" : "dialogtext";
        boolean shown = false;
        if (mode.equals("dialogmap")) { // kept for tests only: not selectable any more
            int id = MapQr.forDialog(sv, p, a.qrText);
            if (id > 0) {
                JsonObject item = new JsonObject();
                item.addProperty("id", "minecraft:filled_map");
                item.addProperty("count", 1);
                JsonObject comps = new JsonObject();
                comps.addProperty("minecraft:map_id", id);
                item.add("components", comps);
                JsonObject b = new JsonObject();
                b.addProperty("type", "minecraft:item");
                b.add("item", item);
                b.addProperty("show_decorations", false);
                b.addProperty("show_tooltip", false);
                b.addProperty("width", Math.max(64, Math.min(256, qrSize)));
                b.addProperty("height", Math.max(64, Math.min(256, qrSize)));
                s.body(b);
                shown = true;
            } else mode = "dialogtext";
        }
        if (!shown && mode.equals("dialogtext")) {
            s.raw(qrComponent(a.qrText), 420);
            shown = true;
        }
        if (!shown) { // "item": the map goes into the inventory like before
            ItemStack map = MapQr.make(sv, p, a.qrText, "Pay", null);
            if (map != null && Mc.give(p, map)) s.line("A QR map is in your inventory: hold it and scan it.");
            else s.line("\u00a7cThe QR code could not be made. Use the link in the chat.");
        }
        s.button("Cancel payment", "Stops this payment. Nothing is charged.", "red", false, (v, pl, x) -> {
            cancel(v, pl);
            PremiumUi.packs(v, pl);
        });
        s.exit("Close (the payment stays valid)", null);
        Dlg.show(sv, p, s);
    }

    /** Colored blocks: one block per QR module, white margin nullToEmpty 2 modules. Shadow is switched off so the blocks join. */
    static JsonElement qrComponent(String text) {
        Qr q = Qr.encode(text, 0);
        int m = 2, n = q.size + 2 * m;
        JsonArray arr = new JsonArray();
        arr.add("");
        for (int y = 0; y < n; y++) {
            int x = 0;
            while (x < n) {
                boolean dark = isDark(q, x - m, y - m);
                int e = x;
                while (e < n && isDark(q, e - m, y - m) == dark) e++;
                JsonObject r = new JsonObject();
                r.addProperty("text", "\u2588".repeat(e - x));
                r.addProperty("color", dark ? "#000000" : "#FFFFFF");
                r.addProperty("shadow_color", 0);
                arr.add(r);
                x = e;
            }
            if (y < n - 1) arr.add("\n");
        }
        return arr;
    }

    private static boolean isDark(Qr q, int x, int y) { return x >= 0 && y >= 0 && x < q.size && y < q.size && q.dark[y][x]; }

    // ================= cancel / finish =================
    static void cancel(MinecraftServer sv, ServerPlayer p) {
        if (!cancelQuiet(sv, p)) {
            Mc.tell(p, OmniCommand.P + "\u00a7eYou have no open payment.");
            return;
        }
        Mc.tell(p, OmniCommand.P + "\u00a7aPayment cancelled. Nothing was charged.");
    }

    private static boolean cancelQuiet(MinecraftServer sv, ServerPlayer p) {
        Active a = ACTIVE.remove(Mc.uuid(p));
        MapQr.removeAll(sv, p);
        for (Coins.Pend o : Coins.PENDING.values()) {
            if (o.player.equals(Mc.uuid(p)) && (o.status.equals("open")) && (a != null && o.id.equals(a.ref) || o.provider.equals("manual"))) {
                o.status = "cancelled";
            }
        }
        if (a == null) return false;
        if (a.provider.equals("stripe")) Stripe.expire(a.ref);
        Coins.saveIfDirty();
        Coins.save();
        return true;
    }

    /** A payment was confirmed: the QR screen is closed. */
    static void finished(MinecraftServer sv, ServerPlayer p) {
        Active a = ACTIVE.remove(Mc.uuid(p));
        MapQr.removeAll(sv, p);
        if (a != null) Mc.consoleExec(sv, "dialog clear " + Mc.nameOf(p));
    }

    // ================= card transfer =================
    static void manualScreen(MinecraftServer sv, ServerPlayer p, Coins.Pend o) {
        Dlg.Spec s = new Dlg.Spec("Card transfer");
        s.columns = 1;
        s.everyone = true;
        s.line("\u00a7eSend \u00a7f" + Premium.aznPrice(o.amount) + "\u00a7e for " + NumFmt.fmt(o.coins) + " " + plain(Premium.coinName) + "s to:");
        for (String l : PayAz.CARD_LINES) s.line("\u00a7f" + l);
        s.line("\u00a7eWrite this code in the transfer note: \u00a7a" + o.code);
        if (o.status.equals("waiting")) s.line("\u00a77Waiting for an operator to confirm your transfer...");
        else {
            Dlg.plain(s.button("I have paid", "Tells the operators to check their bank", "green", false, (v, pl, x) -> {
                PayAz.markPaid(v, pl, o);
                manualScreen(v, pl, o);
            })).width = 300;
        }
        Dlg.plain(s.button("Cancel", "Cancel this transfer", "red", false, (v, pl, x) -> {
            if (o.status.equals("open")) o.status = "cancelled";
            Coins.save();
            PremiumUi.packs(v, pl);
        })).width = 300;
        s.exit("Close", null);
        Dlg.show(sv, p, s);
    }

    /** Operator screen: transfers that wait for a confirmation. */
    static void pending(MinecraftServer sv, ServerPlayer p) {
        if (!DlgMain.isOp(p)) return;
        Dlg.Spec s = new Dlg.Spec("Card transfers");
        s.columns = 1;
        int n = 0;
        for (Coins.Pend o : new ArrayList<>(Coins.PENDING.values())) {
            if (!o.provider.equals("manual") || !(o.status.equals("waiting") || o.status.equals("open"))) continue;
            n++;
            final String id = o.id;
            s.line((o.status.equals("waiting") ? "\u00a7aSAYS PAID " : "\u00a77open ") + "\u00a7f" + o.name + " \u00a78| " + Premium.aznPrice(o.amount) + " | code " + o.code + " | " + NumFmt.fmt(o.coins) + " coins");
            Dlg.plain(s.button("Confirm " + o.name + " (" + o.code + ")", "The money is on the card: give the coins", "green", true, (v, pl, x) -> {
                String err = PayAz.approve(v, id, Mc.nameOf(pl));
                if (err != null) Mc.tell(pl, OmniCommand.P + "\u00a7c" + err);
                pending(v, pl);
            })).width = 300;
            Dlg.plain(s.button("Reject " + o.name, "", "red", true, (v, pl, x) -> {
                PayAz.reject(id);
                pending(v, pl);
            })).width = 300;
        }
        if (n == 0) s.line("No transfers are waiting.");
        s.exit("Back", (v, pl, x) -> PremiumEditor.home(v, pl));
        Dlg.show(sv, p, s);
    }
}
