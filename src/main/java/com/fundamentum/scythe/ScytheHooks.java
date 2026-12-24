package com.fundamentum.scythe;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Code a mod runs for its scythe. Register per item with {@link Scythes#hooks}. Every method runs on the server; all
 * are optional. Moves are named as in the data: {@code whirl}, {@code reap_pull}, {@code crescent_wave},
 * {@code backswing}, and {@code attack} for a plain left click (Better Combat's or vanilla's).
 */
public interface ScytheHooks {
    /** A hit with the scythe landed on {@code target} for {@code dealt} damage, after armour, from {@code move}. */
    default void landed(ServerPlayer player, ItemStack stack, ScytheSpec spec, LivingEntity target, String move, float dealt) {}

    /**
     * A hit with the scythe landed on {@code target} for {@code dealt} damage, after armour, from {@code move};
     * {@code beforeArmour} is the same hit as it reached the target, after its own changes (sweet spot, souls) and before
     * armour, protection and resistance. Fundamentum calls this one; by default it calls the six-argument
     * {@link #landed(ServerPlayer, ItemStack, ScytheSpec, LivingEntity, String, float)}, so override either.
     */
    default void landed(ServerPlayer player, ItemStack stack, ScytheSpec spec, LivingEntity target, String move, float dealt,
                        float beforeArmour) {
        landed(player, stack, spec, target, move, dealt);
    }

    /** {@code move} was just used (on use, sneak + use, or a backswing). */
    default void moveUsed(ServerPlayer player, ItemStack stack, ScytheSpec spec, String move) {}

    /**
     * A crescent wave is being sent from {@code start} along {@code dir}. Return true when the mod sends its own (its own
     * projectile or look): Fundamentum's wave is then left out. The cooldown, swing and sound happen either way.
     */
    default boolean crescentWave(ServerPlayer player, ItemStack stack, ScytheSpec spec, Vec3 start, Vec3 dir) {
        return false;
    }

    /** Fundamentum's crescent wave is at {@code at} on its {@code tick}th tick (for a mod's own trail or effects). */
    default void waveTick(ServerPlayer player, ItemStack stack, ScytheSpec spec, Vec3 at, int tick) {}
}
