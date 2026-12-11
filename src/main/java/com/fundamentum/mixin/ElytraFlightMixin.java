package com.fundamentum.mixin;

import com.fundamentum.attribute.ExtraStats;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Keeps a creature gliding without wings while its elytra_flight stat is on (see ExtraStats). */
@Mixin(LivingEntity.class)
public abstract class ElytraFlightMixin {
    @Redirect(method = "updateFallFlying", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;canElytraFly(Lnet/minecraft/world/entity/LivingEntity;)Z"))
    private boolean fundamentum$canFly(ItemStack stack, LivingEntity entity) {
        return stack.canElytraFly(entity) || ExtraStats.glides(entity);
    }

    @Redirect(method = "updateFallFlying", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;elytraFlightTick(Lnet/minecraft/world/entity/LivingEntity;I)Z"))
    private boolean fundamentum$flightTick(ItemStack stack, LivingEntity entity, int ticks) {
        return stack.canElytraFly(entity) ? stack.elytraFlightTick(entity, ticks) : ExtraStats.glides(entity);
    }
}
