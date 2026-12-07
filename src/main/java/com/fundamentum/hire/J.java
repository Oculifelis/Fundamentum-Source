package com.fundamentum.hire;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;

/** Small JSON readers shared by the hiring classes. */
final class J {
    private J() { }

    static final JsonObject EMPTY = new JsonObject();

    static JsonObject o(JsonObject j, String key) {
        JsonElement e = j == null ? null : j.get(key);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : EMPTY;
    }

    static boolean has(JsonObject j, String key) {
        return j != null && j.has(key) && !j.get(key).isJsonNull();
    }

    static double d(JsonObject j, String key, double def) {
        try {
            return has(j, key) ? j.get(key).getAsDouble() : def;
        } catch (RuntimeException e) {
            return def;
        }
    }

    static int i(JsonObject j, String key, int def) {
        return (int) Math.round(d(j, key, def));
    }

    static boolean b(JsonObject j, String key, boolean def) {
        try {
            return has(j, key) ? j.get(key).getAsBoolean() : def;
        } catch (RuntimeException e) {
            return def;
        }
    }

    static String s(JsonObject j, String key, String def) {
        try {
            return has(j, key) && j.get(key).isJsonPrimitive() ? j.get(key).getAsString() : def;
        } catch (RuntimeException e) {
            return def;
        }
    }

    /** Strings from a string or a list of strings. */
    static List<String> strings(JsonElement e) {
        List<String> out = new ArrayList<>();
        if (e == null || e.isJsonNull()) return out;
        if (e.isJsonPrimitive()) {
            out.add(e.getAsString());
        } else if (e.isJsonArray()) {
            for (JsonElement x : e.getAsJsonArray()) {
                if (x.isJsonPrimitive()) out.add(x.getAsString());
            }
        }
        return out;
    }

    /** Objects from an object or a list of objects. */
    static List<JsonObject> objects(JsonElement e) {
        List<JsonObject> out = new ArrayList<>();
        if (e == null || e.isJsonNull()) return out;
        if (e.isJsonObject()) {
            out.add(e.getAsJsonObject());
        } else if (e.isJsonArray()) {
            for (JsonElement x : e.getAsJsonArray()) {
                if (x.isJsonObject()) out.add(x.getAsJsonObject());
            }
        }
        return out;
    }
}
