package com.fundamentum.bossbag;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Reads what a loot table can give out of its JSON, for the recipe viewers: each item (or tag) with the least and most
 * it gives and about how likely one roll of the table is to give it. Only JSON is read, so it is the same on every version;
 * conditions other than a plain chance only mark a drop as conditional.
 */
public final class BagLoot {
    /** One possible drop. {@code tag} says {@code id} is an item tag. {@code chance} is 0 to 1. */
    public record Drop(String id, boolean tag, int min, int max, float chance, boolean conditional) { }

    private static final int MAX_DEPTH = 6;
    private static final int MAX_DROPS = 200;

    private BagLoot() { }

    /** The drops of a table; {@code lookup} returns the JSON of another table by its id (or null), for tables that nest. */
    public static List<Drop> flatten(JsonObject table, Function<String, JsonObject> lookup) {
        List<Drop> out = new ArrayList<>();
        table(table, lookup, 0, 1F, false, out);
        return out.size() > MAX_DROPS ? new ArrayList<>(out.subList(0, MAX_DROPS)) : out;
    }

    private static void table(JsonObject table, Function<String, JsonObject> lookup, int depth, float scale, boolean cond, List<Drop> out) {
        if (depth > MAX_DEPTH || !table.has("pools") || !table.get("pools").isJsonArray()) return;
        for (JsonElement p : table.getAsJsonArray("pools")) {
            if (p.isJsonObject()) pool(p.getAsJsonObject(), lookup, depth, scale, cond, out);
        }
    }

    private static void pool(JsonObject pool, Function<String, JsonObject> lookup, int depth, float scale, boolean cond, List<Drop> out) {
        double[] rolls = range(pool.get("rolls"), 1, 1);
        float poolChance = chance(pool.get("conditions"));
        boolean poolCond = cond || otherConditions(pool.get("conditions"));
        if (!pool.has("entries") || !pool.get("entries").isJsonArray()) return;
        JsonArray entries = pool.getAsJsonArray("entries");
        double total = 0;
        for (JsonElement e : entries) if (e.isJsonObject()) total += weight(e.getAsJsonObject());
        if (total <= 0) return;
        int[] count = count(pool.get("functions"), new int[] {1, 1});
        int n = Math.max(1, (int) Math.round((rolls[0] + rolls[1]) / 2));
        for (JsonElement e : entries) {
            if (!e.isJsonObject()) continue;
            JsonObject entry = e.getAsJsonObject();
            double p = weight(entry) / total;
            double perRoll = p * chance(entry.get("conditions"));
            float c = (float) (1 - Math.pow(1 - perRoll, n)) * poolChance * scale;
            entry(entry, lookup, depth, c, poolCond || otherConditions(entry.get("conditions")), count, out);
        }
    }

    private static void entry(JsonObject entry, Function<String, JsonObject> lookup, int depth, float chance, boolean cond, int[] inherited,
            List<Drop> out) {
        String type = entry.has("type") ? entry.get("type").getAsString() : "";
        if (type.startsWith("minecraft:")) type = type.substring(10);
        int[] count = count(entry.get("functions"), inherited);
        boolean fn = hasUncountedFunction(entry.get("functions"));
        switch (type) {
            case "item" -> {
                if (entry.has("name")) out.add(new Drop(entry.get("name").getAsString(), false, count[0], count[1], clamp(chance), cond || fn));
            }
            case "tag" -> {
                if (entry.has("name")) out.add(new Drop(entry.get("name").getAsString(), true, count[0], count[1], clamp(chance), cond || fn));
            }
            case "loot_table" -> {
                JsonElement v = entry.get("value");
                if (v != null && v.isJsonPrimitive()) {
                    JsonObject other = lookup.apply(v.getAsString());
                    if (other != null) table(other, lookup, depth + 1, chance, cond || fn, out);
                }
            }
            case "alternatives", "group", "sequence" -> {
                JsonElement kids = entry.get("children");
                if (kids != null && kids.isJsonArray()) {
                    boolean first = type.equals("alternatives");
                    for (JsonElement k : kids.getAsJsonArray()) {
                        if (!k.isJsonObject()) continue;
                        JsonObject child = k.getAsJsonObject();
                        float kc = chance * chance(child.get("conditions"));
                        entry(child, lookup, depth, kc, cond || fn || first || otherConditions(child.get("conditions")), count, out);
                    }
                }
            }
            default -> { }
        }
    }

