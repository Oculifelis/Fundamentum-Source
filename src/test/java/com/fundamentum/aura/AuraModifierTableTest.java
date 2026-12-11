package com.fundamentum.aura;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class AuraModifierTableTest {
    private static final String OVERWORLD = "overworld";
    private static final String NETHER = "the_nether";

    @Test
    void sourcesAddUp() {
        AuraModifierTable<String, String> table = new AuraModifierTable<>();
        table.setBase(OVERWORLD, 3, -7, "a:frame", 40);
        table.setBase(OVERWORLD, 3, -7, "b:pylon", 25);
        assertEquals(65, table.base(OVERWORLD, 3, -7));
        table.setBase(OVERWORLD, 3, -7, "a:frame", 10);
        assertEquals(35, table.base(OVERWORLD, 3, -7), "registering again replaces that source's value");
        table.setBase(OVERWORLD, 3, -7, "c:drain", -50);
        assertEquals(-15, table.base(OVERWORLD, 3, -7), "negative bonuses add up too");
    }

    @Test
    void removeDropsOnlyThatSource() {
        AuraModifierTable<String, String> table = new AuraModifierTable<>();
        table.setBase(OVERWORLD, 0, 0, "a:frame", 40);
        table.setRegrowth(OVERWORLD, 0, 0, "a:frame", 2F);
        table.setBase(OVERWORLD, 0, 0, "b:pylon", 25);
        table.setRegrowth(OVERWORLD, 0, 0, "b:pylon", 0.5F);
        assertTrue(table.remove(OVERWORLD, 0, 0, "a:frame"));
        assertEquals(25, table.base(OVERWORLD, 0, 0));
        assertEquals(0.5F, table.regrowth(OVERWORLD, 0, 0), 1e-6);
        assertFalse(table.remove(OVERWORLD, 0, 0, "a:frame"), "already gone");
        assertTrue(table.remove(OVERWORLD, 0, 0, "b:pylon"));
        assertEquals(0, table.base(OVERWORLD, 0, 0));
        assertEquals(0, table.chunkCount(OVERWORLD), "empty chunks are pruned");
        assertFalse(table.remove(NETHER, 0, 0, "b:pylon"));
    }

    @Test
    void baseAndRegrowthAreKeptApart() {
        AuraModifierTable<String, String> table = new AuraModifierTable<>();
        table.setRegrowth(OVERWORLD, 1, 1, "a:frame", 3F);
        assertEquals(0, table.base(OVERWORLD, 1, 1));
        table.setBase(OVERWORLD, 1, 1, "a:frame", 20);
        assertEquals(3F, table.regrowth(OVERWORLD, 1, 1), 1e-6, "setting the base keeps the regrowth");
        table.setRegrowth(OVERWORLD, 1, 1, "a:frame", 0F);
        assertEquals(20, table.base(OVERWORLD, 1, 1), "setting the regrowth keeps the base");
        table.setBase(OVERWORLD, 1, 1, "a:frame", 0);
        assertEquals(0, table.chunkCount(OVERWORLD), "a source with nothing left is dropped");
    }

    @Test
    void levelsAndChunksAreSeparate() {
        AuraModifierTable<String, String> table = new AuraModifierTable<>();
        table.setBase(OVERWORLD, 5, 5, "a:frame", 40);
        table.setBase(NETHER, 5, 5, "a:frame", 7);
        table.setBase(OVERWORLD, 5, 6, "a:frame", 1);
        table.setBase(OVERWORLD, -1, -1, "a:frame", 2);
        assertEquals(40, table.base(OVERWORLD, 5, 5));
        assertEquals(7, table.base(NETHER, 5, 5));
        assertEquals(1, table.base(OVERWORLD, 5, 6));
        assertEquals(2, table.base(OVERWORLD, -1, -1));
        assertEquals(0, table.base(OVERWORLD, 6, 5));
        table.clear(OVERWORLD);
        assertEquals(0, table.base(OVERWORLD, 5, 5));
        assertEquals(7, table.base(NETHER, 5, 5), "clearing one level leaves the others");
        table.clearAll();
        assertEquals(0, table.base(NETHER, 5, 5));
    }

    @Test
    void chunkKeysDoNotCollide() {
        assertTrue(AuraModifierTable.key(1, 0) != AuraModifierTable.key(0, 1));
        assertTrue(AuraModifierTable.key(-1, 0) != AuraModifierTable.key(0, -1));
        assertTrue(AuraModifierTable.key(-1, -1) != AuraModifierTable.key(Integer.MAX_VALUE, -1));
    }

    @Test
    void hugeSumsClamp() {
        AuraModifierTable<String, String> table = new AuraModifierTable<>();
        table.setBase(OVERWORLD, 0, 0, "a", Integer.MAX_VALUE);
        table.setBase(OVERWORLD, 0, 0, "b", Integer.MAX_VALUE);
        assertEquals(Integer.MAX_VALUE, table.base(OVERWORLD, 0, 0));
    }
}
