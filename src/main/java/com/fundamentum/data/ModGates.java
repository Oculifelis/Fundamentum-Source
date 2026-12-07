package com.fundamentum.data;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * The mod gate every Fundamentum data folder reads before merging: a file with {@code "needs_mods": [ids]} loads only
 * when all those mods are loaded, and one with {@code "unless_mods": [ids]} only when none of them is. A file that fails
 * is dropped as if it were not there, so a patch for another mod's content never touches the base entry without it.
 * Either key also takes a single string. Older one-off keys ({@code needs_mod} on traits, {@code requires} on biome
 * slices and the rest) keep working beside it.
 */
public final class ModGates {
    private ModGates() { }

    public static final String NEEDS = "needs_mods";
    public static final String UNLESS = "unless_mods";

    /** True when the file may load with the mods loaded now. Anything that is not an object passes. */
    public static boolean passes(JsonElement json) {
        return passes(json, com.fundamentum.port.FVanilla::modLoaded);
    }

    /** True when the file may load, asking {@code loaded} whether a mod id is loaded. */
    public static boolean passes(JsonElement json, Predicate<String> loaded) {
        return reason(json, loaded) == null;
    }

    /** Why the file is dropped ("needs mod x" or "unless mod x"), or null when it loads. */
    public static String reason(JsonElement json, Predicate<String> loaded) {
        if (json == null || !json.isJsonObject()) return null;
        JsonObject o = json.getAsJsonObject();
        for (String m : ids(o.get(NEEDS))) {
            if (!loaded.test(m)) return "needs mod " + m;
        }
        for (String m : ids(o.get(UNLESS))) {
            if (loaded.test(m)) return "unless mod " + m;
        }
        return null;
    }

    /** Mod ids from a string or a list of strings; anything else is empty. */
    public static List<String> ids(JsonElement e) {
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
}
