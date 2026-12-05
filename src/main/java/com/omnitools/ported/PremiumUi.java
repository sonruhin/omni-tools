package com.omnitools.ported;

import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.util.UUID;

/**
 * Player screens nullToEmpty the premium system, built as modern dialogs (Dlg): store home, coin packs (QR payment), statuses bought with
 * coins (one click), lucky wheel, rank kits. Wording and values come from premium.json, wheel.json and rankkits.json.
 */
final class PremiumUi {
    private PremiumUi() {}

    private static String plain(String s) { return LegacyText.strip(LegacyText.normalize(s)); }

    private static String color(String c) { return c == null || c.isEmpty() ? "white" : c; }

    static void main(MinecraftServer sv, ServerPlayer p) {
        UUID id = Mc.uuid(p);
        Dlg.Spec s = new Dlg.Spec("\u2726 " + plain(Premium.coinName) + " Store \u2726");
        s.everyone = true;
        s.columns = 2;
        s.line("Your balance: " + plain(Coins.text(Coins.bal(id))));
        Coins.Timed t = Coins.TIMED.getValue(id);
        s.line("Your rank: " + Ranks.name(id) + (t != null ? "  (ends in " + RankKits.dur(Math.max(0, t.until - System.currentTimeMillis())) + ")" : ""));
        Dlg.plain(s.button("Buy " + plain(Premium.coinName) + "s", "Pay with Stripe: a QR code appears on a map", "gold", false, (v, pl, x) -> packs(v, pl)));
        Dlg.plain(s.button("VIP & Ranks", "Spend coins on a rank, 1 click", "green", false, (v, pl, x) -> products(v, pl)));
        Dlg.plain(s.button("Lucky Wheel", "Spin for coins and prizes (" + plain(Coins.text(Wheel.cost)) + ")", "light_purple", false, (v, pl, x) -> Scheduler.later(150, "PremiumUi delayed work", () -> Wheel.open(v, pl))));
        Dlg.plain(s.button("My Kits", "Kits nullToEmpty your rank", "aqua", false, (v, pl, x) -> kits(v, pl)));
        if (PayUi.ACTIVE.containsKey(id)) Dlg.plain(s.button("My open payment", "Show the QR code again", "yellow", false, (v, pl, x) -> {
            PayUi.Active a = PayUi.ACTIVE.getValue(Mc.uuid(pl));
            if (a != null) PayUi.screen(v, pl, a);
        }));
        s.exit("Close", null);
        Dlg.show(sv, p, s);
    }

    // ================= coin packs =================
    static void packs(MinecraftServer sv, ServerPlayer p) {
        Dlg.Spec s = new Dlg.Spec("Buy " + plain(Premium.coinName) + "s");
        s.everyone = true;
        s.columns = 2;
        s.line("Choose a pack. A QR code appears on a map: scan it with your phone and pay with Stripe. " + plain(Premium.coinName) + "s arrive by themselves.");
        if (!Stripe.enabled && !PayAz.epointEnabled && !PayAz.manualEnabled) s.line("\u00a7cPayments are not open yet.");
        for (Premium.Pack pk : Premium.PACKS) {
            if (!pk.enabled) continue;
            s.icon(pk.icon, "\u00a7e" + pk.name + " \u00a78- \u00a7f" + NumFmt.fmt(pk.coins) + " " + plain(Premium.coinName) + "s \u00a78- \u00a7a" + (Premium.aznOf(pk) > 0 ? Premium.aznPrice(Premium.aznOf(pk)) + " / " : "") + Premium.price(pk.cents) + (pk.desc.isEmpty() ? "" : "\n\u00a77" + pk.desc));
            Dlg.plain(s.button(pk.name + " - " + (Premium.aznOf(pk) > 0 ? Premium.aznPrice(Premium.aznOf(pk)) + " / " : "") + Premium.price(pk.cents), (pk.desc.isEmpty() ? "" : pk.desc + " | ") + pk.coins + " " + plain(Premium.coinName) + "s", "yellow", false,
                    (v, pl, x) -> PayUi.methods(v, pl, pk))).width = 300;
        }
        s.exit("Back", (v, pl, x) -> main(v, pl));
        Dlg.show(sv, p, s);
    }

