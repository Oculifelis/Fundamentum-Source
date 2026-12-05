package com.fundamentum.mixin;

import com.fundamentum.mount.Mounts;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.world.level.material.FluidState;

/**
 * A mount Fundamentum steers moves by {@link Mounts#steerTravel} instead of its own ridden travel. Summoned mounts with
 * "walk_on" stand on that fluid and ones with "climbs" climb walls. Methods are named twice (dev name and SRG name, unremapped) so Fundamentum needs no refmap.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {
    @Inject(method = {"travelRidden", "m_274466_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void fundamentum$steeredTravel(Player controller, Vec3 selfInput, CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (Mounts.steers(self)) {
            Mounts.steerTravel(self, controller);
            ci.cancel();
        }
    }

    @Inject(method = {"canStandOnFluid", "m_203441_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void fundamentum$walkOnFluid(FluidState fluid, CallbackInfoReturnable<Boolean> cir) {
        if (Mounts.walksOn((LivingEntity) (Object) this, fluid)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = {"onClimbable", "m_6147_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void fundamentum$climbs(CallbackInfoReturnable<Boolean> cir) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (self.horizontalCollision && Mounts.climbs(self)) {
            cir.setReturnValue(true);
        }
    }
}
