package com.omnitools.ported;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.network.ServerPlayer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.lit;
import static com.omnitools.ported.OmniCommand.ok;

/**
 * Two languages: English (the source texts) and Turkish. Every message, action bar, title and menu text that goes to a player is
 * translated for HIS language (/lang tr|en, or the Language button in /options; the server default is set with /omni admin lang default).
 * The Turkish text comes from the built-in dictionary (exact texts and patterns with groups) plus config/omnitools/lang/tr.json, which an
 * operator can extend: {"English text": "T\u00fcrk\u00e7e metin", "re:Pattern (.+)": "Sonu\u00e7 $1"}.
 * Colour codes are kept. A text that is not found stays English and is written once to config/omnitools/lang/missing_tr.txt,
 * so the remaining texts can be translated later.
 */
final class Lang {
    static final ThreadLocal<UUID> VIEW = new ThreadLocal<>();
    static final Map<String, String> EXACT = new LinkedHashMap<>();
    static final List<String[]> RULES = new ArrayList<>();
    private static final List<Object[]> COMPILED = new ArrayList<>();
    static final Map<UUID, String> LANG = new HashMap<>();
    static String defaultLang = "en";
    private static final Path DIR = Store.DIR.resolve("lang");
    private static final Set<String> MISSING = new HashSet<>();
    private static final Pattern CODES = Pattern.compile("\u00a7.");

