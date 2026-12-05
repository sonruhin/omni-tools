package com.omnitools.ported;

import java.util.List;
import java.util.Map;

/** Turkish texts nullToEmpty the rank, gradient, sound, broadcastSystemMessage and event systems. The mod has two languages only: English and Turkish. */
final class LangTr3 {
    private LangTr3() {}

    private static void e(Map<String, String> m, String en, String tr) { m.put(en, tr); }

    private static void r(List<String[]> l, String re, String tr) { l.add(new String[] { re, tr }); }

    static void install(Map<String, String> m, List<String[]> rules) {
        e(m, "Everybody has the default rank already.", "Herkeste zaten varsay\u0131lan r\u00fctbe var.");
        e(m, "That is already his main rank.", "Bu zaten onun ana r\u00fctbesi.");
        e(m, "He does not have that rank.", "Bu r\u00fctbeye sahip de\u011fil.");
        e(m, "He has no extra ranks.", "Ek r\u00fctbesi yok.");
        e(m, "No such rank.", "B\u00f6yle bir r\u00fctbe yok.");
        e(m, "Unknown player.", "Bilinmeyen oyuncu.");
        e(m, "Unknown gradient. Preset name or two or more hex colors like ff0000,0000ff (no # needed). /omni admin rank gradients", "Bilinmeyen gradyan. Haz\u0131r ad veya ff0000,0000ff gibi en az iki hex renk (# gerekmez). /omni admin rank gradients");
        e(m, "Part: prefix, suffix, name, chat or all.", "B\u00f6l\u00fcm: prefix, suffix, name, chat veya all.");
        e(m, "Use color codes (&7), hex without # (&{ff8800}) or a gradient (&g{fire} or &g{ff0000,0000ff}). /omni admin rank gradients lists presets.", "Renk kodu (&7), # olmadan hex (&{ff8800}) veya gradyan (&g{fire} ya da &g{ff0000,0000ff}) kullan. /omni admin rank gradients haz\u0131r renkleri listeler.");
        e(m, "Gradient presets (use the name or your own hex list, no # needed):", "Gradyan haz\u0131rlar\u0131 (ad\u0131 veya kendi hex listeni kullan, # gerekmez):");
        e(m, "Colors look like ff8800 (six hex digits, no # needed).", "Renkler ff8800 gibidir (alt\u0131 hex hane, # gerekmez).");
        e(m, "Interaction sounds are on.", "Etkile\u015fim sesleri a\u00e7\u0131k.");
        e(m, "Interaction sounds are off.", "Etkile\u015fim sesleri kapal\u0131.");
        e(m, "Unknown key. /omni admin sound list", "Bilinmeyen anahtar. /omni admin sound list");
        e(m, "Unknown key.", "Bilinmeyen anahtar.");
        e(m, "All sounds are default again.", "T\u00fcm sesler varsay\u0131lana d\u00f6nd\u00fc.");
        e(m, "Sound id like block.note_block.bell or minecraft:entity.player.levelup.", "Ses kimli\u011fi block.note_block.bell veya minecraft:entity.player.levelup gibi olmal\u0131.");
        e(m, "Mode: display, chat, bar, title, all.", "Mod: display, chat, bar, title, all.");
        e(m, "Preset name (fire, ocean, gold ...) or hex colors like ff0000,0000ff (no # needed). /omni admin rank gradients", "Haz\u0131r ad (fire, ocean, gold ...) veya ff0000,0000ff gibi hex renkler (# gerekmez). /omni admin rank gradients");
        e(m, "There are no events yet.", "Hen\u00fcz etkinlik yok.");
        e(m, "Events:", "Etkinlikler:");
        e(m, "No such event.", "B\u00f6yle bir etkinlik yok.");
        e(m, "That event is not running.", "Bu etkinlik \u00e7al\u0131\u015fm\u0131yor.");
        e(m, "That event is already running.", "Bu etkinlik zaten \u00e7al\u0131\u015f\u0131yor.");
        e(m, "You are in this event already.", "Bu etkinli\u011fe zaten kat\u0131ld\u0131n.");
        e(m, "You are not in this event.", "Bu etkinlikte de\u011filsin.");
        e(m, "You left the event.", "Etkinlikten ayr\u0131ld\u0131n.");
        e(m, "No event is running. /event list", "\u00c7al\u0131\u015fan etkinlik yok. /event list");
        e(m, "No event is running.", "\u00c7al\u0131\u015fan etkinlik yok.");
        e(m, "Nobody has points yet.", "Hen\u00fcz kimsenin puan\u0131 yok.");
        e(m, "No event is running right now.", "\u015eu an \u00e7al\u0131\u015fan etkinlik yok.");
        e(m, "Events", "Etkinlikler");
        e(m, "Event deleted.", "Etkinlik silindi.");
        e(m, "Event started.", "Etkinlik ba\u015flad\u0131.");
        e(m, "Event ended, rewards paid.", "Etkinlik bitti, \u00f6d\u00fcller verildi.");
        e(m, "Event cancelled, nothing paid.", "Etkinlik iptal edildi, \u00f6d\u00fcl verilmedi.");
        e(m, "Description set.", "A\u00e7\u0131klama ayarland\u0131.");
        e(m, "Rewards cleared.", "\u00d6d\u00fcller temizlendi.");
        e(m, "Id: 2-24 letters, digits or _.", "Kimlik: 2-24 harf, rakam veya _.");
        e(m, "That id exists already.", "Bu kimlik zaten var.");
        e(m, "Give a whole number above 0.", "0'dan b\u00fcy\u00fck bir tam say\u0131 gir.");
        e(m, "Type: money, shards or cmd (a console command with {player}, for example: give {player} diamond 5).", "T\u00fcr: money, shards veya cmd ({player} i\u00e7eren konsol komutu, \u00f6rnek: give {player} diamond 5).");
        e(m, "You received your event rewards.", "Etkinlik \u00f6d\u00fcllerini ald\u0131n.");
        e(m, "Nothing new: unknown template or already installed. /omni admin event template list", "Yeni bir \u015fey yok: \u015fablon bilinmiyor veya zaten kurulu. /omni admin event template list");
        e(m, "Ready-made events (install one or all):", "Haz\u0131r etkinlikler (birini veya hepsini kur):");
        e(m, "Nobody scored.", "Kimse puan almad\u0131.");
        e(m, "You are in. Open the ranking.", "Kat\u0131ld\u0131n. S\u0131ralamay\u0131 a\u00e7.");
        e(m, "Take part now", "\u015eimdi kat\u0131l");
        e(m, "Back", "Geri");
        e(m, "Close", "Kapat");
        e(m, "Teleport cancelled: you moved.", "I\u015f\u0131nlanma iptal edildi: hareket ettin.");
        e(m, "Teleport cancelled: you took hurt.", "I\u015f\u0131nlanma iptal edildi: hasar ald\u0131n.");
        r(rules, "^(.*) now has: (.*)\\.$", "$1 art\u0131k \u015funlara sahip: $2.");
        r(rules, "^Chat style: (.*)$", "Sohbet stili: $1");
        r(rules, "^Name style: (.*)$", "\u0130sim stili: $1");
        r(rules, "^Master volume (.*) \\(1 = normal\\)\\.$", "Ana ses seviyesi $1 (1 = normal).");
        r(rules, "^Event reward: (.*)$", "Etkinlik \u00f6d\u00fcl\u00fc: $1");
        r(rules, "^You joined (.*)\\. Good luck!$", "$1 etkinli\u011fine kat\u0131ld\u0131n. Bol \u015fans!");
        r(rules, "^Event (.*) created \\((.*)\\)\\. Set name, desc, filter, reward, then start it\\.$", "$1 etkinli\u011fi olu\u015fturuldu ($2). \u0130sim, a\u00e7\u0131klama, filtre ve \u00f6d\u00fcl ayarla, sonra ba\u015flat.");
        r(rules, "^(\\d+) event\\(s\\) added\\..*$", "$1 etkinlik eklendi. Ba\u015flatmak i\u00e7in /omni admin event start <id>. \u00d6d\u00fcller \u00f6rnektir: event reward ile de\u011fi\u015ftir.");
    }
}
