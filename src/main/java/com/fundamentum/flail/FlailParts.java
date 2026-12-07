package com.fundamentum.flail;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * A flail's {@code "parts"} block: each link and the head drawn as its own item model, riding its own segment of the
 * chain, with its own length, mass, joint spring and bend limits. Positions are model pixels (16 a block) in the held
 * item's model space, before its display transform. No game types here, so it parses in unit tests and is the same on
 * every version.
 *
 * <pre>
 * "parts": {
 *   "base": model drawn fixed with the item's display transform (the handle),
 *   "still": model drawn alone in the GUI, on the ground, in frames,
 *   "anchor": [x, y, z] joint 0 on the base (default: the first part's pivot),
 *   "bend_axis": [x, y, z] the axis rest bends turn about (default [0, 0, -1]: +y toward +x),
 *   "scale": model to world for the server's chain (default 1: a display scale of 0.85 is 0.85),
 *   "gravity": 1 (times normal), "air_damping": 1.6 (per second),
 *   "links": [part, ...], "head": part + {"hitbox": true, "hit_radius": r},
 *   "keep_out": {"from": [x, y, z], "to": [x, y, z], "radius": r}
 * }
 * part: {"model", "pivot", "axis", "length", "mass", "stiffness", "damping", "rest_bend", "max_bend"}
 * </pre>
 */
public final class FlailParts {
    public static final Set<String> KEYS = Set.of("base", "still", "anchor", "bend_axis", "scale", "gravity", "air_damping", "links", "head",
        "keep_out");
    public static final Set<String> PART_KEYS = Set.of("model", "pivot", "axis", "length", "mass", "stiffness", "damping", "rest_bend",
        "max_bend");
    public static final Set<String> HEAD_KEYS;
    /** Most segments (links and the head) a chain may have, as {@code chain_segments}. */
    public static final int MAX_SEGMENTS = 24;
    /** Material {@code stiffness} (0 to 1) to a joint spring, per second squared. */
    public static final double STIFFNESS_PER_UNIT = 400.0;
    /** One link's mass when a part gives none (as the plain chain's links). */
    public static final double LINK_MASS = FlailSim.LINK_MASS;

    static {
        Set<String> head = new java.util.HashSet<>(PART_KEYS);
        head.add("hitbox");
        head.add("hit_radius");
        HEAD_KEYS = Set.copyOf(head);
    }

    /**
     * One drawn piece on one segment. {@code pivot} is the joint it hangs from in its own model, {@code axis} its own
     * direction from that joint (pixels and a unit vector). {@code stiffness} pulls the segment back to its rest bend
     * (per second squared, 0 hangs free), {@code damping} slows its swing against the segment above (per second),
     * {@code restBend} and {@code maxBend} are degrees.
     */
    public record Part(String model, double[] pivot, double[] axis, double length, double mass, double stiffness, double damping,
                       double restBend, double maxBend) {}

    /** A capsule the chain stays outside of (a pole, the handle): pixels. */
    public record KeepOut(double[] from, double[] to, double radius) {}

    public final String base, still;
    public final double[] anchor, bendAxis;
    public final double scale, gravity, airDamping;
    public final List<Part> links;
    public final Part head;
    /** The head deals the flail's damage on contact; false leaves the flail to plain melee. */
    public final boolean hitbox;
    /** The head's hit radius, blocks. */
    public final double hitRadius;
    public final KeepOut keepOut;

    private FlailParts(String base, String still, double[] anchor, double[] bendAxis, double scale, double gravity, double airDamping,
                       List<Part> links, Part head, boolean hitbox, double hitRadius, KeepOut keepOut) {
        this.base = base;
        this.still = still;
        this.anchor = anchor;
        this.bendAxis = bendAxis;
        this.scale = scale;
        this.gravity = gravity;
        this.airDamping = airDamping;
        this.links = links;
        this.head = head;
        this.hitbox = hitbox;
        this.hitRadius = hitRadius;
        this.keepOut = keepOut;
    }

    /** Every segment, the links then the head. */
    public List<Part> segments() {
        List<Part> all = new ArrayList<>(links);
        all.add(head);
        return all;
    }

    public int count() {
        return links.size() + 1;
    }

    public Part segment(int i) {
        return i < links.size() ? links.get(i) : head;
    }

    /** The whole chain's length, pixels. */
    public double lengthPx() {
        double t = head.length;
        for (Part p : links) {
            t += p.length;
        }
        return t;
    }

    /** One segment's length in the server's chain, blocks. */
    public double lengthBlocks(int i) {
        return segment(i).length / 16.0 * scale;
    }

    /** Every model the block names: base, still, links, head (no repeats), for the item model to bake. */
    public List<String> models() {
        List<String> out = new ArrayList<>();
        for (String m : new String[] {base, still}) {
            if (!m.isEmpty() && !out.contains(m)) {
                out.add(m);
            }
        }
        for (Part p : segments()) {
            if (!out.contains(p.model)) {
                out.add(p.model);
            }
        }
        return out;
    }

    /**
     * The chain at rest, pixels: joint 0 is the anchor, each next joint lies a segment's length along its rest direction.
     * The first segment's rest direction is its {@code axis} turned by its {@code rest_bend}; each later one is the one
     * above turned by its own {@code rest_bend}, all about {@code bend_axis}.
     */
    public double[][] restPoints() {
        int n = count();
        double[][] pts = new double[n + 1][];
        pts[0] = anchor.clone();
        double[] dir = null;
        for (int i = 0; i < n; i++) {
            Part p = segment(i);
            double[] from = dir == null ? p.axis : dir;
            dir = turn(from, bendAxis, Math.toRadians(p.restBend));
            pts[i + 1] = new double[] {pts[i][0] + dir[0] * p.length, pts[i][1] + dir[1] * p.length, pts[i][2] + dir[2] * p.length};
        }
        return pts;
    }

    /** {@code v} turned by {@code radians} about the unit axis {@code k} (right hand rule). */
    static double[] turn(double[] v, double[] k, double radians) {
        if (radians == 0) {
            return v.clone();
        }
        double c = Math.cos(radians), s = Math.sin(radians);
        double d = k[0] * v[0] + k[1] * v[1] + k[2] * v[2];
        double cx = k[1] * v[2] - k[2] * v[1], cy = k[2] * v[0] - k[0] * v[2], cz = k[0] * v[1] - k[1] * v[0];
        return new double[] {v[0] * c + cx * s + k[0] * d * (1 - c), v[1] * c + cy * s + k[1] * d * (1 - c), v[2] * c + cz * s + k[2] * d * (1 - c)};
    }

    // ------------------------------------------------------------------------------------------------ parsing
    /**
     * Reads the block. Missing per-part values fall back to the flail's material: {@code stiffness} times
     * {@link #STIFFNESS_PER_UNIT}, {@code damping} as the same speed loss per second, {@code mass} 0.15 for a link and
     * {@code head_mass} for the head; {@code hit_radius} falls back to {@code impact_radius}.
     */
    static FlailParts parse(JsonObject o, double matStiffness, double matDamping, double headMass, double impactRadius) {
        only("parts", o, KEYS);
        String base = string(o, "parts.base", "base", true);
        String still = string(o, "parts.still", "still", false);
        double scale = number(o, "parts.scale", "scale", 1.0, 0.01, 16.0);
        double gravity = number(o, "parts.gravity", "gravity", 1.0, 0.0, 4.0);
        double airDamping = number(o, "parts.air_damping", "air_damping", 1.6, 0.0, 20.0);
        double[] bendAxis = unit(vec(o, "parts.bend_axis", "bend_axis", new double[] {0, 0, -1}), "parts.bend_axis");
        double stiff = matStiffness * STIFFNESS_PER_UNIT;
        double damp = -Math.log(1.0 - Math.min(0.99, matDamping)) * 20.0;
        List<Part> links = new ArrayList<>();
        JsonElement le = o.get("links");
        if (le != null && !le.isJsonNull()) {
            if (!le.isJsonArray()) {
                throw new IllegalArgumentException("\"parts.links\" must be a list");
            }
            JsonArray arr = le.getAsJsonArray();
            for (int i = 0; i < arr.size(); i++) {
                if (!arr.get(i).isJsonObject()) {
                    throw new IllegalArgumentException("\"parts.links\" entries must be objects");
                }
                JsonObject po = arr.get(i).getAsJsonObject();
                only("parts.links[" + i + "]", po, PART_KEYS);
                links.add(part(po, "parts.links[" + i + "]", LINK_MASS, stiff, damp));
            }
        }
        JsonElement he = o.get("head");
        if (he == null || !he.isJsonObject()) {
            throw new IllegalArgumentException("\"parts.head\" is needed (an object)");
        }
        JsonObject ho = he.getAsJsonObject();
        only("parts.head", ho, HEAD_KEYS);
        Part head = part(ho, "parts.head", headMass, stiff, damp);
        if (links.size() + 1 > MAX_SEGMENTS) {
            throw new IllegalArgumentException("\"parts\" has " + (links.size() + 1) + " segments, at most " + MAX_SEGMENTS);
        }
        JsonElement hb = ho.get("hitbox");
        if (hb != null && !(hb.isJsonPrimitive() && hb.getAsJsonPrimitive().isBoolean())) {
            throw new IllegalArgumentException("\"parts.head.hitbox\" must be true or false");
        }
        boolean hitbox = hb == null || hb.getAsBoolean();
        double hitRadius = number(ho, "parts.head.hit_radius", "hit_radius", Math.max(0.05, impactRadius), 0.05, 2.0);
        double[] anchor = vec(o, "parts.anchor", "anchor", null);
        if (anchor == null) {
            anchor = (links.isEmpty() ? head : links.get(0)).pivot.clone();
        }
        KeepOut keepOut = null;
        JsonElement ke = o.get("keep_out");
        if (ke != null && !ke.isJsonNull()) {
            if (!ke.isJsonObject()) {
                throw new IllegalArgumentException("\"parts.keep_out\" must be an object");
            }
            JsonObject ko = ke.getAsJsonObject();
            only("parts.keep_out", ko, Set.of("from", "to", "radius"));
            double[] from = vec(ko, "parts.keep_out.from", "from", null), to = vec(ko, "parts.keep_out.to", "to", null);
            if (from == null || to == null) {
                throw new IllegalArgumentException("\"parts.keep_out\" needs \"from\" and \"to\"");
            }
            keepOut = new KeepOut(from, to, number(ko, "parts.keep_out.radius", "radius", 1.0, 0.0, 64.0));
        }
        return new FlailParts(base, still, anchor, bendAxis, scale, gravity, airDamping, Collections.unmodifiableList(links), head, hitbox,
            hitRadius, keepOut);
    }

    private static Part part(JsonObject o, String where, double mass, double stiff, double damp) {
        String model = string(o, where + ".model", "model", true);
        double[] pivot = vec(o, where + ".pivot", "pivot", null);
        double[] axis = vec(o, where + ".axis", "axis", null);
        if (pivot == null || axis == null) {
            throw new IllegalArgumentException("\"" + where + "\" needs \"pivot\" and \"axis\"");
        }
        return new Part(model, pivot, unit(axis, where + ".axis"), number(o, where + ".length", "length", -1, 0.01, 256.0),
            number(o, where + ".mass", "mass", mass, 0.01, 100.0), number(o, where + ".stiffness", "stiffness", stiff, 0.0, 100000.0),
            number(o, where + ".damping", "damping", damp, 0.0, 1000.0), number(o, where + ".rest_bend", "rest_bend", 0.0, -180.0, 180.0),
            number(o, where + ".max_bend", "max_bend", 180.0, 0.0, 180.0));
    }

    private static void only(String where, JsonObject o, Set<String> allowed) {
        for (String k : o.keySet()) {
            if (!allowed.contains(k)) {
                throw new IllegalArgumentException("\"" + where + "\": unknown field \"" + k + "\"; allowed: " + new TreeSet<>(allowed));
            }
        }
    }

    private static String string(JsonObject o, String name, String key, boolean needed) {
        JsonElement e = o.get(key);
        if (e == null || e.isJsonNull()) {
            if (needed) {
                throw new IllegalArgumentException("\"" + name + "\" is needed");
            }
            return "";
        }
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString() || e.getAsString().isEmpty()) {
            throw new IllegalArgumentException("\"" + name + "\" must be a model id");
        }
        return e.getAsString();
    }

    /** A number in range; a fallback below 0 means the field is needed. */
    private static double number(JsonObject o, String name, String key, double fallback, double min, double max) {
        JsonElement e = o.get(key);
        if (e == null || e.isJsonNull()) {
            if (fallback < 0) {
                throw new IllegalArgumentException("\"" + name + "\" is needed");
            }
            return fallback;
        }
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException("\"" + name + "\" must be a number");
        }
        double v = e.getAsDouble();
        if (!Double.isFinite(v) || v < min || v > max) {
            throw new IllegalArgumentException("\"" + name + "\" is " + v + ", must be " + min + " to " + max);
        }
        return v;
    }

    private static double[] vec(JsonObject o, String name, String key, double[] fallback) {
        JsonElement e = o.get(key);
        if (e == null || e.isJsonNull()) {
            return fallback;
        }
        if (!e.isJsonArray() || e.getAsJsonArray().size() != 3) {
            throw new IllegalArgumentException("\"" + name + "\" must be [x, y, z]");
        }
        double[] v = new double[3];
        for (int i = 0; i < 3; i++) {
            JsonElement c = e.getAsJsonArray().get(i);
            if (!c.isJsonPrimitive() || !c.getAsJsonPrimitive().isNumber() || !Double.isFinite(c.getAsDouble())) {
                throw new IllegalArgumentException("\"" + name + "\" must be [x, y, z] numbers");
            }
            v[i] = c.getAsDouble();
        }
        return v;
    }

    private static double[] unit(double[] v, String name) {
        double l = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        if (l < 1.0E-9) {
            throw new IllegalArgumentException("\"" + name + "\" must not be [0, 0, 0]");
        }
        return new double[] {v[0] / l, v[1] / l, v[2] / l};
    }
}
