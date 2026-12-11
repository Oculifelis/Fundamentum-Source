package com.fundamentum.spear;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** A cancelled on_spear_hit spares that creature for the rest of the flight; any other hit lands. */
class SparedTargetsTest {
    @Test
    void aHitThatIsNotCancelledLands() {
        SparedTargets s = new SparedTargets();
        assertTrue(s.settle(7, false));
        assertFalse(s.spared(7));
        assertEquals(0, s.size());
    }

    @Test
    void aCancelledHitSparesTheCreature() {
        SparedTargets s = new SparedTargets();
        assertFalse(s.settle(7, true));
        assertTrue(s.spared(7));
        assertFalse(s.spared(8));
        assertTrue(s.settle(8, false));
        assertFalse(s.settle(7, true));
        assertEquals(1, s.size());
    }
}
