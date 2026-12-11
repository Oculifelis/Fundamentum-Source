package com.fundamentum.attribute;

import com.fundamentum.mixin.MobEffectInstanceAccessor;
import com.fundamentum.port.FId;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.living.MobEffectEvent;
import net.minecraftforge.event.entity.living.ShieldBlockEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.registries.RegistryObject;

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
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOW, false, LivingHurtEvent.class, DefenceStats::incoming);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOW, false, ShieldBlockEvent.class, DefenceStats::blocked);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, LivingDamageEvent.class, DefenceStats::damaged);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, MobEffectEvent.Applicable.class, DefenceStats::applicable);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, MobEffectEvent.Added.class, DefenceStats::added);
    }

    /** The stat's value on this creature, or its default when the creature does not carry it. */
    public static double value(LivingEntity entity, RegistryObject<Attribute> stat) {
        if (!stat.isPresent()) return 0;
        Attribute a = stat.get();
        return entity.getAttributes().hasAttribute(a) ? entity.getAttributeValue(a) : a.getDefaultValue();
    }

    /** Whether this effect counts as a debuff for debuff_resistance. */
    public static boolean isDebuff(MobEffect effect) {
        var holder = BuiltInRegistries.MOB_EFFECT.wrapAsHolder(effect);
        if (holder.is(DEBUFF)) return true;
        return effect.getCategory() == MobEffectCategory.HARMFUL && !holder.is(NOT_DEBUFF);
    }

    /** What is left of protection points {@code points} once an attacker's pierce and shred are taken off. */
    public static float protectionLeft(float points, double pierce, double shred) {
        return (float) Math.max(0, points * (1 - Mth.clamp(shred, 0, 1)) - pierce);
    }

    /** The enchantment protection points a hit from this source meets on the target (called by a mixin). */
    public static float protectionPoints(LivingEntity target, DamageSource source, float points) {
        if (points <= 0 || target.level().isClientSide() || StatAttributes.apothicOwns(StatAttributes.PROT_PIERCE)) return points;
        if (!(source.getEntity() instanceof LivingEntity attacker)) return points;
        double pierce = value(attacker, StatAttributes.PROT_PIERCE);
        double shred = value(attacker, StatAttributes.PROT_SHRED);
        if (pierce <= 0 && shred <= 0) return points;
        return protectionLeft(points, pierce, shred);
    }

    private static void incoming(LivingHurtEvent event) {
        LivingEntity target = event.getEntity();
        if (event.isCanceled() || target.level().isClientSide()) return;
        DamageSource source = event.getSource();
        float amount = event.getAmount();
        double magic = value(target, StatAttributes.MAGIC_RESISTANCE);
        if (magic > 0 && source.is(MAGIC)) amount *= (float) (1 - Math.min(1, magic));
        double fall = value(target, StatAttributes.FALL_RESISTANCE);
        if (fall > 0 && source.is(FALL)) amount *= (float) (1 - Math.min(1, fall));
        if (amount != event.getAmount()) event.setAmount(amount);
    }

    private static void blocked(ShieldBlockEvent event) {
        if (event.isCanceled() || event.getEntity().level().isClientSide()) return;
        double power = value(event.getEntity(), StatAttributes.SHIELD_BLOCK_POWER);
        if (power == 1) return;
        float hit = event.getOriginalBlockedDamage();
        float blocked = (float) Math.min(hit, event.getBlockedDamage() * power);
        if (blocked <= 0) {
            event.setCanceled(true);
            return;
        }
        event.setBlockedDamage(blocked);
    }

    private static void damaged(LivingDamageEvent event) {
        float taken = event.getAmount();
        LivingEntity target = event.getEntity();
        DamageSource source = event.getSource();
        if (reflecting || event.isCanceled() || taken <= 0 || target.level().isClientSide()) return;
        if (!(source.getEntity() instanceof LivingEntity attacker) || attacker == target || source.getDirectEntity() != attacker) return;
        if (source.is(NO_THORNS) || !attacker.isAlive()) return;
        double back = value(target, StatAttributes.THORNS) + value(target, StatAttributes.THORNS_REFLECT) * taken;
        if (back <= 0) return;
        reflecting = true;
        try {
            attacker.hurt(target.damageSources().thorns(target), (float) back);
        } finally {
            reflecting = false;
        }
    }

    private static void applicable(MobEffectEvent.Applicable event) {
        if (event.getEntity().level().isClientSide() || !isDebuff(event.getEffectInstance().getEffect())) return;
        if (value(event.getEntity(), StatAttributes.DEBUFF_RESISTANCE) >= 1) event.setResult(Event.Result.DENY);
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
