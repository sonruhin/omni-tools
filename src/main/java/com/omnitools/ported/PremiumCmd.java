package com.omnitools.ported;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.fail;
import static com.omnitools.ported.OmniCommand.line;
import static com.omnitools.ported.OmniCommand.lit;
import static com.omnitools.ported.OmniCommand.ok;
import static com.omnitools.ported.OmniCommand.str;

/**
 * Command trees nullToEmpty the premium systems.
 * Player side (under /omni, reached ONLY through aliases that /omni admin install makes): coin, vip, wheel, kit, staff.
 * Operator side (under /omni admin): coins, stripe, premium, holo, lbnpc, rkit, itemprice.
 */
final class PremiumCmd {
    private PremiumCmd() {}

    private static ServerPlayer player(CommandContext<CommandSourceStack> c) {
        try {
            return c.getSource().getPlayerOrThrow();
        } catch (CommandSyntaxException e) {
            fail(c.getSource(), "Only players can use this.");
            return null;
        }
    }

    // ================= player side =================
    static List<LiteralArgumentBuilder<CommandSourceStack>> playerNodes() {
        List<LiteralArgumentBuilder<CommandSourceStack>> l = new ArrayList<>();
        l.add(lit("coin").requires(OmniCommand::allowed)
                .executes(PremiumCmd::balance)
                .then(lit("balance").executes(PremiumCmd::balance).then(arg("player", StringArgumentType.word()).requires(OmniCommand::admin).executes(PremiumCmd::balanceOf)))
                .then(lit("buy").executes(c -> {
                    ServerPlayer p = player(c);
                    if (p == null) return 0;
                    PremiumUi.packs(c.getSource().getServer(), p);
                    return 1;
                }))
                .then(lit("top").executes(c -> {
                    ok(c.getSource(), "\u00a76Top " + Premium.coinName + "s:");
                    int n = 0;
                    for (Map.Entry<UUID, Coins.Acc> e : Coins.sorted()) {
                        if (e.getValue().bal <= 0 || n >= 10) break;
                        n++;
                        line(c.getSource(), "\u00a7e#" + n + " \u00a7f" + (e.getValue().name.isEmpty() ? "?" : e.getValue().name) + " \u00a78- " + Coins.text(e.getValue().bal));
                    }
                    if (n == 0) line(c.getSource(), "\u00a77Nobody has coins yet.");
                    return 1;
                }))
                .then(lit("pay").then(arg("player", StringArgumentType.word()).then(arg("amount", StringArgumentType.word()).executes(PremiumCmd::pay)))));
        l.add(lit("vip").requires(OmniCommand::allowed).executes(c -> {
            ServerPlayer p = player(c);
            if (p == null) return 0;
            PremiumUi.main(c.getSource().getServer(), p);
            return 1;
        }));
        l.add(Wheel.tree());
        l.add(RankKits.playerTree());
        // category "premium": /omni tools premium coin|vip|wheel|kit ...  (aliases made by /omni admin install premium)
        LiteralArgumentBuilder<CommandSourceStack> group = lit("premium").requires(OmniCommand::allowed);
        for (LiteralArgumentBuilder<CommandSourceStack> n : l) group.then(n);
        List<LiteralArgumentBuilder<CommandSourceStack>> out = new ArrayList<>();
        out.add(group);
        out.add(Farms.playerNode()); // category "farm"
        out.add(Growth.playerNode()); // category "growth": invite, redeem, goals, welcome, creator
        out.add(Staff.tree());       // category "staff"
        return out;
    }

    private static int balance(CommandContext<CommandSourceStack> c) {
        ServerPlayer p = player(c);
        if (p == null) return 0;
        ok(c.getSource(), "Balance: " + Coins.text(Coins.bal(Mc.uuid(p))) + "\u00a77. Get more: /vip");
        return 1;
    }

    private static int balanceOf(CommandContext<CommandSourceStack> c) {
        Map.Entry<UUID, String> t = Social.resolve(c.getSource().getServer(), str(c, "player"));
        if (t == null) return fail(c.getSource(), "Unknown player.");
        ok(c.getSource(), t.getValue() + ": " + Coins.text(Coins.bal(t.getKey())));
        return 1;
    }