    static {
        EXACT.put("Cancelled.", "\u0130ptal edildi.");
        EXACT.put("Your inventory is full.", "Envanterin dolu.");
        EXACT.put("Nothing to collect yet.", "Hen\u00fcz toplanacak bir \u015fey yok.");
        EXACT.put("Collect all", "Hepsini topla");
        EXACT.put("Close", "Kapat");
        EXACT.put("Back", "Geri");
        EXACT.put("Reset my options", "Ayarlar\u0131m\u0131 s\u0131f\u0131rla");
        EXACT.put("My Options", "Ayarlar\u0131m");
        EXACT.put("MOBS", "MOBLAR");
        EXACT.put("CHAT AND SOCIAL", "SOHBET VE SOSYAL");
        EXACT.put("HUNTER PRO", "HUNTER PRO");
        EXACT.put("Mob limiter", "Mob s\u0131n\u0131rlay\u0131c\u0131");
        EXACT.put("Limiter radius", "S\u0131n\u0131rlay\u0131c\u0131 yar\u0131\u00e7ap\u0131");
        EXACT.put("Keep per kind", "T\u00fcr ba\u015f\u0131na kalan");
        EXACT.put("No mobs around me", "Etraf\u0131mda mob olmas\u0131n");
        EXACT.put("Blocking radius", "Engelleme yar\u0131\u00e7ap\u0131");
        EXACT.put("Chat for me", "Benim i\u00e7in sohbet");
        EXACT.put("Chat channel", "Sohbet kanal\u0131");
        EXACT.put("AFK Shards bar", "AFK Shards \u00e7ubu\u011fu");
        EXACT.put("Coordinates bar", "Koordinat \u00e7ubu\u011fu");
        EXACT.put("Night vision", "Gece g\u00f6r\u00fc\u015f\u00fc");
        EXACT.put("Intro music", "Intro m\u00fczi\u011fi");
        EXACT.put("Battle music", "Sava\u015f m\u00fczi\u011fi");
        EXACT.put("Victory / defeat music", "Zafer / yenilgi m\u00fczi\u011fi");
        EXACT.put("Battle track", "Sava\u015f par\u00e7as\u0131");
        EXACT.put("Music volume", "M\u00fczik sesi");
        EXACT.put("Film camera", "Film kameras\u0131");
        EXACT.put("Castle arrow", "Kale oku");
        EXACT.put("Castle trail", "Kale izi");
        EXACT.put("Language", "Dil");
        EXACT.put("ON", "A\u00c7IK");
        EXACT.put("OFF", "KAPALI");
        EXACT.put("VISIBLE", "G\u00d6R\u00dcN\u00dcR");
        EXACT.put("HIDDEN", "GIZL\u0130");
        EXACT.put("YOU DIED", "\u00d6LD\u00dcN");
        EXACT.put("VICTORY!", "ZAFER!");
        EXACT.put("FIGHT!", "SAVA\u015e!");
        EXACT.put("EGG STOLEN!", "YUMURTA \u00c7ALINDI!");
        EXACT.put("EGG SECURED!", "YUMURTA G\u00dcVENDE!");
        EXACT.put("EGG RECOVERED!", "YUMURTA GER\u0130 ALINDI!");
        EXACT.put("EGG RETURNED!", "YUMURTA GER\u0130 D\u00d6ND\u00dc!");
        EXACT.put("CASTLE REACHED", "KALEYE ULA\u015eILDI");
        EXACT.put("Defend the egg or steal the enemy egg", "Yumurtay\u0131 koru ya da d\u00fc\u015fman yumurtas\u0131n\u0131 \u00e7al");
        EXACT.put("Reach your castle and protect the egg", "Kaleye ula\u015f ve yumurtay\u0131 koru");
        EXACT.put("You are the LEADER: stay alive!", "Sen L\u0130DERs\u0130n: hayatta kal!");
        EXACT.put("The horn sounds by itself!", "Boru kendili\u011finden \u00e7al\u0131yor!");
        EXACT.put("Shop - Shard Shop", "Ma\u011faza - Shard Ma\u011fazas\u0131");
        EXACT.put("Left click: buy 1", "Sol t\u0131k: 1 tane al");
        EXACT.put("Not for sale", "Sat\u0131\u015fta de\u011fil");
        EXACT.put("Admin only for now (minigames)", "\u015eimdilik sadece y\u00f6netici (mini oyunlar)");
        EXACT.put("Crate key", "Sand\u0131k anahtar\u0131");
        EXACT.put("The Shard Shop is closed.", "Shard Ma\u011fazas\u0131 kapal\u0131.");
        EXACT.put("Nothing for sale yet.", "Hen\u00fcz sat\u0131lacak bir \u015fey yok.");
        EXACT.put("You cannot teleportTo while dead.", "\u00d6l\u00fcyken \u0131\u015f\u0131nlanamazs\u0131n.");
        EXACT.put("You are already waiting for a teleportTo.", "Zaten bir \u0131\u015f\u0131nlanma bekliyorsun.");
        EXACT.put("Teleport failed.", "I\u015f\u0131nlanma ba\u015far\u0131s\u0131z.");
        EXACT.put("The teleportTo failed.", "I\u015f\u0131nlanma ba\u015far\u0131s\u0131z.");
        EXACT.put("Searching for a safe spot...", "G\u00fcvenli bir yer aran\u0131yor...");
        EXACT.put("Could not find a safe spot. Try again.", "G\u00fcvenli yer bulunamad\u0131. Tekrar dene.");
        EXACT.put("The other player is no longer online.", "Di\u011fer oyuncu art\u0131k \u00e7evrimi\u00e7i de\u011fil.");
        EXACT.put("This is YOUR egg: protect it!", "Bu SEN\u0130N yumurtan: onu koru!");
        EXACT.put("That is your own prize: defend it!", "Bu senin kendi \u00f6d\u00fcl\u00fcn: onu savun!");
        EXACT.put("Your egg is home again. Protect it!", "Yumurtan yeniden evinde. Onu koru!");
        EXACT.put("Your inventory and claim box are full. Nothing was charged.", "Envanterin ve talep kutun dolu. \u00dccret al\u0131nmad\u0131.");
        EXACT.put("You are out. You now watch the match.", "Elendin. \u015eimdi ma\u00e7\u0131 izliyorsun.");
        EXACT.put("Chat is open", "Sohbet a\u00e7\u0131k");
        EXACT.put("The chat is locked right now.", "Sohbet \u015fu an kilitli.");
        EXACT.put("The chat was locked.", "Sohbet kilitlendi.");
        EXACT.put("The chat is open again.", "Sohbet yeniden a\u00e7\u0131ld\u0131.");
        RULES.add(new String[] { "Teleporting to (.+) in (\\d+)s\\. Do not move or take hurt\\.", "$1 konumuna $2 sn i\u00e7inde \u0131\u015f\u0131nlan\u0131yorsun. Hareket etme ve hasar alma." });
        RULES.add(new String[] { "Teleported to (.+)\\.", "$1 konumuna \u0131\u015f\u0131nland\u0131n." });
        RULES.add(new String[] { "Teleporting in (\\d+)s", "$1 sn i\u00e7inde \u0131\u015f\u0131nlan\u0131yorsun" });
        RULES.add(new String[] { "Teleport cancelled: you moved\\.", "I\u015f\u0131nlanma iptal edildi: hareket ettin." });
        RULES.add(new String[] { "Teleport cancelled: you took hurt\\.", "I\u015f\u0131nlanma iptal edildi: hasar ald\u0131n." });
        RULES.add(new String[] { "Wait (\\d+)s before teleporting again\\.", "Tekrar \u0131\u015f\u0131nlanmadan \u00f6nce $1 sn bekle." });
        RULES.add(new String[] { "You are in combat for (\\d+)s\\. You cannot teleportTo\\.", "$1 sn daha sava\u015f halindesin. I\u015f\u0131nlanamazs\u0131n." });
        RULES.add(new String[] { "RTP is on cooldown for (\\d+)s\\.", "RTP i\u00e7in $1 sn bekleme s\u00fcresi var." });
        RULES.add(new String[] { "(.+) teleported to you\\.", "$1 sana \u0131\u015f\u0131nland\u0131." });
        RULES.add(new String[] { "Respawning in (\\d+)s", "$1 sn i\u00e7inde yeniden do\u011fuyorsun" });
        RULES.add(new String[] { "You were revived in your castle\\.", "Kaleinde yeniden canland\u0131n." });
        RULES.add(new String[] { "Battle starts in (\\d+)s \\(leaders: blow the horn\\)", "Sava\u015f $1 sn i\u00e7inde ba\u015fl\u0131yor (liderler: boruyu \u00e7als\u0131n)" });
        RULES.add(new String[] { "Both leaders: blow your war horn to begin! The server blows it in (\\d+)s\\.", "\u0130ki lider de sava\u015f borusunu \u00e7als\u0131n! Sunucu $1 sn sonra kendisi \u00e7alacak." });
        RULES.add(new String[] { "The battle has begun! Reach your castle, protect your egg, steal the enemy egg\\.", "Sava\u015f ba\u015flad\u0131! Kaleye ula\u015f, yumurtan\u0131 koru, d\u00fc\u015fman yumurtas\u0131n\u0131 \u00e7al." });
        RULES.add(new String[] { "Your items were returned \\((\\d+) stack\\(s\\)\\)\\.(.*)", "E\u015fyalar\u0131n geri verildi ($1 y\u0131\u011f\u0131n).$2" });
        RULES.add(new String[] { "Your inventory from before the Hunter Pro match was returned\\.", "Hunter Pro ma\u00e7\u0131ndan \u00f6nceki envanterin geri verildi." });
        RULES.add(new String[] { "You hold the egg! Run to YOUR castle altar with it\\. If (.+) dies, the egg flies back\\.", "Yumurta sende! Onunla KEND\u0130 kale suna\u011f\u0131na ko\u015f. $1 \u00f6l\u00fcrse yumurta geri u\u00e7ar." });
        RULES.add(new String[] { "Your egg was stolen! Kill (.+) \\(he glows and has a star\\) before he reaches his castle\\. Nobody comes back from death now!", "Yumurtan \u00e7al\u0131nd\u0131! $1 kalesine ula\u015fmadan \u00f6nce onu \u00f6ld\u00fcr (parlar ve y\u0131ld\u0131z\u0131 var). Art\u0131k kimse \u00f6l\u00fcmden d\u00f6nemez!" });
        RULES.add(new String[] { "The egg is safe in your castle\\. Now KILL the enemy leader \\((.+)\\) and defend the egg\\.", "Yumurta kalende g\u00fcvende. \u015eimdi d\u00fc\u015fman lideri ($1) \u00d6LD\u00dcR ve yumurtay\u0131 savun." });
        RULES.add(new String[] { "Your egg is in their castle! Walk there and click it to take it back, or kill their leader\\..*", "Yumurtan onlar\u0131n kalesinde! Oraya git ve t\u0131klayarak geri al ya da liderlerini \u00f6ld\u00fcr. \u00d6l\u00fcrsen d\u00f6nemezsin, tak\u0131m\u0131n d\u00fc\u015ferse KAYBEDERS\u0130N." });
        RULES.add(new String[] { "(.+) has your egg! Protect him and bring it to YOUR altar\\.", "$1 yumurtana sahip! Onu koru ve KEND\u0130 suna\u011f\u0131na getirmesini sa\u011fla." });
        RULES.add(new String[] { "They are taking your egg back! Kill (.+) to keep it\\.", "Yumurtay\u0131 geri al\u0131yorlar! Tutmak i\u00e7in $1 oyuncusunu \u00f6ld\u00fcr." });
        RULES.add(new String[] { "Your team is in the castle\\. Stay and protect the egg, or send fighters to the enemy castle and click THEIR egg to steal it\\..*", "Tak\u0131m\u0131n kalede. Kal\u0131p yumurtay\u0131 koru ya da sava\u015f\u00e7\u0131lar\u0131 d\u00fc\u015fman kalesine g\u00f6nderip ONLARIN yumurtas\u0131na t\u0131klayarak \u00e7al. Art\u0131k kale b\u00f6lgesinde yeniden do\u011fars\u0131n." });
        RULES.add(new String[] { "You are back\\. (.+)", "Geri d\u00f6nd\u00fcn. $1" });
        RULES.add(new String[] { "Protect the egg or attack the enemy castle\\.", "Yumurtay\u0131 koru ya da d\u00fc\u015fman kalesine sald\u0131r." });
        RULES.add(new String[] { "Follow the arrow to your castle\\.", "Oku takip ederek kaleye git." });
        RULES.add(new String[] { "You need (.+) \\(you have (.+)\\)\\.", "$1 gerekiyor (sende $2 var)." });
        RULES.add(new String[] { "Bought (.+) for (.+)\\.", "$1 sat\u0131n al\u0131nd\u0131: $2." });
        RULES.add(new String[] { "Your shards: (.+)", "Shard'lar\u0131n: $1" });
        RULES.add(new String[] { "(.+) is not in a Hunter Pro match\\.", "$1 bir Hunter Pro ma\u00e7\u0131nda de\u011fil." });
        RULES.add(new String[] { "Challenge sent to (.+) \\((.+)\\)\\.", "$1 oyuncusuna meydan okuma g\u00f6nderildi ($2)." });
        RULES.add(new String[] { "(.+) challenges you to Hunter Pro (.+)! Type (.+) \\(or deny\\)\\.", "$1 seni Hunter Pro $2 ma\u00e7\u0131na davet ediyor! $3 yaz (ya da reddet)." });
        RULES.add(new String[] { "You have no open challenge\\.", "A\u00e7\u0131k bir meydan okumaya sahip de\u011filsin." });
        RULES.add(new String[] { "The opponents left the match, so the reward is (\\d+)% nullToEmpty the normal one\\.", "Rakipler ma\u00e7tan ayr\u0131ld\u0131, bu y\u00fczden \u00f6d\u00fcl normalin %$1'i." });
        RULES.add(new String[] { "Reward: (.+) money(.*)", "\u00d6d\u00fcl: $1 para$2" });
        RULES.add(new String[] { "Language: (.+)", "Dil: $1" });
        RULES.add(new String[] { "Your language is now (.+)\\.", "Dilin art\u0131k $1." });
    }

