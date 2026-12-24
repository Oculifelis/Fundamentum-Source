package com.fundamentum.trait;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The plain rules behind trait files, free of game classes so unit tests can run them: weapon kinds, class matching,
 * trait instance keys and the tooltip's format arguments.
 */
public final class TraitRules {
    private TraitRules() { }

    /** Weapon kinds as bits: a hit is exactly one of them, a filter may allow several. */
    public static final int MELEE = 1;
    public static final int THROWN = 2;
    public static final int RANGED = 4;
    public static final int ALL_KINDS = MELEE | THROWN | RANGED;

    private static final Pattern INSTANCE = Pattern.compile("[a-z0-9_.-]+");

    /**
     * Reads a {@code weapon_kind} field: {@code "melee"}, {@code "thrown"}, {@code "ranged"} or a list of them. A missing
     * field allows every kind.
     */
    public static int kinds(JsonElement json) {
        if (json == null || json.isJsonNull()) return ALL_KINDS;
        int out = 0;
        if (json.isJsonArray()) {
            for (JsonElement e : json.getAsJsonArray()) out |= kind(e.getAsString());
        } else {
            out = kind(json.getAsString());
        }
        if (out == 0) throw new IllegalArgumentException("weapon_kind names no kind");
        return out;
    }

    public static int kind(String name) {
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "melee" -> MELEE;
            case "thrown" -> THROWN;
            case "ranged" -> RANGED;
            default -> throw new IllegalArgumentException("weapon_kind must be melee, thrown or ranged, not " + name);
        };
    }

    /** The kind of a hit: melee without a projectile, ranged when a launcher fired it, else thrown. */
    public static int kindOf(boolean projectile, boolean launcher) {
        if (!projectile) return MELEE;
        return launcher ? RANGED : THROWN;
    }

    public static String kindName(int kind) {
        return switch (kind) {
            case MELEE -> "melee";
            case THROWN -> "thrown";
            case RANGED -> "ranged";
            default -> "none";
        };
    }

    /** True when the class is, extends or implements one of the named classes (full Java names). */
    public static boolean extendsAny(Class<?> c, Set<String> names) {
        if (names.isEmpty()) return false;
        for (; c != null && c != Object.class; c = c.getSuperclass()) {
            if (names.contains(c.getName())) return true;
            for (Class<?> i : c.getInterfaces()) {
                if (names.contains(i.getName()) || extendsAny(i, names)) return true;
            }
        }
        return false;
    }

    /**
     * Splits a trait key, {@code "ns:trait"} or {@code "ns:trait#instance"}, into the trait id and the instance name
     * ("" when none). Instance names use lower case letters, digits, {@code _}, {@code .} and {@code -}.
     */
    public static String[] splitKey(String key) {
        int hash = key.indexOf('#');
        if (hash < 0) return new String[] {key, ""};
        String instance = key.substring(hash + 1);
        if (!INSTANCE.matcher(instance).matches()) {
            throw new IllegalArgumentException("bad trait instance name in " + key);
        }
        return new String[] {key.substring(0, hash), instance};
    }

    /**
     * The tooltip's format arguments for one tier. Each entry of {@code spec} names a field of the tier's effects:
     * {@code "amount"} reads the first effect, {@code "2.amount"} the second. An object entry,
     * {@code {"field": "chance", "effect": 2, "scale": 100}}, also multiplies a number. Numbers drop trailing zeros
     * and keep at most two decimals. A field that is missing gives "?".
     */
    public static List<String> args(JsonElement spec, List<JsonObject> effects) {
        if (spec == null || spec.isJsonNull()) return List.of();
        JsonArray list;
        if (spec.isJsonArray()) {
            list = spec.getAsJsonArray();
        } else {
            list = new JsonArray();
            list.add(spec);
        }
        List<String> out = new ArrayList<>();
        for (JsonElement e : list) {
            String field;
            int effect = 1;
            double scale = 1;
            if (e.isJsonObject()) {
                JsonObject o = e.getAsJsonObject();
                field = o.get("field").getAsString();
                if (o.has("effect")) effect = o.get("effect").getAsInt();
                if (o.has("scale")) scale = o.get("scale").getAsDouble();
            } else {
                field = e.getAsString();
                int dot = field.indexOf('.');
                if (dot > 0 && field.substring(0, dot).chars().allMatch(Character::isDigit)) {
                    effect = Integer.parseInt(field.substring(0, dot));
                    field = field.substring(dot + 1);
                }
            }
            if (effect < 1) throw new IllegalArgumentException("args count effects from 1, not " + effect);
            out.add(value(effect <= effects.size() ? effects.get(effect - 1).get(field) : null, scale));
        }
        return List.copyOf(out);
    }

    private static String value(JsonElement v, double scale) {
        if (v == null || v.isJsonNull() || !v.isJsonPrimitive()) return "?";
        if (v.getAsJsonPrimitive().isNumber()) return number(v.getAsDouble() * scale);
        return v.getAsString();
    }

    /** A number as a tooltip shows it: 25, 0.5, 1.25. */
    public static String number(double d) {
        if (Double.isNaN(d) || Double.isInfinite(d)) return Double.toString(d);
        BigDecimal b = BigDecimal.valueOf(d).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros();
        if (b.signum() == 0) return "0";
        return b.toPlainString();
    }
}
