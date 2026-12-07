package com.fundamentum.faction;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * One file in {@code data/<ns>/fundamentum/provoke/*.json}: while a player's item matches, members of the named
 * factions near that player turn on them.
 * <pre>{
 *   "faction": "mypack:cult",           // or a list of faction ids
 *   "item": "minecraft:shield",         // item id or #item_tag, or a list of them
 *   "when": "using",                    // using (default): the item is in use, e.g. a raised shield;
 *                                       // blocking: a raised shield past its block delay; held: in either hand
 *   "radius": 16,                       // blocks; left out means the provoke config's radius
 *   "linger_seconds": 5,                // how long members keep the target after it stops; left out means the config's
 *   "enabled": true                     // false turns the entry off (put a file at the same path in a higher pack)
 * }</pre>
 * The highest pack's copy of a path wins whole. Strings stay strings here; ids are checked where they are used.
 */
record ProvokeEntry(List<String> factions, List<String> items, When when, double radius, double lingerSeconds, boolean enabled) {
    /** When the item counts. */
    enum When { USING, BLOCKING, HELD }

    static final ProvokeEntry OFF = new ProvokeEntry(List.of(), List.of(), When.USING, Double.NaN, Double.NaN, false);

    /** Reads one entry. Throws IllegalArgumentException on a missing faction or item or an unknown {@code when}. */
    static ProvokeEntry parse(JsonObject o) {
        if (o.has("enabled") && !o.get("enabled").getAsBoolean()) return OFF;
        List<String> factions = strings(o, "faction");
        if (factions.isEmpty()) factions = strings(o, "factions");
        List<String> items = strings(o, "item");
        if (items.isEmpty()) items = strings(o, "items");
        if (factions.isEmpty()) throw new IllegalArgumentException("missing faction");
        if (items.isEmpty()) throw new IllegalArgumentException("missing item");
        When when;
        String w = o.has("when") ? o.get("when").getAsString().toLowerCase(Locale.ROOT) : "using";
        try {
            when = When.valueOf(w.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("unknown when \"" + w + "\" (using, blocking or held)");
        }
        double radius = o.has("radius") ? o.get("radius").getAsDouble() : Double.NaN;
        double linger = o.has("linger_seconds") ? o.get("linger_seconds").getAsDouble() : Double.NaN;
        return new ProvokeEntry(List.copyOf(factions), List.copyOf(items), when, radius, linger, true);
    }

    private static List<String> strings(JsonObject o, String key) {
        if (!o.has(key)) return List.of();
        JsonElement e = o.get(key);
        List<String> out = new ArrayList<>();
        if (e.isJsonArray()) {
            JsonArray a = e.getAsJsonArray();
            for (JsonElement x : a) out.add(x.getAsString());
        } else {
            out.add(e.getAsString());
        }
        return out;
    }
}
