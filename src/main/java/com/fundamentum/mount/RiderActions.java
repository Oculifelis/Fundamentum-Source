package com.fundamentum.mount;

import net.minecraft.world.entity.player.Player;

/**
 * For a mount entity that does something when its rider presses a key (2.1.0). While a player rides an entity that
 * implements this, their attack key calls {@link #riderAttack} instead of swinging, and letting go of the mount ability
 * key (default G) calls {@link #riderAbility} with how long it was held. Both run on the server. The key is bound while
 * the mount slot is on, and within a second of the player first riding any entity that implements this.
 */
public interface RiderActions {
    /** The rider pressed the attack key. */
    default void riderAttack(Player rider) {
    }

    /** The rider let go of the mount ability key after holding it {@code heldTicks} ticks. */
    default void riderAbility(Player rider, int heldTicks) {
    }
}
