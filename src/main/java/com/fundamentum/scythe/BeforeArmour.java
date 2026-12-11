package com.fundamentum.scythe;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * The damage of each hit as it reached its target, before armour, protection and resistance took their share. The
 * damage event fills it in last of all the hit's own changes (sweet spot, souls, other mods) and the landed event
 * takes it back out for {@link ScytheHooks#landed(net.minecraft.server.level.ServerPlayer, net.minecraft.world.item.ItemStack,
 * ScytheSpec, net.minecraft.world.entity.LivingEntity, String, float, float)}. Keyed weakly by the target, no game
 * types (unit tested); server thread only.
 */
public final class BeforeArmour {
    private final Map<Object, Float> amounts = new WeakHashMap<>();

    /** The hit on {@code target} reached it for {@code amount}, before armour. */
    public void capture(Object target, float amount) {
        amounts.put(target, amount);
    }

    /** The hit on {@code target} before armour, taken out; {@code dealt} when none was seen. */
    public float take(Object target, float dealt) {
        Float before = amounts.remove(target);
        return before == null ? dealt : before;
    }

    /** How many hits wait to be taken. */
    public int size() {
        return amounts.size();
    }
}
