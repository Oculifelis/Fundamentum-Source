package com.fundamentum.ball;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fundamentum.whip.WhipVec;
import com.google.gson.JsonParser;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The ball's motion: bounces, rolling to a stop, no tunnelling through thin walls, and bodies. */
class BallSimTest {
    private static BallDef def(String json) {
        return BallDef.fromJson(JsonParser.parseString(json).getAsJsonObject());
    }

    /** A floor whose top is y = 0, plus any extra boxes. */
    private static BallSim.World world(double[]... extra) {
        return (x0, y0, z0, x1, y1, z1, out) -> {
            out.add(new double[] {-1000, -1, -1000, 1000, 0, 1000});
            for (double[] b : extra) out.add(b);
        };
    }

    @Test
    void bounceKeepsBouncinessSquaredOfTheHeight() {
        BallDef d = def("{\"drag\": 0, \"bounciness\": 0.6, \"friction\": 0}");
        BallSim s = new BallSim(new WhipVec(0, 5 + d.radius(), 0), WhipVec.ZERO);
        double peak = 0;
        boolean bounced = false;
        for (int t = 0; t < 400; t++) {
            List<BallSim.Contact> c = s.step(d, world(), false);
            if (!c.isEmpty() && !bounced) {
                bounced = true;
                assertEquals(1.0, c.get(0).normal().y(), 1e-9);
                continue;
            }
            if (bounced) {
                peak = Math.max(peak, s.pos.y() - d.radius());
                if (s.vel.y() < 0 && peak > 0) break;
            }
        }
        assertTrue(bounced);
        assertEquals(0.36 * 5, peak, 0.25, "the bounce rises to bounciness squared of the drop");
    }

    @Test
    void rollingBallStopsAndSleeps() {
        BallDef d = def("{}");
        BallSim s = new BallSim(new WhipVec(0, d.radius(), 0), new WhipVec(0.8, 0, 0));
        int t = 0;
        while (!s.asleep && t < 2000) {
            s.step(d, world(), false);
            t++;
        }
        assertTrue(s.asleep, "the ball comes to rest");
        assertEquals(0, s.vel.length(), 1e-12);
        assertTrue(s.pos.x() > 2 && s.pos.x() < 60, "it rolled a sensible way: " + s.pos.x());
        assertEquals(d.radius(), s.pos.y(), 0.01, "it rests on the floor");
        WhipVec rest = s.pos;
        s.step(d, world(), false);
        assertEquals(rest, s.pos, "a sleeping ball on the ground stays put");
    }

    @Test
    void waterDragSlowsMoreThanAir() {
        BallDef d = def("{\"gravity\": 0}");
        BallSim air = new BallSim(WhipVec.ZERO, new WhipVec(1, 0, 0)), water = new BallSim(WhipVec.ZERO, new WhipVec(1, 0, 0));
        for (int t = 0; t < 10; t++) {
            air.step(d, null, false);
            water.step(d, null, true);
        }
        assertTrue(water.vel.x() < air.vel.x());
        assertEquals(Math.pow(1 - d.drag(), 10), air.vel.x(), 1e-9);
    }

    @Test
    void fastBallDoesNotPassThroughAThinWall() {
        BallDef d = def("{\"gravity\": 0, \"drag\": 0, \"max_speed\": 3}");
        double[] wall = {5, -10, -10, 5.1, 10, 10};
        BallSim s = new BallSim(new WhipVec(0, 2, 0), new WhipVec(3, 0, 0));
        boolean hit = false;
        for (int t = 0; t < 4; t++) hit |= !s.step(d, world(wall), false).isEmpty();
        assertTrue(hit, "the wall was hit");
        assertTrue(s.pos.x() < 5, "the ball stayed on its side: " + s.pos.x());
        assertTrue(s.vel.x() < 0, "and comes back");
    }

    @Test
    void speedIsCapped() {
        BallDef d = def("{\"max_speed\": 1}");
        BallSim s = new BallSim(WhipVec.ZERO, WhipVec.ZERO);
        s.push(new WhipVec(10, 0, 0), d);
        assertEquals(1, s.vel.length(), 1e-9);
    }

    @Test
    void bodyBouncesAndCarriesTheBall() {
        BallDef d = def("{}");
        BallSim s = new BallSim(WhipVec.ZERO, new WhipVec(-0.5, 0, 0));
        double into = s.bounceOff(new WhipVec(1, 0, 0), new WhipVec(0.2, 0, 0), 0.5, 1, d);
        assertEquals(0.7, into, 1e-9);
        // relative speed -0.7 comes back as +0.35, plus the body's 0.2
        assertEquals(0.55, s.vel.x(), 1e-9);
        assertEquals(0, s.bounceOff(new WhipVec(1, 0, 0), WhipVec.ZERO, 0.5, 1, d), "a ball already leaving is left alone");
    }

    @Test
    void sweepFindsTheFirstTouch() {
        double[] box = {2, 0, -1, 3, 2, 1};
        BallSim.Sweep hit = BallSim.sweep(new WhipVec(0, 1, 0), new WhipVec(4, 1, 0), 0.5, box);
        assertNotNull(hit);
        assertEquals(1.5 / 4, hit.t(), 1e-9);
        assertEquals(new WhipVec(-1, 0, 0), hit.normal());
        assertNull(BallSim.sweep(new WhipVec(0, 5, 0), new WhipVec(4, 5, 0), 0.5, box), "passing above misses");
        BallSim.Sweep inside = BallSim.sweep(new WhipVec(2.9, 1, 0), new WhipVec(2.9, 1, 0), 0.5, box);
        assertNotNull(inside);
        assertEquals(0, inside.t());
        assertEquals(new WhipVec(1, 0, 0), inside.normal());
        WhipVec out = BallSim.pushOut(new WhipVec(2.9, 1, 0), 0.5, box, inside.normal());
        assertTrue(out.x() > 3.5);
        assertFalse(Double.isNaN(out.y()));
    }

    @Test
    void aBallGoesThroughARingsOpeningAndBouncesOffItsRim() {
        BallDef d = def("{\"gravity\": 0, \"drag\": 0, \"friction\": 0, \"bounciness\": 0.6}");
        BallGoal.Ring hoop = new BallGoal.Ring(new WhipVec(0, 5, 0), new WhipVec(0, 0, 1), 0.5).withRim(0.3, 0.3);
        List<BallGoal.Ring> rims = List.of(hoop);

        BallSim through = new BallSim(new WhipVec(0, 5, -3), new WhipVec(0, 0, 0.5));
        int goals = 0;
        for (int t = 0; t < 12; t++) {
            WhipVec p0 = through.pos;
            assertTrue(through.step(d, null, false, rims).isEmpty(), "nothing touched in the opening");
            goals += hoop.crossed(p0, through.pos);
        }
        assertEquals(1, goals, "one pass along the facing");
        assertTrue(through.pos.z() > 2);

        BallSim rim = new BallSim(new WhipVec(0.65, 5, -3), new WhipVec(0, 0, 0.5));
        int bounces = 0;
        goals = 0;
        for (int t = 0; t < 12; t++) {
            WhipVec p0 = rim.pos;
            bounces += rim.step(d, null, false, rims).size();
            goals += Math.abs(hoop.crossed(p0, rim.pos));
        }
        assertEquals(1, bounces, "it bounced off the rim");
        assertEquals(0, goals, "and never passed");
        assertEquals(-0.3, rim.vel.z(), 1e-9, "back at bounciness times its speed");
        assertTrue(rim.pos.z() < -0.4);
    }
}
