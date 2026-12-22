package com.fundamentum.mixin;

import com.fundamentum.attribute.ExtraStats;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.List;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Lets a creature glide without wings while its elytra_flight stat is on (see ExtraStats), and keeps wingless gliding
 * from wearing out an item that is no glider.
 */
@Mixin(LivingEntity.class)
public abstract class ElytraFlightMixin {
    @Inject(method = "canGlide", at = @At("RETURN"), cancellable = true)
    private void fundamentum$canGlide(CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) return;
        LivingEntity self = (LivingEntity) (Object) this;
        if (!self.onGround() && !self.isPassenger() && !self.hasEffect(MobEffects.LEVITATION) && ExtraStats.glides(self)) cir.setReturnValue(true);
    }

    // Wrapped rather than redirected so other mods can hook the same glider calls.
    @WrapOperation(method = "updateFallFlying", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Util;getRandom(Ljava/util/List;Lnet/minecraft/util/RandomSource;)Ljava/lang/Object;"))
    private Object fundamentum$gliderSlot(List<?> slots, RandomSource random, Operation<Object> original) {
        return slots.isEmpty() ? null : original.call(slots, random);
    }

    @WrapOperation(method = "updateFallFlying", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getItemBySlot(Lnet/minecraft/world/entity/EquipmentSlot;)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack fundamentum$gliderItem(LivingEntity self, EquipmentSlot slot, Operation<ItemStack> original) {
        return slot == null ? ItemStack.EMPTY : original.call(self, slot);
    }
}
