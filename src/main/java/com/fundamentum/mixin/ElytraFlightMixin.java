package com.fundamentum.mixin;

import com.fundamentum.attribute.ExtraStats;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Keeps a creature gliding without wings while its elytra_flight stat is on (see ExtraStats). */
@Mixin(LivingEntity.class)
public abstract class ElytraFlightMixin {
    // Other mods hook the chest item calls here (wings in other slots), so leave those calls alone and only keep a
    // glide going that the item checks would end.
    @ModifyArg(method = "updateFallFlying", index = 1, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/LivingEntity;setSharedFlag(IZ)V"))
    private boolean fundamentum$keepGliding(boolean flying) {
        if (flying) return true;
        LivingEntity self = (LivingEntity) (Object) this;
        return self.isFallFlying() && !self.onGround() && !self.isPassenger()
            && !self.hasEffect(MobEffects.LEVITATION) && ExtraStats.glides(self);
    }
}
