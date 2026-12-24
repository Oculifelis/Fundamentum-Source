package com.fundamentum.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

/** A copy of a file whose gate fails is as if it were not there, so the pack below it counts. */
class GatedOverridesTest {
    private static final Predicate<String> LOADED = Set.of("minecraft", "fundamentum")::contains;
    private static final String SHIPPED = "{\"damage\": 5}";
    private static final String GATED = "{\"needs_mods\": \"missing\", \"damage\": 9}";

    private static JsonObject top(String... copies) throws Exception {
        return ModGates.top(List.of(copies), s -> JsonParser.parseString(s).getAsJsonObject(), LOADED);
    }

    @Test
    void theLowerCopyLoadsWhenTheGateFails() throws Exception {
        assertEquals(5, top(SHIPPED, GATED).get("damage").getAsInt());
        assertEquals(5, top(SHIPPED, GATED, "{\"unless_mods\": \"minecraft\", \"damage\": 7}").get("damage").getAsInt());
    }

    @Test
    void theHighestCopyThatPassesWinsWithoutItsGateKeys() throws Exception {
        assertEquals(JsonParser.parseString("{\"damage\": 7}"), top(SHIPPED, "{\"needs_mods\": \"minecraft\", \"damage\": 7}"));
    }

    @Test
    void lowerCopiesAreNotReadWithoutNeed() throws Exception {
        List<String> read = new ArrayList<>();
        ModGates.top(List.of("low", "high"), s -> {
            read.add(s);
            return new JsonObject();
        }, LOADED);
        assertEquals(List.of("high"), read);
    }

    @Test
    void noneLeft() throws Exception {
        assertNull(top(GATED, GATED));
        assertNull(top());
        assertThrows(RuntimeException.class, () -> top(SHIPPED, "[1]"), "a broken copy is still an error");
    }
}
