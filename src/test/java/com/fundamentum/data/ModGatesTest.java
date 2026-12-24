package com.fundamentum.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import java.util.Set;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

/** The needs_mods / unless_mods gate read by every data folder. */
class ModGatesTest {
    private static final Predicate<String> LOADED = Set.of("minecraft", "fundamentum")::contains;

    private static boolean passes(String json) {
        return ModGates.passes(JsonParser.parseString(json), LOADED);
    }

    @Test
    void noKeysPass() {
        assertTrue(passes("{\"a\": 1}"));
        assertTrue(passes("[1, 2]"));
        assertTrue(ModGates.passes(null, LOADED));
    }

    @Test
    void needsEveryListedMod() {
        assertTrue(passes("{\"needs_mods\": [\"minecraft\", \"fundamentum\"]}"));
        assertFalse(passes("{\"needs_mods\": [\"minecraft\", \"arsmoriendi\"]}"));
        assertTrue(passes("{\"needs_mods\": \"minecraft\"}"), "a single string works");
        assertFalse(passes("{\"needs_mods\": \"arsmoriendi\"}"));
        assertTrue(passes("{\"needs_mods\": []}"));
    }

    @Test
    void unlessNoListedMod() {
        assertTrue(passes("{\"unless_mods\": [\"arsmoriendi\"]}"));
        assertFalse(passes("{\"unless_mods\": [\"arsmoriendi\", \"minecraft\"]}"));
        assertFalse(passes("{\"needs_mods\": [\"minecraft\"], \"unless_mods\": \"fundamentum\"}"), "both keys apply");
    }

    @Test
    void reasonNamesTheMod() {
        assertEquals("needs mod arsmoriendi", ModGates.reason(JsonParser.parseString("{\"needs_mods\": [\"arsmoriendi\"]}"), LOADED));
        assertEquals("unless mod minecraft", ModGates.reason(JsonParser.parseString("{\"unless_mods\": [\"minecraft\"]}"), LOADED));
        assertNull(ModGates.reason(JsonParser.parseString("{}"), LOADED));
    }
}
