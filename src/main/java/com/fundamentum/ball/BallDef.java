package com.fundamentum.ball;

import com.fundamentum.data.Limits;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

/**
 * One kind of physics ball, read from {@code data/<ns>/fundamentum/balls/<name>.json} (the ball's id is the file id). Plain
 * Java and Gson only, so the unit tests and every version read it the same way. Speeds are blocks a tick; a field left
 * out keeps its default.
 *
 * @param radius     size of the ball in blocks (0.05 to 2)
 * @param mass       how heavy it is; a hit's impulse is divided by it, and bodies push a light ball more
 * @param bounciness share of the speed into a surface kept after a bounce (0 dead, 1 perfect)
 * @param friction   share of the speed along a surface lost in a bounce
 * @param rolling    share of the speed lost each tick while rolling on the ground
 * @param drag       share of the speed lost each tick in the air
 * @param waterDrag  share of the speed lost each tick in water
 * @param gravity    blocks a tick squared
 * @param maxSpeed   no hit or push takes it faster than this (at most 20 in a file, since every block on its way is checked)
 * @param restSpeed  below this, on the ground, the ball stops and sleeps until something moves it
 * @param defaultHit what a hit with an item no entry names does
 * @param hits       hits by item or item tag, first match wins (item entries are checked before tag entries)
 * @param shield     what a raised shield does to the ball
 * @param body       what a creature's body does to the ball
 * @param projectile share of a projectile's speed handed to the ball when it is hit by one
 * @param item       the item the ball is drawn as and picked up as ("" for none)
 * @param pickup     whether sneaking and using an empty hand on it picks it up as its item (default off)
 * @param lost       what happens when it falls out of the world or into lava
 */
