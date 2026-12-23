package com.fundamentum.quest;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Sharing carried items between collect objectives. */
class CollectPlanTest {
    private static int[] totals(int[] have, int[] need, boolean[][] fits) {
        int[][] got = CollectPlan.share(have, need, fits);
        int[] out = new int[need.length];
        for (int s = 0; s < have.length; s++) {
            int used = 0;
            for (int o = 0; o < need.length; o++) {
                used += got[o][s];
                if (got[o][s] > 0) assertEquals(true, fits[o][s], "an objective only takes what fits it");
            }
            assertEquals(true, used <= have[s], "no item counts twice");
        }
        for (int o = 0; o < need.length; o++) out[o] = CollectPlan.total(got[o]);
        return out;
    }

    private static void check(int[] want, int[] got) {
        org.junit.jupiter.api.Assertions.assertArrayEquals(want, got);
    }

    @Test
    void oneObjectiveTakesFromSeveralSlots() {
        check(new int[] {10}, totals(new int[] {4, 3, 64}, new int[] {10}, new boolean[][] {{true, true, true}}));
        check(new int[] {7}, totals(new int[] {4, 3, 64}, new int[] {10}, new boolean[][] {{true, true, false}}));
    }

    @Test
    void theSameItemsDoNotCountTwice() {
        check(new int[] {10, 0}, totals(new int[] {10}, new int[] {10, 10}, new boolean[][] {{true}, {true}}));
        check(new int[] {10, 10}, totals(new int[] {20}, new int[] {10, 10}, new boolean[][] {{true}, {true}}));
    }

    @Test
    void anObjectiveThatTakesAnythingGivesWay() {
        // "any log" comes first and would take the oak that "oak log" needs
        check(new int[] {10, 10}, totals(new int[] {10, 10}, new int[] {10, 10}, new boolean[][] {{true, true}, {true, false}}));
        // through a third objective
        check(new int[] {5, 5, 5}, totals(new int[] {5, 5, 5}, new int[] {5, 5, 5},
            new boolean[][] {{true, true, false}, {false, true, true}, {true, false, false}}));
    }

    @Test
    void nothingCarriedGivesNothing() {
        check(new int[] {0}, totals(new int[0], new int[] {3}, new boolean[][] {{}}));
        check(new int[0], totals(new int[] {3}, new int[0], new boolean[0][]));
    }
}
