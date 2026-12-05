package com.omnitools.ported;

import java.util.List;
import java.util.Map;

/** Turkish texts nullToEmpty the NPC lines, text displays, font, staff extras and farm additions. */
final class LangTr4 {
    private LangTr4() {}

    private static void e(Map<String, String> m, String en, String tr) { m.putIfAbsent(en, tr); }

    private static void r(List<String[]> l, String re, String tr) { l.add(new String[] { re, tr }); }

    static void install(Map<String, String> m, List<String[]> rules) {
        e(m, "NPC creature (zombie, villager, ender_dragon ...: always silent and harmless) and height nullToEmpty every NPC", "NPC yaratığı (zombie, villager, ender_dragon ...: her zaman sessiz ve zararsız) ve her NPC'nin boyu");
        e(m, "Lines above an NPC: title, line, feature, each with its own size; colors &c &{ff8800} &g{fire}; %deaths% shows every viewer his own number", "NPC'nin üstündeki satırlar: title, line, feature, her birinin kendi boyu var; renkler &c &{ff8800} &g{fire}; %deaths% her izleyiciye kendi sayısını gösterir");
        e(m, "Free text displays (title / line / feature) with ready presets; per-viewer placeholders like %deaths% %balance%", "Hazır şablonlu serbest yazı ekranları (title / line / feature); %deaths% %balance% gibi izleyiciye özel yer tutucular");
        e(m, "Smooth 3D font for board, chat, tab and labels (players with the OmniTools client part, or the pack)", "Pano, sohbet, tab ve etiketler için yumuşak 3D yazı tipi (OmniTools istemci parçası olan oyuncular veya paket)");
        e(m, "Your own gradients; names with gradients also show in the tab list", "Kendi gradyanların; gradyanlı isimler tab listesinde de görünür");
        e(m, "Farm name labels, hopper output, auto sell (both off by default), tab list options and the font", "Farm isim etiketleri, hopper çıkışı, otomatik satış (ikisi de varsayılan kapalı), tab listesi seçenekleri ve yazı tipi");
        e(m, "Message only the staff sees. The panel also keeps notes about players and can open the inventory / ender chest nullToEmpty OFFLINE players (view only)", "Yalnızca yetkililerin gördüğü mesaj. Panel ayrıca oyuncular hakkında not tutar ve ÇEVRİMDIŞI oyuncuların envanterini / ender sandığını açabilir (yalnızca görüntüleme)");
        e(m, "That player is not online and was not found in the saved player list.", "Bu oyuncu çevrimiçi değil ve kayıtlı oyuncu listesinde bulunamadı.");
        e(m, "Offline: saved data, view only.", "Çevrimdışı: kayıtlı veri, yalnızca görüntüleme.");
        e(m, "Inventory (offline): ", "Envanter (çevrimdışı): ");
        e(m, "Ender chest (offline): ", "Ender sandığı (çevrimdışı): ");
        e(m, "Staff notes about this player", "Bu oyuncu hakkında yetkili notları");
        e(m, "Notes", "Notlar");
        e(m, "No notes yet. Notes are only seen by staff.", "Henüz not yok. Notları yalnızca yetkililer görür.");
        e(m, "Last notes (newest last):", "Son notlar (en yenisi sonda):");
        e(m, "New note", "Yeni not");
        e(m, "Add note", "Not ekle");
        e(m, "Save it with your name and the date", "Adın ve tarihle kaydet");
        e(m, "Clear all", "Hepsini sil");
        e(m, "Delete every note nullToEmpty this player", "Bu oyuncunun tüm notlarını sil");
        e(m, "Staff chat message", "Yetkili sohbeti mesajı");
        e(m, "Send to staff", "Yetkililere gönder");
        e(m, "Only staff sees this message (also: /staff chat <text>)", "Bu mesajı yalnızca yetkililer görür (ayrıca: /staff chat <metin>)");
        e(m, "Look into the saved inventory nullToEmpty this offline player (view only)", "Bu çevrimdışı oyuncunun kayıtlı envanterine bak (yalnızca görüntüleme)");
        e(m, "Look into the saved ender chest nullToEmpty this offline player (view only)", "Bu çevrimdışı oyuncunun kayıtlı ender sandığına bak (yalnızca görüntüleme)");
        e(m, "Kind: title, line or feature.", "Tür: title, line veya feature.");
        e(m, "That text is too long (120).", "Bu metin çok uzun (120).");
        e(m, "At most 12 lines.", "En fazla 12 satır.");
        e(m, "At most 16 lines.", "En fazla 16 satır.");
        e(m, "That line does not exist.", "Bu satır yok.");
        e(m, "Use an entity id like zombie, villager, ender_dragon, or mannequin for the player figure.", "zombie, villager, ender_dragon gibi bir varlık kimliği kullan; oyuncu figürü için mannequin.");
        e(m, "That name is too long.", "Bu isim çok uzun.");
        e(m, "Only players can use this.", "Bunu yalnızca oyuncular kullanabilir.");
        e(m, "No text display with that id. /omni admin holo text list", "Bu kimlikte yazı ekranı yok. /omni admin holo text list");
        e(m, "That id exists.", "Bu kimlik zaten var.");
        e(m, "The id may use a-z 0-9 _ - (max 24).", "Kimlikte a-z 0-9 _ - kullanılabilir (en fazla 24).");
        e(m, "fixed, vertical, horizontal or center.", "fixed, vertical, horizontal veya center.");
        e(m, "Hex ARGB like 66000000, or none.", "66000000 gibi hex ARGB veya none.");
        e(m, "Your inventory is full.", "Envanterin dolu.");
        e(m, "Your inventory is full. ", "Envanterin dolu. ");
        e(m, "Inventory is full, the rest stays in the farm.", "Envanter dolu, kalanlar farmda durur.");
        // dynamic texts
        r(rules, "(.+): line (\\d+) added \\((.+)\\)\\. Colors: (.*)", "$1: $2. satır eklendi ($3). Renkler: $4");
        r(rules, "(.+): line (\\d+) changed\\.", "$1: $2. satır değiştirildi.");
        r(rules, "(.+): line (\\d+) removed\\.", "$1: $2. satır silindi.");
        r(rules, "(.+): line (\\d+) scale (.+)\\.", "$1: $2. satır boyu $3.");
        r(rules, "(.+): height scale (.+)\\.", "$1: boy ölçeği $2.");
        r(rules, "All (\\d+) NPCs: height scale (.+) \\(leaderboard NPCs included\\)\\.", "Tüm $1 NPC: boy ölçeği $2 (lider tablosu NPC'leri dahil).");
        r(rules, "(.+) is now a (.+): frozen, silent and harmless (.*)", "$1 artık bir $2: donuk, sessiz ve zararsız $3");
        r(rules, "(.+): label moved by (.+) blocks\\.", "$1: etiket $2 blok kaydırıldı.");
        r(rules, "Component display (.+) created\\. (.*)", "Yazı ekranı $1 oluşturuldu. $2");
        r(rules, "Component display (.+) removed\\.", "Yazı ekranı $1 silindi.");
        r(rules, "Presets: (.+)", "Şablonlar: $1");
        r(rules, "(.+): moved to you\\.", "$1: yanına taşındı.");
        r(rules, "(.+): billboard (.+)\\.", "$1: billboard $2.");
        r(rules, "(.+): background changed\\.", "$1: arka plan değişti.");
        r(rules, "No saved data for (.+) \\(never played, or the file cannot be read\\)\\.", "$1 için kayıtlı veri yok (hiç oynamamış veya dosya okunamıyor).");
        r(rules, "Collected (.+) item\\(s\\)\\.", "$1 eşya toplandı.");
    }
}