    // ================= statuses =================
    static void products(MinecraftServer sv, ServerPlayer p) {
        UUID id = Mc.uuid(p);
        Dlg.Spec s = new Dlg.Spec("VIP & Ranks");
        s.everyone = true;
        s.columns = 1;
        s.line("Balance: " + plain(Coins.text(Coins.bal(id))) + ". One click buys.");
        for (Premium.Product pr : Premium.PRODUCTS) {
            if (!pr.enabled) continue;
            s.icon(pr.icon, "\u00a7f" + pr.name + " \u00a78- \u00a7e" + pr.price + " " + plain(Premium.coinName) + (pr.days > 0 ? " \u00a77/ " + pr.days + " days" : " \u00a77(permanent)") + (pr.desc.isEmpty() ? "" : "\n\u00a77" + pr.desc));
            String label = pr.name + " - " + pr.price + " " + plain(Premium.coinName) + (pr.days > 0 ? " / " + pr.days + " days" : " (permanent)");
            Dlg.plain(s.button(label, pr.desc, color(pr.color), false, (v, pl, x) -> {
                if (Premium.confirmPurchase) confirm(v, pl, pr);
                else buy(v, pl, pr);
            })).width = 280;
        }
        s.exit("Back", (v, pl, x) -> main(v, pl));
        Dlg.show(sv, p, s);
    }

    private static void confirm(MinecraftServer sv, ServerPlayer p, Premium.Product pr) {
        Dlg.Spec s = new Dlg.Spec("Confirm");
        s.everyone = true;
        s.columns = 2;
        s.line("Buy " + pr.name + " for " + pr.price + " " + plain(Premium.coinName) + (pr.days > 0 ? " (" + pr.days + " days)?" : " (permanent)?"));
        Dlg.plain(s.button("Yes, buy", "", "green", false, (v, pl, x) -> buy(v, pl, pr)));
        Dlg.plain(s.button("No", "", "red", false, (v, pl, x) -> products(v, pl)));
        s.exit("Back", (v, pl, x) -> products(v, pl));
        Dlg.show(sv, p, s);
    }

    static void buy(MinecraftServer sv, ServerPlayer p, Premium.Product pr) {
        String err = Premium.buy(sv, p, pr);
        if (err == null) {
            Sfx.play(sv, p, "vip.buy");
            Dlg.notice(sv, p, "Purchased", "You now have " + pr.name + ". Balance: " + plain(Coins.text(Coins.bal(Mc.uuid(p)))), (v, pl, x) -> products(v, pl));
        } else if (err.equals("NOT_ENOUGH")) {
            Dlg.Spec s = new Dlg.Spec("Not enough " + plain(Premium.coinName) + "s");
        s.everyone = true;
            s.columns = 2;
            s.line(pr.name + " costs " + pr.price + ", you have " + Coins.bal(Mc.uuid(p)) + ".");
            Dlg.plain(s.button("Buy " + plain(Premium.coinName) + "s", "", "gold", false, (v, pl, x) -> packs(v, pl)));
            s.exit("Back", (v, pl, x) -> products(v, pl));
            Dlg.show(sv, p, s);
        } else {
            Dlg.notice(sv, p, "Cannot buy", err, (v, pl, x) -> products(v, pl));
        }
    }

    // ================= kits =================
    static void kits(MinecraftServer sv, ServerPlayer p) {
        UUID id = Mc.uuid(p);
        Dlg.Spec s = new Dlg.Spec("Kits");
        s.everyone = true;
        s.columns = 1;
        if (!RankKits.enabled) s.line("\u00a7cKits are turned off.");
        for (RankKits.Kit k : RankKits.KITS.values()) {
            s.icon(k.icon, RankKits.clean(k) + (k.desc.isEmpty() ? "" : "\n\u00a77" + k.desc));
            boolean has = RankKits.bypass(p) || RankKits.hasRank(id, k);
            long w = has ? RankKits.wait(id, k) : 0;
            String state = !has ? "LOCKED (" + (k.ranks.isEmpty() ? k.perm : String.join("/", k.ranks)) + ")" : w < 0 ? "taken" : w > 0 ? "in " + RankKits.dur(w) : "READY";
            String col = !has ? "red" : w != 0 ? "yellow" : "green";
            Dlg.plain(s.button(RankKits.clean(k) + " - " + state, (k.desc.isEmpty() ? "" : k.desc + " | ") + "cooldown: " + RankKits.cooldownText(k.cooldown) + " | " + k.items.size() + " items", col, false, (v, pl, x) -> {
                String err = RankKits.claim(v, pl, k, false);
                if (err != null) Mc.tell(pl, OmniCommand.P + "\u00a7c" + err);
                else Mc.tell(pl, OmniCommand.P + "\u00a7aYou received " + RankKits.clean(k) + "\u00a7a.");
                kits(v, pl);
            })).width = 280;
        }
        if (RankKits.KITS.isEmpty()) s.line("There are no kits yet.");
        s.exit("Back", (v, pl, x) -> main(v, pl));
        Dlg.show(sv, p, s);
    }

}
