package com.fundamentum.thrown;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** #fundamentum:thrown_enchantable: Mending, Unbreaking and Infinity, only on tagged throws; Infinity keeps the stack. */
class ThrownEnchantingTest {
    @Test
    void theTagAddsTheThreeEnchantments() {
        assertTrue(ThrownEnchanting.allows("minecraft:mending", true));
        assertTrue(ThrownEnchanting.allows("minecraft:unbreaking", true));
        assertTrue(ThrownEnchanting.allows("minecraft:infinity", true));
        assertFalse(ThrownEnchanting.allows("minecraft:power", true));
        assertFalse(ThrownEnchanting.allows("minecraft:sharpness", true));
    }

    @Test
    void untaggedThrowsGetNothing() {
        for (String id : ThrownEnchanting.EXTRA) {
            assertFalse(ThrownEnchanting.allows(id, false));
        }
    }

    @Test
    void infinityKeepsOnlyATaggedConsumableStack() {
        assertTrue(ThrownEnchanting.keepsStack(true, true, 1));
        assertFalse(ThrownEnchanting.keepsStack(true, true, 0));
        assertFalse(ThrownEnchanting.keepsStack(true, false, 1));
        assertFalse(ThrownEnchanting.keepsStack(false, true, 1));
    }
}
