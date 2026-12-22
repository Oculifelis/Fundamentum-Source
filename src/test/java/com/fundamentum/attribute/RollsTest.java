package com.fundamentum.attribute;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** Points skipped by chance: durability_saving and ammo conservation. */
class RollsTest {
    @Test
    void smallHitsRollEachPoint() {
        for (int amount = 1; amount <= Rolls.ONE_BY_ONE; amount += 37) {
            Random old = new Random(amount);
            int expected = 0;
            for (int i = 0; i < amount; i++) if (old.nextDouble() >= 0.3) expected++;
            assertEquals(expected, Rolls.left(amount, 0.3, new Random(amount)::nextDouble));
        }
    }

    @Test
    void theLargestHitIsQuick() {
        assertTimeoutPreemptively(Duration.ofSeconds(1), () -> {
            assertEquals(1_073_741_824, Rolls.left(Integer.MAX_VALUE, 0.5, () -> {
                throw new AssertionError("rolled");
            }));
            assertEquals(Integer.MAX_VALUE, Rolls.left(Integer.MAX_VALUE, 0, () -> 0));
            assertEquals(0, Rolls.left(Integer.MAX_VALUE, 1, () -> 0));
        });
    }

    @Test
    void nothingToRoll() {
        assertEquals(0, Rolls.left(0, 0.5, () -> 0));
        assertEquals(-3, Rolls.left(-3, 0.5, () -> 0));
        assertEquals(7, Rolls.left(7, -1, () -> 0));
    }
}
