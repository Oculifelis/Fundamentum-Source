package com.fundamentum.faction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Provoke's bookkeeping (sources, linger, which player holds a mob) and its data entry format. */
class ProvokeLogicTest {
    private static ProvokeEntry parse(String json) {
        JsonObject o = JsonParser.parseString(json).getAsJsonObject();
        return ProvokeEntry.parse(o);
    }

    @Test
    void activeUntilTheLastSourceStopsThenLingers() {
        ProvokeState s = new ProvokeState();
        assertFalse(s.live(0));
        s.start("a", 16, 100);
        s.start("b", 24, 40);
        assertTrue(s.active());
        assertEquals(24, s.radius());
        assertFalse(s.stop("a", 10), "another source still keeps it on");
        assertTrue(s.active());
        assertEquals(24, s.radius());
        assertTrue(s.stop("b", 20));
        assertFalse(s.active());
        assertTrue(s.live(20));
        assertTrue(s.live(59));
        assertFalse(s.live(60), "the last source's linger, 40 ticks, has passed");
        assertEquals(24, s.radius(), "the radius while lingering is the last source's");
    }

    @Test
    void startingAgainWhileLingeringMakesItActive() {
        ProvokeState s = new ProvokeState();
        s.start("a", 16, 100);
        s.stop("a", 0);
        s.start("a", 16, 100);
        assertTrue(s.active());
        assertTrue(s.live(1000));
    }

    @Test
    void stoppingAnUnknownSourceDoesNothingAndRestartingUpdates() {
        ProvokeState s = new ProvokeState();
        assertFalse(s.stop("x", 0));
        assertFalse(s.live(0));
        s.start("a", 16, 100);
        s.start("a", 8, 10);
        assertEquals(Set.of("a"), s.sources());
        assertEquals(8, s.radius());
        s.stop("a", 0);
        assertFalse(s.live(10));
    }

    @Test
    void zeroLingerEndsAtOnce() {
        ProvokeState s = new ProvokeState();
        s.start("a", 16, 0);
        s.stop("a", 5);
        assertFalse(s.live(5));
        s.start("b", 16, -3);
        s.stop("b", 7);
        assertFalse(s.live(7), "a negative linger counts as zero");
    }

    @Test
    void theNearestActiveProvokerHoldsAMob() {
        assertFalse(ProvokeState.switches(true, true, 25, 36), "a farther player does not take it");
        assertFalse(ProvokeState.switches(true, true, 25, 25), "a tie keeps the current player");
        assertTrue(ProvokeState.switches(true, true, 25, 16), "a nearer player takes it");
        assertTrue(ProvokeState.switches(false, true, 1, 100), "a lingering player loses it to an active one");
        assertTrue(ProvokeState.switches(true, false, 1, 100), "a player in another dimension loses it");
    }

    @Test
    void radiusAndLingerDefaults() {
        assertEquals(16, ProvokeState.radius(Double.NaN, 16, 64));
        assertEquals(16, ProvokeState.radius(0, 16, 64));
        assertEquals(16, ProvokeState.radius(-4, 16, 64));
        assertEquals(10, ProvokeState.radius(10, 16, 64));
        assertEquals(64, ProvokeState.radius(500, 16, 64));
        assertEquals(1, ProvokeState.radius(0.2, 16, 64));
        assertEquals(100, ProvokeState.ticks(5));
        assertEquals(10, ProvokeState.ticks(0.5));
        assertEquals(0, ProvokeState.ticks(-1));
        assertEquals(0, ProvokeState.ticks(Double.NaN));
    }

    @Test
    void entryDefaults() {
        ProvokeEntry e = parse("{\"faction\": \"pack:cult\", \"item\": \"minecraft:shield\"}");
        assertTrue(e.enabled());
        assertEquals(List.of("pack:cult"), e.factions());
        assertEquals(List.of("minecraft:shield"), e.items());
        assertEquals(ProvokeEntry.When.USING, e.when());
        assertTrue(Double.isNaN(e.radius()), "no radius means the config's");
        assertTrue(Double.isNaN(e.lingerSeconds()), "no linger means the config's");
    }

    @Test
    void entryFields() {
        ProvokeEntry e = parse("{\"faction\": [\"pack:cult\", \"pack:guard\"], \"item\": [\"#pack:banners\", \"minecraft:shield\"],"
            + " \"when\": \"Blocking\", \"radius\": 8, \"linger_seconds\": 2.5}");
        assertEquals(List.of("pack:cult", "pack:guard"), e.factions());
        assertEquals(List.of("#pack:banners", "minecraft:shield"), e.items());
        assertEquals(ProvokeEntry.When.BLOCKING, e.when());
        assertEquals(8, e.radius());
        assertEquals(2.5, e.lingerSeconds());
        assertEquals(ProvokeEntry.When.HELD, parse("{\"factions\": \"a:b\", \"items\": \"c:d\", \"when\": \"held\"}").when());
    }

    @Test
    void enabledFalseTurnsAnEntryOffWithoutOtherFields() {
        assertSame(ProvokeEntry.OFF, parse("{\"enabled\": false}"));
        assertFalse(parse("{\"enabled\": false, \"faction\": \"a:b\", \"item\": \"c:d\"}").enabled());
        assertTrue(parse("{\"enabled\": true, \"faction\": \"a:b\", \"item\": \"c:d\"}").enabled());
    }

    @Test
    void badEntriesAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> parse("{\"item\": \"c:d\"}"));
        assertThrows(IllegalArgumentException.class, () -> parse("{\"faction\": \"a:b\"}"));
        assertThrows(IllegalArgumentException.class, () -> parse("{\"faction\": \"a:b\", \"item\": \"c:d\", \"when\": \"sometimes\"}"));
    }
}
