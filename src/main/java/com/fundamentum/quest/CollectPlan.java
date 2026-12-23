package com.fundamentum.quest;

/**
 * Shares the items a player carries between collect objectives, so no item counts for two of them. An objective that
 * accepts several items gives way to one that accepts fewer.
 */
final class CollectPlan {
    private CollectPlan() { }

    /**
     * Splits {@code have} (a count per slot) between objectives that need {@code need} items each and take from the slots
     * {@code fits} marks. Returns how many each objective gets from each slot, as many in total as possible.
     */
    static int[][] share(int[] have, int[] need, boolean[][] fits) {
        int[] free = have.clone();
        int[][] got = new int[need.length][have.length];
        for (int o = 0; o < need.length; o++) {
            int left = need[o];
            while (left > 0) {
                int n = give(o, left, free, got, fits, new boolean[need.length]);
                if (n == 0) break;
                left -= n;
            }
        }
        return got;
    }

    static int total(int[] got) {
        int n = 0;
        for (int g : got) n += g;
        return n;
    }

    /** Gives objective {@code o} up to {@code want} more items from one slot; returns how many. */
    private static int give(int o, int want, int[] free, int[][] got, boolean[][] fits, boolean[] asked) {
        asked[o] = true;
        for (int s = 0; s < free.length; s++) {
            if (!fits[o][s] || free[s] <= 0) continue;
            int n = Math.min(want, free[s]);
            free[s] -= n;
            got[o][s] += n;
            return n;
        }
        // nothing free that fits: another objective may be able to use something else instead
        for (int s = 0; s < free.length; s++) {
            if (!fits[o][s]) continue;
            for (int other = 0; other < got.length; other++) {
                if (asked[other] || got[other][s] <= 0) continue;
                int n = give(other, Math.min(want, got[other][s]), free, got, fits, asked);
                if (n == 0) continue;
                got[other][s] -= n;
                got[o][s] += n;
                return n;
            }
        }
        return 0;
    }
}
