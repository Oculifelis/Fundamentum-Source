package com.fundamentum.ball;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fundamentum.whip.WhipVec;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Goals: rings and gates, both ways through, misses, one-way rings, rims, ball lists, and saving. */
class BallGoalTest {
    private final BallGoal ring = new BallGoal.Ring(new WhipVec(0, 3, 0), new WhipVec(0, 0, 1), 0.75);
    private final BallGoal gate = new BallGoal.Gate(new WhipVec(0, 64, 0), new WhipVec(4, 64, 0), 2);

    @Test
    void ringCountsAPassThroughTheHole() {
        assertEquals(1, ring.crossed(new WhipVec(0.2, 3.1, -1), new WhipVec(0.2, 3.1, 1)));
        assertEquals(-1, ring.crossed(new WhipVec(0, 3, 2), new WhipVec(0, 3, -0.5)));
        assertEquals(0, ring.crossed(new WhipVec(1, 3, -1), new WhipVec(1, 3, 1)), "outside the radius");
        assertEquals(0, ring.crossed(new WhipVec(0, 3, -2), new WhipVec(0, 3, -1)), "not through the plane");
    }

    @Test
    void aFastBallCannotSkipTheRing() {
        assertEquals(1, ring.crossed(new WhipVec(0, 3, -3), new WhipVec(0, 3, 3)));
    }

    @Test
    void gateCountsBetweenThePostsOnly() {
        assertNotEquals(0, gate.crossed(new WhipVec(2, 65, -1), new WhipVec(2, 65, 1)), "between the posts");
        assertEquals(0, gate.crossed(new WhipVec(0.5, 65, -1), new WhipVec(0.5, 65, 1)), "through a post");
        assertEquals(0, gate.crossed(new WhipVec(2, 67, -1), new WhipVec(2, 67, 1)), "over the top");
        assertEquals(0, gate.crossed(new WhipVec(6, 65, -1), new WhipVec(6, 65, 1)), "past the posts");
        int one = gate.crossed(new WhipVec(2, 65, -1), new WhipVec(2, 65, 1));
        assertEquals(-one, gate.crossed(new WhipVec(2, 65, 1), new WhipVec(2, 65, -1)), "the other way has the other sign");
    }

    @Test
    void aOneWayRingCountsOnlyItsDirection() {
        BallGoal.Ring along = ((BallGoal.Ring) ring).withDirection(1), against = ((BallGoal.Ring) ring).withDirection(-1);
        WhipVec front = new WhipVec(0, 3, -1), back = new WhipVec(0, 3, 1);
        assertEquals(1, along.crossed(front, back));
        assertEquals(0, along.crossed(back, front), "the wrong way");
        assertEquals(-1, against.crossed(back, front));
        assertEquals(0, against.crossed(front, back), "the wrong way");
        assertEquals(1, along.withDirection(0).crossed(front, back));
        assertEquals(-1, along.withDirection(0).crossed(back, front), "both ways again");
    }

    @Test
    void aPassThroughTheRimIsNotAGoal() {
        BallGoal.Ring rimmed = ((BallGoal.Ring) ring).withRim(0.3, 0.3);
        assertEquals(1, rimmed.crossed(new WhipVec(0.5, 3, -1), new WhipVec(0.5, 3, 1)), "inside the opening");
        assertEquals(0, rimmed.crossed(new WhipVec(0.9, 3, -1), new WhipVec(0.9, 3, 1)), "through the rim");
    }

    @Test
    void theRimIsSolidAroundTheOpening() {
        BallGoal.Ring rimmed = ((BallGoal.Ring) ring).withRim(0.3, 0.3); // band 0.75 to 1.05 out, 0.15 each side of the plane
        double r = 0.25;
        assertNull(rimmed.touch(new WhipVec(0, 3, 0), r), "the middle of the opening is clear");
        assertNull(rimmed.touch(new WhipVec(0.9, 3, -0.5), r), "well in front of the rim");
        BallSim.Touch front = rimmed.touch(new WhipVec(0.9, 3, -0.3), r);
        assertNotNull(front, "just touching the front face");
        assertEquals(-1, front.normal().z(), 1e-9);
        assertEquals(0.1, front.depth(), 1e-9);
        BallSim.Touch inner = rimmed.touch(new WhipVec(0, 3.6, 0), r);
        assertNotNull(inner, "against the inside edge of the opening");
        assertEquals(-1, inner.normal().y(), 1e-9);
        assertEquals(0.1, inner.depth(), 1e-9);
        assertNull(((BallGoal.Ring) ring).touch(new WhipVec(0.9, 3, 0), r), "a ring with no rim is not solid");
    }

    @Test
    void aRingCanCountOnlySomeBalls() {
        BallGoal.Ring some = ((BallGoal.Ring) ring).withBalls(List.of("teocalli:nohcal"));
        assertTrue(some.counts("teocalli:nohcal"));
        assertFalse(some.counts("fundamentum:ball"));
        assertTrue(ring.counts("fundamentum:ball"), "every ball by default");
        assertTrue(gate.counts("fundamentum:ball"));
    }

    @Test
    void ringFieldsReadFromJson() {
        BallGoal g = BallGoal.fromJson(JsonParser.parseString("{\"type\": \"ring\", \"center\": [0, 3, 0], \"facing\": [0, 0, 2],"
            + " \"radius\": 0.75, \"rim\": 0.3, \"direction\": \"against\", \"balls\": [\"teocalli:nohcal\"]}").getAsJsonObject());
        assertEquals(new BallGoal.Ring(new WhipVec(0, 3, 0), new WhipVec(0, 0, 1), 0.75, 0.3, 0.3, -1, List.of("teocalli:nohcal")), g,
            "depth defaults to the rim, the facing is made unit length");
        assertEquals(0, BallGoal.Ring.direction("both"));
        assertEquals(1, BallGoal.Ring.direction("along"));
    }

    @Test
    void goalsSaveAndLoad() {
        assertEquals(ring, BallGoal.fromJson(ring.toJson()));
        BallGoal full = ((BallGoal.Ring) ring).withRim(0.2, 0.4).withDirection(-1).withBalls(List.of("a:b"));
        assertEquals(full, BallGoal.fromJson(full.toJson()));
        assertEquals(gate, BallGoal.fromJson(gate.toJson()));
        JsonObject bad = new JsonObject();
        bad.addProperty("type", "square");
        assertNull(BallGoal.fromJson(bad));
    }
}
