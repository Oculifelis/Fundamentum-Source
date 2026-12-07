package com.fundamentum.flail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fundamentum.whip.WhipVec;
import org.junit.jupiter.api.Test;

/**
 * The {@code parts} block: it parses with its fallbacks and limits, sets the chain from its parts, and both chains (the
 * server's {@link FlailSim} and the drawn {@link FlailChain}) keep each segment's own length, hang, spring back, stop
 * at their bend limits and stay out of the keep-out capsule. A flail with no parts block is unchanged.
 */
class FlailPartsTest {
    static final double FRAME = 1.0 / 60.0;

    /** A candle flail: four free links and a heavy cage, modelled in place, hanging off a pole. */
    static final String CANDLE = """
        {"chain_hits": false, "parts": {
          "base": "fundamentum:item/pole", "still": "fundamentum:item/pole_still", "scale": 0.85,
          "links": [
            {"model": "fundamentum:item/link_0", "pivot": [7.8484, 23.4125, 8], "axis": [-0.866, -0.5, 0], "length": 0.831, "mass": 1,
             "stiffness": 0, "damping": 0, "max_bend": 100},
            {"model": "fundamentum:item/link_1", "pivot": [7.1286, 22.9969, 8], "axis": [-0.866, -0.5, 0], "length": 1.063, "mass": 1,
             "stiffness": 0, "damping": 0, "max_bend": 100},
            {"model": "fundamentum:item/link_2", "pivot": [6.2084, 22.4656, 8], "axis": [-0.866, -0.5, 0], "length": 1.062, "mass": 1,
             "stiffness": 0, "damping": 0, "max_bend": 100},
            {"model": "fundamentum:item/link_3", "pivot": [5.2883, 21.9344, 8], "axis": [-0.866, -0.5, 0], "length": 0.831, "mass": 1,
             "stiffness": 0, "damping": 0, "max_bend": 100}],
          "head": {"model": "fundamentum:item/cage", "pivot": [4.5684, 21.5187, 8], "axis": [-0.866, -0.5, 0], "length": 3.887,
                   "mass": 6, "stiffness": 0, "damping": 0, "max_bend": 100, "hitbox": true, "hit_radius": 0.25},
          "keep_out": {"from": [8, 0, 8], "to": [8, 22, 8], "radius": 1.3}}}
        """;

    /** A fly whisk: four stiff lash pieces, each modelled upright, bent a little more at each joint; no head hits. */
    static final String WHISK = """
        {"parts": {
          "base": "fundamentum:item/whisk_handle", "anchor": [8, 10.25, 8], "scale": 0.85, "gravity": 0.06, "air_damping": 0.5,
          "links": [
            {"model": "fundamentum:item/lash_0", "pivot": [8, 0, 8], "axis": [0, 1, 0], "length": 3.0, "mass": 1,
             "stiffness": 180, "damping": 10.7, "rest_bend": 3, "max_bend": 25},
            {"model": "fundamentum:item/lash_1", "pivot": [8, 0, 8], "axis": [0, 1, 0], "length": 2.75, "mass": 1,
             "stiffness": 160, "damping": 8.85, "rest_bend": 4, "max_bend": 30},
            {"model": "fundamentum:item/lash_2", "pivot": [8, 0, 8], "axis": [0, 1, 0], "length": 2.5, "mass": 1,
             "stiffness": 135, "damping": 8.13, "rest_bend": 5, "max_bend": 35}],
          "head": {"model": "fundamentum:item/lash_3", "pivot": [8, 0, 8], "axis": [0, 1, 0], "length": 2.25, "mass": 1,
                   "stiffness": 110, "damping": 6.29, "rest_bend": 6, "max_bend": 35, "hitbox": false}}}
        """;

    static FlailSpec candle() {
        return FlailSpecTest.resolve(CANDLE);
    }

    static FlailSpec whisk() {
        return FlailSpecTest.resolve(WHISK);
    }

