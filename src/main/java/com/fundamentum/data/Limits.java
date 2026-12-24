package com.fundamentum.data;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Upper limits for numbers in data files that decide how much work the game does (rolls, mobs, particles, blocks
 * searched), so a typo can't freeze it. A lowered value gets a log line naming the entry. The same file on every version.
 */
public final class Limits {
    private Limits() { }

    /** Made only when there is something to say, so the limits can be tested without the game. */
    private static final class Log {
        static final Logger LOG = LoggerFactory.getLogger("fundamentum");
    }

    static Consumer<String> warn = text -> Log.LOG.warn(text);

    private static final ThreadLocal<String> READING = new ThreadLocal<>();

    /** Reads one entry; a value lowered meanwhile is logged under {@code what}. */
    public static <T> T reading(String what, Supplier<T> read) {
        String outer = READING.get();
        READING.set(what);
        try {
            return read.get();
        } finally {
            READING.set(outer);
        }
    }

    /** {@code value}, or {@code max} with a log line when it is higher. */
    public static int most(String field, int value, int max) {
        if (value <= max) return value;
        lowered(field, Integer.toString(value), Integer.toString(max));
        return max;
    }

    /** {@code value}, or {@code max} with a log line when it is higher. */
    public static double most(String field, double value, double max) {
        if (value <= max) return value;
        lowered(field, Double.toString(value), Double.toString(max));
        return max;
    }

    /** Holds a count written as a number or as {@code {"min": a, "max": b}} to {@code max}, in place. */
    public static void count(JsonObject o, String field, int max) {
        JsonElement e = o.get(field);
        if (e == null) return;
        if (e.isJsonObject()) {
            count(e.getAsJsonObject(), "min", max);
            count(e.getAsJsonObject(), "max", max);
        } else if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() && e.getAsDouble() > max) {
            o.addProperty(field, (int) most(field, e.getAsDouble(), max));
        }
    }

    private static void lowered(String field, String value, String max) {
        String what = READING.get();
        warn.accept((what == null ? "" : what + ": ") + "\"" + field + "\" " + value + " is too high, using " + max);
    }
}