    private static double weight(JsonObject entry) {
        return entry.has("weight") ? Math.max(0, entry.get("weight").getAsDouble()) : 1;
    }

    private static float clamp(float c) {
        return Math.max(0F, Math.min(1F, c));
    }

    /** The product of the plain chances in a list of conditions (1 with none). */
    private static float chance(JsonElement conditions) {
        double c = 1;
        if (conditions != null && conditions.isJsonArray()) {
            for (JsonElement e : conditions.getAsJsonArray()) {
                if (!e.isJsonObject()) continue;
                JsonObject o = e.getAsJsonObject();
                String t = o.has("condition") ? o.get("condition").getAsString() : "";
                if ((t.equals("minecraft:random_chance") || t.equals("minecraft:random_chance_with_looting")
                        || t.equals("minecraft:random_chance_with_enchanted_bonus")) && o.has("chance")) {
                    double[] r = range(o.get("chance"), 1, 1);
                    c *= Math.max(0, Math.min(1, r[0]));
                }
            }
        }
        return (float) c;
    }

    /** Whether any condition is something other than a plain chance. */
    private static boolean otherConditions(JsonElement conditions) {
        if (conditions == null || !conditions.isJsonArray()) return false;
        for (JsonElement e : conditions.getAsJsonArray()) {
            if (!e.isJsonObject()) continue;
            String t = e.getAsJsonObject().has("condition") ? e.getAsJsonObject().get("condition").getAsString() : "";
            if (!t.equals("minecraft:random_chance") && !t.equals("minecraft:random_chance_with_looting")
                    && !t.equals("minecraft:random_chance_with_enchanted_bonus")) return true;
        }
        return false;
    }

    /** The count set by the last set_count in a list of functions, else {@code fallback}. */
    private static int[] count(JsonElement functions, int[] fallback) {
        int[] out = fallback;
        if (functions != null && functions.isJsonArray()) {
            for (JsonElement e : functions.getAsJsonArray()) {
                if (!e.isJsonObject()) continue;
                JsonObject o = e.getAsJsonObject();
                String f = o.has("function") ? o.get("function").getAsString() : "";
                if (f.equals("minecraft:set_count") && o.has("count") && !(o.has("add") && o.get("add").getAsBoolean())) {
                    double[] r = range(o.get("count"), 1, 1);
                    out = new int[] {Math.max(1, (int) Math.floor(r[0])), Math.max(1, (int) Math.ceil(r[1]))};
                }
            }
        }
        return out;
    }

    /** Whether a function changes what an entry gives beyond its count, or counts in a way that cannot be shown (looting, say). */
    private static boolean hasUncountedFunction(JsonElement functions) {
        if (functions == null || !functions.isJsonArray()) return false;
        for (JsonElement e : functions.getAsJsonArray()) {
            if (!e.isJsonObject()) continue;
            JsonObject o = e.getAsJsonObject();
            String f = o.has("function") ? o.get("function").getAsString() : "";
            if (f.equals("minecraft:looting_enchant") || f.equals("minecraft:enchanted_count_increase")) return true;
        }
        return false;
    }

    /** A number or number provider as {min, max}. */
    private static double[] range(JsonElement e, double min, double max) {
        if (e == null || e.isJsonNull()) return new double[] {min, max};
        if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber()) return new double[] {e.getAsDouble(), e.getAsDouble()};
        if (e.isJsonObject()) {
            JsonObject o = e.getAsJsonObject();
            if (o.has("value")) return range(o.get("value"), min, max);
            if (o.has("min") || o.has("max")) {
                double lo = o.has("min") ? range(o.get("min"), min, min)[0] : min;
                double hi = o.has("max") ? range(o.get("max"), max, max)[1] : max;
                return new double[] {lo, hi};
            }
            if (o.has("n") && o.has("p")) {
                double n = range(o.get("n"), 1, 1)[0];
                double p = range(o.get("p"), 1, 1)[0];
                return new double[] {n * p, n * p};
            }
        }
        return new double[] {min, max};
    }
}