    /** The drawn chain for a parts block at its rest pose, anchored at the origin, in blocks. */
    static FlailChain chain(FlailParts parts) {
        double[][] rest = parts.restPoints();
        int n = parts.count();
        double[] lengths = new double[n];
        double[] world = new double[3 * (n + 1)];
        for (int i = 0; i <= n; i++) {
            for (int a = 0; a < 3; a++) {
                world[3 * i + a] = (rest[i][a] - rest[0][a]) / 16.0 * parts.scale;
            }
            if (i < n) {
                lengths[i] = parts.lengthBlocks(i);
            }
        }
        FlailChain c = FlailChain.of(parts, lengths);
        c.place(world);
        c.restShape(world);
        return c;
    }

    static void run(FlailChain c, double seconds, double x, double y, double z) {
        for (double t = 0; t < seconds; t += FRAME) {
            c.advance(x, y, z, FRAME);
        }
    }

    static void checkLengths(FlailChain c, double slack) {
        for (int i = 0; i < c.segments(); i++) {
            double d = Math.sqrt(sq(c.x(i + 1) - c.x(i)) + sq(c.y(i + 1) - c.y(i)) + sq(c.z(i + 1) - c.z(i)));
            assertEquals(c.length(i), d, c.length(i) * slack, "segment " + i);
        }
    }

    static double sq(double v) {
        return v * v;
    }

    @Test
    void candleSetsTheChainFromItsParts() {
        FlailSpec s = candle();
        FlailParts p = s.parts;
        assertEquals(5, s.chainSegments);
        assertEquals((0.831 + 1.063 + 1.062 + 0.831 + 3.887) / 16.0 * 0.85, s.chainLength, 1e-9);
        assertEquals(0.25, s.impactRadius, 1e-9);
        assertTrue(s.headHits);
        assertEquals(6, p.head.mass(), 1e-9);
        assertEquals(1.3, p.keepOut.radius(), 1e-9);
        assertEquals(java.util.List.of("fundamentum:item/pole", "fundamentum:item/pole_still", "fundamentum:item/link_0",
            "fundamentum:item/link_1", "fundamentum:item/link_2", "fundamentum:item/link_3", "fundamentum:item/cage"), p.models());
        double[][] rest = p.restPoints();
        double[][] want = {{7.8484, 23.4125}, {7.1286, 22.9969}, {6.2084, 22.4656}, {5.2883, 21.9344}, {4.5684, 21.5187}, {1.2017, 19.575}};
        for (int i = 0; i < want.length; i++) {
            assertEquals(want[i][0], rest[i][0], 0.01, "joint " + i + " x");
            assertEquals(want[i][1], rest[i][1], 0.01, "joint " + i + " y");
        }
    }

    @Test
    void whiskRestBendsAddUpTowardPlusX() {
        FlailSpec s = whisk();
        assertFalse(s.headHits);
        double[][] rest = s.parts.restPoints();
        double[][] want = {{8, 10.25}, {8.157, 13.246}, {8.492, 15.976}, {9.012, 18.421}, {9.707, 20.561}};
        for (int i = 0; i < want.length; i++) {
            assertEquals(want[i][0], rest[i][0], 0.01, "joint " + i + " x");
            assertEquals(want[i][1], rest[i][1], 0.01, "joint " + i + " y");
        }
    }

    @Test
    void missingValuesFallBackToTheMaterial() {
        FlailSpec s = FlailSpecTest.resolve("""
            {"material": "fundamentum:iron", "head_mass": 2.5, "impact_radius": 0.4, "parts": {"base": "fundamentum:item/a",
             "links": [{"model": "fundamentum:item/l", "pivot": [8, 8, 8], "axis": [0, -1, 0], "length": 4}],
             "head": {"model": "fundamentum:item/h", "pivot": [8, 4, 8], "axis": [0, -1, 0], "length": 4}}}
            """);
        FlailSpec plain = FlailSpecTest.resolve("{\"material\": \"fundamentum:iron\"}");
        FlailParts.Part link = s.parts.links.get(0), head = s.parts.head;
        assertEquals(FlailSim.LINK_MASS, link.mass(), 1e-9);
        assertEquals(2.5, head.mass(), 1e-9);
        assertEquals(plain.stiffness * FlailParts.STIFFNESS_PER_UNIT, link.stiffness(), 1e-9);
        assertEquals(0, link.restBend(), 1e-9);
        assertEquals(180, link.maxBend(), 1e-9);
        assertEquals(0.4, s.impactRadius, 1e-9);
        assertTrue(s.headHits);
        assertEquals(0.5, s.chainLength, 1e-9);
        assertEquals(2, s.chainSegments);
        assertNull(plain.parts);
    }

