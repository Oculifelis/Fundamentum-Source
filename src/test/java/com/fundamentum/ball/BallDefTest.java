package com.fundamentum.ball;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.google.gson.JsonParser;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Ball definitions: defaults, data over defaults, limits, and which hit an item gets. */
class BallDefTest {
    private static BallDef def(String json) {
        return BallDef.fromJson(JsonParser.parseString(json).getAsJsonObject());
    }

    @Test
    void fieldsLeftOutKeepTheirDefaults() {
        BallDef d = def("{\"mass\": 3, \"shield\": {\"impulse\": 2}}");
        assertEquals(3, d.mass());
        assertEquals(BallDef.DEFAULT.radius(), d.radius());
        assertEquals(2, d.shield().impulse());
        assertEquals(BallDef.DEFAULT.shield().bounciness(), d.shield().bounciness());
        assertFalse(d.pickup());
        assertEquals(BallDef.Lost.RETURN, d.lost());
    }

    @Test
    void valuesAreKeptInRange() {
        BallDef d = def("{\"radius\": 9, \"bounciness\": 4, \"mass\": -1, \"lost\": \"nonsense\"}");
        assertEquals(2, d.radius());
        assertEquals(1, d.bounciness());
        assertEquals(0.01, d.mass());
        assertEquals(BallDef.Lost.RETURN, d.lost());
    }

    @Test
    void itemBeatsTagBeatsDefault() {
        BallDef d = def("{\"default_hit\": {\"impulse\": 0.5}, \"hits\": ["
            + "{\"tag\": \"#minecraft:swords\", \"impulse\": 1.2},"
            + "{\"item\": \"minecraft:stick\", \"impulse\": 2, \"lift\": 0.4},"
            + "{\"tag\": \"minecraft:axes\"}]}");
        Set<String> swordTags = Set.of("minecraft:swords"), stickTags = Set.of("minecraft:swords");
        assertEquals(2, d.hitFor("minecraft:stick", stickTags::contains).impulse(), "the item entry wins over the tag entry");
        assertEquals(1.2, d.hitFor("minecraft:iron_sword", swordTags::contains).impulse());
        assertEquals(0.5, d.hitFor("minecraft:iron_axe", Set.of("minecraft:axes")::contains).impulse(),
            "a hit entry without impulse takes the default hit's");
        assertSame(d.defaultHit(), d.hitFor("minecraft:air", t -> false));
    }

    @Test
    void jsonRoundTrip() {
        BallDef d = def("{\"radius\": 0.4, \"hits\": [{\"item\": \"minecraft:stick\", \"impulse\": 2}], \"lost\": \"drop\", \"item\": \"minecraft:clay_ball\"}");
        assertEquals(d, BallDef.fromJson(d.toJson()));
    }
}
