package com.example.omni_tools;

import java.util.*;
import java.util.regex.*;
import net.minecraft.class_3222;

/**
 * Opens EVERY AntiCheat screen against stubs (no game) and checks two things the owner complained about:
 *  1. alignment: no check boxes, and every input label is short (a long label widens the input and makes the screen crooked)
 *  2. Turkish: every title / line / label / button / tip / option is translated by the REAL LangAc tables, using the same matching algorithm as Lang.translate
 */
public final class UiSmoke {
    static final Map<String, String> EXACT = new LinkedHashMap<>();
    static final List<String[]> RULES = new ArrayList<>();
    static final List<Object[]> COMPILED = new ArrayList<>();
    static final Set<String> ALREADY_TRANSLATED_ELSEWHERE = new HashSet<>(Arrays.asList("Back", "Close", "Save", "Settings", "Cancel", "Next", "Previous"));

    static String translate(String plain) {
        String e = EXACT.get(plain);
        if (e != null) return e;
        for (Object[] c : COMPILED) {
            Matcher m = ((Pattern) c[0]).matcher(plain);
            if (m.matches()) return "ok";
        }
        int i = plain.indexOf(": ");
        if (i > 0) {
            String a = EXACT.get(plain.substring(0, i)), b = EXACT.get(plain.substring(i + 2));
            if (a != null || b != null) return "ok";
        }
        return null;
    }

    static final List<String> MISSING = new ArrayList<>();
    static final Set<String> SEEN = new LinkedHashSet<>();
    static int problems;

    static void text(String where, String s) {
        if (s == null) return;
        String plain = s.replaceAll("\u00a7.", "").trim();
        if (plain.isEmpty() || plain.length() < 3 || plain.matches("[0-9 .,:/\\-%()+=]+")) return;
        if (!SEEN.add(plain)) return;
        if (ALREADY_TRANSLATED_ELSEWHERE.contains(plain)) return;
        if (translate(plain) == null) MISSING.add(where + " :: " + plain);
    }

    public static void main(String[] args) {
        LangAc.install(EXACT, RULES);
        for (String[] r : RULES) COMPILED.add(new Object[] { Pattern.compile("^" + r[0] + "$", Pattern.DOTALL), r[1] });
        class_3222 p = new class_3222();
        net.minecraft.server.MinecraftServer sv = null;
        // some data
        long now = System.currentTimeMillis();
        AcPlayer a = AcEngine.player(new UUID(5, 6), "Steve");
        a.online = true;
        a.platform = AcPlayer.Platform.JAVA;
        a.platformSource = "floodgate";
        a.floodgate = "not a floodgate player";
        a.firstJoin = now - 100000;
        a.ping = 40;
        a.raise("reach", 5, 100, 0.7, now);
        a.record(new AcPlayer.Det("reach", now, 5, 5, 0.7, "Java", 40, "distance 4.2"), 50);
        AcPlayer b = AcEngine.player(new UUID(7, 8), "Alex");
        b.online = true;
        b.platform = AcPlayer.Platform.BEDROCK;
        b.platformSource = "geyser";
        AcEngine.Alert al = new AcEngine.Alert();
        al.at = now; al.player = "Steve"; al.check = "reach"; al.checkName = "Reach"; al.vl = 12; al.confidence = 0.7; al.platform = "Java"; al.info = "x";
        AcEngine.sink = null;
        AcExempt.Entry ex = new AcExempt.Entry();
        ex.uuid = a.uuid; ex.name = "Steve"; ex.scope = AcExempt.Scope.CHECK; ex.target = "fly"; ex.until = now + 100000; ex.by = "Admin"; ex.reason = "builder";
        AcExempt.add(ex);

        AcUi.main(sv, p);
        AcUi.alerts(sv, p);
        AcUi.alertFilters(sv, p);
        AcUi.players(sv, p, 0);
        AcUi.inspector(sv, p, "Steve");
        AcUi.inspector(sv, p, "Nobody");
        AcUi.checkCategories(sv, p);
        for (AcCheck.Cat c : AcCheck.Cat.values()) AcUi.checkList(sv, p, c);
        for (AcCheck c : AcCheck.all()) { AcUi.checkDetail(sv, p, c.id); if (c.runs()) AcUi.punishRules(sv, p, c.id); }
        AcUi.settings(sv, p);
        for (String sec : new String[] { "General Settings", "Platform Settings", "Violation Settings", "Alert Settings", "Punishment Settings", "Exemption Settings",
                "Performance Settings", "Debug Settings", "Combat Checks", "Movement Checks", "World Checks", "Visual Analysis" }) {
            for (int pg = 0; pg < 3; pg++) AcUi.section(sv, p, sec, pg);
        }
        AcUi.exemptions(sv, p);
        AcUi.addExemptionScreen(sv, p, "Steve");
        List<AcLog.Entry> rows = new ArrayList<>();
        AcLog.Entry le = new AcLog.Entry("punishment", now);
        le.player = "Steve"; le.check = "reach"; le.vl = 50; le.action = "monitor:would_kick"; le.event = "Reach";
        rows.add(le);
        AcUi.showPunishments(sv, p, new AcLog.Page(rows, false, 0));
        AcUi.showLogs(sv, p, new AcLog.Filter(), 0, new AcLog.Page(rows, true, 0));
        AcUi.webhook(sv, p);
        AcUi.platform(sv, p);
        AcUi.perf(sv, p);
        AcUi.signals(sv, p);
        AcUi.config(sv, p);

        int screens = 0, fields = 0, lines = 0;
        for (Dlg.Spec s : Dlg.SHOWN) {
            screens++;
            text("title", s.title);
            for (String l : s.lines) {
                lines++;
                text(s.title + " line", l);
            }
            for (Dlg.Field f : s.fields) {
                fields++;
                if (f.kind.equals("bool")) { problems++; System.out.println("CHECKBOX on " + s.title + ": " + f.label); }
                if (f.label.length() > 34) { problems++; System.out.println("LABEL TOO LONG (" + f.label.length() + ") on " + s.title + ": " + f.label); }
                if (f.width < 300) { problems++; System.out.println("FIELD NOT 300 WIDE on " + s.title + ": " + f.label); }
                text(s.title + " field", f.label);
                for (String o : f.options) text(s.title + " option", o);
            }
            for (Dlg.Btn bt : s.buttons) {
                if (bt.label.length() > 44) { problems++; System.out.println("BUTTON LABEL LONG on " + s.title + ": " + bt.label); }
                text(s.title + " button", bt.label);
                text(s.title + " tip", bt.tip);
            }
            if (s.exit != null) text(s.title + " exit", s.exit.label);
        }
        System.out.println("screens " + screens + ", fields " + fields + ", lines " + lines + ", distinct texts " + SEEN.size());
        System.out.println("alignment problems: " + problems);
        System.out.println("untranslated texts: " + MISSING.size());
        for (String m : MISSING) System.out.println("  " + m);
        if (problems > 0 || !MISSING.isEmpty()) System.exit(1);
    }
}
