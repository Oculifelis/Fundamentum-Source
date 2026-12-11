package com.fundamentum.mixin;

import com.fundamentum.attribute.UtilityStats;
import net.minecraft.world.inventory.AnvilMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Slice;

/** Takes the player's xp_cost_reduction off the anvil's level cost, before the "Too Expensive" check (see UtilityStats). */
@Mixin(AnvilMenu.class)
public abstract class UtilityAnvilMixin {
    @ModifyArg(method = "createResult", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/inventory/DataSlot;set(I)V", ordinal = 0),
        slice = @Slice(from = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;isBookEnchantable(Lnet/minecraft/world/item/ItemStack;)Z")))
    private int fundamentum$anvilCost(int cost) {
        return (int) UtilityStats.cost(((ItemCombinerMenuAccessor) this).fundamentum$player(), cost);
    }
}
