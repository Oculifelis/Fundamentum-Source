package com.fundamentum.mixin;

import com.fundamentum.attribute.MovementStats;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Applies climb_speed to climbing up and sprint_speed to sprinting (see MovementStats). */
@Mixin(LivingEntity.class)
public abstract class MovementStatsMixin {
    // Scale the final vertical speed, including changes made by other mods to the base constant.
    @ModifyArg(method = "handleRelativeFrictionAndCalculateMovement", index = 1,
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/phys/Vec3;<init>(DDD)V"))
    private double fundamentum$climb(double up) {
        return MovementStats.climb((LivingEntity) (Object) this, up);
    }

    @Inject(method = "setSprinting", at = @At("TAIL"))
    private void fundamentum$sprint(boolean sprinting, CallbackInfo ci) {
        MovementStats.sprint((LivingEntity) (Object) this, sprinting);
    }
}
