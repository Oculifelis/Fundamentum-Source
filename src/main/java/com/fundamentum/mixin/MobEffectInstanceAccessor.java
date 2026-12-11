package com.fundamentum.mixin;

import net.minecraft.world.effect.MobEffectInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Shortens an effect as it is added (debuff_resistance, see com.fundamentum.attribute.DefenceStats). */
@Mixin(MobEffectInstance.class)
public interface MobEffectInstanceAccessor {
    @Accessor("duration")
    void fundamentum$setDuration(int duration);
}
