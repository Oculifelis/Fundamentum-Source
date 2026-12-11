package com.fundamentum.mixin;

import com.fundamentum.attribute.ExtraStats;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Takes the attacker's flat armour pierce off the armour a hit meets (see ExtraStats). */
@Mixin(LivingEntity.class)
public abstract class ArmorPierceMixin {
    @Redirect(method = "getDamageAfterArmorAbsorb", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getArmorValue()I"))
    private int fundamentum$armor(LivingEntity self, DamageSource source, float amount) {
        return ExtraStats.armorLeft(self, source, self.getArmorValue());
    }
}
