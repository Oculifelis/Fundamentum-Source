package com.fundamentum.attribute;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.util.RandomSource;
import net.minecraftforge.registries.RegistryObject;
import org.jetbrains.annotations.Nullable;

/**
 * Applies the utility stats. luck_loot adds to a player's luck, which loot tables read. fishing_luck adds luck to
 * fishing only. fortune_bonus adds Fortune levels to the tool when blocks drop more with Fortune. xp_cost_reduction takes
 * a share off anvil and enchanting table level costs. durability_saving is the chance each point of wear on an item is
 * skipped. The hooks are mixins on Player, FishingHook, ApplyBonusCount, AnvilMenu and ItemStack.
 */
public final class UtilityStats {
    private UtilityStats() { }

    private static double value(@Nullable Entity entity, RegistryObject<Attribute> stat) {
        return entity instanceof LivingEntity living ? DefenceStats.value(living, stat) : 0;
    }

    /** The luck_loot a player's luck goes up by. */
    public static float luck(@Nullable Entity player) {
        return (float) value(player, StatAttributes.LUCK_LOOT);
    }

    /** The extra fishing luck of the player who reels in. */
    public static float fishingLuck(@Nullable Entity player) {
        return (float) value(player, StatAttributes.FISHING_LUCK);
    }

    /** The Fortune level {@code level} plus the breaker's fortune_bonus. */
    public static int fortune(@Nullable Entity breaker, int level) {
        return level + (int) Math.floor(value(breaker, StatAttributes.FORTUNE_BONUS));
    }

    /** A level cost after the player's xp_cost_reduction; a positive cost never drops below 1. */
    public static long cost(@Nullable Entity player, long cost) {
        double share = value(player, StatAttributes.XP_COST_REDUCTION);
        if (cost <= 0 || share <= 0) return cost;
        return Math.max(1, cost - (long) Math.floor(cost * Math.min(1, share)));
    }

    /** The wear {@code amount} left after the holder's durability_saving skips each point by chance. */
    public static int wear(@Nullable Entity holder, int amount, RandomSource random) {
        double chance = value(holder, StatAttributes.DURABILITY_SAVING);
        if (amount <= 0 || chance <= 0) return amount;
        if (chance >= 1) return 0;
        int left = 0;
        for (int i = 0; i < amount; i++) {
            if (random.nextDouble() >= chance) left++;
        }
        return left;
    }
}
