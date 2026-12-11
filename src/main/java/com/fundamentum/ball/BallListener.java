package com.fundamentum.ball;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Told what physics balls do, on the server. Add one with {@link PhysicsBalls#listen}; every method is optional. A mod
 * running a ball game listens for {@link #goal} and keeps its own score.
 */
public interface BallListener {
    /** {@code hitter} struck the ball (a swing, a mob's attack, a projectile's owner, or a call to {@link PhysicsBall#kick}). */
    default void hit(PhysicsBall ball, Entity hitter, Vec3 change) { }

    /** The ball bounced off a block ({@code body} null) or a creature or shield ({@code body} set). */
    default void bounce(PhysicsBall ball, Vec3 normal, double speed, @Nullable Entity body) { }

    /**
     * The ball passed through the goal {@code goalId}. {@code side} is +1 along the goal's facing and -1 against it.
     * {@code lastHitter} is whoever last struck or pushed the ball, or null when no one has (or they are gone).
     */
    default void goal(PhysicsBall ball, @Nullable Entity lastHitter, String goalId, int side) { }

    /** The ball fell out of the world or into lava; its definition's {@code lost} rule runs right after. */
    default void lost(PhysicsBall ball) { }
}
