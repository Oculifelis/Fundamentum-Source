package com.fundamentum.attribute;

import com.fundamentum.port.FId;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.living.LivingExperienceDropEvent;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;

/**
 * The stats Fundamentum shares with Apothic Attributes, at work: dodge chance, life steal, overheal, healing received,
 * current health damage, flat armour pierce, draw speed, cold and fire damage, experience gained, mining speed and elytra
 * flight. Each reacts to an event, and a stat at its base value changes nothing. With Apothic Attributes loaded these stats
 * are Apothic's and Apothic applies them, so nothing here runs twice. Ghost health only holds a value for mods to read, and
 * creative flight is NeoForge's own stat. Packs choose what counts through tags: {@code #fundamentum:hit_bonus} (damage
 * types that trigger life steal, overheal, current health, cold and fire damage) and {@code #fundamentum:draw_speed} (items
 * besides bows and crossbows that draw faster).
 */
public final class ExtraStats {
    public static final TagKey<DamageType> HIT_BONUS = TagKey.create(Registries.DAMAGE_TYPE, FId.of("fundamentum", "hit_bonus").vanilla());
    public static final TagKey<Item> DRAW_SPEED_ITEMS = TagKey.create(Registries.ITEM, FId.of("fundamentum", "draw_speed").vanilla());
    /** The max absorption modifier that holds overheal, so the shield it gives is kept until it is used up. */
    public static final ResourceLocation OVERHEAL_ID = FId.of("fundamentum", "overheal").vanilla();

    private ExtraStats() {}

