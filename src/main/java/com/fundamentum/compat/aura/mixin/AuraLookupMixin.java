package com.fundamentum.compat.aura.mixin;

import com.fundamentum.aura.AuraBaseModifiers;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Thaumaturge's base lookup for a block's chunk ({@code AuraManager.baseCapacity}, behind {@code AuraHelper.getAuraBase}
 * and the flux ratio): adds the bonuses from {@link AuraBaseModifiers}. Applied only when Thaumaturge is installed.
 */
@Mixin(targets = "com.leclowndu93150.thaumaturge.content.aura.AuraManager", remap = false)
public abstract class AuraLookupMixin {
    @ModifyReturnValue(method = "baseCapacity", at = @At("RETURN"), require = 0)
    private static int fundamentum$auraBase(int base, Level level, BlockPos pos) {
        return level instanceof ServerLevel ? AuraBaseModifiers.raised(level, pos, base) : base;
    }
}
