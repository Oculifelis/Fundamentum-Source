package com.fundamentum.mixin;

import com.fundamentum.trait.Traits;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Weapon trait sweeps on 1.20.1, which has no sweep event and no sweeping ratio attribute: a trait's sweep effect
 * makes a full-strength ground attack sweep. Its ratio is added in {@link SweepingRatioMixin}.
 */
@Mixin(Player.class)
public abstract class PlayerSweepMixin {
    @Unique
    private Entity fundamentum$sweepTarget;

    @Inject(method = "attack", at = @At("HEAD"))
    private void fundamentum$attackTarget(Entity target, CallbackInfo ci) {
        this.fundamentum$sweepTarget = target;
    }

    // Changes the stored answer (the attack's fourth yes/no), not the call that makes it, so other mods can hook that call.
    @ModifyVariable(method = "attack", ordinal = 3, at = @At(value = "INVOKE_ASSIGN", remap = false,
        target = "Lnet/minecraft/world/item/ItemStack;canPerformAction(Lnet/minecraftforge/common/ToolAction;)Z"))
    private boolean fundamentum$traitSweep(boolean sweeps) {
        Player self = (Player) (Object) this;
        return Traits.sweeps(self, this.fundamentum$sweepTarget, self.getMainHandItem(), sweeps);
    }
}
