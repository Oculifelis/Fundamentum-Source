package com.fundamentum.attribute;

import com.fundamentum.mixin.MobEffectInstanceAccessor;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.living.MobEffectEvent;
import net.minecraftforge.eventbus.api.EventPriority;

/**
 * The magic stats at work. magic_damage scales magic hits as they land, potion_duration stretches helpful effects as they
 * are added, spell_cost is applied by com.fundamentum.mana.Mana and summon_health by com.fundamentum.summon.Summons.
 * Fundamentum has no spells of its own, so cast_speed and max_mana are values that spell mods and mana pools read through
 * {@link #castTicks} and {@link #bonusMana}. A stat at its base value changes nothing.
 */
public final class MagicStats {
    private MagicStats() {}

    public static void init() {
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOW, false, LivingHurtEvent.class, MagicStats::incoming);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOW, false, MobEffectEvent.Added.class, MagicStats::added);
    }

    /** The mana a spell of {@code amount} costs this creature: the amount times its spell_cost. */
    public static double cost(LivingEntity entity, double amount) {
        if (amount <= 0 || entity == null) return amount;
        return amount * DefenceStats.value(entity, StatAttributes.SPELL_COST);
    }

    /** How long a cast of {@code ticks} takes this creature: the ticks over its cast_speed, at least 1. */
    public static int castTicks(LivingEntity entity, int ticks) {
        if (ticks <= 0) return ticks;
        double speed = DefenceStats.value(entity, StatAttributes.CAST_SPEED);
        return speed <= 0 ? Integer.MAX_VALUE : Math.max(1, (int) Math.round(ticks / speed));
    }

    /** The extra mana this creature's max_mana gives, for a mana pool to add to its own max. */
    public static double bonusMana(LivingEntity entity) {
        return DefenceStats.value(entity, StatAttributes.MAX_MANA);
    }

    /** Scales a fresh summon's max health by its player's summon_health. Call before the summon's health is filled. */
    public static void scaleSummon(LivingEntity summon, LivingEntity owner) {
        double mult = DefenceStats.value(owner, StatAttributes.SUMMON_HEALTH);
        AttributeInstance health = summon.getAttribute(Attributes.MAX_HEALTH);
        if (mult == 1 || health == null) return;
        health.setBaseValue(Math.max(1, health.getBaseValue() * mult));
    }

    /** A timed summon's or sentry's time in ticks after its player's minion_duration; 0 (no timer) stays 0. */
    public static int lifetime(LivingEntity owner, int ticks) {
        if (ticks <= 0) return ticks;
        return (int) Math.max(1, Math.round(ticks * DefenceStats.value(owner, StatAttributes.MINION_DURATION)));
    }

    private static void incoming(LivingHurtEvent event) {
        DamageSource source = event.getSource();
        if (event.isCanceled() || event.getEntity().level().isClientSide() || !source.is(DefenceStats.MAGIC)) return;
        if (!(source.getEntity() instanceof LivingEntity caster) || caster == event.getEntity()) return;
        double mult = DefenceStats.value(caster, StatAttributes.MAGIC_DAMAGE);
        if (mult != 1) event.setAmount((float) (event.getAmount() * mult));
    }

    private static void added(MobEffectEvent.Added event) {
        MobEffectInstance effect = event.getEffectInstance();
        if (event.getEntity().level().isClientSide() || effect.isInfiniteDuration() || !effect.getEffect().isBeneficial()) return;
        double mult = DefenceStats.value(event.getEntity(), StatAttributes.POTION_DURATION);
        if (mult == 1) return;
        ((MobEffectInstanceAccessor) effect).fundamentum$setDuration(Math.max(1, (int) Math.round(effect.getDuration() * mult)));
    }
}
