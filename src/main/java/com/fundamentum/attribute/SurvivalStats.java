package com.fundamentum.attribute;

import com.fundamentum.port.FId;
import com.fundamentum.port.FVanilla;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.player.Player;

/**
 * The survival stats at work. hunger_efficiency divides the hunger a player uses (applied as food exhaustion is added).
 * thirst_efficiency and temperature_resistance work through survival meters: a meter rule with a {@code "stat"} field
 * names the stat that changes it (see com.fundamentum.survival.Meter), so packs decide which meter each stat affects.
 * A stat at its base value changes nothing.
 */
public final class SurvivalStats {
    private SurvivalStats() {}

    /** The food exhaustion a player gets for {@code amount}: the amount over its hunger_efficiency. */
    public static float exhaustion(Player player, float amount) {
        if (amount <= 0) return amount;
        double efficiency = DefenceStats.value(player, StatAttributes.HUNGER_EFFICIENCY);
        return efficiency > 0 && efficiency != 1 ? (float) (amount / efficiency) : amount;
    }

    /** A meter amount rule's step for this creature: drains (below 0) are divided by the named stat; fills are kept. */
    public static double amount(LivingEntity entity, FId stat, double amount) {
        if (stat == null || amount >= 0) return amount;
        AttributeInstance a = FVanilla.attribute(entity, stat);
        double value = a == null ? 1 : a.getValue();
        return value > 0 ? amount / value : amount;
    }

    /** A meter climate rule's rate for this creature: the rate times (1 - the named stat), the stat held to 0 to 1. */
    public static double rate(LivingEntity entity, FId stat, double rate) {
        if (stat == null) return rate;
        AttributeInstance a = FVanilla.attribute(entity, stat);
        double value = a == null ? 0 : Math.max(0, Math.min(1, a.getValue()));
        return rate * (1 - value);
    }
}
