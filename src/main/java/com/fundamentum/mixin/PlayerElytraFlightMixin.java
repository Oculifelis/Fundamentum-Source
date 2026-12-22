package com.fundamentum.mixin;

import com.fundamentum.attribute.ExtraStats;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Lets a player start gliding without wings while their elytra_flight stat is on (see ExtraStats). */
@Mixin(Player.class)
public abstract class PlayerElytraFlightMixin {
    // Runs after the vanilla check and any other mod's wing check, so it only starts a glide nothing else allowed.
    @Inject(method = "tryToStartFallFlying", at = @At("RETURN"), cancellable = true)
    private void fundamentum$startWingless(CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) return;
        Player self = (Player) (Object) this;
        if (!self.onGround() && !self.isFallFlying() && !self.isInWater()
            && !self.hasEffect(MobEffects.LEVITATION) && ExtraStats.glides(self)) {
            self.startFallFlying();
            cir.setReturnValue(true);
        }
    }
}
