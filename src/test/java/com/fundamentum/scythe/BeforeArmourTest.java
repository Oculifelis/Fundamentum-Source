package com.fundamentum.scythe;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** The damage before armour that ScytheHooks.landed gets beside the damage dealt. */
class BeforeArmourTest {
    @Test
    void theCapturedHitIsTakenOnce() {
        BeforeArmour b = new BeforeArmour();
        Object zombie = new Object();
        b.capture(zombie, 12);
        assertEquals(1, b.size());
        assertEquals(12, b.take(zombie, 7));
        assertEquals(0, b.size());
        // nothing captured: the dealt damage stands in
        assertEquals(7, b.take(zombie, 7));
    }

    @Test
    void eachTargetKeepsItsOwnHit() {
        BeforeArmour b = new BeforeArmour();
        Object a = new Object();
        Object c = new Object();
        b.capture(a, 10);
        b.capture(c, 4);
        b.capture(a, 11);
        assertEquals(4, b.take(c, 1));
        assertEquals(11, b.take(a, 1));
    }
}