public record BallDef(double radius, double mass, double bounciness, double friction, double rolling, double drag,
                      double waterDrag, double gravity, double maxSpeed, double restSpeed, Hit defaultHit, List<Hit> hits,
                      Shield shield, Body body, double projectile, String item, boolean pickup, Lost lost) {

    /** What happens to a lost ball. */
    public enum Lost {
        /** Back to the spot it was last served from, standing still (dropped as its item when it has none). */
        RETURN,
        /** Dropped as its item where it was last on solid ground. */
        DROP,
        /** Gone. */
        REMOVE;

        static Lost read(String s) {
            try {
                return valueOf(s.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return RETURN;
            }
        }
    }

    /**
     * A hit: the ball flies along the hitter's look at {@code impulse / mass} blocks a tick, plus {@code lift / mass}
     * upward. {@code item} or {@code tag} says which held items it is for (both empty: the default hit).
     */
    public record Hit(String item, String tag, double impulse, double lift) {
        static Hit read(JsonObject o, Hit base) {
            return new Hit(str(o, "item", ""), str(o, "tag", "").replace("#", ""), num(o, "impulse", base.impulse),
                num(o, "lift", base.lift));
        }

        JsonObject toJson() {
            JsonObject o = new JsonObject();
            if (!item.isEmpty()) o.addProperty("item", item);
            if (!tag.isEmpty()) o.addProperty("tag", tag);
            o.addProperty("impulse", impulse);
            o.addProperty("lift", lift);
            return o;
        }
    }

    /** A raised shield the ball runs into: it bounces off with {@code bounciness} and is pushed along the look by {@code impulse / mass}. */
    public record Shield(double bounciness, double impulse) {
        static Shield read(JsonObject o, Shield base) {
            return new Shield(num(o, "bounciness", base.bounciness), num(o, "impulse", base.impulse));
        }
    }

    /**
     * A body the ball runs into or that runs into it: it bounces off with {@code bounciness}, takes {@code push} of the
     * body's own movement, and knocks the body back by {@code knock} times its impact speed times its mass.
     */
    public record Body(double bounciness, double push, double knock) {
        static Body read(JsonObject o, Body base) {
            return new Body(num(o, "bounciness", base.bounciness), num(o, "push", base.push), num(o, "knock", base.knock));
        }
    }

    /** The highest {@code max_speed} a file can set. */
    static final double MAX_SPEED = 20;
    public static final Hit DEFAULT_HIT = new Hit("", "", 0.8, 0.2);
    public static final BallDef DEFAULT = new BallDef(0.25, 1.0, 0.6, 0.1, 0.03, 0.01, 0.12, 0.04, 3.0, 0.01,
        DEFAULT_HIT, List.of(), new Shield(0.8, 0.5), new Body(0.4, 1.0, 0.0), 0.3, "", false, Lost.RETURN);

    /** This definition with the fields of {@code o} laid over it. */
    public BallDef withJson(JsonObject o) {
        Hit def = o.has("default_hit") && o.get("default_hit").isJsonObject() ? Hit.read(o.getAsJsonObject("default_hit"), defaultHit) : defaultHit;
        List<Hit> list = hits;
        if (o.has("hits") && o.get("hits").isJsonArray()) {
            list = new ArrayList<>();
            for (JsonElement e : o.getAsJsonArray("hits")) {
                if (e.isJsonObject()) list.add(Hit.read(e.getAsJsonObject(), def));
            }
            list = List.copyOf(list);
        }
        return new BallDef(
            clamp(num(o, "radius", radius), 0.05, 2), Math.max(0.01, num(o, "mass", mass)),
            clamp(num(o, "bounciness", bounciness), 0, 1), clamp(num(o, "friction", friction), 0, 1),
            clamp(num(o, "rolling", rolling), 0, 1), clamp(num(o, "drag", drag), 0, 1),
            clamp(num(o, "water_drag", waterDrag), 0, 1), num(o, "gravity", gravity),
            o.has("max_speed") ? Math.max(0.01, Limits.most("max_speed", num(o, "max_speed", maxSpeed), MAX_SPEED)) : maxSpeed, Math.max(0, num(o, "rest_speed", restSpeed)),
            def, list,
            o.has("shield") && o.get("shield").isJsonObject() ? Shield.read(o.getAsJsonObject("shield"), shield) : shield,
            o.has("body") && o.get("body").isJsonObject() ? Body.read(o.getAsJsonObject("body"), body) : body,
            num(o, "projectile", projectile), str(o, "item", item),
            o.has("pickup") ? o.get("pickup").getAsBoolean() : pickup,
            o.has("lost") ? Lost.read(o.get("lost").getAsString()) : lost);
    }

    public static BallDef fromJson(JsonObject o) {
        return DEFAULT.withJson(o);
    }

    /**
     * The hit for a held item: the first entry naming the item, else the first entry whose tag holds it, else the
     * default hit. {@code inTag} answers whether the item is in a tag id such as "minecraft:swords".
     */
    public Hit hitFor(String itemId, Predicate<String> inTag) {
        for (Hit h : hits) {
            if (!h.item.isEmpty() && h.item.equals(itemId)) return h;
        }
        for (Hit h : hits) {
            if (h.item.isEmpty() && !h.tag.isEmpty() && inTag.test(h.tag)) return h;
        }
        return defaultHit;
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("radius", radius);
        o.addProperty("mass", mass);
        o.addProperty("bounciness", bounciness);
        o.addProperty("friction", friction);
        o.addProperty("rolling", rolling);
        o.addProperty("drag", drag);
        o.addProperty("water_drag", waterDrag);
        o.addProperty("gravity", gravity);
        o.addProperty("max_speed", maxSpeed);
        o.addProperty("rest_speed", restSpeed);
        o.add("default_hit", defaultHit.toJson());
        JsonArray a = new JsonArray();
        hits.forEach(h -> a.add(h.toJson()));
        o.add("hits", a);
        JsonObject s = new JsonObject();
        s.addProperty("bounciness", shield.bounciness);
        s.addProperty("impulse", shield.impulse);
        o.add("shield", s);
        JsonObject b = new JsonObject();
        b.addProperty("bounciness", body.bounciness);
        b.addProperty("push", body.push);
        b.addProperty("knock", body.knock);
        o.add("body", b);
        o.addProperty("projectile", projectile);
        o.addProperty("item", item);
        o.addProperty("pickup", pickup);
        o.addProperty("lost", lost.name().toLowerCase(Locale.ROOT));
        return o;
    }

    private static double num(JsonObject o, String k, double fallback) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? e.getAsDouble() : fallback;
    }

    private static String str(JsonObject o, String k, String fallback) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : fallback;
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
