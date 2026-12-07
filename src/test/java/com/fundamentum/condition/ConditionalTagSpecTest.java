package com.fundamentum.condition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

class ConditionalTagSpecTest {
    @Test
    void readsAFullFile() {
        ConditionalTagSpec s = ConditionalTagSpec.parse("""
            {"registry": "item", "tag": "fundamentum:soul_fire_weapons",
             "values": ["minecraft:iron_sword", "golden_sword", "#minecraft:axes"],
             "conditions": [{"type": "dimension", "id": "minecraft:the_nether"}, {"type": "time", "period": "night"}]}
            """);
        assertEquals("item", s.registry());
        assertEquals("fundamentum:soul_fire_weapons", s.tag());
        assertEquals(Set.of("minecraft:iron_sword", "minecraft:golden_sword"), s.ids());
        assertEquals(Set.of("minecraft:axes"), s.tags());
        assertEquals(2, s.conditionList().size());
    }

    @Test
    void defaultsAndEntityTypes() {
        ConditionalTagSpec item = ConditionalTagSpec.parse("{\"tag\": \"mymod:hot\", \"values\": [\"minecraft:stick\"]}");
        assertEquals(ConditionalTagSpec.ITEM, item.registry());
        assertTrue(item.conditionList().isEmpty());
        ConditionalTagSpec entity = ConditionalTagSpec.parse("""
            {"registry": "minecraft:entity_type", "tag": "fundamentum:soul_fire_projectiles", "values": ["minecraft:arrow"],
             "conditions": {"type": "time", "min": 13000, "max": 23000}}
            """);
        assertEquals(ConditionalTagSpec.ENTITY_TYPE, entity.registry());
        assertEquals(1, entity.conditionList().size());
    }

    @Test
    void refusesBadFiles() {
        assertThrows(IllegalArgumentException.class, () -> ConditionalTagSpec.parse("{\"values\": [\"minecraft:stick\"]}"));
        assertThrows(IllegalArgumentException.class, () -> ConditionalTagSpec.parse("{\"tag\": \"a:b\", \"values\": []}"));
        assertThrows(IllegalArgumentException.class, () -> ConditionalTagSpec.parse("{\"tag\": \"a:b\"}"));
        assertThrows(IllegalArgumentException.class,
            () -> ConditionalTagSpec.parse("{\"registry\": \"block\", \"tag\": \"a:b\", \"values\": [\"minecraft:stone\"]}"));
        assertThrows(IllegalArgumentException.class, () -> ConditionalTagSpec.parse("{\"tag\": \"a:b\", \"values\": [\"Bad Id\"]}"));
        assertThrows(IllegalArgumentException.class,
            () -> ConditionalTagSpec.parse("{\"tag\": \"a:b\", \"values\": [\"minecraft:stick\"], \"conditions\": 3}"));
    }

    @Test
    void timeWindows() {
        assertTrue(ConditionalTagSpec.inWindow(18000, 13000, 23000));
        assertFalse(ConditionalTagSpec.inWindow(6000, 13000, 23000));
        // whole days are ignored: day 3 at 18000 is still night
        assertTrue(ConditionalTagSpec.inWindow(3 * 24000L + 18000, 13000, 23000));
        // a window past midnight wraps
        assertTrue(ConditionalTagSpec.inWindow(23500, 23000, 1000));
        assertTrue(ConditionalTagSpec.inWindow(500, 23000, 1000));
        assertFalse(ConditionalTagSpec.inWindow(12000, 23000, 1000));
    }
}
