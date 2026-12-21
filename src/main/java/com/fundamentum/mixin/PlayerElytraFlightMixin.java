package com.fundamentum.mixin;

import com.fundamentum.attribute.ExtraStats;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Lets a player start gliding without wings while their elytra_flight stat is on (see ExtraStats). */
@Mixin(Player.class)
public abstract class PlayerElytraFlightMixin {
    @WrapOperation(method = "tryToStartFallFlying", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/item/ItemStack;canElytraFly(Lnet/minecraft/world/entity/LivingEntity;)Z"))
    private boolean fundamentum$canStart(ItemStack stack, LivingEntity entity, Operation<Boolean> original) {
        return original.call(stack, entity) || ExtraStats.glides(entity);
    }
}
