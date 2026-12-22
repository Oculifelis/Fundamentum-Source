package com.fundamentum.flail;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fundamentum.data.ModGates;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.Set;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

/** A flail, flail material or flail kind file whose needs_mods / unless_mods gate passes still loads in the strict readers. */
class GatedFlailFilesTest {
    private static final Predicate<String> LOADED = Set.of("minecraft", "fundamentum")::contains;

    static JsonObject gate(JsonObject json) {
        JsonArray needs = new JsonArray();
        needs.add("minecraft");
        json.add(ModGates.NEEDS, needs);
        json.addProperty(ModGates.UNLESS, "arsmoriendi");
        return json;
    }

    @Test
    void gatedFlailLoads() {
        JsonObject flail = gate(JsonParser.parseString("{}").getAsJsonObject());
        assertThrows(IllegalArgumentException.class,
            () -> FlailSpec.resolve(flail.deepCopy(), ShippedPresets.materials(), ShippedPresets.kinds()), "the strict reader sees the gate keys");
        assertTrue(ModGates.admit(flail, LOADED));
        assertDoesNotThrow(() -> FlailSpec.resolve(flail, ShippedPresets.materials(), ShippedPresets.kinds()));
    }

    @Test
    void gatedPresetsLoad() {
        JsonObject material = gate(ShippedPresets.materials().values().iterator().next().deepCopy());
        JsonObject kind = gate(ShippedPresets.kinds().values().iterator().next().deepCopy());
        assertThrows(IllegalArgumentException.class, () -> FlailSpec.checkPreset("material", material.deepCopy(), true));
        assertThrows(IllegalArgumentException.class, () -> FlailSpec.checkPreset("kind", kind.deepCopy(), false));
        assertTrue(ModGates.admit(material, LOADED));
        assertTrue(ModGates.admit(kind, LOADED));
        assertDoesNotThrow(() -> FlailSpec.checkPreset("material", material, true));
        assertDoesNotThrow(() -> FlailSpec.checkPreset("kind", kind, false));
    }
}
