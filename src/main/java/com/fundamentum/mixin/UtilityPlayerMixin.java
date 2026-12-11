package com.fundamentum.mixin;

import com.fundamentum.attribute.UtilityStats;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Adds luck_loot to a player's luck and takes xp_cost_reduction off enchanting table costs (see UtilityStats). */
@Mixin(Player.class)
public abstract class UtilityPlayerMixin {
    @Inject(method = "getLuck", at = @At("RETURN"), cancellable = true)
    private void fundamentum$luck(CallbackInfoReturnable<Float> cir) {
        float extra = UtilityStats.luck((Player) (Object) this);
        if (extra != 0) cir.setReturnValue(cir.getReturnValueF() + extra);
    }

    @ModifyVariable(method = "onEnchantmentPerformed", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private int fundamentum$enchantCost(int levels) {
        return (int) UtilityStats.cost((Player) (Object) this, levels);
    }
}
