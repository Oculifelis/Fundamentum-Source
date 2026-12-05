package com.fundamentum.guide;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Theme variants. A variant is a theme file with {@code "parent": "ns:id"} that changes colours, the accent, the frame
 * tint, its pictures ({@code texture}, {@code plate} and the free {@code sprites} map), its {@code font} and the name and tags; the style
 * and everything else comes from the parent. A parent may name the variant it shows by default with
 * {@code "default_variant"}, and the variant that is its light look with {@code "light_variant"}; each must be a variant of it, or it is dropped with a log line.
 * Variants go one level deep: a variant whose parent is itself a variant is skipped with a log line, as is one whose
 * parent does not load. A bare parent path is looked up in the variant's own namespace, then in {@code fundamentum}.
 * Works on plain JSON with theme ids as {@code "ns:path"} strings and touches no game class, so unit tests can run it.
 * The same file on every version.
 */
public final class GuideThemeVariants {
    /** Top-level keys a variant may set; they are merged over the parent's. */
    public static final Set<String> KEYS = Set.of("name", "tags", "backdrop", "colors", "shadow", "accent", "bevel",
        "well", "page", "slot", "gradient", "beads", "ribbon", "rainbow", "sprites", "texture", "plate", "font");

    private GuideThemeVariants() { }

    /** Whether this theme file names a parent. */
    public static boolean isVariant(JsonObject json) {
        return json.has("parent") && json.get("parent").isJsonPrimitive();
    }

    /**
     * Every theme ready to parse: base themes as they are, and each variant as a copy of its parent with the variant's
     * changes on top and {@code "parent"} set to the parent's full id. Skipped variants are left out and reported.
     */
    public static Map<String, JsonObject> resolve(Map<String, JsonObject> raw, List<String> problems) {
        Map<String, JsonObject> out = new TreeMap<>();
        for (Map.Entry<String, JsonObject> e : raw.entrySet()) {
            if (!isVariant(e.getValue())) out.put(e.getKey(), e.getValue());
        }
        for (Map.Entry<String, JsonObject> e : raw.entrySet()) {
            String id = e.getKey();
            JsonObject variant = e.getValue();
            if (!isVariant(variant)) continue;
            String parentId = find(raw, id, variant.get("parent").getAsString().trim());
            if (parentId == null) {
                problems.add("theme " + id + ": parent " + variant.get("parent").getAsString() + " is not loaded, variant skipped");
                continue;
            }
            JsonObject parent = raw.get(parentId);
            if (isVariant(parent)) {
                problems.add("theme " + id + ": parent " + parentId + " is a variant itself; variants go one level deep, variant skipped");
                continue;
            }
            out.put(id, apply(id, parentId, parent, variant, problems));
        }
        // a parent's default variant and light variant, as full ids, only when each really is a variant of that parent
        for (String key : new String[] {"default_variant", "light_variant"}) {
            for (Map.Entry<String, JsonObject> e : out.entrySet()) {
                JsonObject base = e.getValue();
                if (isVariant(base) || !base.has(key)) continue;
                JsonObject copy = base.deepCopy();
                JsonElement dv = copy.remove(key);
                String want = dv.isJsonPrimitive() ? dv.getAsString().trim() : "";
                String full = want.indexOf(':') >= 0 ? want : namespace(e.getKey()) + ":" + want;
                JsonObject v = out.get(full);
                if (v != null && isVariant(v) && e.getKey().equals(v.get("parent").getAsString())) copy.addProperty(key, full);
                else problems.add("theme " + e.getKey() + ": " + key + " " + want + " is not a variant of it, ignored");
                e.setValue(copy);
            }
        }
        return out;
    }

    /** The parent's JSON with the variant's allowed keys merged on top. */
    static JsonObject apply(String id, String parentId, JsonObject parent, JsonObject variant, List<String> problems) {
        JsonObject j = parent.deepCopy();
        for (Map.Entry<String, JsonElement> e : variant.entrySet()) {
            String key = e.getKey();
            if (key.equals("parent")) continue;
            if (KEYS.contains(key)) {
                put(j, key, e.getValue());
            } else {
                problems.add("theme " + id + ": a variant cannot change \"" + key + "\", ignored");
            }
        }
        j.remove("default_variant");
        j.remove("light_variant");
        j.addProperty("parent", parentId);
        return j;
    }

    private static String find(Map<String, JsonObject> raw, String id, String parent) {
        if (parent.indexOf(':') >= 0) return raw.containsKey(parent) ? parent : null;
        String own = namespace(id) + ":" + parent;
        if (raw.containsKey(own)) return own;
        String fund = "fundamentum:" + parent;
        return raw.containsKey(fund) ? fund : null;
    }

    private static String namespace(String id) {
        int colon = id.indexOf(':');
        return colon < 0 ? "minecraft" : id.substring(0, colon);
    }

    private static void put(JsonObject base, String key, JsonElement value) {
        JsonElement b = base.get(key);
        if (b != null && b.isJsonObject() && value.isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : value.getAsJsonObject().entrySet()) put(b.getAsJsonObject(), e.getKey(), e.getValue());
        } else {
            base.add(key, value.deepCopy());
        }
    }
}