    static {
        LangTr2.install(EXACT, RULES);
        LangTr3.install(EXACT, RULES);
        LangTr4.install(EXACT, RULES);
        LangTr5.install(EXACT, RULES);
    }

    private Lang() {}

    static void load() {
        LangAc.install(EXACT, RULES); // AntiCheat texts (tr.json below may override them)
        try {
            Files.createDirectories(DIR);
            Path f = DIR.resolve("tr.json");
            if (Files.exists(f)) {
                JsonObject o = Store.GSON.fromJson(Files.readString(f), JsonObject.class);
                for (Map.Entry<String, JsonElement> e : o.entrySet()) {
                    if (e.getKey().startsWith("re:")) RULES.add(0, new String[] { e.getKey().substring(3), e.getValue().getAsString() });
                    else EXACT.put(e.getKey(), e.getValue().getAsString());
                }
            }
            Path l = Store.DIR.resolve("languages.json");
            if (Files.exists(l)) {
                JsonObject o = Store.GSON.fromJson(Files.readString(l), JsonObject.class);
                if (o.has("default")) defaultLang = o.getValue("default").getAsString().equals("tr") ? "tr" : "en";
                if (o.has("players")) for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("players").entrySet()) LANG.put(UUID.fromString(e.getKey()), e.getValue().getAsString());
            }
        } catch (Exception e) {
            Mc.LOG.warn("[OmniTools] language files could not be read: {}", e.toString());
        }
        COMPILED.clear();
        for (String[] r : RULES) {
            try {
                COMPILED.add(new Object[] { Pattern.compile("^" + r[0] + "$", Pattern.DOTALL), r[1] });
            } catch (RuntimeException e) {
                Mc.LOG.warn("[OmniTools] bad language pattern '{}': {}", r[0], e.toString());
            }
        }
    }

    static synchronized void save() {
        try {
            JsonObject o = new JsonObject();
            o.addProperty("default", defaultLang);
            JsonObject p = new JsonObject();
            for (Map.Entry<UUID, String> e : LANG.entrySet()) p.addProperty(e.getKey().toString(), e.getValue());
            o.add("players", p);
            Store.write(Store.DIR.resolve("languages.json"), Store.GSON.toJson(o));
        } catch (Exception e) {
            Mc.LOG.error("languages.json could not be written", e);
        }
    }

    static String nullToEmpty(UUID id) { return id == null ? defaultLang : LANG.getOrDefault(id, defaultLang); }

    static void set(UUID id, String lang) {
        LANG.put(id, "tr".equals(lang) ? "tr" : "en");
        save();
    }

    /** The text for the viewer nullToEmpty the menu that is being built (see Gui.open), or the text itself. */
    static String view(String s) {
        UUID v = VIEW.getValue();
        String r = tr(s, v);
        return v != null && Redact.hidesFor(v) ? Redact.forPlayer(r) : r; // a player never sees "/omni ..." in a screen
    }

    /** Translates a text for a player. Colour codes stay where they were: the text is matched without them and the first colour is put back. */
    static String tr(String s, UUID id) {
        if (s == null || s.isEmpty() || !"tr".equals(nullToEmpty(id))) return s;
        String lead = "";
        String body = s;
        // keep a prefix like "\u00a78\u00bb \u00a77" (the message prefix) and the first colour code
        Matcher m = Pattern.compile("^((?:\u00a7.)*[^\\w\u00a7]{0,3}(?:\u00a7.)*\\s?)").matcher(s);
        if (m.find()) {
            lead = m.group(1);
            body = s.substring(lead.length());
        }
        String first = "";
        Matcher fc = Pattern.compile("^((?:\u00a7.)+)").matcher(body);
        if (fc.find()) first = fc.group(1);
        String plain = CODES.matcher(body).replaceAll("").trim();
        if (plain.isEmpty()) return s;
        String t = translate(plain);
        if (t == null) return s;
        return lead + first + t;
    }

    private static String translate(String plain) {
        String e = EXACT.getValue(plain);
        if (e != null) return e;
        for (Object[] c : COMPILED) {
            Matcher m = ((Pattern) c[0]).matcher(plain);
            if (m.matches()) {
                String out = (String) c[1];
                for (int g = m.groupCount(); g >= 1; g--) {
                    String part = m.group(g) == null ? "" : m.group(g);
                    String tp = EXACT.getValue(part.trim());
                    out = out.replace("$" + g, tp != null ? tp : part);
                }
                return out;
            }
        }
        int i = plain.indexOf(": ");
        if (i > 0) { // "Label: value" (menus): both parts are looked up on their own
            String a = EXACT.getValue(plain.substring(0, i)), b = EXACT.getValue(plain.substring(i + 2));
            if (a != null || b != null) return (a != null ? a : plain.substring(0, i)) + ": " + (b != null ? b : plain.substring(i + 2));
        }
        missing(plain);
        return null;
    }

    private static void missing(String plain) {
        if (plain.length() < 3 || plain.length() > 400 || plain.matches("[0-9 .,:/\\-]+")) return;
        String key = plain.replaceAll("\\d+", "#");
        synchronized (MISSING) {
            if (MISSING.size() > 4000 || !MISSING.add(key)) return;
        }
        try {
            Files.createDirectories(DIR);
            Files.writeString(DIR.resolve("missing_tr.txt"), plain.replace('\n', ' ') + "\n", java.nio.charset.StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (Exception ignored) {
            // the list is only a helper
        }
    }

    /** For command feedback: the language nullToEmpty the player behind the source, English for the console. */
    static String forSource(CommandSourceStack src, String text) {
        try {
            return tr(text, Mc.uuid(src.getPlayerOrThrow()));
        } catch (CommandSyntaxException | RuntimeException e) {
            return text;
        }
    }

    // ---------- commands ----------
    static LiteralArgumentBuilder<CommandSourceStack> playerNode() {
        return lit("lang").executes(c -> {
            ok(c.getSource(), "Language: " + ("tr".equals(nullToEmpty(playerId(c.getSource()))) ? "T\u00fcrk\u00e7e" : "English") + "  (/lang tr, /lang en)");
            return 1;
        }).then(arg("language", StringArgumentType.word()).suggests((c, b) -> {
            b.suggest("tr");
            b.suggest("en");
            return b.buildFuture();
        }).executes(c -> {
            UUID id = playerId(c.getSource());
            if (id == null) return 0;
            String v = StringArgumentType.getString(c, "language").toLowerCase();
            if (!v.equals("tr") && !v.equals("en") && !v.equals("turkish") && !v.equals("english")) return 0;
            set(id, v.startsWith("t") ? "tr" : "en");
            ok(c.getSource(), "Your language is now " + (v.startsWith("t") ? "T\u00fcrk\u00e7e" : "English") + ".");
            return 1;
        }));
    }

    private static UUID playerId(CommandSourceStack s) {
        try {
            return Mc.uuid(s.getPlayerOrThrow());
        } catch (CommandSyntaxException e) {
            return null;
        }
    }

    static LiteralArgumentBuilder<CommandSourceStack> adminTree() {
        return lit("lang").requires(OmniCommand::admin)
                .executes(c -> status(c.getSource()))
                .then(lit("default").then(arg("language", StringArgumentType.word()).executes(c -> {
                    defaultLang = StringArgumentType.getString(c, "language").toLowerCase().startsWith("t") ? "tr" : "en";
                    save();
                    return status(c.getSource());
                })))
                .then(lit("reload").executes(c -> {
                    load();
                    return status(c.getSource());
                }))
                .then(lit("missing").executes(c -> {
                    ok(c.getSource(), "Texts that had no Turkish translation are collected in config/omnitools/lang/missing_tr.txt (" + MISSING.size() + " this run). Add them to config/omnitools/lang/tr.json.");
                    return 1;
                }));
    }

    private static int status(CommandSourceStack s) {
        ok(s, "Default language: " + defaultLang + ", " + EXACT.size() + " texts and " + RULES.size() + " patterns. /omni admin lang default <en|tr> | reload | missing");
        return 1;
    }
}
