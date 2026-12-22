package com.fundamentum.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fundamentum.ball.BallDef;
import com.fundamentum.curve.Curve;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Numbers in data files that would freeze the game are lowered, with a log line. */
class LimitsTest {
    private final List<String> log = new ArrayList<>();
    private Consumer<String> before;

    @BeforeEach
    void listen() {
        this.before = Limits.warn;
        Limits.warn = this.log::add;
    }

    @AfterEach
    void stop() {
        Limits.warn = this.before;
    }

    private static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    @Test
    void lowersAndSaysWhere() {
        assertEquals(1000, (int) Limits.reading("loot_pools entry a:b", () -> Limits.most("rolls", 2_000_000_000, 1000)));
        assertEquals(List.of("loot_pools entry a:b: \"rolls\" 2000000000 is too high, using 1000"), this.log);
        assertEquals(1000, Limits.most("rolls", 1000, 1000));
        assertEquals(-5, Limits.most("rolls", -5, 1000));
        assertEquals(1, this.log.size(), "a value within the limit says nothing");
    }

    @Test
    void countsAsANumberOrARange() {
        JsonObject o = json("{\"a\": 5000, \"b\": {\"min\": 2, \"max\": 2000000000}, \"c\": {\"min\": 1, \"max\": 3}}");
        for (String f : List.of("a", "b", "c", "missing")) Limits.count(o, f, 256);
        assertEquals(json("{\"a\": 256, \"b\": {\"min\": 2, \"max\": 256}, \"c\": {\"min\": 1, \"max\": 3}}"), o);
        assertEquals(2, this.log.size());
    }

    @Test
    void ballSpeed() {
        assertEquals(20, BallDef.fromJson(json("{\"max_speed\": 100000}")).maxSpeed());
        assertEquals(1, this.log.size());
        assertEquals(12, BallDef.fromJson(json("{\"max_speed\": 12}")).maxSpeed());
        assertEquals(BallDef.DEFAULT.maxSpeed(), BallDef.fromJson(json("{}")).maxSpeed());
    }

    @Test
    void aCurveAcrossTheWorldStaysSmall() {
        Curve.Vec x = new Curve.Vec(1, 0, 0);
        Curve c = Curve.between(Curve.Vec.ZERO, x, new Curve.Vec(6e7, 0, 0), new Curve.Vec(-1, 0, 0));
        assertEquals(6e7, c.length(), 1);
        assertTrue(c.frames(0.5).size() <= 65537);
    }
}
