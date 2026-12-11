package com.fundamentum.mixin;

import com.fundamentum.attribute.ExtraStats;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Lets the jump key start gliding without wings while the elytra_flight stat is on (see ExtraStats). */
@Mixin(LocalPlayer.class)
public abstract class LocalPlayerElytraFlightMixin {
    @Redirect(method = "aiStep", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;canElytraFly(Lnet/minecraft/world/entity/LivingEntity;)Z"))
    private boolean fundamentum$canStart(ItemStack stack, LivingEntity entity) {
        return stack.canElytraFly(entity) || ExtraStats.glides(entity);
    }
}
