package com.fundamentum.trait;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TraitRulesTest {
    private static JsonElement json(String s) {
        return JsonParser.parseString(s);
    }

    private static List<JsonObject> effects(String... s) {
        List<JsonObject> out = new ArrayList<>();
        for (String e : s) out.add(json(e).getAsJsonObject());
        return out;
    }

    @Test
    void kindsReadOneOrAList() {
        assertEquals(TraitRules.ALL_KINDS, TraitRules.kinds(null));
        assertEquals(TraitRules.MELEE, TraitRules.kinds(json("\"melee\"")));
        assertEquals(TraitRules.THROWN | TraitRules.RANGED, TraitRules.kinds(json("[\"thrown\", \"Ranged\"]")));
    }

    @Test
    void kindsRejectUnknownAndEmpty() {
        assertThrows(IllegalArgumentException.class, () -> TraitRules.kinds(json("\"laser\"")));
        assertThrows(IllegalArgumentException.class, () -> TraitRules.kinds(json("[]")));
    }

    @Test
    void hitKind() {
        assertEquals(TraitRules.MELEE, TraitRules.kindOf(false, false));
        assertEquals(TraitRules.MELEE, TraitRules.kindOf(false, true));
        assertEquals(TraitRules.THROWN, TraitRules.kindOf(true, false));
        assertEquals(TraitRules.RANGED, TraitRules.kindOf(true, true));
        assertEquals("thrown", TraitRules.kindName(TraitRules.THROWN));
    }

    @Test
    void classesMatchSuperclassesAndInterfaces() {
        assertTrue(TraitRules.extendsAny(ArrayList.class, Set.of("java.util.ArrayList")));
        assertTrue(TraitRules.extendsAny(ArrayList.class, Set.of("java.util.AbstractList")));
        assertTrue(TraitRules.extendsAny(ArrayList.class, Set.of("java.util.Collection")));
        assertFalse(TraitRules.extendsAny(ArrayList.class, Set.of("java.util.Map")));
        assertFalse(TraitRules.extendsAny(ArrayList.class, Set.of()));
    }

    @Test
    void keysSplitOffTheInstance() {
        assertArrayEquals(new String[] {"ns:sharp", ""}, TraitRules.splitKey("ns:sharp"));
        assertArrayEquals(new String[] {"ns:sharp", "second"}, TraitRules.splitKey("ns:sharp#second"));
        assertThrows(IllegalArgumentException.class, () -> TraitRules.splitKey("ns:sharp#"));
        assertThrows(IllegalArgumentException.class, () -> TraitRules.splitKey("ns:sharp#Two Words"));
    }

    @Test
    void argsReadEffectFields() {
        List<JsonObject> fx = effects("{\"amount\": 2.0, \"chance\": 0.25}", "{\"amount\": 1.5, \"effect\": \"minecraft:slowness\"}");
        assertEquals(List.of("2", "25", "1.5", "minecraft:slowness", "?", "?"), TraitRules.args(json(
            "[\"amount\", {\"field\": \"chance\", \"scale\": 100}, \"2.amount\", {\"field\": \"effect\", \"effect\": 2}, \"missing\", \"3.amount\"]"), fx));
        assertEquals(List.of("2"), TraitRules.args(json("\"amount\""), fx));
        assertEquals(List.of(), TraitRules.args(null, fx));
        assertThrows(IllegalArgumentException.class, () -> TraitRules.args(json("[{\"field\": \"amount\", \"effect\": 0}]"), fx));
    }

    @Test
    void numbersDropTrailingZeros() {
        assertEquals("25", TraitRules.number(25.0));
        assertEquals("0.5", TraitRules.number(0.5));
        assertEquals("1.33", TraitRules.number(4.0 / 3));
        assertEquals("0", TraitRules.number(0.001));
        assertEquals("-2", TraitRules.number(-2));
    }
}
