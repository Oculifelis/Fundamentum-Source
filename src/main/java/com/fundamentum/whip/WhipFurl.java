package com.fundamentum.whip;

/**
 * Carries a drawn cord over from the shape it was last drawn in to the one that takes its place, so a coiled or hanging
 * whip runs out into its swing, and a swung one back into its coil, instead of changing in one frame. Drawing only: the
 * simulated cord (and so every hit) is not touched. Shapes are points from the handle end, handle first.
 */
final class WhipFurl {
    /** The longest a cord takes to run out into a swing, in ticks. */
    static final int MAX_TICKS = 4;
    /** Where a cord that was not drawn before runs out from: a short end under the handle. */
    static final WhipVec[] SHORT = {WhipVec.ZERO, new WhipVec(0, -0.3, 0)};

    /** The ticks a swing's cord takes to run out: its windup, so the shape is the swing's own by the stroke. */
    static int ticks(WhipTuning tuning) {
        return Math.max(1, Math.min(MAX_TICKS, tuning.windupTicks()));
    }

    /**
     * How far out the cord is, 0 to 1, eased.
     *
     * @param age the swing's ticks done (a frame draws between the tick before and this one)
     */
    static double out(int age, float partialTick, int ticks) {
        double t = Math.max(0.0, Math.min(1.0, (age - 1 + partialTick) / ticks));
        return age <= 0 ? 0.0 : t * t * (3.0 - 2.0 * t);
    }

    /** The point {@code f} (0 to 1) along a shape. */
    static WhipVec sample(WhipVec[] shape, double f) {
        double at = Math.max(0.0, Math.min(1.0, f)) * (shape.length - 1);
        int i = Math.min(shape.length - 2, (int) at);
        return shape[i].lerp(shape[i + 1], at - i);
    }

    private WhipFurl() {}
}
