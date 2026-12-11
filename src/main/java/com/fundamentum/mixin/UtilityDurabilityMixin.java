package com.fundamentum.mixin;

import com.fundamentum.attribute.UtilityStats;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Lets the holder's durability_saving skip points of wear on an item (see UtilityStats). */
@Mixin(ItemStack.class)
public abstract class UtilityDurabilityMixin {
    @ModifyVariable(method = "hurtAndBreak(ILnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;Ljava/util/function/Consumer;)V",
        at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private int fundamentum$wear(int amount, int same, ServerLevel level, LivingEntity holder, Consumer<?> broken) {
        return UtilityStats.wear(holder, amount, level.getRandom());
    }
}
