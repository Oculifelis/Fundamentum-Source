package com.fundamentum.attribute;

import com.fundamentum.mixin.MobEffectInstanceAccessor;
import com.fundamentum.port.FId;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;

/**
 * The defence stats at work: magic and fall resistance, thorns, debuff resistance, shield block power, and protection
 * pierce and shred. Each reacts to a hurt, block or effect event, and a stat at its base value changes nothing. Packs
 * choose what counts through tags: {@code #fundamentum:magic_resistance} and {@code #fundamentum:fall_resistance} (damage
 * types each cuts), {@code #fundamentum:no_thorns} (damage types that never set off thorns), and the effect tags
 * {@code #fundamentum:debuff} (counts as a debuff) and {@code #fundamentum:not_debuff} (a harmful effect that does not).
 * Harmful effects are debuffs unless tagged otherwise. With Apothic Attributes loaded, protection pierce and shred are
 * Apothic's, and Apothic applies them.
 */
public final class DefenceStats {
    public static final TagKey<DamageType> MAGIC = TagKey.create(Registries.DAMAGE_TYPE, FId.of("fundamentum", "magic_resistance").vanilla());
    public static final TagKey<DamageType> FALL = TagKey.create(Registries.DAMAGE_TYPE, FId.of("fundamentum", "fall_resistance").vanilla());
    public static final TagKey<DamageType> NO_THORNS = TagKey.create(Registries.DAMAGE_TYPE, FId.of("fundamentum", "no_thorns").vanilla());
    public static final TagKey<MobEffect> DEBUFF = TagKey.create(Registries.MOB_EFFECT, FId.of("fundamentum", "debuff").vanilla());
    public static final TagKey<MobEffect> NOT_DEBUFF = TagKey.create(Registries.MOB_EFFECT, FId.of("fundamentum", "not_debuff").vanilla());

    /** True while thorns damage is being dealt, so it never sets off thorns in turn. */
    private static boolean reflecting;

    private DefenceStats() {}

    public static void init() {
        NeoForge.EVENT_BUS.addListener(EventPriority.LOW, LivingIncomingDamageEvent.class, DefenceStats::incoming);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOW, LivingShieldBlockEvent.class, DefenceStats::blocked);
        NeoForge.EVENT_BUS.addListener(LivingDamageEvent.Post.class, DefenceStats::damaged);
        NeoForge.EVENT_BUS.addListener(MobEffectEvent.Applicable.class, DefenceStats::applicable);
        NeoForge.EVENT_BUS.addListener(MobEffectEvent.Added.class, DefenceStats::added);
    }

    /** The stat's value on this creature, or its default when the creature does not carry it. */
    public static double value(LivingEntity entity, Holder<Attribute> stat) {
        if (!stat.isBound()) return 0;
        return entity.getAttributes().hasAttribute(stat) ? entity.getAttributeValue(stat) : stat.value().getDefaultValue();
    }

    /** Whether this effect counts as a debuff for debuff_resistance. */
    public static boolean isDebuff(Holder<MobEffect> effect) {
        if (effect.is(DEBUFF)) return true;
        return effect.value().getCategory() == MobEffectCategory.HARMFUL && !effect.is(NOT_DEBUFF);
    }

    /** What is left of protection points {@code points} once an attacker's pierce and shred are taken off. */
    public static float protectionLeft(float points, double pierce, double shred) {
        return (float) Math.max(0, points * (1 - Mth.clamp(shred, 0, 1)) - pierce);
    }

    private static void incoming(LivingIncomingDamageEvent event) {
        LivingEntity target = event.getEntity();
        if (target.level().isClientSide()) return;
        DamageSource source = event.getSource();
        float amount = event.getAmount();
        double magic = value(target, StatAttributes.MAGIC_RESISTANCE);
        if (magic > 0 && source.is(MAGIC)) amount *= (float) (1 - Math.min(1, magic));
        double fall = value(target, StatAttributes.FALL_RESISTANCE);
        if (fall > 0 && source.is(FALL)) amount *= (float) (1 - Math.min(1, fall));
        if (amount != event.getAmount()) event.setAmount(amount);

        if (!(source.getEntity() instanceof LivingEntity attacker) || !(target.level() instanceof ServerLevel level)) return;
        if (StatAttributes.apothicOwns(StatAttributes.PROT_PIERCE)) return;
        double pierce = value(attacker, StatAttributes.PROT_PIERCE);
        double shred = value(attacker, StatAttributes.PROT_SHRED);
        if (pierce <= 0 && shred <= 0) return;
        // vanilla cuts min(points, 20) / 25 of the hit; scale that cut to the points left
        event.addReductionModifier(DamageContainer.Reduction.ENCHANTMENTS, (container, reduction) -> {
            float points = Mth.clamp(EnchantmentHelper.getDamageProtection(level, target, source), 0, 20);
            if (points <= 0) return reduction;
            return reduction * Math.min(protectionLeft(points, pierce, shred), 20) / points;
        });
    }

    private static void blocked(LivingShieldBlockEvent event) {
        if (!event.getBlocked() || event.getEntity().level().isClientSide()) return;
        double power = value(event.getEntity(), StatAttributes.SHIELD_BLOCK_POWER);
        if (power == 1) return;
        float hit = event.getDamageContainer().getNewDamage();
        float blocked = (float) Math.min(hit, event.getBlockedDamage() * power);
        if (blocked <= 0) {
            event.setBlocked(false);
            return;
        }
        event.setBlockedDamage(blocked);
    }

    private static void damaged(LivingDamageEvent.Post event) {
        float taken = event.getInflictedDamage();
        LivingEntity target = event.getEntity();
        DamageSource source = event.getSource();
        if (reflecting || taken <= 0 || !(target.level() instanceof ServerLevel level) || !event.shouldCauseSideEffects()) return;
        if (!(source.getEntity() instanceof LivingEntity attacker) || attacker == target || source.getDirectEntity() != attacker) return;
        if (source.is(NO_THORNS) || !attacker.isAlive()) return;
        double back = value(target, StatAttributes.THORNS) + value(target, StatAttributes.THORNS_REFLECT) * taken;
        if (back <= 0) return;
        reflecting = true;
        try {
            attacker.hurtServer(level, target.damageSources().thorns(target), (float) back);
        } finally {
            reflecting = false;
        }
    }

    private static void applicable(MobEffectEvent.Applicable event) {
        if (event.getEntity().level().isClientSide() || !isDebuff(event.getEffectInstance().getEffect())) return;
        if (value(event.getEntity(), StatAttributes.DEBUFF_RESISTANCE) >= 1) event.setResult(MobEffectEvent.Applicable.Result.DO_NOT_APPLY);
    }

    private static void added(MobEffectEvent.Added event) {
        MobEffectInstance effect = event.getEffectInstance();
        if (event.getEntity().level().isClientSide() || effect.isInfiniteDuration() || !isDebuff(effect.getEffect())) return;
        double resist = value(event.getEntity(), StatAttributes.DEBUFF_RESISTANCE);
        if (resist <= 0) return;
        int duration = Math.max(1, (int) Math.round(effect.getDuration() * (1 - Math.min(1, resist))));
        ((MobEffectInstanceAccessor) effect).fundamentum$setDuration(duration);
    }
}
