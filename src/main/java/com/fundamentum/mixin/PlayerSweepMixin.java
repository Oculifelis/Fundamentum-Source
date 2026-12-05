package com.fundamentum.mixin;

import com.fundamentum.trait.Traits;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraftforge.common.ToolAction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Weapon trait sweeps on 1.20.1, which has no sweep event and no sweeping ratio attribute: a trait's sweep effect
 * makes a full-strength ground attack sweep, and its ratio adds to Sweeping Edge's.
 */
@Mixin(Player.class)
public abstract class PlayerSweepMixin {
    @Unique
    private Entity fundamentum$sweepTarget;

    @Inject(method = "attack", at = @At("HEAD"))
    private void fundamentum$attackTarget(Entity target, CallbackInfo ci) {
        this.fundamentum$sweepTarget = target;
    }

    @Redirect(method = "attack", at = @At(value = "INVOKE", remap = false,
        target = "Lnet/minecraft/world/item/ItemStack;canPerformAction(Lnet/minecraftforge/common/ToolAction;)Z"))
    private boolean fundamentum$traitSweep(ItemStack stack, ToolAction action) {
        return Traits.sweeps((Player) (Object) this, this.fundamentum$sweepTarget, stack, stack.canPerformAction(action));
    }

    @Redirect(method = "attack", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/item/enchantment/EnchantmentHelper;getSweepingDamageRatio(Lnet/minecraft/world/entity/LivingEntity;)F"))
    private float fundamentum$traitSweepRatio(LivingEntity entity) {
        return EnchantmentHelper.getSweepingDamageRatio(entity) + Traits.sweepRatio(entity.getMainHandItem());
    }
}
