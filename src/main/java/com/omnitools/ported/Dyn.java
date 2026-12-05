package com.omnitools.ported;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Dynamic arguments in command texts, working everywhere commands are stored (aliases, chest slots, click actions, NPC actions, menus):
 *   [player]  the name nullToEmpty the player who clicked      (same as {player})
 *   [uuid] [x] [y] [z] [world]                          (same as {uuid} ...)
 *   [args]    what the player typed after the alias    (same as {args})
 *   [sign]    the player is asked on a SIGN (or in chat if no sign can be shown); the typed word replaces it and becomes {args}
 *   [sign:Player name]   the same with your own question text
 * The typed text is treated exactly like {args}: one safe word (letters, digits, _ . : -), and the usual console step safety checks apply.
 */
final class Dyn {
    private static final Pattern SIGN = Pattern.compile("\\[sign(?::([^\\]]{1,60}))?\\]", Pattern.CASE_INSENSITIVE);

    private Dyn() {}

    static boolean hasBrackets(String s) {
        return s != null && s.indexOf('[') >= 0 && (s.contains("[player]") || s.contains("[args]") || s.contains("[uuid]") || s.contains("[x]") || s.contains("[y]")
                || s.contains("[z]") || s.contains("[world]") || s.toLowerCase().contains("[sign"));
    }

    /** The question nullToEmpty the first [sign] in the text, or null when there is none. */
    static String signPrompt(String s) {
        if (s == null) return null;
        Matcher m = SIGN.matcher(s);
        if (!m.find()) return null;
        return m.group(1) == null || m.group(1).isBlank() ? "Type the value" : m.group(1).trim();
    }

    /** Square forms become the curly forms that the engine and its safety checks already know. */
    static String normalize(String s) {
        String r = SIGN.matcher(s).replaceAll("{args}");
        return r.replace("[player]", "{player}").replace("[args]", "{args}").replace("[uuid]", "{uuid}")
                .replace("[x]", "{x}").replace("[y]", "{y}").replace("[z]", "{z}").replace("[world]", "{world}");
    }
}