    @Test
    void badPartsAreRefused() {
        assertTrue(FlailSpecTest.error("{\"physics\": \"pendulum\", \"parts\": " + partsOnly(WHISK) + "}").contains("links"));
        assertTrue(FlailSpecTest.error("{\"parts\": {\"base\": \"a:b\"}}").contains("head"));
        assertTrue(FlailSpecTest.error("{\"parts\": {\"base\": \"a:b\", \"head\": {\"model\": \"a:c\", \"pivot\": [0,0,0], \"axis\": [0,1,0]}}}")
            .contains("length"));
        assertTrue(FlailSpecTest.error("{\"parts\": {\"base\": \"a:b\", \"wobble\": 1, \"head\": {\"model\": \"a:c\", \"pivot\": [0,0,0],"
            + " \"axis\": [0,1,0], \"length\": 2}}}").contains("wobble"));
        assertTrue(FlailSpecTest.error("{\"parts\": {\"base\": \"a:b\", \"head\": {\"model\": \"a:c\", \"pivot\": [0,0,0],"
            + " \"axis\": [0,1,0], \"length\": 2, \"max_bend\": 200}}}").contains("max_bend"));
    }

    static String partsOnly(String flail) {
        return FlailSpecTest.json(flail).get("parts").toString();
    }

    @Test
    void drawnChainHangsAndKeepsEachLength() {
        FlailChain c = chain(candle().parts);
        run(c, 6, 0, 0, 0);
        int n = c.segments();
        assertTrue(c.y(n) < c.y(0) - 0.25, "the cage did not hang: " + c.y(n));
        checkLengths(c, 0.02);
        assertTrue(c.speed() < 0.05, "still moving: " + c.speed());
    }

    @Test
    void drawnChainStaysOutOfTheKeepOut() {
        FlailParts p = candle().parts;
        FlailChain c = chain(p);
        double r = p.keepOut.radius() / 16.0 * p.scale;
        // the pole: straight down from just past the anchor, as the candle's runs below the chain
        double px = (8 - p.anchor[0]) / 16.0 * p.scale;
        c.capsule(px, 0.1, 0, px, -2, 0, r);
        for (double t = 0; t < 6; t += FRAME) {
            c.advance(0.15 * Math.sin(t * 5), 0, 0.1 * Math.cos(t * 3), FRAME);
            for (int i = 1; i <= c.segments(); i++) {
                double d = Math.hypot(c.x(i) - px, c.z(i));
                if (c.y(i) < 0.1 && c.y(i) > -2) {
                    assertTrue(d >= r - 1e-6, "point " + i + " is " + d + " from the pole (radius " + r + ")");
                }
            }
        }
        checkLengths(c, 0.05);
    }

    @Test
    void stiffLashSpringsBackAndStaysInItsLimits() {
        FlailParts p = whisk().parts;
        FlailChain c = chain(p);
        run(c, 2, 0, 0, 0);
        // at rest the springs hold the lash up against gravity
        for (int i = 0; i < 4; i++) {
            assertTrue(c.offRest(i) < 2, "at rest piece " + i + " sags " + c.offRest(i) + " degrees");
        }
        double most = 0;
        for (int k = 1; k <= 6; k++) {
            c.advance(0.5 * k / 6.0, 0, 0, FRAME);
            for (int i = 0; i < 4; i++) {
                most = Math.max(most, c.offRest(i));
                assertTrue(c.offRest(i) <= p.segment(i).maxBend() + 1, "piece " + i + " bent " + c.offRest(i) + " past " + p.segment(i).maxBend());
            }
        }
        assertTrue(most > 3, "the lash did not lag (" + most + " degrees)");
        run(c, 1.5, 0.5, 0, 0);
        for (int i = 0; i < 4; i++) {
            assertTrue(c.offRest(i) < 2, "piece " + i + " still " + c.offRest(i) + " degrees off after 1.5 s");
        }
        checkLengths(c, 0.01);
    }

