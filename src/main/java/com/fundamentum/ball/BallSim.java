package com.fundamentum.ball;

import com.fundamentum.whip.WhipVec;
import java.util.ArrayList;
import java.util.List;

/**
 * The motion of one ball, stepped once a tick: gravity, drag, then the move cut into sub-steps no longer than half the
 * ball's radius, each pushed out of every solid box it overlaps and bounced off it. Plain maths on {@link WhipVec} (no
 * game types), so the server, the client's prediction and the unit tests run the same code on every version.
 * Positions are the ball's centre, in blocks; speeds are blocks a tick.
 */
public final class BallSim {
    /** The solid boxes of the world in a region, each {@code {minX, minY, minZ, maxX, maxY, maxZ}}. */
    public interface World {
        void boxes(double minX, double minY, double minZ, double maxX, double maxY, double maxZ, List<double[]> out);
    }

    /** A solid that is not a block box (the rim of a {@link BallGoal.Ring}). */
    public interface Solid {
        /** How a ball of radius {@code r} centred at {@code p} overlaps this solid, or null when it does not. */
        Touch touch(WhipVec p, double r);
    }

    /** An overlap with a {@link Solid}: the outward normal and how deep the ball is in it. */
    public record Touch(WhipVec normal, double depth) { }

    /** A bounce off a surface: its outward normal and how fast the ball was going into it. */
    public record Contact(WhipVec normal, double speed) { }

    /** Most sub-steps in one tick. */
    static final int MAX_SUBSTEPS = 64;
    /** A surface normal steeper than this upward counts as ground. */
    static final double GROUND = 0.7;

    public WhipVec pos;
    public WhipVec vel;
    public boolean onGround;
    public boolean asleep;

    public BallSim(WhipVec pos, WhipVec vel) {
        this.pos = pos;
        this.vel = vel;
    }

    /** Wakes the ball and adds a change of speed (an impulse already divided by the mass), capped at the top speed. */
    public void push(WhipVec dv, BallDef def) {
        vel = cap(vel.add(dv), def.maxSpeed());
        asleep = false;
    }

    /** One tick. Returns the bounces it made (empty for none). {@code world} null is open air. */
    public List<Contact> step(BallDef def, World world, boolean inWater) {
        return step(def, world, inWater, List.of());
    }

    /** One tick, also bouncing off {@code solids} (ring rims) the way it bounces off blocks. */
    public List<Contact> step(BallDef def, World world, boolean inWater, List<? extends Solid> solids) {
        List<Contact> contacts = new ArrayList<>(2);
        double r = def.radius();
        if (asleep) {
            if (world != null && supported(world, r) || restsOn(solids, r)) return contacts;
            asleep = false;
        }
        vel = vel.add(new WhipVec(0, -def.gravity(), 0)).scale(1 - (inWater ? def.waterDrag() : def.drag()));
        vel = cap(vel, def.maxSpeed());
        double speed = vel.length();
        int n = (int) Math.max(1, Math.min(MAX_SUBSTEPS, Math.ceil(speed / (r * 0.5))));
        List<double[]> boxes = new ArrayList<>();
        if (world != null) {
            WhipVec end = pos.add(vel);
            double m = r + 0.1;
            world.boxes(Math.min(pos.x(), end.x()) - m, Math.min(pos.y(), end.y()) - m, Math.min(pos.z(), end.z()) - m,
                Math.max(pos.x(), end.x()) + m, Math.max(pos.y(), end.y()) + m, Math.max(pos.z(), end.z()) + m, boxes);
        }
        onGround = false;
        // a bounce slower than this is a resting contact: the ball stays on the surface instead of hopping on it
        double settle = Math.max(def.gravity() * 1.5, 0) + 0.005;
        for (int i = 0; i < n; i++) {
            pos = pos.addScaled(vel, 1.0 / n);
            for (int pass = 0; pass < 4 && !(boxes.isEmpty() && solids.isEmpty()); pass++) {
                if (!resolve(boxes, solids, r, def, settle, contacts)) break;
            }
        }
        if (onGround) {
            WhipVec flat = new WhipVec(vel.x(), 0, vel.z()).scale(1 - def.rolling());
            vel = new WhipVec(flat.x(), vel.y(), flat.z());
            if (vel.length() < def.restSpeed()) {
                vel = WhipVec.ZERO;
                asleep = true;
            }
        } else if (def.gravity() <= 0 && vel.length() < def.restSpeed()) {
            // nothing pulls it down: drag alone brings it to a stop in the air
            vel = WhipVec.ZERO;
        }
        return contacts;
    }

