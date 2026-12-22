package com.fundamentum.attribute;

import java.util.function.DoubleSupplier;

/** Chance rolls made once for each point of something. Plain Java, the same file on every version. */
public final class Rolls {
    private Rolls() { }

    /** Up to this many points are rolled one by one. */
    static final int ONE_BY_ONE = 1000;

    /**
     * How many of {@code amount} points are left when each is skipped with chance {@code skip}. Above
     * {@value #ONE_BY_ONE} points the average is used instead: a hit can be billions of points, and by then the two
     * hardly differ.
     */
    public static int left(int amount, double skip, DoubleSupplier random) {
        if (amount <= 0 || skip <= 0) return amount;
        if (skip >= 1) return 0;
        if (amount > ONE_BY_ONE) return (int) Math.round(amount * (1 - skip));
        int left = 0;
        for (int i = 0; i < amount; i++) {
            if (random.getAsDouble() >= skip) left++;
        }
        return left;
    }
}
