package com.fundamentum.ball;

import com.fundamentum.whip.WhipVec;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A goal a ball can pass through, tested on the straight line the ball's centre moved along in one tick (so a fast ball
 * cannot skip it). Plain maths and JSON, the same on every version.
 * <ul>
 * <li>{@link Ring}: a round hole, its centre, the direction it faces and its radius (a stone ring on a court wall). It
 * can have a solid rim around the hole that balls bounce off, count only one direction, and count only some balls.</li>
 * <li>{@link Gate}: the gap between two posts, from the inner face of one to the inner face of the other, from the
 * lower post's bottom up {@code height} blocks (two blocks standing apart, like goal posts).</li>
 * </ul>
 */
public sealed interface BallGoal permits BallGoal.Ring, BallGoal.Gate {
    /** +1 when the line from {@code p0} to {@code p1} passed through along the goal's facing, -1 against it, 0 not at all. */
    int crossed(WhipVec p0, WhipVec p1);

    /** Whether a pass of the ball {@code ballId} counts (every ball unless the goal names some). */
    default boolean counts(String ballId) {
        return true;
    }

    JsonObject toJson();

    /** A goal read back from {@link #toJson}, or null when the JSON is not one. */
    static BallGoal fromJson(JsonObject o) {
        String type = o.has("type") ? o.get("type").getAsString().toLowerCase(Locale.ROOT) : "";
        try {
            return switch (type) {
                case "ring" -> {
                    double rim = o.has("rim") ? o.get("rim").getAsDouble() : 0;
                    yield new Ring(vec(o, "center"), vec(o, "facing").normalize(new WhipVec(0, 0, 1)), o.get("radius").getAsDouble(),
                        rim, o.has("depth") ? o.get("depth").getAsDouble() : rim,
                        Ring.direction(o.has("direction") ? o.get("direction").getAsString() : "both"), balls(o));
                }
                case "gate" -> new Gate(vec(o, "a"), vec(o, "b"), o.has("height") ? o.get("height").getAsDouble() : 2);
                default -> null;
            };
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * A round hole of {@code radius} around {@code center}, facing along {@code facing} (a unit vector).
     * <ul>
     * <li>{@code rim}: how wide the solid band around the hole is, out from its edge (0 for no rim). Balls bounce off
     * the rim like a block, so only a ball through the open middle passes.</li>
     * <li>{@code depth}: how thick the rim is along the facing.</li>
     * <li>{@code direction}: 0 counts a pass either way, +1 only along the facing, -1 only against it.</li>
     * <li>{@code balls}: the ball ids it counts, empty for every ball. The rim stops every ball.</li>
     * </ul>
     */
    record Ring(WhipVec center, WhipVec facing, double radius, double rim, double depth, int direction, List<String> balls)
        implements BallGoal, BallSim.Solid {
        public Ring {
            rim = Math.max(0, rim);
            depth = Math.max(0, depth);
            direction = Integer.signum(direction);
            balls = List.copyOf(balls);
        }

        /** A plain hole with no rim, counting every ball both ways. */
        public Ring(WhipVec center, WhipVec facing, double radius) {
            this(center, facing, radius, 0, 0, 0, List.of());
        }

        /** The same ring with a solid rim {@code rim} wide (out from the hole's edge) and {@code depth} thick. */
        public Ring withRim(double rim, double depth) {
            return new Ring(center, facing, radius, rim, depth, direction, balls);
        }

        /** The same ring counting only passes along its facing (+1), only against it (-1), or both ways (0). */
        public Ring withDirection(int direction) {
            return new Ring(center, facing, radius, rim, depth, direction, balls);
        }

        /** The same ring counting only these ball ids (empty for every ball). */
        public Ring withBalls(List<String> balls) {
            return new Ring(center, facing, radius, rim, depth, direction, balls);
        }

        @Override
        public int crossed(WhipVec p0, WhipVec p1) {
            double d0 = p0.sub(center).dot(facing), d1 = p1.sub(center).dot(facing);
            if (d0 == d1 || d0 < 0 == d1 < 0 && d0 != 0 && d1 != 0) return 0;
            if (d0 == 0) return 0; // it started on the plane: the tick before counted it
            double t = d0 / (d0 - d1);
            WhipVec at = p0.lerp(p1, t);
            if (at.distanceTo(center) > radius) return 0;
            int side = d1 > d0 ? 1 : -1;
            return direction == 0 || direction == side ? side : 0;
        }

        @Override
        public boolean counts(String ballId) {
            return balls.isEmpty() || balls.contains(ballId);
        }

        /**
         * The rim seen as a solid ring band: around the axis from {@code radius} out to {@code radius + rim}, and
         * {@code depth} thick along the facing.
         */
        @Override
        public BallSim.Touch touch(WhipVec p, double r) {
            if (rim <= 0) return null;
            WhipVec d = p.sub(center);
            double a = d.dot(facing);
            WhipVec q = d.sub(facing.scale(a));
            double rho = q.length();
            WhipVec out;
            if (rho > 1e-9) {
                out = q.scale(1 / rho);
            } else {
                // on the axis: any way out from it will do
                WhipVec side = Math.abs(facing.y()) < 0.9 ? WhipVec.UP : new WhipVec(1, 0, 0);
                out = side.sub(facing.scale(side.dot(facing))).normalize();
            }
            double half = depth / 2, inner = radius, outer = radius + rim;
            if (rho > outer + r || rho < inner - r || Math.abs(a) > half + r) return null;
            double cr = Math.min(Math.max(rho, inner), outer), ca = Math.min(Math.max(a, -half), half);
            double dr = rho - cr, da = a - ca, dist = Math.sqrt(dr * dr + da * da);
            if (dist > 1e-9) {
                if (dist >= r) return null;
                return new BallSim.Touch(out.scale(dr / dist).add(facing.scale(da / dist)), r - dist);
            }
            // the centre is inside the rim: out through the nearest face
            double[] faces = {rho - inner, outer - rho, a + half, half - a};
            int f = 0;
            for (int k = 1; k < 4; k++) if (faces[k] < faces[f]) f = k;
            WhipVec n = switch (f) {
                case 0 -> out.scale(-1);
                case 1 -> out;
                case 2 -> facing.scale(-1);
                default -> facing;
            };
            return new BallSim.Touch(n, faces[f] + r);
        }

        /** How far from its centre the rim reaches, for finding rings near a ball. */
        public double reach() {
            return Math.max(radius + rim, depth / 2);
        }

        @Override
        public JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("type", "ring");
            o.add("center", json(center));
            o.add("facing", json(facing));
            o.addProperty("radius", radius);
            if (rim > 0) {
                o.addProperty("rim", rim);
                o.addProperty("depth", depth);
            }
            if (direction != 0) o.addProperty("direction", direction > 0 ? "along" : "against");
            if (!balls.isEmpty()) {
                com.google.gson.JsonArray a = new com.google.gson.JsonArray();
                balls.forEach(a::add);
                o.add("balls", a);
            }
            return o;
        }

        /** {@code "along"} is +1, {@code "against"} is -1, anything else (such as {@code "both"}) is 0. */
        public static int direction(String s) {
            return switch (s.toLowerCase(Locale.ROOT)) {
                case "along" -> 1;
                case "against" -> -1;
                default -> 0;
            };
        }
    }

    /**
     * The gap between the posts at block positions {@code a} and {@code b} (their minimum corners), from the lower post's
     * bottom up {@code height} blocks. Facing is to the right of the line from a to b, seen from above.
     */
    record Gate(WhipVec a, WhipVec b, double height) implements BallGoal {
        @Override
        public int crossed(WhipVec p0, WhipVec p1) {
            WhipVec ca = new WhipVec(a.x() + 0.5, 0, a.z() + 0.5), cb = new WhipVec(b.x() + 0.5, 0, b.z() + 0.5);
            WhipVec along = cb.sub(ca);
            double len = along.length();
            if (len < 1.5) return 0;
            along = along.scale(1 / len);
            WhipVec facing = new WhipVec(-along.z(), 0, along.x());
            WhipVec f0 = new WhipVec(p0.x(), 0, p0.z()), f1 = new WhipVec(p1.x(), 0, p1.z());
            double d0 = f0.sub(ca).dot(facing), d1 = f1.sub(ca).dot(facing);
            if (d0 == d1 || d0 < 0 == d1 < 0 && d0 != 0 && d1 != 0) return 0;
            if (d0 == 0) return 0;
            double t = d0 / (d0 - d1);
            WhipVec at = p0.lerp(p1, t);
            double s = new WhipVec(at.x(), 0, at.z()).sub(ca).dot(along);
            if (s < 0.5 || s > len - 0.5) return 0;
            double bottom = Math.min(a.y(), b.y());
            if (at.y() < bottom || at.y() > bottom + height) return 0;
            return d1 > d0 ? 1 : -1;
        }

        @Override
        public JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("type", "gate");
            o.add("a", json(a));
            o.add("b", json(b));
            o.addProperty("height", height);
            return o;
        }
    }

    private static List<String> balls(JsonObject o) {
        List<String> out = new ArrayList<>();
        if (o.has("balls") && o.get("balls").isJsonArray()) {
            for (JsonElement b : o.getAsJsonArray("balls")) out.add(b.getAsString());
        }
        return out;
    }

    private static WhipVec vec(JsonObject o, String key) {
        var a = o.getAsJsonArray(key);
        return new WhipVec(a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble());
    }

    private static com.google.gson.JsonArray json(WhipVec v) {
        com.google.gson.JsonArray a = new com.google.gson.JsonArray();
        a.add(v.x());
        a.add(v.y());
        a.add(v.z());
        return a;
    }
}
