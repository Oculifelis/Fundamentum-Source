package com.fundamentum.mixin;

import com.fundamentum.attribute.SurvivalStats;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Divides the food exhaustion a player gets by their hunger_efficiency stat (see SurvivalStats). */
@Mixin(Player.class)
public abstract class HungerEfficiencyMixin {
    @ModifyVariable(method = "causeFoodExhaustion", at = @At("HEAD"), argsOnly = true)
    private float fundamentum$exhaustion(float amount) {
        return SurvivalStats.exhaustion((Player) (Object) this, amount);
    }
}
