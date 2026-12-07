package com.fundamentum.condition;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * One conditional tag file, read without the game (so it can be checked in plain unit tests). See {@link ConditionalTags}
 * for what the file does and docs/CONDITIONAL-TAGS.md for the format.
 *
 * @param registry   {@code "item"} or {@code "entity_type"}
 * @param tag        the tag the values join, without {@code #}
 * @param ids        the values that are single ids
 * @param tags       the values that are tags (without {@code #}): every member of that tag joins
 * @param conditions the Fundamentum conditions that must all hold (null or missing always holds)
 */
public record ConditionalTagSpec(String registry, String tag, Set<String> ids, Set<String> tags, JsonElement conditions) {
    public static final String ITEM = "item";
    public static final String ENTITY_TYPE = "entity_type";

    /** Reads a file. Throws {@link IllegalArgumentException} with a plain message when a field is wrong. */
    public static ConditionalTagSpec parse(JsonObject o) {
        String registry = o.has("registry") ? o.get("registry").getAsString().toLowerCase(Locale.ROOT) : ITEM;
        if (registry.startsWith("minecraft:")) {
            registry = registry.substring("minecraft:".length());
        }
        if (!registry.equals(ITEM) && !registry.equals(ENTITY_TYPE)) {
            throw new IllegalArgumentException("\"registry\" must be \"item\" or \"entity_type\", not \"" + registry + "\"");
        }
        if (!o.has("tag") || !o.get("tag").isJsonPrimitive()) {
            throw new IllegalArgumentException("\"tag\" is missing");
        }
        String tag = id(o.get("tag").getAsString(), "tag");
        if (!o.has("values") || !o.get("values").isJsonArray() || o.getAsJsonArray("values").isEmpty()) {
            throw new IllegalArgumentException("\"values\" must be a list with at least one id or #tag");
        }
        Set<String> ids = new LinkedHashSet<>();
        Set<String> tags = new LinkedHashSet<>();
        for (JsonElement v : o.getAsJsonArray("values")) {
            String s = v.getAsString();
            if (s.startsWith("#")) {
                tags.add(id(s.substring(1), "values"));
            } else {
                ids.add(id(s, "values"));
            }
        }
        JsonElement conditions = o.get("conditions");
        if (conditions != null && !conditions.isJsonNull() && !conditions.isJsonArray() && !conditions.isJsonObject()) {
            throw new IllegalArgumentException("\"conditions\" must be a condition object or a list of them");
        }
        return new ConditionalTagSpec(registry, tag, Set.copyOf(ids), Set.copyOf(tags), conditions);
    }

    public static ConditionalTagSpec parse(String json) {
        return parse(JsonParser.parseString(json).getAsJsonObject());
    }

    /** {@code ns:path}, with {@code minecraft:} added to a bare path. */
    static String id(String s, String field) {
        String id = s.indexOf(':') < 0 ? "minecraft:" + s : s;
        int colon = id.indexOf(':');
        if (colon == 0 || colon == id.length() - 1 || !id.toLowerCase(Locale.ROOT).equals(id) || id.indexOf(' ') >= 0
            || id.indexOf(':', colon + 1) >= 0) {
            throw new IllegalArgumentException("\"" + field + "\" has a bad id \"" + s + "\"");
        }
        return id;
    }

    /** Whether the time of day (0 to 23999) is inside {@code min..max}; a window with min above max wraps past midnight. */
    public static boolean inWindow(long timeOfDay, long min, long max) {
        long t = Math.floorMod(timeOfDay, 24000L);
        long lo = Math.floorMod(min, 24000L);
        long hi = Math.floorMod(max, 24000L);
        return lo <= hi ? t >= lo && t <= hi : t >= lo || t <= hi;
    }

    /** The condition list as a list, for tools that show it. */
    public List<JsonElement> conditionList() {
        List<JsonElement> out = new ArrayList<>();
        if (this.conditions == null || this.conditions.isJsonNull()) {
            return out;
        }
        if (this.conditions.isJsonArray()) {
            JsonArray a = this.conditions.getAsJsonArray();
            a.forEach(out::add);
        } else {
            out.add(this.conditions);
        }
        return out;
    }
}
