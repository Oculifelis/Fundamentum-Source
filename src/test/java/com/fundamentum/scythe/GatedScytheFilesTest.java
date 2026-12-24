package com.fundamentum.scythe;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fundamentum.data.ModGates;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.Set;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

/** A scythe file whose needs_mods / unless_mods gate passes still loads in the strict reader; a failing gate drops it whole. */
class GatedScytheFilesTest {
    private static final Predicate<String> LOADED = Set.of("minecraft", "fundamentum")::contains;
    private static final String FILE = "{\"needs_mods\": [\"minecraft\"], \"unless_mods\": \"arsmoriendi\", \"moves\": {\"whirl\": {}}}";

    @Test
    void gatedScytheLoads() {
        JsonObject json = JsonParser.parseString(FILE).getAsJsonObject();
        assertThrows(IllegalArgumentException.class, () -> ScytheSpec.parse(json.deepCopy()), "the strict reader sees the gate keys");
        assertTrue(ModGates.admit(json, LOADED));
        assertFalse(json.has(ModGates.NEEDS) || json.has(ModGates.UNLESS));
        assertDoesNotThrow(() -> ScytheSpec.parse(json));
    }

    @Test
    void failedGateKeepsTheFileUntouched() {
        JsonObject json = JsonParser.parseString(FILE.replace("arsmoriendi", "fundamentum")).getAsJsonObject();
        assertFalse(ModGates.admit(json, LOADED));
        assertTrue(json.has(ModGates.NEEDS) && json.has(ModGates.UNLESS));
    }
}
