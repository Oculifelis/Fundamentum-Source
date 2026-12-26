package com.fundamentum.weapon;

import com.fundamentum.whip.WhipTargets;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.BlockAttachedEntity;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import org.jetbrains.annotations.Nullable;

/**
 * May a weapon's own hit (a cord, a throw, a sweep) touch this entity? A left click asks land claims through
 * {@link AttackEntityEvent}; these hits never go through a left click, so they ask the same question here. Only for what
 * the living damage events do not cover: armor stands, boats, minecarts, paintings, item frames and the like. Creatures
 * and players are left to those events, so a sweep through a crowd does not count as a left click on each of them.
 */
public final class ClaimCheck {
    private static final ThreadLocal<Boolean> ASKING = ThreadLocal.withInitial(() -> false);

    private ClaimCheck() { }

    /** True while the attack event on the bus is only this question, so weapons that act on a left click must ignore it. */
    public static boolean asking() {
        return ASKING.get();
    }

    /**
     * False when a claim, spawn protection or the world border keeps {@code attacker} off {@code target}. The rules are the
     * left click's: spawn protection covers only what hangs on a block. Always true for anyone but a player.
     */
    public static boolean mayHit(@Nullable Entity attacker, Entity target) {
        if (!(attacker instanceof ServerPlayer player)) {
            return true;
        }
        Entity whole = WhipTargets.whole(target);
        if (whole instanceof LivingEntity && !(whole instanceof ArmorStand)) {
            return true;
        }
        if (!target.level().getWorldBorder().isWithinBounds(target.blockPosition())
            || target instanceof BlockAttachedEntity hanging && !target.level().mayInteract(player, hanging.getPos())) {
            return false;
        }
        boolean before = ASKING.get();
        ASKING.set(true);
        try {
            return !NeoForge.EVENT_BUS.post(new AttackEntityEvent(player, target)).isCanceled();
        } finally {
            ASKING.set(before);
        }
    }
}
