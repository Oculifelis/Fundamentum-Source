package com.fundamentum.faction;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Folds every pack's copy of one faction id into one, the way tags merge. Copies come lowest pack first.
 * <ul>
 *   <li>{@code members} and {@code professions} add up from every copy.</li>
 *   <li>{@code relations} and {@code actions} merge key by key; a higher pack wins a key both set.</li>
 *   <li>{@code ranks} merge by rank id; a higher pack's rank replaces the lower one with the same id.</li>
 *   <li>{@code drift} and {@code membership} merge field by field; every other field comes from the highest pack
 *       that sets it.</li>
 *   <li>A copy with {@code "replace": true} drops everything below it.</li>
 * </ul>
 */
public final class FactionMerge {
    private FactionMerge() {
    }

    /** The merged faction, or null when no copy is a JSON object. */
    public static JsonObject fold(List<JsonElement> copies) {
        JsonObject out = null;
        for (JsonElement e : copies) {
            if (e == null || !e.isJsonObject()) continue;
            JsonObject c = e.getAsJsonObject();
            boolean replace = c.has("replace") && c.get("replace").isJsonPrimitive() && c.get("replace").getAsBoolean();
            if (out == null || replace) out = new JsonObject();
            merge(out, c);
        }
        if (out != null) out.remove("replace");
        return out;
    }

    private static void merge(JsonObject into, JsonObject from) {
        for (Map.Entry<String, JsonElement> en : from.entrySet()) {
            String k = en.getKey();
            JsonElement v = en.getValue();
            JsonElement old = into.get(k);
            switch (k) {
                case "replace" -> { }
                case "members", "professions" -> into.add(k, union(old, v));
                case "relations", "actions", "drift", "membership" -> into.add(k, byKey(old, v));
                case "ranks" -> into.add(k, ranks(old, v));
                default -> into.add(k, v.deepCopy());
            }
        }
    }

    private static JsonElement union(JsonElement old, JsonElement add) {
        if (old == null || !old.isJsonArray() || !add.isJsonArray()) return add.deepCopy();
        Set<JsonElement> seen = new LinkedHashSet<>();
        old.getAsJsonArray().forEach(seen::add);
        add.getAsJsonArray().forEach(seen::add);
        JsonArray out = new JsonArray();
        seen.forEach(x -> out.add(x.deepCopy()));
        return out;
    }

    private static JsonElement byKey(JsonElement old, JsonElement add) {
        if (old == null || !old.isJsonObject() || !add.isJsonObject()) return add.deepCopy();
        JsonObject out = old.getAsJsonObject().deepCopy();
        add.getAsJsonObject().entrySet().forEach(en -> out.add(en.getKey(), en.getValue().deepCopy()));
        return out;
    }

    private static JsonElement ranks(JsonElement old, JsonElement add) {
        if (old == null || !old.isJsonArray() || !add.isJsonArray()) return add.deepCopy();
        Map<String, JsonElement> byId = new LinkedHashMap<>();
        int anon = 0;
        for (JsonArray a : List.of(old.getAsJsonArray(), add.getAsJsonArray())) {
            for (JsonElement r : a) {
                String id = r.isJsonObject() && r.getAsJsonObject().has("id") ? r.getAsJsonObject().get("id").getAsString() : "\0" + anon++;
                byId.put(id, r.deepCopy());
            }
        }
        JsonArray out = new JsonArray();
        byId.values().forEach(out::add);
        return out;
    }
}
