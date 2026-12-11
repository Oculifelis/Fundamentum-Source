package com.fundamentum.mixin;

import com.fundamentum.attribute.UtilityStats;
import net.minecraft.world.entity.projectile.FishingHook;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Adds the angler's fishing_luck to the luck of the fishing loot roll (see UtilityStats). */
@Mixin(FishingHook.class)
public abstract class UtilityFishingMixin {
    @ModifyArg(method = "retrieve", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/storage/loot/LootParams$Builder;withLuck(F)Lnet/minecraft/world/level/storage/loot/LootParams$Builder;"))
    private float fundamentum$fishingLuck(float luck) {
        return luck + UtilityStats.fishingLuck(((FishingHook) (Object) this).getPlayerOwner());
    }
}
