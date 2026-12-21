package com.fundamentum.mixin;

import com.fundamentum.attribute.ExtraStats;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Keeps a creature gliding without wings while its elytra_flight stat is on (see ExtraStats). */
@Mixin(LivingEntity.class)
public abstract class ElytraFlightMixin {
    @WrapOperation(method = "updateFallFlying", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/item/ItemStack;canElytraFly(Lnet/minecraft/world/entity/LivingEntity;)Z"))
    private boolean fundamentum$canFly(ItemStack stack, LivingEntity entity, Operation<Boolean> original,
                                       @Share("wingless") LocalBooleanRef wingless) {
        // Another mod can provide wings outside the chest slot. Trust its result for this tick.
        if (original.call(stack, entity)) return true;
        wingless.set(ExtraStats.glides(entity));
        return wingless.get();
    }

    @WrapOperation(method = "updateFallFlying", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/item/ItemStack;elytraFlightTick(Lnet/minecraft/world/entity/LivingEntity;I)Z"))
    private boolean fundamentum$flightTick(ItemStack stack, LivingEntity entity, int ticks, Operation<Boolean> original,
                                          @Share("wingless") LocalBooleanRef wingless) {
        // Only bypass the item tick when our attribute alone enabled this glide.
        return wingless.get() || original.call(stack, entity, ticks);
    }
}
