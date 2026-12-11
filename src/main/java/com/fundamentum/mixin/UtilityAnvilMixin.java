package com.fundamentum.mixin;

import com.fundamentum.attribute.UtilityStats;
import net.minecraft.world.inventory.AnvilMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Takes the player's xp_cost_reduction off the anvil's level cost, before the "Too Expensive" check (see UtilityStats). */
@Mixin(AnvilMenu.class)
public abstract class UtilityAnvilMixin {
    @ModifyArg(method = "createResultInternal", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;clamp(JJJ)J"), index = 0)
    private long fundamentum$anvilCost(long cost) {
        return UtilityStats.cost(((ItemCombinerMenuAccessor) this).fundamentum$player(), cost);
    }
}
