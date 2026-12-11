package com.fundamentum.mixin;

import com.fundamentum.attribute.MovementStats;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Applies climb_speed to climbing up and sprint_speed to sprinting (see MovementStats). */
@Mixin(LivingEntity.class)
public abstract class MovementStatsMixin {
    @ModifyConstant(method = "handleRelativeFrictionAndCalculateMovement", constant = @Constant(doubleValue = 0.2))
    private double fundamentum$climb(double up) {
        return MovementStats.climb((LivingEntity) (Object) this, up);
    }

    @Inject(method = "setSprinting", at = @At("TAIL"))
    private void fundamentum$sprint(boolean sprinting, CallbackInfo ci) {
        MovementStats.sprint((LivingEntity) (Object) this, sprinting);
    }
}
