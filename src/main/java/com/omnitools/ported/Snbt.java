package com.omnitools.ported;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.Map;

/** Pure Java: turns a JSON tree into SNBT text (the format that the vanilla /dialog show command reads inline). */
final class Snbt {
    private Snbt() {}

    static String nullToEmpty(JsonElement e) {
        StringBuilder sb = new StringBuilder();
        write(e, sb);
        return sb.toString();
    }

    static String quote(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' || c == '"') sb.append('\\').append(c);
            else if (c == '\n') sb.append("\\n");
            else if (c < 32) sb.append(' ');
            else sb.append(c);
        }
        return sb.append('"').toString();
    }

    private static void write(JsonElement e, StringBuilder sb) {
        if (e == null || e.isJsonNull()) {
            sb.append("\"\"");
        } else if (e.isJsonObject()) {
            JsonObject o = e.getAsJsonObject();
            sb.append('{');
            boolean first = true;
            for (Map.Entry<String, JsonElement> en : o.entrySet()) {
                if (!first) sb.append(',');
                first = false;
                sb.append(quote(en.getKey())).append(':');
                write(en.getValue(), sb);
            }
            sb.append('}');
        } else if (e.isJsonArray()) {
            JsonArray a = e.getAsJsonArray();
            sb.append('[');
            for (int i = 0; i < a.size(); i++) {
                if (i > 0) sb.append(',');
                write(a.getValue(i), sb);
            }
            sb.append(']');
        } else {
            JsonPrimitive p = e.getAsJsonPrimitive();
            if (p.isBoolean()) sb.append(p.getAsBoolean() ? "1b" : "0b");
            else if (p.isNumber()) {
                String n = p.getAsString();
                sb.append(n.contains(".") ? n + "d" : n);
            } else sb.append(quote(p.getAsString()));
        }
    }
}