    /** Pushes the ball out of the deepest box it overlaps and bounces it; false when it overlaps none. */
    private boolean resolve(List<double[]> boxes, List<? extends Solid> solids, double r, BallDef def, double settle, List<Contact> contacts) {
        WhipVec bestN = null;
        double bestPen = 0;
        for (double[] b : boxes) {
            double qx = clamp(pos.x(), b[0], b[3]), qy = clamp(pos.y(), b[1], b[4]), qz = clamp(pos.z(), b[2], b[5]);
            WhipVec d = new WhipVec(pos.x() - qx, pos.y() - qy, pos.z() - qz);
            double dist = d.length();
            WhipVec normal;
            double pen;
            if (dist > 1e-9) {
                if (dist >= r) continue;
                normal = d.scale(1 / dist);
                pen = r - dist;
            } else {
                // the centre is inside the box: out through the nearest face
                double[] faces = {pos.x() - b[0], b[3] - pos.x(), pos.y() - b[1], b[4] - pos.y(), pos.z() - b[2], b[5] - pos.z()};
                int f = 0;
                for (int k = 1; k < 6; k++) if (faces[k] < faces[f]) f = k;
                normal = switch (f) {
                    case 0 -> new WhipVec(-1, 0, 0);
                    case 1 -> new WhipVec(1, 0, 0);
                    case 2 -> new WhipVec(0, -1, 0);
                    case 3 -> new WhipVec(0, 1, 0);
                    case 4 -> new WhipVec(0, 0, -1);
                    default -> new WhipVec(0, 0, 1);
                };
                pen = faces[f] + r;
            }
            if (pen > bestPen) {
                bestPen = pen;
                bestN = normal;
            }
        }
        for (Solid solid : solids) {
            Touch t = solid.touch(pos, r);
            if (t != null && t.depth() > bestPen) {
                bestPen = t.depth();
                bestN = t.normal();
            }
        }
        if (bestN == null) return false;
        pos = pos.addScaled(bestN, bestPen + 1e-6);
        if (bestN.y() > GROUND) onGround = true;
        double vn = vel.dot(bestN);
        if (vn < 0) {
            WhipVec normalPart = bestN.scale(vn);
            WhipVec tangent = vel.sub(normalPart);
            if (-vn > settle) {
                vel = tangent.scale(1 - def.friction()).sub(normalPart.scale(def.bounciness()));
                contacts.add(new Contact(bestN, -vn));
            } else {
                vel = tangent;
            }
        }
        return true;
    }

    /** True when a solid box is right under the ball. */
    private boolean supported(World world, double r) {
        List<double[]> under = new ArrayList<>(1);
        world.boxes(pos.x() - r * 0.5, pos.y() - r - 0.05, pos.z() - r * 0.5, pos.x() + r * 0.5, pos.y() - r + 0.01, pos.z() + r * 0.5, under);
        for (double[] b : under) {
            if (b[4] >= pos.y() - r - 0.05 && b[4] <= pos.y() - r + 0.02 && b[0] <= pos.x() + r && b[3] >= pos.x() - r
                && b[2] <= pos.z() + r && b[5] >= pos.z() - r) return true;
        }
        return false;
    }

    /** True when the ball sits on top of one of {@code solids}. */
    private boolean restsOn(List<? extends Solid> solids, double r) {
        WhipVec below = pos.add(new WhipVec(0, -0.03, 0));
        for (Solid solid : solids) {
            Touch t = solid.touch(below, r);
            if (t != null && t.normal().y() > GROUND) return true;
        }
        return false;
    }

    // ---- bodies and shields

