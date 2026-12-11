package com.fundamentum.attribute;

import com.fundamentum.port.FId;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.event.entity.living.LivingExperienceDropEvent;
import net.minecraftforge.event.entity.living.LivingHealEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.registries.RegistryObject;

/**
 * The stats Fundamentum shares with Apothic Attributes, at work: dodge chance, life steal, overheal, healing received,
 * current health damage, flat armour pierce, draw speed, cold and fire damage, experience gained, mining speed, elytra
 * flight and creative flight. Each reacts to an event, and a stat at its base value changes nothing. With Apothic
 * Attributes loaded these stats are Apothic's and Apothic applies them, so nothing here runs twice. Ghost health only holds
 * a value for mods to read. Packs choose what counts through tags: {@code #fundamentum:hit_bonus} (damage types that
 * trigger life steal, overheal, current health, cold and fire damage) and {@code #fundamentum:draw_speed} (items besides
 * bows and crossbows that draw faster).
 */
public final class ExtraStats {
    public static final TagKey<DamageType> HIT_BONUS = TagKey.create(Registries.DAMAGE_TYPE, FId.of("fundamentum", "hit_bonus").vanilla());
    public static final TagKey<Item> DRAW_SPEED_ITEMS = TagKey.create(Registries.ITEM, FId.of("fundamentum", "draw_speed").vanilla());
    /** Player data flag: creative flight was turned on by the stat, so it is turned off again when the stat drops. */
    private static final String FLIGHT_GIVEN = "fundamentum:creative_flight_given";

    private ExtraStats() {}

    public static void init() {
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGH, false, LivingAttackEvent.class, ExtraStats::dodge);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOW, false, LivingHurtEvent.class, ExtraStats::incoming);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, LivingDamageEvent.class, ExtraStats::damaged);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGH, false, LivingHealEvent.class, ExtraStats::heal);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGH, false, PlayerEvent.BreakSpeed.class, ExtraStats::breakSpeed);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGH, false, BlockEvent.BreakEvent.class, ExtraStats::blockXp);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGH, false, LivingExperienceDropEvent.class, ExtraStats::mobXp);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, LivingEntityUseItemEvent.Tick.class, ExtraStats::drawing);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, TickEvent.PlayerTickEvent.class, ExtraStats::flight);
    }

    /** The stat's value on this creature when Fundamentum applies it, or its default when Apothic applies it instead. */
    private static double own(LivingEntity entity, RegistryObject<Attribute> stat) {
        if (!stat.isPresent()) return 0;
        if (StatAttributes.apothicOwns(stat)) return stat.get().getDefaultValue();
        return DefenceStats.value(entity, stat);
    }

    /** Whether elytra flight lets this creature glide without wings. */
    public static boolean glides(LivingEntity entity) {
        return own(entity, StatAttributes.ELYTRA_FLIGHT) > 0;
    }

    /** The armour a hit from this source meets once the attacker's flat armour pierce is taken off (called by a mixin). */
    public static int armorLeft(LivingEntity target, DamageSource source, int armor) {
        if (armor <= 0 || source.is(DamageTypeTags.BYPASSES_ARMOR) || !(source.getDirectEntity() instanceof LivingEntity attacker)) return armor;
        double pierce = own(attacker, StatAttributes.FLAT_ARMOR_PIERCE);
        if (pierce <= 0) return armor;
        return (int) Math.max(0, Math.round(armor - pierce));
    }

    private static void dodge(LivingAttackEvent event) {
        LivingEntity target = event.getEntity();
        DamageSource source = event.getSource();
        if (event.isCanceled() || target.level().isClientSide() || source.getEntity() == null || source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return;
        double chance = own(target, StatAttributes.DODGE_CHANCE);
        if (chance > 0 && target.getRandom().nextDouble() < chance) event.setCanceled(true);
    }

    private static void incoming(LivingHurtEvent event) {
        LivingEntity target = event.getEntity();
        DamageSource source = event.getSource();
        if (event.isCanceled() || target.level().isClientSide() || !(source.getDirectEntity() instanceof LivingEntity attacker)) return;
        if (!source.is(HIT_BONUS)) return;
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

    private static void damaged(LivingDamageEvent event) {
        LivingEntity target = event.getEntity();
        DamageSource source = event.getSource();
        float dealt = event.getAmount();
        if (event.isCanceled() || target.level().isClientSide() || dealt <= 0 || !source.is(HIT_BONUS)) return;
        if (!(source.getDirectEntity() instanceof LivingEntity attacker) || attacker == target || !attacker.isAlive()) return;
        double steal = own(attacker, StatAttributes.LIFE_STEAL);
        if (steal > 0) {
            float heal = (float) (dealt * steal);
            double cap = DefenceStats.value(attacker, StatAttributes.LIFESTEAL_CAP);
            attacker.heal(cap > 0 ? Math.min(heal, (float) cap) : heal);
        }
        double overheal = own(attacker, StatAttributes.OVERHEAL);
        if (overheal > 0) addOverheal(attacker, (float) (dealt * overheal));
    }

    /** Adds overheal shield (absorption), up to half the creature's max health in all. */
    public static void addOverheal(LivingEntity entity, float amount) {
        if (amount <= 0) return;
        float current = entity.getAbsorptionAmount();
        float gain = Math.min(entity.getMaxHealth() * 0.5F - current, amount);
        if (gain > 0) entity.setAbsorptionAmount(current + gain);
    }

    private static void heal(LivingHealEvent event) {
        if (event.isCanceled() || event.getEntity().level().isClientSide()) return;
        double factor = own(event.getEntity(), StatAttributes.HEALING_RECEIVED);
        if (factor == 1) return;
        event.setAmount((float) (event.getAmount() * factor));
        if (event.getAmount() <= 0) event.setCanceled(true);
    }

    private static void breakSpeed(PlayerEvent.BreakSpeed event) {
        double speed = own(event.getEntity(), StatAttributes.MINING_SPEED);
        if (speed != 1) event.setNewSpeed((float) (event.getNewSpeed() * speed));
    }

    private static void blockXp(BlockEvent.BreakEvent event) {
        if (event.getPlayer() == null || event.getExpToDrop() <= 0) return;
        double factor = own(event.getPlayer(), StatAttributes.EXPERIENCE_GAINED);
        if (factor != 1) event.setExpToDrop((int) (event.getExpToDrop() * factor));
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

    private static void flight(TickEvent.PlayerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.player instanceof ServerPlayer player) updateFlight(player);
    }

    /** Turns creative flight on while the stat is above 0, and off again once it drops, unless the game mode allows it. */
    public static void updateFlight(Player player) {
        if (StatAttributes.apothicOwns(StatAttributes.CREATIVE_FLIGHT)) return;
        boolean on = own(player, StatAttributes.CREATIVE_FLIGHT) > 0;
        var data = player.getPersistentData();
        boolean given = data.getBoolean(FLIGHT_GIVEN);
        if (on && !player.getAbilities().mayfly) {
            player.getAbilities().mayfly = true;
            data.putBoolean(FLIGHT_GIVEN, true);
            player.onUpdateAbilities();
        } else if (!on && given) {
            data.remove(FLIGHT_GIVEN);
            if (!player.isCreative() && !player.isSpectator()) {
                player.getAbilities().mayfly = false;
                player.getAbilities().flying = false;
                player.onUpdateAbilities();
            }
        }
    }
}
