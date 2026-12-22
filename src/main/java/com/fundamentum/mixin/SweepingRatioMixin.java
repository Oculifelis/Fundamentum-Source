package com.fundamentum.mixin;

import com.fundamentum.trait.Traits;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Adds the held item's trait sweep ratio to Sweeping Edge's (1.20.1 has no attribute for it). */
@Mixin(EnchantmentHelper.class)
public abstract class SweepingRatioMixin {
    @Inject(method = "getSweepingDamageRatio", at = @At("RETURN"), cancellable = true)
    private static void fundamentum$traitSweepRatio(LivingEntity entity, CallbackInfoReturnable<Float> cir) {
        float extra = Traits.sweepRatio(entity.getMainHandItem());
        if (extra != 0) cir.setReturnValue(cir.getReturnValueF() + extra);
    }
}