    /** Players can send coins to each other (coins that were paid for are not lost by gifting them). */
    private static int pay(CommandContext<CommandSourceStack> c) {
        ServerPlayer p = player(c);
        if (p == null) return 0;
        MinecraftServer sv = c.getSource().getServer();
        ServerPlayer t = Mc.playerByName(sv, str(c, "player"));
        if (t == null) return fail(c.getSource(), "That player is not online.");
        if (t == p) return fail(c.getSource(), "You cannot pay yourself.");
        long n = PriceLogic.parseAmount(str(c, "amount"));
        if (n < 1) return fail(c.getSource(), "Amount: a whole number above 0.");
        if (!Coins.take(Mc.uuid(p), Mc.nameOf(p), n, "pay_out")) return fail(c.getSource(), "You only have " + LegacyText.strip(Coins.text(Coins.bal(Mc.uuid(p)))) + ".");
        Coins.add(Mc.uuid(t), Mc.nameOf(t), n, "pay_in");
        Coins.save();
        ok(c.getSource(), "Sent " + Coins.text(n) + "\u00a77 to " + Mc.nameOf(t) + ".");
        Mc.tell(t, OmniCommand.P + "\u00a7a" + Mc.nameOf(p) + " sent you " + Coins.text(n));
        return 1;
    }