    /**
     * The ball meeting a body (or a shield) moving at {@code bodyVel}, along the body's outward {@code normal}: the speed
     * into the body comes back times {@code bounciness}, and the ball takes {@code push} of the body's movement.
     * Returns how fast the ball was going into the body (0 when they were already parting, and nothing changes).
     */
    public double bounceOff(WhipVec normal, WhipVec bodyVel, double bounciness, double push, BallDef def) {
        WhipVec carry = bodyVel.scale(push);
        WhipVec rel = vel.sub(carry);
        double vn = rel.dot(normal);
        if (vn >= 0) return 0;
        rel = rel.sub(normal.scale((1 + bounciness) * vn));
        vel = cap(carry.add(rel), def.maxSpeed());
        asleep = false;
        return -vn;
    }

    /**
     * When the ball moving from {@code p0} to {@code p1} first touches a box grown by {@code r}: the share of the way
     * (0 to 1) and the box face's outward normal, or null when it misses. A ball already inside gives 0 and the normal of
     * the nearest face.
     */
    public static Sweep sweep(WhipVec p0, WhipVec p1, double r, double[] box) {
        double[] lo = {box[0] - r, box[1] - r, box[2] - r}, hi = {box[3] + r, box[4] + r, box[5] + r};
        double[] o = {p0.x(), p0.y(), p0.z()}, d = {p1.x() - p0.x(), p1.y() - p0.y(), p1.z() - p0.z()};
        boolean inside = true;
        for (int k = 0; k < 3; k++) inside &= o[k] > lo[k] && o[k] < hi[k];
        if (inside) {
            double[] gaps = {o[0] - lo[0], hi[0] - o[0], o[1] - lo[1], hi[1] - o[1], o[2] - lo[2], hi[2] - o[2]};
            int f = 0;
            for (int k = 1; k < 6; k++) if (gaps[k] < gaps[f]) f = k;
            return new Sweep(0, axis(f / 2, f % 2 == 0 ? -1 : 1));
        }
        double tIn = 0, tOut = 1;
        int faceAxis = -1, faceSign = 0;
        for (int k = 0; k < 3; k++) {
            if (Math.abs(d[k]) < 1e-12) {
                if (o[k] < lo[k] || o[k] > hi[k]) return null;
                continue;
            }
            double t1 = (lo[k] - o[k]) / d[k], t2 = (hi[k] - o[k]) / d[k];
            int sign = -1;
            if (t1 > t2) {
                double t = t1;
                t1 = t2;
                t2 = t;
                sign = 1;
            }
            if (t1 > tIn) {
                tIn = t1;
                faceAxis = k;
                faceSign = sign;
            }
            tOut = Math.min(tOut, t2);
            if (tIn > tOut) return null;
        }
        if (faceAxis < 0) return null;
        return new Sweep(tIn, axis(faceAxis, faceSign));
    }

    /** {@code p} moved just outside the box grown by {@code r}, across the face whose outward normal is {@code n} (an axis). */
    public static WhipVec pushOut(WhipVec p, double r, double[] box, WhipVec n) {
        double gap = 1e-3;
        if (n.x() > 0.5) return new WhipVec(Math.max(p.x(), box[3] + r + gap), p.y(), p.z());
        if (n.x() < -0.5) return new WhipVec(Math.min(p.x(), box[0] - r - gap), p.y(), p.z());
        if (n.y() > 0.5) return new WhipVec(p.x(), Math.max(p.y(), box[4] + r + gap), p.z());
        if (n.y() < -0.5) return new WhipVec(p.x(), Math.min(p.y(), box[1] - r - gap), p.z());
        if (n.z() > 0.5) return new WhipVec(p.x(), p.y(), Math.max(p.z(), box[5] + r + gap));
        return new WhipVec(p.x(), p.y(), Math.min(p.z(), box[2] - r - gap));
    }

    /** Where a sweep first touched: the share of the way and the outward normal. */
    public record Sweep(double t, WhipVec normal) { }

    private static WhipVec axis(int k, int sign) {
        return switch (k) {
            case 0 -> new WhipVec(sign, 0, 0);
            case 1 -> new WhipVec(0, sign, 0);
            default -> new WhipVec(0, 0, sign);
        };
    }

    static WhipVec cap(WhipVec v, double max) {
        double l = v.length();
        return l > max ? v.scale(max / l) : v;
    }

    private static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : v > hi ? hi : v;
    }
}
