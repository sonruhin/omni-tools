package com.example.omni_tools;

import java.util.ArrayList;
import java.util.List;

/** The new /omni layout: path rules, relocation of stored commands, categories, redaction prefixes. Pure logic only (the real tree needs the game). */
public final class LayoutTests {
    static int pass, fail;
    static final List<String> FAILED = new ArrayList<>();

    static void eq(String name, Object got, Object want) {
        boolean ok = want == null ? got == null : want.equals(got);
        if (ok) pass++;
        else {
            fail++;
            FAILED.add(name + " -> got " + got + ", wanted " + want);
        }
        System.out.println((ok ? "PASS  " : "FAIL  ") + name + (ok ? "" : "   got: " + got + "  wanted: " + want));
    }

    public static void main(String[] args) {
        // hosts
        for (String s : new String[] { "smp", "premium", "farm", "growth", "board" }) eq("host of " + s, OmniLayout.hostOf(s), "tools");
        eq("host of pvp", OmniLayout.hostOf("pvp"), "games");
        for (String s : new String[] { "games", "tools", "admin", "staff", "kit", "anticheat", "help" }) eq("not moved: " + s, OmniLayout.hostOf(s), null);
        eq("host is case-insensitive", OmniLayout.hostOf("SMP"), "tools");
        eq("headings", String.join(",", OmniLayout.HEADINGS), "games,staff,tools,admin");
        boolean none = true;
        for (String s : new String[] { "board", "farm", "growth", "premium", "pvp", "smp" }) if (OmniLayout.isHeading(s)) none = false;
        eq("none of the six is a main heading", none, true);
        boolean hosts = true;
        for (String s : new String[] { "board", "farm", "growth", "premium", "pvp", "smp" }) if (!OmniLayout.isHeading(OmniLayout.hostOf(s))) hosts = false;
        eq("every host is a main heading", hosts, true);
        eq("systems inside tools", OmniLayout.systemsOf("tools").toString(), "[smp, premium, farm, growth, board, event]");
        eq("systems inside games", OmniLayout.systemsOf("games").toString(), "[pvp]");
        eq("systems inside admin", OmniLayout.systemsOf("admin").toString(), "[]");
        eq("path smp", OmniLayout.path("smp"), "tools smp");
        eq("path pvp", OmniLayout.path("pvp"), "games pvp");
        eq("path staff", OmniLayout.path("staff"), "staff");

        // relocation of old-layout commands
        eq("relocate smp", OmniLayout.relocate("omni smp home {args}"), "omni tools smp home {args}");
        eq("relocate pvp", OmniLayout.relocate("omni pvp duel request a b"), "omni games pvp duel request a b");
        eq("relocate board", OmniLayout.relocate("omni board toggle"), "omni tools board toggle");
        eq("relocate farm", OmniLayout.relocate("omni farm"), "omni tools farm");
        eq("relocate growth", OmniLayout.relocate("omni growth code {args}"), "omni tools growth code {args}");
        eq("relocate premium", OmniLayout.relocate("omni premium coin buy"), "omni tools premium coin buy");
        eq("relocate keeps the slash", OmniLayout.relocate("/omni smp rtp"), "/omni tools smp rtp");
        eq("relocate keeps leading blanks", OmniLayout.relocate("  omni smp rtp"), "  omni tools smp rtp");
        eq("relocate is case-insensitive on the word", OmniLayout.relocate("omni SMP home"), "omni tools SMP home");
        eq("relocate keeps double blanks", OmniLayout.relocate("omni  smp  home"), "omni  tools smp  home");
        eq("already new layout: tools smp", OmniLayout.relocate("omni tools smp home"), "omni tools smp home");
        eq("already new layout: games pvp", OmniLayout.relocate("omni games pvp stats"), "omni games pvp stats");
        eq("idempotent", OmniLayout.relocate(OmniLayout.relocate("omni smp home")), "omni tools smp home");
        eq("other systems are untouched: staff", OmniLayout.relocate("omni staff"), "omni staff");
        eq("other systems are untouched: games", OmniLayout.relocate("omni games hunter accept"), "omni games hunter accept");
        eq("other systems are untouched: admin", OmniLayout.relocate("omni admin farm list"), "omni admin farm list");
        eq("other systems are untouched: tools kit", OmniLayout.relocate("omni tools kit give a b"), "omni tools kit give a b");
        eq("not an omni command", OmniLayout.relocate("say smp home"), "say smp home");
        eq("a vanilla command that contains the word omni", OmniLayout.relocate("execute as @a run omni smp home"), "execute as @a run omni smp home");
        eq("bare omni", OmniLayout.relocate("omni"), "omni");
        eq("omni with only blanks", OmniLayout.relocate("omni   "), "omni   ");
        eq("empty", OmniLayout.relocate(""), "");
        eq("null", OmniLayout.relocate(null), null);

        // categories (install / uninstall groups keep their names)
        eq("category smp", OmniLayout.category("omni tools smp home {args}"), "smp");
        eq("category pvp", OmniLayout.category("omni games pvp {args}"), "pvp");
        eq("category premium", OmniLayout.category("omni tools premium coin {args}"), "premium");
        eq("category farm", OmniLayout.category("omni tools farm"), "farm");
        eq("category growth", OmniLayout.category("omni tools growth invite"), "growth");
        eq("category board", OmniLayout.category("omni tools board {args}"), "board");
        eq("category staff", OmniLayout.category("omni staff"), "staff");
        eq("category games (hunter)", OmniLayout.category("omni games hunter {args}"), "games");
        eq("category games (mg)", OmniLayout.category("omni games {args}"), "games");
        eq("category tools (kit)", OmniLayout.category("omni tools kit give"), "tools");
        eq("category of an old-layout command", OmniLayout.category("omni smp home"), "smp");
        eq("category of nothing", OmniLayout.category("omni"), "other");

        // redaction prefixes: longest first, every old and new form present
        List<String> p = OmniLayout.redactPrefixes();
        eq("prefix tools smp present", p.contains("tools smp"), true);
        eq("prefix games pvp present", p.contains("games pvp"), true);
        eq("old prefix smp still present", p.contains("smp"), true);
        eq("nested prefix comes before its host", p.indexOf("tools smp") < p.indexOf("tools"), true);
        eq("nested prefix comes before the old short form", p.indexOf("games pvp") < p.indexOf("games"), true);
        String r = "Go there with /omni tools smp sellchest or /omni games pvp arena tp x";
        for (String g : p) r = r.replace("/omni " + g + " ", "/");
        eq("redaction of the new paths", r, "Go there with /sellchest or /arena tp x");


        // Migrate: old 1.x and 2.1 commands end up in the current tree (OmniLayout after the 1.x step); the whole chain is idempotent
        eq("migrate 1.x tpa", Migrate.command("omni tpa {args}"), "omni tools smp tpa {args}");
        eq("migrate 1.x rtp", Migrate.command("omni rtp"), "omni tools smp rtp");
        eq("migrate 1.x duel", Migrate.command("omni duel request a b"), "omni games pvp duel request a b");
        eq("migrate 1.x kit", Migrate.command("omni kit give a b"), "omni tools kit give a b");
        eq("migrate 1.x mg", Migrate.command("omni mg list"), "omni games list");
        eq("migrate 1.x eco balance", Migrate.command("omni eco balance x"), "omni tools smp money balance x");
        eq("migrate 1.x eco give goes to admin", Migrate.command("omni eco give x 5"), "omni admin eco give x 5");
        eq("migrate 1.x market (player)", Migrate.command("omni market search x"), "omni tools smp shop search x");
        eq("migrate 1.x market (admin word)", Migrate.command("omni market list"), "omni admin shop list");
        eq("migrate 2.1 smp market", Migrate.command("omni smp market x"), "omni tools smp shop x");
        eq("migrate 2.1 smp claim", Migrate.command("omni smp claim create"), "omni tools smp land create");
        eq("migrate 2.1 smp setwarp goes to admin", Migrate.command("omni smp setwarp a"), "omni admin setwarp a");
        eq("migrate 2.1 smp home", Migrate.command("omni smp home {args}"), "omni tools smp home {args}");
        eq("migrate 2.1 pvp", Migrate.command("omni pvp {args}"), "omni games pvp {args}");
        eq("migrate 2.1 board", Migrate.command("omni board {args}"), "omni tools board {args}");
        eq("migrate 2.1 premium", Migrate.command("omni premium vip"), "omni tools premium vip");
        eq("migrate 2.1 farm", Migrate.command("omni farm"), "omni tools farm");
        eq("migrate 2.1 growth", Migrate.command("omni growth guide"), "omni tools growth guide");
        eq("migrate keeps the slash", Migrate.command("/omni smp rtp"), "/omni tools smp rtp");
        eq("migrate leaves the current layout alone", Migrate.command("omni tools smp home"), "omni tools smp home");
        eq("migrate leaves admin alone", Migrate.command("omni admin reload"), "omni admin reload");
        eq("migrate leaves vanilla alone", Migrate.command("give @s stone"), "give @s stone");
        eq("migrate is idempotent", Migrate.command(Migrate.command("omni smp market x")), "omni tools smp shop x");
        eq("migrate null", Migrate.command(null), null);

        System.out.println();
        System.out.println("RESULT: " + pass + " passed, " + fail + " failed");
        if (fail > 0) {
            for (String s : FAILED) System.out.println("  FAILED: " + s);
            System.exit(1);
        }
    }
}