    // ================= operator side =================
    static List<LiteralArgumentBuilder<CommandSourceStack>> adminNodes() {
        List<LiteralArgumentBuilder<CommandSourceStack>> l = new ArrayList<>();
        l.add(lit("coins").requires(OmniCommand::admin)
                .executes(c -> {
                    ok(c.getSource(), "give <player> <amount> | take <player> <amount> | set <player> <amount> | getValue <player> | top. Coins are normally bought with Stripe; give is for support cases.");
                    return 1;
                })
                .then(lit("give").then(arg("player", StringArgumentType.word()).then(arg("amount", StringArgumentType.word()).executes(c -> change(c, 1)))))
                .then(lit("take").then(arg("player", StringArgumentType.word()).then(arg("amount", StringArgumentType.word()).executes(c -> change(c, -1)))))
                .then(lit("set").then(arg("player", StringArgumentType.word()).then(arg("amount", StringArgumentType.word()).executes(c -> change(c, 0)))))
                .then(lit("getValue").then(arg("player", StringArgumentType.word()).executes(PremiumCmd::balanceOf)))
                .then(lit("top").executes(c -> {
                    ok(c.getSource(), "Top coin holders:");
                    int n = 0;
                    for (Map.Entry<UUID, Coins.Acc> e : Coins.sorted()) {
                        if (n++ >= 15) break;
                        line(c.getSource(), "\u00a7e#" + n + " \u00a7f" + e.getValue().name + " \u00a78- " + Coins.text(e.getValue().bal) + "\u00a77 (bought " + e.getValue().bought + ", spent " + e.getValue().spent + ")");
                    }
                    return 1;
                })));
        l.add(lit("stripe").requires(OmniCommand::admin)
                .executes(c -> {
                    ok(c.getSource(), Stripe.status());
                    line(c.getSource(), "\u00a77on|off | key <sk_...> | secret <whsec_...> | url <https://pay.example.com> | port <n> | currency <usd> | start | stop | test");
                    line(c.getSource(), "\u00a77Cloudflare Tunnel: public hostname -> http://localhost:" + Stripe.port + ". Stripe webhook: <url>/stripe/webhook, events checkout.session.completed + checkout.session.async_payment_succeeded.");
                    return 1;
                })
                .then(lit("on").executes(c -> {
                    Stripe.enabled = true;
                    Stripe.save();
                    String e = Stripe.start();
                    if (e != null) return fail(c.getSource(), e);
                    ok(c.getSource(), "Stripe is on. " + Stripe.status());
                    return 1;
                }))
                .then(lit("off").executes(c -> {
                    Stripe.enabled = false;
                    Stripe.save();
                    Stripe.stop();
                    ok(c.getSource(), "Stripe is off.");
                    return 1;
                }))
                .then(lit("key").then(arg("value", StringArgumentType.word()).executes(c -> {
                    Stripe.secretKey = str(c, "value").trim();
                    Stripe.save();
                    ok(c.getSource(), "Secret key saved (it is never shown again).");
                    return 1;
                })))
                .then(lit("secret").then(arg("value", StringArgumentType.word()).executes(c -> {
                    Stripe.webhookSecret = str(c, "value").trim();
                    Stripe.save();
                    ok(c.getSource(), "Webhook secret saved (it is never shown again).");
                    return 1;
                })))
                .then(lit("url").then(arg("value", StringArgumentType.greedyString()).executes(c -> {
                    Stripe.publicUrl = str(c, "value").trim().replaceAll("/+$", "");
                    Stripe.save();
                    ok(c.getSource(), "Public URL: " + Stripe.publicUrl);
                    return 1;
                })))
                .then(lit("port").then(arg("value", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1024, 65535)).executes(c -> {
                    Stripe.port = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "value");
                    Stripe.save();
                    ok(c.getSource(), "Port " + Stripe.port + " (use /omni admin stripe start to apply).");
                    return 1;
                })))
                .then(lit("currency").then(arg("value", StringArgumentType.word()).executes(c -> {
                    Stripe.currency = str(c, "value").toLowerCase(java.util.Locale.ROOT);
                    Stripe.save();
                    ok(c.getSource(), "Currency " + Stripe.currency + ".");
                    return 1;
                })))
                .then(lit("start").executes(c -> {
                    String e = Stripe.start();
                    if (e != null) return fail(c.getSource(), e);
                    ok(c.getSource(), "Listener started. " + Stripe.status());
                    return 1;
                }))
                .then(lit("stop").executes(c -> {
                    Stripe.stop();
                    ok(c.getSource(), "Listener stopped.");
                    return 1;
                }))
                .then(lit("test").executes(c -> {
                    String e = Stripe.testKey();
                    if (e != null) return fail(c.getSource(), "Stripe key test failed: " + e);
                    ok(c.getSource(), "The secret key works.");
                    return 1;
                })));
        LiteralArgumentBuilder<CommandSourceStack> premium = lit("premium").requires(OmniCommand::admin)
                .executes(c -> {
                    try {
                        PremiumEditor.home(c.getSource().getServer(), c.getSource().getPlayerOrThrow());
                        return 1;
                    } catch (CommandSyntaxException e) {
                        return fail(c.getSource(), "Open this in game: it is a menu.");
                    }
                })
                .then(lit("reload").executes(c -> {
                    Premium.loadAll();
                    LbNpc.sync(c.getSource().getServer());
                    ok(c.getSource(), "Premium files reloaded (premium, coins, stripe, wheel, rankkits, holo, lbnpc, staff, itemprices).");
                    return 1;
                }))
                .then(lit("setupranks").executes(c -> {
                    ok(c.getSource(), Premium.setupRanks(c.getSource().getServer()) + " rank(s) created (same as /omni admin rank install).");
                    return 1;
                }))
                .then(lit("wheelreset").executes(c -> {
                    Wheel.PRIZES.clear();
                    Wheel.resetDefaults();
                    Wheel.save();
                    ok(c.getSource(), "Wheel prizes reset to the low-chance defaults.");
                    return 1;
                }))
                .then(lit("pay")
                        .executes(c -> {
                            try {
                                PayUi.pending(c.getSource().getServer(), c.getSource().getPlayerOrThrow());
                            } catch (CommandSyntaxException e) {
                                ok(c.getSource(), PayAz.status());
                            }
                            return 1;
                        })
                        .then(lit("list").executes(c -> {
                            ok(c.getSource(), PayAz.status());
                            for (Coins.Pend o : Coins.PENDING.values()) {
                                if (o.provider.equals("manual") && (o.status.equals("waiting") || o.status.equals("open"))) line(c.getSource(), "\u00a7e" + o.id + " \u00a7f" + o.name + " \u00a77" + o.status + ", " + Premium.aznPrice(o.amount) + ", code " + o.code + ", " + o.coins + " coins");
                            }
                            return 1;
                        }))
                        .then(lit("approve").then(arg("id", StringArgumentType.word()).executes(c -> {
                            UUID by = OmniCommand.auditActor(c.getSource());
                            String err = PayAz.approve(c.getSource().getServer(), str(c, "id"), by == null ? "console" : by.toString());
                            if (err != null) return fail(c.getSource(), err);
                            ok(c.getSource(), "Confirmed: the coins were given.");
                            return 1;
                        })))
                        .then(lit("reject").then(arg("id", StringArgumentType.word()).executes(c -> {
                            String err = PayAz.reject(str(c, "id"));
                            if (err != null) return fail(c.getSource(), err);
                            ok(c.getSource(), "Rejected.");
                            return 1;
                        }))))
                .then(lit("epoint")
                        .executes(c -> {
                            ok(c.getSource(), PayAz.status());
                            line(c.getSource(), "\u00a77on|off | public <key> | private <key> | language az|en|ru | qr dialogmap|dialogtext|item | transfer on|off | card add <text> | card clear");
                            return 1;
                        })
                        .then(lit("on").executes(c -> { PayAz.epointEnabled = true; PayAz.save(); Stripe.start(); ok(c.getSource(), "Epoint on. " + PayAz.status()); return 1; }))
                        .then(lit("off").executes(c -> { PayAz.epointEnabled = false; PayAz.save(); ok(c.getSource(), "Epoint off."); return 1; }))
                        .then(lit("public").then(arg("value", StringArgumentType.word()).executes(c -> { PayAz.publicKey = str(c, "value").trim(); PayAz.save(); ok(c.getSource(), "Public key saved."); return 1; })))
                        .then(lit("private").then(arg("value", StringArgumentType.word()).executes(c -> { PayAz.privateKey = str(c, "value").trim(); PayAz.save(); ok(c.getSource(), "Private key saved (never shown again)."); return 1; })))
                        .then(lit("language").then(arg("value", StringArgumentType.word()).executes(c -> { PayAz.language = str(c, "value").trim().toLowerCase(java.util.Locale.ROOT); PayAz.save(); ok(c.getSource(), "Language " + PayAz.language); return 1; })))
                        .then(lit("qr").then(arg("mode", StringArgumentType.word()).executes(c -> {
                            String m = str(c, "mode").toLowerCase(java.util.Locale.ROOT);
                            if (!m.equals("dialogtext") && !m.equals("item")) return fail(c.getSource(), "dialogtext or item.");
                            PayAz.qrMode = m;
                            PayAz.save();
                            ok(c.getSource(), "QR mode: " + m);
                            return 1;
                        })))
                        .then(lit("transfer")
                                .then(lit("on").executes(c -> { PayAz.manualEnabled = true; PayAz.save(); ok(c.getSource(), "Card transfer on."); return 1; }))
                                .then(lit("off").executes(c -> { PayAz.manualEnabled = false; PayAz.save(); ok(c.getSource(), "Card transfer off."); return 1; })))
                        .then(lit("card")
                                .then(lit("add").then(arg("text", StringArgumentType.greedyString()).executes(c -> { PayAz.CARD_LINES.add(str(c, "text")); PayAz.save(); ok(c.getSource(), "Added. " + PayAz.CARD_LINES.size() + " line(s)."); return 1; })))
                                .then(lit("clear").executes(c -> { PayAz.CARD_LINES.clear(); PayAz.save(); ok(c.getSource(), "Card text cleared."); return 1; }))));
        // everything nullToEmpty the premium group lives under /omni admin premium
        premium.then(l.getValue(0)).then(l.getValue(1)).then(RankKits.adminTree()).then(ItemPrices.adminTree());
        // display group: /omni admin display holo|lbnpc
        LiteralArgumentBuilder<CommandSourceStack> display = lit("display").requires(OmniCommand::admin).then(Holo.tree()).then(LbNpc.tree());
        List<LiteralArgumentBuilder<CommandSourceStack>> out = new ArrayList<>();
        out.add(premium);
        out.add(display);
        out.add(Farms.adminTree());
        out.add(Growth.adminTree());
        return out;
    }

    private static int change(CommandContext<CommandSourceStack> c, int mode) {
        Map.Entry<UUID, String> t = Social.resolve(c.getSource().getServer(), str(c, "player"));
        if (t == null) return fail(c.getSource(), "Unknown player.");
        long n = PriceLogic.parseAmount(str(c, "amount"));
        if (n < 0) return fail(c.getSource(), "Amount: a whole number (500, 1.5k).");
        UUID by = OmniCommand.auditActor(c.getSource());
        String why = "admin_" + (by == null ? "console" : by.toString().substring(0, 8));
        if (mode > 0) Coins.add(t.getKey(), t.getValue(), n, why);
        else if (mode < 0) {
            if (!Coins.take(t.getKey(), t.getValue(), n, why)) return fail(c.getSource(), t.getValue() + " has only " + Coins.bal(t.getKey()) + ".");
        } else Coins.set(t.getKey(), t.getValue(), n, why);
        Coins.save();
        ok(c.getSource(), t.getValue() + ": " + Coins.text(Coins.bal(t.getKey())));
        return 1;
    }
}
