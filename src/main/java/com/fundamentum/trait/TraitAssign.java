package com.fundamentum.trait;

import com.fundamentum.item.ItemMatcher;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.item.Item;
import org.jetbrains.annotations.Nullable;

/**
 * A trait assignment, {@code data/<ns>/fundamentum/trait_assign/<name>.json}: items (ids or {@code #tags}, and
 * {@code classes}), traits with their tier, traits to remove, {@code replace} to drop every trait given before it,
 * {@code hide_tooltip}, and a {@code priority} (lower runs first, ties by file id). A trait key may carry an instance,
 * {@code "ns:trait#second"}, to give the same trait twice; removing the plain id removes every instance.
 */
public record TraitAssign(ItemMatcher items, Set<String> classes, Map<TraitKey, Integer> traits, List<TraitKey> remove,
                          boolean replace, @Nullable Boolean hideTooltip, int priority, boolean active) {
    public static TraitAssign fromJson(JsonObject json) {
        List<TraitKey> remove = new ArrayList<>();
        if (json.has("remove")) {
            JsonElement r = json.get("remove");
            if (r.isJsonArray()) r.getAsJsonArray().forEach(e -> remove.add(TraitKey.parse(e.getAsString())));
            else remove.add(TraitKey.parse(r.getAsString()));
        }
        return new TraitAssign(items(json), classes(json), traits(json), List.copyOf(remove),
            GsonHelper.getAsBoolean(json, "replace", false), hideTooltip(json), GsonHelper.getAsInt(json, "priority", 0), Trait.needsMet(json));
    }

    /** True when the item is listed in {@code items} or its class is, extends or implements one of {@code classes}. */
    public boolean matches(Item item) {
        return this.items.test(item) || TraitRules.extendsAny(item.getClass(), this.classes);
    }

    /** Removes one key, or every instance of a trait when the key is plain. */
    static void removeFrom(Map<TraitKey, Integer> picked, TraitKey key) {
        if (key.plain()) picked.keySet().removeIf(k -> k.id().equals(key.id()));
        else picked.remove(key);
    }

    /** {@code items}, which may be left out when {@code classes} is given. */
    static ItemMatcher items(JsonObject json) {
        if (json.has("items")) return ItemMatcher.parse(json.get("items"));
        if (!json.has("classes")) throw new IllegalArgumentException("needs items or classes");
        return new ItemMatcher(List.of(), List.of());
    }

    static Set<String> classes(JsonObject json) {
        Set<String> out = new TreeSet<>();
        if (json.has("classes")) {
            JsonElement c = json.get("classes");
            if (c.isJsonArray()) c.getAsJsonArray().forEach(e -> out.add(e.getAsString()));
            else out.add(c.getAsString());
        }
        return Set.copyOf(out);
    }

    static @Nullable Boolean hideTooltip(JsonObject json) {
        return json.has("hide_tooltip") ? GsonHelper.getAsBoolean(json, "hide_tooltip") : null;
    }

    /** {@code "traits": {"ns:trait": tier, "ns:trait#second": tier}}, tiers from 1. */
    static Map<TraitKey, Integer> traits(JsonObject json) {
        Map<TraitKey, Integer> out = new LinkedHashMap<>();
        if (json.has("traits")) {
            for (var e : GsonHelper.getAsJsonObject(json, "traits").entrySet()) {
                int tier = e.getValue().getAsInt();
                if (tier < 1) {
                    throw new IllegalArgumentException("trait " + e.getKey() + " tier must be 1 or more, not " + tier);
                }
                out.put(TraitKey.parse(e.getKey()), tier);
            }
        }
        return out;
    }
}
