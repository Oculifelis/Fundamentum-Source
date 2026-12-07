package com.fundamentum.flail;

/**
 * The chain of a flail with a {@code parts} block ({@link FlailParts}), as the client draws it: a small damped pendulum
 * chain stepped with Verlet integration in world units (blocks, seconds, +y up). Point 0 is the anchor (pinned to the
 * held item's joint 0), point i + 1 is the far end of segment i. Each substep the free points keep their velocity
 * (damped), fall under gravity and, for a stiff segment, spring back toward its rest bend; then the segment lengths,
 * the bend limits and the keep-out capsule are enforced.
 *
 * <p>Two kinds of segment, chosen per segment by its stiffness:
 * <ul>
 * <li><b>Free</b> (stiffness 0): a chain link or a hanging head. Gravity alone sets where it hangs; max bend limits how
 * far it may fold against the segment above.</li>
 * <li><b>Stiff</b> (stiffness &gt; 0, per second squared): a lash piece. It springs toward its rest bend from the
 * segment above (from the holder's rest frame for the first) and pushes the segment above back by their mass ratio, with
 * its own damping of the speed relative to the segment above; at max bend its outward speed is dropped (no bounce).</li>
 * </ul>
 * Each substep ends with an exact-length pass from root to tip, then the keep-out push. Plain Java, so the unit tests
 * step it without a game.
 */
public final class FlailChain {
    /** Largest substep (seconds): a frame is cut into equal substeps no longer than this. */
    public static final double STEP = 1.0 / 120.0;
    /** Constraint passes per substep. */
    static final int PASSES = 6;
    /** Most substeps one {@link #advance} runs: a longer gap only runs its last part. */
    static final int MAX_STEPS = 40;

    private final int n;
    private final double[] len;
    private final double[] across;
    private final double[] inv;
    private final double[] stiff;
    private final double[] relDamp;
    private final double[] cosLimit;
    private final double[] p;
    private final double[] q;
    private final double[] rest;
    private final double[] target;
    private final double[] force;
    private double lastStep = STEP;
    private boolean ready;

    /** Downward acceleration, blocks per second squared. */
    public double gravity = 9.8;
    /** Velocity every free point loses per second: its speed falls by e^-damping each second. */
    public double damping = 1.6;

    private boolean capsule;
    private final double[] capA = new double[3];
    private final double[] capB = new double[3];
    private double capR;

    /** A free chain: every segment hangs under gravity alone. */
    public FlailChain(double[] lengths, double[] masses, double maxBend) {
        this(lengths, masses, fill(lengths.length, maxBend), new double[lengths.length], new double[lengths.length]);
    }

    /**
     * @param lengths   each segment's length, anchor first (blocks)
     * @param masses    each segment's far-end mass (any scale; null for all equal): a heavy end pulls the links above
     *                  it straight
     * @param maxBend   per segment, degrees: free, the most it may fold from the line of the segment above (180 for no
     *                  limit); stiff, the most it may leave its rest bend
     * @param stiffness per segment, per second squared: 0 for free, else the pull back to the rest bend
     * @param relDamping per segment, per second: a stiff segment's damping of its speed relative to the one above
     */
    public FlailChain(double[] lengths, double[] masses, double[] maxBend, double[] stiffness, double[] relDamping) {
        n = lengths.length;
        if (n == 0) {
            throw new IllegalArgumentException("a chain needs at least one segment");
        }
        len = lengths.clone();
        stiff = stiffness.clone();
        relDamp = relDamping.clone();
        inv = new double[n + 1];
        for (int i = 1; i <= n; i++) {
            double m = masses == null ? 1.0 : masses[i - 1];
            inv[i] = 1.0 / Math.max(1e-3, m);
        }
        across = new double[n + 1];
        cosLimit = new double[n];
        for (int i = 0; i < n; i++) {
            double bend = Math.max(0.0, Math.min(180.0, maxBend[i]));
            cosLimit[i] = Math.cos(Math.toRadians(bend));
            if (i > 0 && stiff[i] <= 0) {
                double a = len[i - 1], b = len[i], inner = Math.PI - Math.toRadians(bend);
                across[i] = Math.sqrt(Math.max(0.0, a * a + b * b - 2 * a * b * Math.cos(inner)));
            }
        }
        p = new double[3 * (n + 1)];
        q = new double[3 * (n + 1)];
        rest = new double[3 * (n + 1)];
        target = new double[3];
        force = new double[3 * (lengths.length + 1)];
    }