    public static void init() {
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, LivingIncomingDamageEvent.class, ExtraStats::dodge);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOW, LivingIncomingDamageEvent.class, ExtraStats::incoming);
        NeoForge.EVENT_BUS.addListener(LivingDamageEvent.Post.class, ExtraStats::damaged);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, LivingHealEvent.class, ExtraStats::heal);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, PlayerEvent.BreakSpeed.class, ExtraStats::breakSpeed);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, BlockDropsEvent.class, ExtraStats::blockXp);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, LivingExperienceDropEvent.class, ExtraStats::mobXp);
        NeoForge.EVENT_BUS.addListener(LivingEntityUseItemEvent.Tick.class, ExtraStats::drawing);
    }

    /** The stat's value on this creature when Fundamentum applies it, or its default when Apothic applies it instead. */
    private static double own(LivingEntity entity, Holder<Attribute> stat) {
        if (!stat.isBound()) return 0;
        if (StatAttributes.apothicOwns(stat)) return stat.value().getDefaultValue();
        return DefenceStats.value(entity, stat);
    }

    /** Whether elytra flight lets this creature glide without wings. */
    public static boolean glides(LivingEntity entity) {
        return own(entity, StatAttributes.ELYTRA_FLIGHT) > 0;
    }

    private static void dodge(LivingIncomingDamageEvent event) {
        LivingEntity target = event.getEntity();
        DamageSource source = event.getSource();
        if (target.level().isClientSide() || source.getEntity() == null || source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return;
        double chance = own(target, StatAttributes.DODGE_CHANCE);
        if (chance > 0 && target.getRandom().nextDouble() < chance) event.setCanceled(true);
    }

    private static void incoming(LivingIncomingDamageEvent event) {
        LivingEntity target = event.getEntity();
        DamageSource source = event.getSource();
        if (target.level().isClientSide() || !(source.getDirectEntity() instanceof LivingEntity attacker)) return;
        if (source.is(HIT_BONUS)) {
            float extra = 0;
            double hp = own(attacker, StatAttributes.CURRENT_HP_DAMAGE);
            if (hp > 0) extra += (float) (hp * target.getHealth());
            double fire = own(attacker, StatAttributes.FLAT_FIRE_DAMAGE);
            if (fire > 0 && !target.fireImmune()) {
                extra += (float) fire;
                target.setRemainingFireTicks(target.getRemainingFireTicks() + (int) (10 * fire));
            }
            double cold = own(attacker, StatAttributes.COLD_DAMAGE);
            if (cold > 0) {
                extra += (float) cold;
                int amp = Math.max(0, Mth.log2(Math.round((float) cold / 5)));
                target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, (int) Math.min(150, 15 * cold), amp), attacker);
            }
            if (extra > 0) event.setAmount(event.getAmount() + extra);
        }
        double pierce = own(attacker, StatAttributes.FLAT_ARMOR_PIERCE);
        if (pierce > 0 && !source.is(DamageTypeTags.BYPASSES_ARMOR)) {
            event.addReductionModifier(DamageContainer.Reduction.ARMOR, (container, reduction) -> {
                float armor = target.getArmorValue();
                if (armor <= 0 || reduction <= 0) return reduction;
                float hit = container.getNewDamage();
                float toughness = (float) target.getAttributeValue(Attributes.ARMOR_TOUGHNESS);
                float after = CombatRules.getDamageAfterAbsorb(target, hit, source, (float) Math.max(0, armor - pierce), toughness);
                return Math.max(0, Math.min(reduction, hit - after));
            });
        }
    }

    private static void damaged(LivingDamageEvent.Post event) {
        LivingEntity target = event.getEntity();
        if (target.level().isClientSide()) return;
        trimOverheal(target);
        DamageSource source = event.getSource();
        float dealt = event.getNewDamage();
        if (dealt <= 0 || !source.is(HIT_BONUS) || !(source.getDirectEntity() instanceof LivingEntity attacker) || attacker == target) return;
        if (!attacker.isAlive()) return;
        double steal = own(attacker, StatAttributes.LIFE_STEAL);
        if (steal > 0) {
            float heal = (float) (dealt * steal);
            double cap = DefenceStats.value(attacker, StatAttributes.LIFESTEAL_CAP);
            attacker.heal(cap > 0 ? Math.min(heal, (float) cap) : heal);
        }
        double overheal = own(attacker, StatAttributes.OVERHEAL);
        if (overheal > 0) addOverheal(attacker, (float) (dealt * overheal));
    }

    /** Adds overheal shield, up to half the creature's max health in all. */
    public static void addOverheal(LivingEntity entity, float amount) {
        AttributeInstance max = entity.getAttribute(Attributes.MAX_ABSORPTION);
        if (max == null || amount <= 0) return;
        float current = entity.getAbsorptionAmount();
        float gain = Math.min(entity.getMaxHealth() * 0.5F - current, amount);
        if (gain <= 0) return;
        AttributeModifier old = max.getModifier(OVERHEAL_ID);
        double held = old == null ? 0 : old.amount();
        max.addOrUpdateTransientModifier(new AttributeModifier(OVERHEAL_ID, held + gain, AttributeModifier.Operation.ADD_VALUE));
        entity.setAbsorptionAmount(current + gain);
    }

    /** Shrinks the held overheal to the shield that is left, and drops it once the shield is gone. */
    private static void trimOverheal(LivingEntity entity) {
        AttributeInstance max = entity.getAttribute(Attributes.MAX_ABSORPTION);
        AttributeModifier held = max == null ? null : max.getModifier(OVERHEAL_ID);
        if (held == null) return;
        float left = entity.getAbsorptionAmount();
        if (left <= 0) max.removeModifier(OVERHEAL_ID);
        else if (left < held.amount()) max.addOrUpdateTransientModifier(new AttributeModifier(OVERHEAL_ID, left, AttributeModifier.Operation.ADD_VALUE));
    }

    private static void heal(LivingHealEvent event) {
        if (event.getEntity().level().isClientSide()) return;
        double factor = own(event.getEntity(), StatAttributes.HEALING_RECEIVED);
        if (factor == 1) return;
        event.setAmount((float) (event.getAmount() * factor));
        if (event.getAmount() <= 0) event.setCanceled(true);
    }

    private static void breakSpeed(PlayerEvent.BreakSpeed event) {
        double speed = own(event.getEntity(), StatAttributes.MINING_SPEED);
        if (speed != 1) event.setNewSpeed((float) (event.getNewSpeed() * speed));
    }

    private static void blockXp(BlockDropsEvent event) {
        if (!(event.getBreaker() instanceof LivingEntity breaker) || event.getDroppedExperience() <= 0) return;
        double factor = own(breaker, StatAttributes.EXPERIENCE_GAINED);
        if (factor != 1) event.setDroppedExperience((int) (event.getDroppedExperience() * factor));
    }

    private static void mobXp(LivingExperienceDropEvent event) {
        if (event.getAttackingPlayer() == null || event.getDroppedExperience() <= 0) return;
        double factor = own(event.getAttackingPlayer(), StatAttributes.EXPERIENCE_GAINED);
        if (factor != 1) event.setDroppedExperience((int) (event.getDroppedExperience() * factor));
    }

    /** Fires only while an item is in use; speeds or slows the draw of bows, crossbows and tagged items. */
    private static void drawing(LivingEntityUseItemEvent.Tick event) {
        LivingEntity user = event.getEntity();
        double speed = own(user, StatAttributes.DRAW_SPEED);
        if (speed == 1 || !draws(event.getItem())) return;
        int step = drawStep(speed, user.tickCount);
        if (step != 0) event.setDuration(Math.max(0, event.getDuration() - step));
    }

    /** Extra use ticks for one tick at this draw speed: the whole part every tick, the rest spread over the ticks. */
    public static int drawStep(double speed, int tick) {
        double extra = speed - 1;
        int sign = extra < 0 ? -1 : 1;
        extra = Math.abs(extra);
        int step = (int) extra;
        double part = extra - step;
        if (part > 1e-6 && Math.floor((tick + 1) * part) > Math.floor(tick * part)) step++;
        return sign * step;
    }

    public static boolean draws(ItemStack stack) {
        return stack.getItem() instanceof ProjectileWeaponItem || stack.is(DRAW_SPEED_ITEMS);
    }
}
