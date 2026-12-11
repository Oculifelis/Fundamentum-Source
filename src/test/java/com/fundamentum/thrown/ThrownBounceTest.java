package com.fundamentum.thrown;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

/** The bounce rules: wall and creature limits, speed and damage per bounce, ricochet speed and reach, and saving. */
class ThrownBounceTest {
    private static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    private static ThrownStats knife(String extra) {
        return ThrownStats.DEFAULT.withJson(json("{\"bounces\": 3, \"pierce\": 5" + extra + "}"));
    }

    @Test
    void defaultsKeepTheOldBehaviour() {
        ThrownStats.Bounce b = ThrownStats.DEFAULT.bounce();
        assertEquals(ThrownStats.Bounce.DEFAULT, b);
        assertEquals(-1, b.glances());
        assertEquals(-1, b.ricochets());
        assertEquals(1, b.speed());
        assertEquals(0, b.damage());
        assertTrue(b.ricochetResetsSpeed());
        assertEquals(8, b.ricochetReach());
        // the old constructors still build the default rules
        ThrownStats old = new ThrownStats(1.5, 0.05, 0, 4, 1, true, false, false, 200, null, 2, 0, 0.25, false);
        assertEquals(ThrownStats.Bounce.DEFAULT, old.bounce());
        ThrownFlight f = new ThrownFlight(knife(""));
        assertEquals(4, f.hitDamage());
        assertEquals(ThrownFlight.HitResult.RICOCHET, f.onHit());
        f.ricochet(3);
        assertEquals(1.5, f.ricochetSpeed(0.7), 1e-9);
        assertEquals(4, f.hitDamage());
        assertEquals(ThrownFlight.BlockResult.GLANCE, f.onBlock());
        assertEquals(1, f.glanceSpeed());
    }

    @Test
    void ricochetsZeroGivesWallOnlyBounces() {
        ThrownFlight f = new ThrownFlight(knife(", \"ricochets\": 0"));
        assertEquals(ThrownFlight.HitResult.PASS, f.onHit());
        assertEquals(ThrownFlight.BlockResult.GLANCE, f.onBlock());
        assertEquals(ThrownFlight.BlockResult.GLANCE, f.onBlock());
        assertEquals(2, f.glancesUsed());
        assertEquals(0, f.ricochetsUsed());
    }

    @Test
    void glancesAndRicochetsHaveTheirOwnLimits() {
        ThrownFlight f = new ThrownFlight(knife(", \"glances\": 1, \"ricochets\": 1"));
        assertEquals(ThrownFlight.HitResult.RICOCHET, f.onHit());
        f.ricochet(2);
        assertEquals(ThrownFlight.HitResult.PASS, f.onHit());
        assertEquals(ThrownFlight.BlockResult.GLANCE, f.onBlock());
        // one bounce is left in the pool, but both limits are spent: the knife sticks
        assertEquals(1, f.bouncesLeft());
        assertEquals(ThrownFlight.BlockResult.STICK, f.onBlock());
    }

    @Test
    void theSharedPoolStillCaps() {
        ThrownFlight f = new ThrownFlight(ThrownStats.DEFAULT.withJson(json("{\"bounces\": 1, \"glances\": 5}")));
        assertEquals(ThrownFlight.BlockResult.GLANCE, f.onBlock());
        assertEquals(ThrownFlight.BlockResult.STICK, f.onBlock());
    }

    @Test
    void bounceSpeedScalesEachBounce() {
        ThrownFlight f = new ThrownFlight(knife(", \"bounce_speed\": 0.5"));
        assertEquals(0.5, f.glanceSpeed());
        f.onHit();
        f.ricochet(2);
        assertEquals(0.75, f.ricochetSpeed(9), 1e-9);
        f.onHit();
        f.ricochet(2);
        assertEquals(0.375, f.ricochetSpeed(9), 1e-9);
        assertEquals(0.375, f.outSpeed(), 1e-9);
    }

    @Test
    void aRicochetCanKeepItsSpeed() {
        ThrownFlight f = new ThrownFlight(knife(", \"ricochet_resets_speed\": false, \"bounce_speed\": 1.2"));
        f.onHit();
        f.ricochet(2);
        assertEquals(0.84, f.ricochetSpeed(0.7), 1e-9);
        ThrownFlight plain = new ThrownFlight(knife(", \"ricochet_resets_speed\": false"));
        plain.onHit();
        plain.ricochet(2);
        assertEquals(0.7, plain.ricochetSpeed(0.7), 1e-9);
    }

    @Test
    void returningThrowsMultiplyBothSpeedups() {
        ThrownStats s = ThrownStats.BOOMERANG.withJson(json("{\"returns\": {\"bounces\": 2, \"bounce_speedup\": 2}, \"bounce_speed\": 0.5}"));
        ThrownFlight f = new ThrownFlight(s);
        f.onHit();
        f.ricochet(2);
        assertEquals(1.5, f.outSpeed(), 1e-9);
    }

    @Test
    void bounceDamageAddsPerBounceTaken() {
        ThrownFlight f = new ThrownFlight(knife(", \"bounce_damage\": 2.5"));
        assertEquals(4, f.hitDamage());
        f.onHit();
        f.ricochet(2);
        assertEquals(6.5, f.hitDamage());
        f.onBlock();
        assertEquals(9, f.hitDamage());
        ThrownFlight less = new ThrownFlight(knife(", \"bounce_damage\": -3"));
        less.onBlock();
        less.onBlock();
        assertEquals(0, less.hitDamage());
    }

    @Test
    void ricochetReachIsData() {
        assertEquals(12, new ThrownFlight(knife(", \"ricochet_reach\": 12")).ricochetReach());
        assertEquals(64, new ThrownFlight(knife(", \"ricochet_reach\": 500")).ricochetReach());
        assertEquals(0, new ThrownFlight(knife(", \"ricochet_reach\": -1")).ricochetReach());
    }

    @Test
    void theRulesSaveAndLoad() {
        ThrownStats s = knife(", \"glances\": 2, \"ricochets\": 0, \"bounce_speed\": 0.8, \"bounce_damage\": 1,"
            + " \"ricochet_resets_speed\": false, \"ricochet_reach\": 5");
        assertEquals(s, ThrownStats.DEFAULT.withJson(s.toJson()));
        ThrownStats moved = s.modified(1.5, 1, 1, 1, 0);
        assertEquals(s.bounce(), moved.bounce());
        ThrownFlight f = new ThrownFlight(s);
        f.restore("OUTBOUND", 3, 0, 2, 10, 0, 2, 0);
        assertEquals(2, f.glancesUsed());
        assertEquals(ThrownFlight.BlockResult.STICK, f.onBlock());
        ThrownFlight older = new ThrownFlight(s);
        older.restore("OUTBOUND", 3, 0, 2, 10, 0);
        assertEquals(0, older.glancesUsed());
        assertFalse(older.stuck());
    }
}
