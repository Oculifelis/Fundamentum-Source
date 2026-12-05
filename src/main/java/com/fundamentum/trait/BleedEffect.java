package com.fundamentum.trait;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.LivingEntity;

/** {@code fundamentum:bleed}: 1 damage every 2 seconds, twice as often per level, through armour. */
public final class BleedEffect extends MobEffect {
    public BleedEffect() {
        super(MobEffectCategory.HARMFUL, 0x8A0303);
    }

    @Override
    public boolean shouldApplyEffectTickThisTick(int tickCount, int amplification) {
        int every = 40 >> amplification;
        return every <= 0 || tickCount % every == 0;
    }

    @Override
    public boolean applyEffectTick(LivingEntity entity, int amplification) {
        if (entity.level().isClientSide()) return true;
        entity.hurt(entity.damageSources().magic(), 1.0F);
        return true;
    }
}