    /**
     * The chain for a parts block, its segments {@code lengths} long (blocks: the rest points as the holder carries them
     * now), with each part's mass, spring, damping and bend limit, and the block's gravity and air damping.
     */
    public static FlailChain of(FlailParts parts, double[] lengths) {
        int n = parts.count();
        double[] mass = new double[n], bend = new double[n], stiff = new double[n], damp = new double[n];
        for (int i = 0; i < n; i++) {
            FlailParts.Part p = parts.segment(i);
            mass[i] = p.mass();
            bend[i] = p.maxBend();
            stiff[i] = p.stiffness();
            damp[i] = p.damping();
        }
        FlailChain c = new FlailChain(lengths, mass, bend, stiff, damp);
        c.gravity = 9.8 * parts.gravity;
        c.damping = parts.airDamping;
        return c;
    }

    private static double[] fill(int n, double v) {
        double[] a = new double[n];
        java.util.Arrays.fill(a, v);
        return a;
    }

    public int segments() {
        return n;
    }

    public double length(int segment) {
        return len[segment];
    }

    public boolean ready() {
        return ready;
    }

    /** Puts every point at rest where given (3 * (segments + 1) numbers, anchor first); also the rest shape. */
    public void place(double[] points) {
        System.arraycopy(points, 0, p, 0, p.length);
        System.arraycopy(points, 0, q, 0, q.length);
        System.arraycopy(points, 0, rest, 0, rest.length);
        lastStep = STEP;
        ready = true;
    }

    /**
     * The rest shape as the holder carries it now (3 * (segments + 1) numbers): stiff segments spring toward its bends.
     * Only its directions count, so it may sit anywhere.
     */
    public void restShape(double[] points) {
        System.arraycopy(points, 0, rest, 0, rest.length);
    }

    /** A shaft the chain's free points stay outside of: the segment a to b, radius r. */
    public void capsule(double ax, double ay, double az, double bx, double by, double bz, double r) {
        capA[0] = ax;
        capA[1] = ay;
        capA[2] = az;
        capB[0] = bx;
        capB[1] = by;
        capB[2] = bz;
        capR = r;
        capsule = r > 0;
    }

    public void noCapsule() {
        capsule = false;
    }

    public double x(int i) {
        return p[3 * i];
    }

    public double y(int i) {
        return p[3 * i + 1];
    }

    public double z(int i) {
        return p[3 * i + 2];
    }

    /** Fastest free point's speed over the last substep, blocks per second. */
    public double speed() {
        double best = 0;
        for (int i = 1; i <= n; i++) {
            double dx = p[3 * i] - q[3 * i], dy = p[3 * i + 1] - q[3 * i + 1], dz = p[3 * i + 2] - q[3 * i + 2];
            best = Math.max(best, Math.sqrt(dx * dx + dy * dy + dz * dz) / lastStep);
        }
        return best;
    }

