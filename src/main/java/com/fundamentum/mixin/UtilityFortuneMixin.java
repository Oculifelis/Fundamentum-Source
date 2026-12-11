package com.fundamentum.mixin;

import com.fundamentum.attribute.UtilityStats;
import net.minecraft.core.Holder;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.functions.ApplyBonusCount;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Adds the breaker's fortune_bonus to the Fortune level loot tables count drops with (see UtilityStats). */
@Mixin(ApplyBonusCount.class)
public abstract class UtilityFortuneMixin {
    @Shadow @Final private Holder<Enchantment> enchantment;

    @ModifyVariable(method = "run", at = @At(value = "STORE", ordinal = 1), ordinal = 0)
    private int fundamentum$fortune(int level, ItemStack stack, LootContext context) {
        if (!enchantment.is(Enchantments.FORTUNE)) return level;
        return UtilityStats.fortune(context.getOptionalParameter(LootContextParams.THIS_ENTITY), level);
    }
}
