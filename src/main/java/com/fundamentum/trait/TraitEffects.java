package com.fundamentum.trait;

import com.fundamentum.attribute.AttributeBonus;
import com.google.gson.JsonObject;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.player.CriticalHitEvent;
import net.minecraftforge.eventbus.api.Event;
import org.jetbrains.annotations.Nullable;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The effect types trait tiers are built from. A type reads its numbers once, when the trait file loads, and throws on
 * bad ones so the file is skipped. Mods add types with {@link #register}; scripts with {@code Fundamentum.traitEffect}.
 */
public final class TraitEffects {
    private TraitEffects() { }

    private static final Logger LOG = LoggerFactory.getLogger("fundamentum");

    /** Reads one effect's JSON into a ready effect. */
    @FunctionalInterface
    public interface Type {
        Bound parse(JsonObject json);
    }

    /** Receives attribute modifiers for the weapon. */
    @FunctionalInterface
    public interface AttributeSink {
        void accept(Attribute attribute, double amount, AttributeModifier.Operation op, Set<EquipmentSlot> slot);
    }

    /** A parsed effect. Each method is one moment of a hit; an effect overrides the ones it acts in. */
    public interface Bound {
        /** Weapon attributes. Conditions do not apply here. */
        default void attributes(AttributeSink sink) { }

        /** A player's attack, before the crit is settled. */
        default void critRoll(Hit hit, CriticalHitEvent event) { }

        /** A player's attack that is a crit. */
        default void critDamage(Hit hit, CriticalHitEvent event) { }

        /**
         * A player's full-strength attack on the ground: returns true when this effect makes it sweep. On 1.20.1 there
         * is no sweep event; a mixin on {@code Player.attack} asks this.
         */
        default boolean sweep(Hit hit) { return false; }

        /** Extra sweeping damage ratio the weapon gives (1.20.1 has no attribute for it). */
        default float sweepRatio() { return 0; }

        /** The holder's hit, before damage is dealt. */
        default void damage(Hit hit) { }

        /** A hit on the holder, before damage is dealt. */
        default void defend(Hit hit) { }

        /** The holder's hit was blocked by a shield. */
        default void shieldBlocked(Hit hit) { }

        /** After the holder's hit dealt damage. */
        default void post(Hit hit) { }
    }

    private static final Map<ResourceLocation, Type> TYPES = new ConcurrentHashMap<>();

    public static void register(ResourceLocation id, Type type) {
        TYPES.put(id, type);
    }

    public static @Nullable Type get(ResourceLocation id) {
        return TYPES.get(id);
    }

    public static Set<String> types() {
        Set<String> out = new TreeSet<>();
        TYPES.keySet().forEach(k -> out.add(k.toString()));
        return out;
    }

    /** A type id; a bare name means fundamentum. */
    public static ResourceLocation typeId(String name) {
        return name.contains(":") ? new ResourceLocation(name) : new ResourceLocation("fundamentum", name);
    }

    /**
     * Parses one effect. A type of another namespace that is not registered yet (a script's, say) is looked up again at
     * each hit, so scripts that load after the data still work; an unknown fundamentum or minecraft type throws.
     */
    public static Bound parse(JsonObject json) {
        ResourceLocation id = typeId(GsonHelper.getAsString(json, "type"));
        Type type = TYPES.get(id);
        if (type != null) {
            return type.parse(json);
        }
        if (id.getNamespace().equals("fundamentum") || id.getNamespace().equals("minecraft")) {
            throw new IllegalArgumentException("unknown trait effect type " + id);
        }
        return new Late(id, json);
    }

    /** An effect whose type was not registered when the file loaded. */
    private static final class Late implements Bound {
        private final ResourceLocation id;
        private final JsonObject json;
        private @Nullable Bound bound;
        private boolean warned;

        Late(ResourceLocation id, JsonObject json) {
            this.id = id;
            this.json = json;
        }

        private @Nullable Bound get() {
            if (this.bound == null) {
                Type type = TYPES.get(this.id);
                if (type == null) {
                    if (!this.warned) {
                        this.warned = true;
                        LOG.warn("trait effect type {} is not registered", this.id);
                    }
                    return null;
                }
                try {
                    this.bound = type.parse(this.json);
                } catch (RuntimeException e) {
                    if (!this.warned) {
                        this.warned = true;
                        LOG.warn("trait effect {} is invalid: {}", this.json, e.getMessage());
                    }
                    return null;
                }
            }
            return this.bound;
        }

        @Override public void attributes(AttributeSink sink) { Bound b = get(); if (b != null) b.attributes(sink); }
        @Override public void critRoll(Hit hit, CriticalHitEvent e) { Bound b = get(); if (b != null) b.critRoll(hit, e); }
        @Override public void critDamage(Hit hit, CriticalHitEvent e) { Bound b = get(); if (b != null) b.critDamage(hit, e); }
        @Override public boolean sweep(Hit hit) { Bound b = get(); return b != null && b.sweep(hit); }
        @Override public float sweepRatio() { Bound b = get(); return b != null ? b.sweepRatio() : 0; }
        @Override public void damage(Hit hit) { Bound b = get(); if (b != null) b.damage(hit); }
        @Override public void defend(Hit hit) { Bound b = get(); if (b != null) b.defend(hit); }
        @Override public void shieldBlocked(Hit hit) { Bound b = get(); if (b != null) b.shieldBlocked(hit); }
        @Override public void post(Hit hit) { Bound b = get(); if (b != null) b.post(hit); }
    }

    static Set<EquipmentSlot> slot(String name) {
        return switch (name) {
            case "any" -> EnumSet.allOf(EquipmentSlot.class);
            case "hand" -> EnumSet.of(EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND);
            case "armor" -> EnumSet.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET);
            default -> {
                for (EquipmentSlot s : EquipmentSlot.values()) {
                    if (s.getName().equals(name)) yield EnumSet.of(s);
                }
                throw new IllegalArgumentException("unknown slot " + name);
            }
        };
    }

    static AttributeModifier.Operation op(AttributeBonus.Op op) {
        return switch (op) {
            case ADD_VALUE -> AttributeModifier.Operation.ADDITION;
            case ADD_MULTIPLIED_BASE -> AttributeModifier.Operation.MULTIPLY_BASE;
            case ADD_MULTIPLIED_TOTAL -> AttributeModifier.Operation.MULTIPLY_TOTAL;
        };
    }

    private static float fraction(JsonObject json, String field) {
        float v = GsonHelper.getAsFloat(json, field);
        if (v < 0 || v > 1) {
            throw new IllegalArgumentException(field + " must be between 0 and 1, not " + v);
        }
        return v;
    }

    /** True when this attack is a crit: forced by a listener, or vanilla's own crit left alone. */
    static boolean isCrit(CriticalHitEvent e) {
        return e.getResult() == Event.Result.ALLOW || (e.getResult() == Event.Result.DEFAULT && e.isVanillaCritical());
    }

    private static boolean fullSwing(Player p) {
        return p.getAttackStrengthScale(0.5F) > 0.9F;
    }

    private static ResourceLocation fn(String name) {
        return new ResourceLocation(name);
    }

    static {
        register(typeId("armour_pierce"), json -> {
            float amount = fraction(json, "amount");
            return new Bound() {
                @Override public void damage(Hit hit) { hit.armour((d, reduction) -> reduction * (1 - amount)); }
            };
        });
        register(typeId("bonus_damage"), json -> {
            float flat = GsonHelper.getAsFloat(json, "amount", 0);
            float mult = GsonHelper.getAsFloat(json, "multiplier", 0);
            return new Bound() {
                @Override public void damage(Hit hit) { hit.setDamage(hit.getDamage() + flat + hit.base * mult); }
            };
        });
        register(typeId("attribute"), json -> {
            AttributeBonus bonus = AttributeBonus.parse(json);
            if (bonus.attribute() == null) {
                throw new IllegalArgumentException("attribute effects take an attribute, not a stat");
            }
            Set<EquipmentSlot> slot = slot(GsonHelper.getAsString(json, "slot", "mainhand"));
            AttributeModifier.Operation op = op(bonus.operation());
            return new Bound() {
                @Override public void attributes(AttributeSink sink) { sink.accept(bonus.attribute().value(), bonus.amount(), op, slot); }
            };
        });
        register(typeId("crit_chance"), json -> {
            float chance = fraction(json, "chance");
            return new Bound() {
                @Override public void critRoll(Hit hit, CriticalHitEvent e) {
                    if (!isCrit(e) && fullSwing(e.getEntity()) && hit.random().nextFloat() < chance) {
                        e.setResult(Event.Result.ALLOW);
                        e.setDamageModifier(Math.max(1.5F, e.getDamageModifier()));
                    }
                }
            };
        });
        register(typeId("crit_damage"), json -> {
            float amount = GsonHelper.getAsFloat(json, "amount");
            return new Bound() {
                @Override public void critDamage(Hit hit, CriticalHitEvent e) { e.setDamageModifier(e.getDamageModifier() + amount); }
            };
        });
        register(typeId("knockback"), json -> {
            float strength = GsonHelper.getAsFloat(json, "strength");
            return new Bound() {
                @Override public void post(Hit hit) {
                    Vec3 d = hit.ranged ? hit.direction() : Vec3.ZERO;
                    if (d.lengthSqr() > 0) {
                        hit.other.knockback(strength, -d.x, -d.z);
                        return;
                    }
                    double yaw = Math.toRadians(hit.holder.getYRot());
                    hit.other.knockback(strength, Math.sin(yaw), -Math.cos(yaw));
                }
            };
        });
        register(typeId("apply_effect"), json -> {
            ResourceLocation id = new ResourceLocation(GsonHelper.getAsString(json, "effect"));
            if (!BuiltInRegistries.MOB_EFFECT.containsKey(id)) throw new IllegalArgumentException("unknown effect " + id);
            int duration = GsonHelper.getAsInt(json, "duration", 100);
            int amplifier = GsonHelper.getAsInt(json, "amplifier", 0);
            float chance = GsonHelper.getAsFloat(json, "chance", 1);
            boolean self = target(json);
            return new Bound() {
                @Override public void post(Hit hit) {
                    if (chance >= 1 || hit.random().nextFloat() < chance) {
                        (self ? hit.holder : hit.other).addEffect(new MobEffectInstance(BuiltInRegistries.MOB_EFFECT.get(id), duration, amplifier), hit.holder);
                    }
                }
            };
        });
        register(typeId("sweep"), json -> {
            float ratio = GsonHelper.getAsFloat(json, "ratio");
            return new Bound() {
                @Override public float sweepRatio() { return ratio; }

                @Override public boolean sweep(Hit hit) {
                    return hit.holder instanceof Player p && fullSwing(p) && p.onGround() && !p.isSprinting() && !hit.crit;
                }
            };
        });
        register(typeId("shield_disable"), json -> {
            float seconds = GsonHelper.getAsFloat(json, "seconds");
            return new Bound() {
                @Override public void shieldBlocked(Hit hit) {
                    ServerLevel level = hit.level();
                    LivingEntity blocker = hit.other;
                    ItemStack with = blocker.getUseItem();
                    if (level == null || with.isEmpty()) return;
                    if (blocker instanceof Player p) p.getCooldowns().addCooldown(with.getItem(), Math.round(seconds * 20));
                    blocker.stopUsingItem();
                    level.broadcastEntityEvent(blocker, (byte) 30);
                }
            };
        });
        register(typeId("damage_absorb"), json -> {
            float share = fraction(json, "share");
            boolean durability = GsonHelper.getAsBoolean(json, "durability", true);
            boolean blockingOnly = GsonHelper.getAsBoolean(json, "blocking_only", false);
            return new Bound() {
                @Override public void defend(Hit hit) {
                    if (blockingOnly && !hit.holder.isBlocking()) return;
                    float absorbed = hit.getDamage() * share;
                    hit.setDamage(hit.getDamage() - absorbed);
                    if (durability && absorbed > 0 && hit.weapon.isDamageableItem()) {
                        hit.weapon.hurtAndBreak(Math.max(1, (int) Math.ceil(absorbed)), hit.holder, e -> e.broadcastBreakEvent(EquipmentSlot.MAINHAND));
                    }
                }
            };
        });
        register(typeId("offhand_penalty"), json -> {
            float amount = fraction(json, "amount");
            return new Bound() {
                @Override public void damage(Hit hit) {
                    if (!hit.holder.getOffhandItem().isEmpty()) hit.setDamage(hit.getDamage() * (1 - amount));
                }
            };
        });
        register(typeId("ignite"), json -> {
            float seconds = GsonHelper.getAsFloat(json, "seconds");
            return new Bound() {
                @Override public void post(Hit hit) { hit.other.setRemainingFireTicks(Math.max(hit.other.getRemainingFireTicks(), Math.round(seconds * 20))); }
            };
        });
        register(typeId("heal_on_hit"), json -> {
            float flat = GsonHelper.getAsFloat(json, "amount", 0);
            float share = GsonHelper.getAsFloat(json, "share", 0);
            return new Bound() {
                @Override public void post(Hit hit) { hit.holder.heal(flat + hit.getDamage() * share); }
            };
        });
        register(typeId("iframe_cut"), json -> {
            int ticks = GsonHelper.getAsInt(json, "ticks");
            return new Bound() {
                @Override public void damage(Hit hit) { hit.iframes(ticks); }
            };
        });
        register(typeId("run_function"), json -> {
            ResourceLocation function = fn(GsonHelper.getAsString(json, "function"));
            String as = GsonHelper.getAsString(json, "as", "target");
            if (!as.equals("target") && !as.equals("attacker")) {
                throw new IllegalArgumentException("as must be target or attacker, not " + as);
            }
            boolean onHolder = as.equals("attacker");
            return new Bound() {
                @Override public void post(Hit hit) {
                    ServerLevel level = hit.level();
                    if (level == null) return;
                    MinecraftServer server = level.getServer();
                    LivingEntity who = onHolder ? hit.holder : hit.other;
                    server.getFunctions().get(function).ifPresentOrElse(f -> server.getFunctions().execute(f,
                            who.createCommandSourceStack().withPermission(2).withSuppressedOutput()),
                        () -> LOG.warn("trait function {} not found", function));
                }
            };
        });
    }

    private static boolean target(JsonObject json) {
        String to = GsonHelper.getAsString(json, "to", "target");
        if (!to.equals("target") && !to.equals("self")) {
            throw new IllegalArgumentException("to must be target or self, not " + to);
        }
        return to.equals("self");
    }
}