    /** Angle (degrees) between segment i and its rest bend, measured as {@link #step} springs it. */
    public double offRest(int i) {
        restTarget(i);
        int a = 3 * i, b = 3 * (i + 1);
        double cx = p[b] - p[a], cy = p[b + 1] - p[a + 1], cz = p[b + 2] - p[a + 2];
        double tx = target[0] - p[a], ty = target[1] - p[a + 1], tz = target[2] - p[a + 2];
        double c = (cx * tx + cy * ty + cz * tz) / Math.max(1e-12, Math.sqrt((cx * cx + cy * cy + cz * cz) * (tx * tx + ty * ty + tz * tz)));
        return Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, c))));
    }

    /**
     * Moves the anchor to (ax, ay, az) over the given seconds (in a straight line, in equal substeps) and steps the
     * chain along. Call {@link #place} first.
     */
    public void advance(double ax, double ay, double az, double seconds) {
        if (!ready || !(seconds > 0)) {
            return;
        }
        int steps = (int) Math.ceil(seconds / STEP);
        double h = seconds / steps;
        double sx = p[0], sy = p[1], sz = p[2];
        int first = Math.max(0, steps - MAX_STEPS);
        for (int k = first; k < steps; k++) {
            double t = (k + 1.0) / steps;
            step(sx + (ax - sx) * t, sy + (ay - sy) * t, sz + (az - sz) * t, h);
        }
    }

    private void step(double ax, double ay, double az, double h) {
        double keep = Math.exp(-damping * h);
        double fall = gravity * h * h;
        double v0x = (ax - p[0]) / h, v0y = (ay - p[1]) / h, v0z = (az - p[2]) / h;
        q[0] = p[0];
        q[1] = p[1];
        q[2] = p[2];
        p[0] = ax;
        p[1] = ay;
        p[2] = az;
        // bend springs first, from this substep's shape: each pulls its segment's end toward the rest bend and pushes
        // the segment's root back the other way (so a spring only turns the chain, it never drives it along)
        java.util.Arrays.fill(force, 0);
        for (int i = 1; i <= n; i++) {
            double s = stiff[i - 1];
            if (s > 0) {
                restTarget(i - 1);
                int j = 3 * i;
                double fx = s * (target[0] - p[j]), fy = s * (target[1] - p[j + 1]), fz = s * (target[2] - p[j + 2]);
                force[j] += fx;
                force[j + 1] += fy;
                force[j + 2] += fz;
                if (i > 1) {
                    double r = inv[i - 1] / inv[i];
                    force[j - 3] -= fx * r;
                    force[j - 2] -= fy * r;
                    force[j - 1] -= fz * r;
                }
            }
        }
        double ux = v0x, uy = v0y, uz = v0z;           // the point above's velocity this substep
        for (int i = 1; i <= n; i++) {
            int j = 3 * i;
            double vx = (p[j] - q[j]) / lastStep, vy = (p[j + 1] - q[j + 1]) / lastStep, vz = (p[j + 2] - q[j + 2]) / lastStep;
            if (stiff[i - 1] > 0) {
                double r = 1 - Math.exp(-relDamp[i - 1] * h);
                vx -= (vx - ux) * r;
                vy -= (vy - uy) * r;
                vz -= (vz - uz) * r;
            }
            q[j] = p[j];
            q[j + 1] = p[j + 1];
            q[j + 2] = p[j + 2];
            p[j] += vx * h * keep + force[j] * h * h;
            p[j + 1] += vy * h * keep + force[j + 1] * h * h - fall;
            p[j + 2] += vz * h * keep + force[j + 2] * h * h;
            ux = vx;
            uy = vy;
            uz = vz;
        }
        for (int pass = 0; pass < PASSES; pass++) {
            for (int i = 0; i < n; i++) {
                hold(i, i + 1, len[i], true);
            }
            for (int i = 1; i < n; i++) {
                if (stiff[i] <= 0 && across[i] > 0) {
                    hold(i - 1, i + 1, across[i], false);
                }
            }
            if (capsule) {
                for (int i = 1; i <= n; i++) {
                    keepOut(i);
                }
            }
        }
        // root to tip: exact lengths (only the child moves, the leftover after the passes is small), then bend limits
        for (int i = 0; i < n; i++) {
            follow(i);
            if (stiff[i] > 0) {
                clampToRest(i);
            } else if (i > 0) {
                clampToAbove(i);
            }
        }
        if (capsule) {
            for (int i = 1; i <= n; i++) {
                keepOut(i);
            }
        }
        lastStep = h;
    }

    /**
     * Where point i + 1 would sit if segment i kept its rest bend from the segment above as that segment lies now (the
     * first segment keeps the rest shape's own direction): into {@link #target}.
     */
    private void restTarget(int i) {
        int a = 3 * i, b = 3 * (i + 1);
        double rx = rest[b] - rest[a], ry = rest[b + 1] - rest[a + 1], rz = rest[b + 2] - rest[a + 2];
        if (i > 0) {
            int o = 3 * (i - 1);
            double[] turned = turn(rest[a] - rest[o], rest[a + 1] - rest[o + 1], rest[a + 2] - rest[o + 2],
                    p[a] - p[o], p[a + 1] - p[o + 1], p[a + 2] - p[o + 2], rx, ry, rz);
            rx = turned[0];
            ry = turned[1];
            rz = turned[2];
        }
        double l = Math.sqrt(rx * rx + ry * ry + rz * rz);
        double k = l < 1e-12 ? 0 : len[i] / l;
        target[0] = p[a] + rx * k;
        target[1] = p[a + 1] + ry * k;
        target[2] = p[a + 2] + rz * k;
    }

    /** v turned by the shortest rotation that takes direction from onto direction to. */
    static double[] turn(double fx, double fy, double fz, double tx, double ty, double tz, double vx, double vy, double vz) {
        double fl = Math.sqrt(fx * fx + fy * fy + fz * fz), tl = Math.sqrt(tx * tx + ty * ty + tz * tz);
        if (fl < 1e-12 || tl < 1e-12) {
            return new double[]{vx, vy, vz};
        }
        fx /= fl;
        fy /= fl;
        fz /= fl;
        tx /= tl;
        ty /= tl;
        tz /= tl;
        double kx = fy * tz - fz * ty, ky = fz * tx - fx * tz, kz = fx * ty - fy * tx;
        double s = Math.sqrt(kx * kx + ky * ky + kz * kz), c = fx * tx + fy * ty + fz * tz;
        if (s < 1e-12) {
            return c > 0 ? new double[]{vx, vy, vz} : new double[]{-vx, -vy, -vz};
        }
        kx /= s;
        ky /= s;
        kz /= s;
        double d = kx * vx + ky * vy + kz * vz;
        double cx = ky * vz - kz * vy, cy = kz * vx - kx * vz, cz = kx * vy - ky * vx;
        return new double[]{vx * c + cx * s + kx * d * (1 - c), vy * c + cy * s + ky * d * (1 - c), vz * c + cz * s + kz * d * (1 - c)};
    }

    /** A stiff segment past its max bend from rest is put back on the limit (its outward speed is dropped, no bounce). */
    private void clampToRest(int i) {
        if (cosLimit[i] <= -1 + 1e-9) {
            return;
        }
        restTarget(i);
        int a = 3 * i;
        clampTo(i, target[0] - p[a], target[1] - p[a + 1], target[2] - p[a + 2]);
    }

    /** A free segment folded past its max bend from the line of the segment above is put back on the limit. */
    private void clampToAbove(int i) {
        if (cosLimit[i] <= -1 + 1e-9) {
            return;
        }
        int a = 3 * i, o = 3 * (i - 1);
        clampTo(i, p[a] - p[o], p[a + 1] - p[o + 1], p[a + 2] - p[o + 2]);
    }

    /** Segment i turned back to within its max bend of direction t, keeping its length and its speed along the limit. */
    private void clampTo(int i, double tx, double ty, double tz) {
        int a = 3 * i, b = 3 * (i + 1);
        double cx = p[b] - p[a], cy = p[b + 1] - p[a + 1], cz = p[b + 2] - p[a + 2];
        double cl = Math.sqrt(cx * cx + cy * cy + cz * cz), tl = Math.sqrt(tx * tx + ty * ty + tz * tz);
        if (cl < 1e-12 || tl < 1e-12) {
            return;
        }
        double c = (cx * tx + cy * ty + cz * tz) / (cl * tl);
        if (c >= cosLimit[i]) {
            return;
        }
        // the limit direction: from the rest direction toward the current one, max bend away
        double ux = tx / tl, uy = ty / tl, uz = tz / tl;
        double wx = cx / cl - ux * c, wy = cy / cl - uy * c, wz = cz / cl - uz * c;
        double wl = Math.sqrt(wx * wx + wy * wy + wz * wz);
        if (wl < 1e-12) {
            return;
        }
        double sl = Math.sqrt(Math.max(0, 1 - cosLimit[i] * cosLimit[i]));
        double dx = ux * cosLimit[i] + wx / wl * sl, dy = uy * cosLimit[i] + wy / wl * sl, dz = uz * cosLimit[i] + wz / wl * sl;
        // keep the speed, less any part still heading further out past the limit
        double ox = wx / wl, oy = wy / wl, oz = wz / wl;
        double vx = p[b] - q[b], vy = p[b + 1] - q[b + 1], vz = p[b + 2] - q[b + 2];
        p[b] = p[a] + dx * cl;
        p[b + 1] = p[a + 1] + dy * cl;
        p[b + 2] = p[a + 2] + dz * cl;
        double out = vx * ox + vy * oy + vz * oz;
        if (out > 0) {
            vx -= ox * out;
            vy -= oy * out;
            vz -= oz * out;
        }
        q[b] = p[b] - vx;
        q[b + 1] = p[b + 1] - vy;
        q[b + 2] = p[b + 2] - vz;
    }

    /** Puts point i + 1 at exactly segment i's length from point i, along the line between them. */
    private void follow(int i) {
        int a = 3 * i, b = 3 * (i + 1);
        double dx = p[b] - p[a], dy = p[b + 1] - p[a + 1], dz = p[b + 2] - p[a + 2];
        double l = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (l < 1e-9) {
            return;
        }
        double k = len[i] / l;
        p[b] = p[a] + dx * k;
        p[b + 1] = p[a + 1] + dy * k;
        p[b + 2] = p[a + 2] + dz * k;
    }

    /** Pulls points a and b to distance d (or only apart when not exact), split by their inverse masses. */
    private void hold(int a, int b, double d, boolean exact) {
        int ia = 3 * a, ib = 3 * b;
        double dx = p[ib] - p[ia], dy = p[ib + 1] - p[ia + 1], dz = p[ib + 2] - p[ia + 2];
        double l = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (l < 1e-9 || (!exact && l >= d)) {
            return;
        }
        double wa = inv[a], wb = inv[b], w = wa + wb;
        if (w <= 0) {
            return;
        }
        double k = (l - d) / l / w;
        p[ia] += dx * k * wa;
        p[ia + 1] += dy * k * wa;
        p[ia + 2] += dz * k * wa;
        p[ib] -= dx * k * wb;
        p[ib + 1] -= dy * k * wb;
        p[ib + 2] -= dz * k * wb;
    }

    private void keepOut(int i) {
        int j = 3 * i;
        double ux = capB[0] - capA[0], uy = capB[1] - capA[1], uz = capB[2] - capA[2];
        double uu = ux * ux + uy * uy + uz * uz;
        double t = uu < 1e-12 ? 0 : ((p[j] - capA[0]) * ux + (p[j + 1] - capA[1]) * uy + (p[j + 2] - capA[2]) * uz) / uu;
        t = Math.max(0, Math.min(1, t));
        double cx = capA[0] + ux * t, cy = capA[1] + uy * t, cz = capA[2] + uz * t;
        double dx = p[j] - cx, dy = p[j + 1] - cy, dz = p[j + 2] - cz;
        double l = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (l >= capR) {
            return;
        }
        if (l < 1e-9) {
            dx = uy;
            dy = -ux;
            dz = 0;
            l = Math.sqrt(dx * dx + dy * dy);
            if (l < 1e-9) {
                dx = 1;
                dy = 0;
                l = 1;
            }
        }
        double k = capR / l;
        p[j] = cx + dx * k;
        p[j + 1] = cy + dy * k;
        p[j + 2] = cz + dz * k;
    }
}