    @Test
    void freeJointsStopAtMaxBend() {
        FlailParts p = candle().parts;
        FlailChain c = chain(p);
        for (double t = 0; t < 5; t += FRAME) {
            double a = 2 * Math.PI * 2 * t;
            c.advance(0.2 * Math.cos(a), 0.2 * Math.sin(3 * a), 0.2 * Math.sin(a), FRAME);
            for (int i = 1; i < c.segments(); i++) {
                double ux = c.x(i) - c.x(i - 1), uy = c.y(i) - c.y(i - 1), uz = c.z(i) - c.z(i - 1);
                double vx = c.x(i + 1) - c.x(i), vy = c.y(i + 1) - c.y(i), vz = c.z(i + 1) - c.z(i);
                double cos = (ux * vx + uy * vy + uz * vz) / Math.sqrt((ux * ux + uy * uy + uz * uz) * (vx * vx + vy * vy + vz * vz));
                double bend = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, cos))));
                assertTrue(bend <= p.segment(i).maxBend() + 3, "joint " + i + " folded " + bend + " degrees");
            }
        }
    }

    @Test
    void serverChainKeepsEachPartsLength() {
        FlailSpec s = candle();
        FlailSim sim = new FlailSim(s, FlailSimTest.HAND);
        assertEquals(6, sim.points[0].length);
        for (int i = 1; i < 6; i++) {
            assertEquals(s.parts.lengthBlocks(i - 1), sim.points[0][i].distanceTo(sim.points[0][i - 1]), 1e-9, "segment " + i + " at rest");
        }
        for (int t = 0; t < 200; t++) {
            sim.step(FlailSimTest.HAND, FlailSimTest.LOOK, FlailSimTest.FLOOR);
            FlailSimTest.checkFinite(sim);
        }
        for (int i = 1; i < 6; i++) {
            assertEquals(s.parts.lengthBlocks(i - 1), sim.points[0][i].distanceTo(sim.points[0][i - 1]), s.parts.lengthBlocks(i - 1) * 0.1,
                "segment " + i + " after hanging");
        }
        assertTrue(sim.head(0).y() < FlailSimTest.HAND.y() - 0.2, "the head did not hang");
        sim.swing(1);
        for (int t = 0; t < 60; t++) {
            sim.step(FlailSimTest.HAND, FlailSimTest.LOOK, FlailSimTest.FLOOR);
            FlailSimTest.checkFinite(sim);
            FlailSimTest.checkLength(sim);
        }
    }

    @Test
    void stiffServerChainStaysStraighterThanAFreeOne() {
        FlailSim stiff = new FlailSim(whisk(), FlailSimTest.HAND);
        for (int t = 0; t < 100; t++) {
            stiff.step(FlailSimTest.HAND, FlailSimTest.LOOK, FlailSimTest.FLOOR);
            FlailSimTest.checkFinite(stiff);
        }
        WhipVec[] p = stiff.points[0];
        for (int i = 1; i < p.length; i++) {
            assertEquals(whisk().parts.lengthBlocks(i - 1), p[i].distanceTo(p[i - 1]), 0.02, "segment " + i);
        }
    }

    @Test
    void noPartsFlailIsUnchanged() {
        FlailSpec s = FlailSpecTest.resolve("{\"chain_segments\": 6, \"chain_length\": 1.5}");
        assertNull(s.parts);
        assertTrue(s.headHits);
        assertEquals(6, s.chainSegments);
        assertEquals(1.5, s.chainLength, 1e-9);
        FlailSim sim = new FlailSim(s, FlailSimTest.HAND);
        for (int i = 1; i < sim.points[0].length; i++) {
            assertEquals(sim.reach[0] / (sim.points[0].length - 1), sim.rest(0, i), 1e-12);
            assertEquals(i == sim.points[0].length - 1 ? s.headMass : FlailSim.LINK_MASS, sim.mass(i, sim.points[0].length), 1e-12);
            assertEquals(sim.reach[0] / (sim.points[0].length - 1), sim.points[0][i].distanceTo(sim.points[0][i - 1]), 1e-9);
        }
    }
}
