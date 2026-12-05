package com.example.omni_tools;

import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

/** Rules for announcements written as tellraw JSON (pure, only Gson). */
final class AnnLogic {
    private AnnLogic() {}

    /** A message that starts with { or [ is meant as tellraw JSON. */
    static boolean looksRaw(String t) {
        if (t == null) return false;
        String s = t.stripLeading();
        return s.startsWith("{") || s.startsWith("[");
    }

    /** null = valid JSON text component, else a short error. */
    static String jsonError(String t) {
        try {
            JsonParser.parseString(t);
            return null;
        } catch (JsonParseException | IllegalStateException e) {
            String m = e.getMessage() == null ? "invalid JSON" : e.getMessage();
            return m.length() > 120 ? m.substring(0, 120) : m;
        }
    }

    /** The JSON on one line (a command cannot contain a line break). */
    static String oneLine(String t) { return t.strip().replace("\r", "").replace("\n", ""); }
}
