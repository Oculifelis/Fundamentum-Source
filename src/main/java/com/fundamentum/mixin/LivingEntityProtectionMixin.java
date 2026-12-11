package com.fundamentum.mixin;

import com.fundamentum.attribute.DefenceStats;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Takes the attacker's protection pierce and shred off the target's enchantment protection (see DefenceStats). */
@Mixin(LivingEntity.class)
public abstract class LivingEntityProtectionMixin {
    @Unique
    private DamageSource fundamentum$protSource;

    @Inject(method = "getDamageAfterMagicAbsorb", at = @At("HEAD"))
    private void fundamentum$protSource(DamageSource source, float amount, CallbackInfoReturnable<Float> cir) {
        this.fundamentum$protSource = source;
    }

    @ModifyArg(method = "getDamageAfterMagicAbsorb", require = 0,
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/damagesource/CombatRules;getDamageAfterMagicAbsorb(FF)F"), index = 1)
    private float fundamentum$protPoints(float points) {
        DamageSource source = this.fundamentum$protSource;
        this.fundamentum$protSource = null;
        return source == null ? points : DefenceStats.protectionPoints((LivingEntity) (Object) this, source, points);
    }
}
