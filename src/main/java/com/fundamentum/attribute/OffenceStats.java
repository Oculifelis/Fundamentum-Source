package com.fundamentum.attribute;

import com.fundamentum.poise.Poise;
import com.fundamentum.trait.Traits;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingKnockBackEvent;
import net.minecraftforge.eventbus.api.EventPriority;

/**
 * The offence stats at work: knockback dealt, bleed chance and stun chance. Each reacts to a knockback or hurt event, and
 * a stat at its base value changes nothing. Bleed and stun come only from hits whose damage type is in
 * {@code #fundamentum:hit_bonus}. The life steal cap is applied with life steal (see ExtraStats), and the parry window
 * where a parry opens (see com.fundamentum.shield.Parry).
 */
public final class OffenceStats {
    /** How long a bleed from bleed_chance lasts. */
    public static final int BLEED_TICKS = 100;
    /** How long a stun from stun_chance lasts. */
    public static final int STUN_TICKS = 20;

    private OffenceStats() {}

    public static void init() {
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOW, false, LivingKnockBackEvent.class, OffenceStats::knockback);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, LivingDamageEvent.class, OffenceStats::damaged);
    }

    /** The creature that hit this one this tick, if any. */
    private static LivingEntity hitter(LivingEntity target) {
        LivingEntity attacker = target.getLastHurtByMob();
        return attacker != null && target.getLastHurtByMobTimestamp() == target.tickCount ? attacker : null;
    }

    private static void knockback(LivingKnockBackEvent event) {
        LivingEntity target = event.getEntity();
        if (target.level().isClientSide()) return;
        LivingEntity attacker = hitter(target);
        if (attacker == null) return;
        double mult = DefenceStats.value(attacker, StatAttributes.KNOCKBACK_DEALT);
        if (mult != 1) event.setStrength((float) (event.getStrength() * mult));
    }

    private static void damaged(LivingDamageEvent event) {
        LivingEntity target = event.getEntity();
        DamageSource source = event.getSource();
        if (event.isCanceled() || target.level().isClientSide() || event.getAmount() <= 0 || !source.is(ExtraStats.HIT_BONUS)) return;
        if (!(source.getDirectEntity() instanceof LivingEntity attacker) || attacker == target || !target.isAlive()) return;
        double bleed = DefenceStats.value(attacker, StatAttributes.BLEED_CHANCE);
        if (bleed > 0 && attacker.getRandom().nextDouble() < bleed) target.addEffect(new MobEffectInstance(Traits.BLEED.get(), BLEED_TICKS, 0), attacker);
        double stun = DefenceStats.value(attacker, StatAttributes.STUN_CHANCE);
        if (stun > 0 && attacker.getRandom().nextDouble() < stun) Poise.stagger(target, attacker, STUN_TICKS);
    }
}
