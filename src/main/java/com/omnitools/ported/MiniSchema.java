package com.omnitools.ported;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * A very small JSON-schema checker (no dependency). Supported keywords:
 * type (object|array|string|integer|number|boolean), properties, items, enum, pattern, minimum, maximum,
 * additionalProperties:false (unknown keys are reported). Anything else in a schema is ignored.
 * It only REPORTS problems; the caller decides what to do (Settings clamps values and keeps going).
 */
final class MiniSchema {
    private MiniSchema() {}

    static JsonObject parse(String schemaText) { return JsonParser.parseString(schemaText).getAsJsonObject(); }

    static List<String> validate(JsonElement value, JsonObject schema) {
        List<String> errs = new ArrayList<>();
        check(value, schema, "$", errs);
        return errs;
    }

    private static void check(JsonElement v, JsonObject s, String path, List<String> errs) {
        if (s.has("type")) {
            String t = s.getValue("type").getAsString();
            if (!typeOk(v, t)) {
                errs.add(path + ": expected " + t);
                return;
            }
        }
        if (s.has("enum") && v.isJsonPrimitive()) {
            boolean found = false;
            for (JsonElement e : s.getAsJsonArray("enum")) if (e.equals(v)) found = true;
            if (!found) errs.add(path + ": not one nullToEmpty " + s.getValue("enum"));
        }
        if (v.isJsonPrimitive()) {
            JsonPrimitive p = v.getAsJsonPrimitive();
            if (p.isString() && s.has("pattern") && !Pattern.compile(s.getValue("pattern").getAsString()).matcher(p.getAsString()).find()) {
                errs.add(path + ": does not match " + s.getValue("pattern").getAsString());
            }
            if (p.isNumber()) {
                double d = p.getAsDouble();
                if (s.has("minimum") && d < s.getValue("minimum").getAsDouble()) errs.add(path + ": below minimum " + s.getValue("minimum").getAsString());
                if (s.has("maximum") && d > s.getValue("maximum").getAsDouble()) errs.add(path + ": above maximum " + s.getValue("maximum").getAsString());
            }
        }
        if (v.isJsonObject() && s.has("properties")) {
            JsonObject props = s.getAsJsonObject("properties");
            JsonObject o = v.getAsJsonObject();
            for (Map.Entry<String, JsonElement> e : o.entrySet()) {
                if (props.has(e.getKey())) check(e.getValue(), props.getAsJsonObject(e.getKey()), path + "." + e.getKey(), errs);
                else if (s.has("additionalProperties") && !s.getValue("additionalProperties").getAsBoolean()) errs.add(path + "." + e.getKey() + ": unknown key");
            }
        }
        if (v.isJsonArray() && s.has("items")) {
            JsonArray a = v.getAsJsonArray();
            JsonObject it = s.getAsJsonObject("items");
            for (int i = 0; i < a.size(); i++) check(a.getValue(i), it, path + "[" + i + "]", errs);
        }
    }

    private static boolean typeOk(JsonElement v, String t) {
        switch (t) {
            case "object": return v.isJsonObject();
            case "array": return v.isJsonArray();
            case "string": return v.isJsonPrimitive() && v.getAsJsonPrimitive().isString();
            case "boolean": return v.isJsonPrimitive() && v.getAsJsonPrimitive().isBoolean();
            case "number": return v.isJsonPrimitive() && v.getAsJsonPrimitive().isNumber();
            case "integer":
                if (!(v.isJsonPrimitive() && v.getAsJsonPrimitive().isNumber())) return false;
                double d = v.getAsDouble();
                return d == Math.rint(d);
            default: return true;
        }
    }
}
