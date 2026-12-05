package com.omnitools.ported;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** One list nullToEmpty every command line, used by /omni help, /omni <system> help and /omni search. Pure Java. */
final class HelpIndex {
    static final class Line {
        final String section, usage, text;
        final boolean admin;

        Line(String section, String usage, String text, boolean admin) {
            this.section = section;
            this.usage = usage;
            this.text = text;
            this.admin = admin;
        }
    }

    static final List<Line> LINES = new ArrayList<>();

    private HelpIndex() {}

    static void add(String section, String usage, String text, boolean admin) { LINES.add(new Line(section, usage, text, admin)); }

    static List<Line> search(String word, boolean includeAdmin) {
        String w = word.toLowerCase(Locale.ROOT);
        List<Line> out = new ArrayList<>();
        for (Line l : LINES) {
            if (l.admin && !includeAdmin) continue;
            if (l.usage.toLowerCase(Locale.ROOT).contains(w) || l.text.toLowerCase(Locale.ROOT).contains(w) || l.section.equalsIgnoreCase(w)) out.add(l);
        }
        return out;
    }

    static List<Line> section(String section, boolean includeAdmin) {
        List<Line> out = new ArrayList<>();
        for (Line l : LINES) if (l.section.equalsIgnoreCase(section) && (includeAdmin || !l.admin)) out.add(l);
        return out;
    }
}
