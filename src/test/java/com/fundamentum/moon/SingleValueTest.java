package com.fundamentum.moon;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.JsonParser;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Lists of ids in night event files can be written as one value. */
class SingleValueTest {
    private static NightEvent event(String json) {
        return NightEvent.parse("test:event", JsonParser.parseString(json).getAsJsonObject());
    }

    @Test
    void oneValueReadsAsAListOfOne() {
        NightEvent e = event("{\"requires\": \"create\", \"excludes\": \"other\", \"moons\": \"a:red\", \"not_moons\": \"a:blue\"}");
        assertEquals(List.of("create"), e.requires());
        assertEquals(List.of("other"), e.excludes());
        assertEquals(List.of("a:red"), e.moons());
        assertEquals(List.of("a:blue"), e.notMoons());
    }

    @Test
    void listsAndMissingFieldsReadAsBefore() {
        NightEvent e = event("{\"requires\": [\"create\", \"botania\"]}");
        assertEquals(List.of("create", "botania"), e.requires());
        assertEquals(List.of(), e.moons());
    }
}
