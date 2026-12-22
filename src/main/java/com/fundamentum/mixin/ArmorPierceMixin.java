package com.fundamentum.mixin;

import com.fundamentum.attribute.ExtraStats;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Takes the attacker's flat armour pierce off the armour a hit meets (see ExtraStats). */
@Mixin(LivingEntity.class)
public abstract class ArmorPierceMixin {
    @Unique
    private DamageSource fundamentum$source;

    // Taken after the armour is worn down: an item breaking there can set off another hit on the same creature.
    @Inject(method = "getDamageAfterArmorAbsorb", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
        target = "Lnet/minecraft/world/entity/LivingEntity;hurtArmor(Lnet/minecraft/world/damagesource/DamageSource;F)V"))
    private void fundamentum$source(DamageSource source, float amount, CallbackInfoReturnable<Float> cir) {
        this.fundamentum$source = source;
    }

    // Changes the number passed on, not the call that makes it, so other mods can hook the same call.
    @ModifyArg(method = "getDamageAfterArmorAbsorb", index = 1, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/damagesource/CombatRules;getDamageAfterAbsorb(FFF)F"))
    private float fundamentum$armor(float armor) {
        DamageSource source = this.fundamentum$source;
        this.fundamentum$source = null;
        if (source == null) return armor;
        int whole = (int) armor;
        return armor - (whole - ExtraStats.armorLeft((LivingEntity) (Object) this, source, whole));
    }
}
