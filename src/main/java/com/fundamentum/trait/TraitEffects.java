package com.fundamentum.trait;

import com.fundamentum.attribute.AttributeBonus;
import com.google.gson.JsonObject;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BlocksAttacks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.CriticalHitEvent;
import net.neoforged.neoforge.event.entity.player.SweepAttackEvent;
import org.jspecify.annotations.Nullable;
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
        void accept(Holder<Attribute> attribute, double amount, AttributeModifier.Operation op, EquipmentSlotGroup slot);
    }

    /** A parsed effect. Each method is one moment of a hit; an effect overrides the ones it acts in. */
    public interface Bound {
        /** Weapon attributes. Conditions do not apply here. */
        default void attributes(AttributeSink sink) { }

        /** A player's attack, before the crit is settled. */
        default void critRoll(Hit hit, CriticalHitEvent event) { }

        /** A player's attack that is a crit. */
        default void critDamage(Hit hit, CriticalHitEvent event) { }

        default void sweep(Hit hit, SweepAttackEvent event) { }

        /** The holder's hit, before damage is dealt. */
        default void damage(Hit hit) { }

        /** A hit on the holder, before damage is dealt. */
        default void defend(Hit hit) { }

        /** The holder's hit was blocked by a shield. */
        default void shieldBlocked(Hit hit) { }

        /** After the holder's hit dealt damage. */
        default void post(Hit hit) { }
    }

    private static final Map<Identifier, Type> TYPES = new ConcurrentHashMap<>();

    public static void register(Identifier id, Type type) {
        TYPES.put(id, type);
    }

    public static @Nullable Type get(Identifier id) {
        return TYPES.get(id);
    }

    public static Set<String> types() {
        Set<String> out = new TreeSet<>();
        TYPES.keySet().forEach(k -> out.add(k.toString()));
        return out;
    }

    /** A type id; a bare name means fundamentum. */
    public static Identifier typeId(String name) {
        return name.contains(":") ? Identifier.parse(name) : Identifier.fromNamespaceAndPath("fundamentum", name);
    }

    /**
     * Parses one effect. A type of another namespace that is not registered yet (a script's, say) is looked up again at
     * each hit, so scripts that load after the data still work; an unknown fundamentum or minecraft type throws.
     */
    public static Bound parse(JsonObject json) {
        Identifier id = typeId(GsonHelper.getAsString(json, "type"));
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
        private final Identifier id;
        private final JsonObject json;
        private @Nullable Bound bound;
        private boolean warned;

        Late(Identifier id, JsonObject json) {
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
        @Override public void sweep(Hit hit, SweepAttackEvent e) { Bound b = get(); if (b != null) b.sweep(hit, e); }
        @Override public void damage(Hit hit) { Bound b = get(); if (b != null) b.damage(hit); }
        @Override public void defend(Hit hit) { Bound b = get(); if (b != null) b.defend(hit); }
        @Override public void shieldBlocked(Hit hit) { Bound b = get(); if (b != null) b.shieldBlocked(hit); }
        @Override public void post(Hit hit) { Bound b = get(); if (b != null) b.post(hit); }
    }

    static EquipmentSlotGroup slot(String name) {
        for (EquipmentSlotGroup g : EquipmentSlotGroup.values()) {
            if (g.getSerializedName().equals(name)) {
                return g;
            }
        }
        throw new IllegalArgumentException("unknown slot " + name);
    }

    static AttributeModifier.Operation op(AttributeBonus.Op op) {
        return switch (op) {
            case ADD_VALUE -> AttributeModifier.Operation.ADD_VALUE;
            case ADD_MULTIPLIED_BASE -> AttributeModifier.Operation.ADD_MULTIPLIED_BASE;
            case ADD_MULTIPLIED_TOTAL -> AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL;
        };
    }

    private static float fraction(JsonObject json, String field) {
        float v = GsonHelper.getAsFloat(json, field);
        if (v < 0 || v > 1) {
            throw new IllegalArgumentException(field + " must be between 0 and 1, not " + v);
        }
        return v;
    }

    private static boolean fullSwing(Player p) {
        return p.getAttackStrengthScale(0.5F) > 0.9F;
    }

    private static Identifier fn(String name) {
        return Identifier.parse(name);
    }

    static {
        register(typeId("armour_pierce"), json -> {
            float amount = fraction(json, "amount");
            return new Bound() {
                @Override public void damage(Hit hit) { hit.armour((c, reduction) -> reduction * (1 - amount)); }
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
            EquipmentSlotGroup slot = slot(GsonHelper.getAsString(json, "slot", "mainhand"));
            AttributeModifier.Operation op = op(bonus.operation());
            return new Bound() {
                @Override public void attributes(AttributeSink sink) { sink.accept(bonus.attribute(), bonus.amount(), op, slot); }
            };
        });
        register(typeId("crit_chance"), json -> {
            float chance = fraction(json, "chance");
            return new Bound() {
                @Override public void critRoll(Hit hit, CriticalHitEvent e) {
                    if (!e.isCriticalHit() && fullSwing(e.getEntity()) && hit.random().nextFloat() < chance) {
                        e.setCriticalHit(true);
                        e.setDamageMultiplier(Math.max(1.5F, e.getDamageMultiplier()));
                    }
                }
            };
        });
        register(typeId("crit_damage"), json -> {
            float amount = GsonHelper.getAsFloat(json, "amount");
            return new Bound() {
                @Override public void critDamage(Hit hit, CriticalHitEvent e) { e.setDamageMultiplier(e.getDamageMultiplier() + amount); }
            };
        });
        register(typeId("knockback"), json -> {
            float strength = GsonHelper.getAsFloat(json, "strength");
            return new Bound() {
                @Override public void post(Hit hit) {
                    DamageSource src = hit.source != null ? hit.source : hit.holder.damageSources().mobAttack(hit.holder);
                    Vec3 d = hit.ranged ? hit.direction() : Vec3.ZERO;
                    if (d.lengthSqr() > 0) {
                        hit.other.knockback(strength, -d.x, -d.z, src, hit.getDamage());
                        return;
                    }
                    double yaw = Math.toRadians(hit.holder.getYRot());
                    hit.other.knockback(strength, Math.sin(yaw), -Math.cos(yaw), src, hit.getDamage());
                }
            };
        });
        register(typeId("apply_effect"), json -> {
            Identifier id = Identifier.parse(GsonHelper.getAsString(json, "effect"));
            Holder<MobEffect> effect = BuiltInRegistries.MOB_EFFECT.get(id).<Holder<MobEffect>>map(h -> h)
                .orElseThrow(() -> new IllegalArgumentException("unknown effect " + id));
            int duration = GsonHelper.getAsInt(json, "duration", 100);
            int amplifier = GsonHelper.getAsInt(json, "amplifier", 0);
            float chance = GsonHelper.getAsFloat(json, "chance", 1);
            boolean self = target(json);
            return new Bound() {
                @Override public void post(Hit hit) {
                    if (chance >= 1 || hit.random().nextFloat() < chance) {
                        (self ? hit.holder : hit.other).addEffect(new MobEffectInstance(effect, duration, amplifier), hit.holder);
                    }
                }
            };
        });
        register(typeId("sweep"), json -> {
            float ratio = GsonHelper.getAsFloat(json, "ratio");
            return new Bound() {
                @Override public void attributes(AttributeSink sink) {
                    sink.accept(Attributes.SWEEPING_DAMAGE_RATIO, ratio, AttributeModifier.Operation.ADD_VALUE, EquipmentSlotGroup.MAINHAND);
                }

                @Override public void sweep(Hit hit, SweepAttackEvent e) {
                    Player p = e.getEntity();
                    if (!e.isSweeping() && fullSwing(p) && p.onGround() && !p.isSprinting() && !hit.crit) {
                        e.setSweeping(true);
                    }
                }
            };
        });
        register(typeId("shield_disable"), json -> {
            float seconds = GsonHelper.getAsFloat(json, "seconds");
            return new Bound() {
                @Override public void shieldBlocked(Hit hit) {
                    ServerLevel level = hit.level();
                    LivingEntity blocker = hit.other;
                    ItemStack with = blocker.getItemBlockingWith();
                    if (with == null) with = blocker.getUseItem();
                    BlocksAttacks blocks = with.get(DataComponents.BLOCKS_ATTACKS);
                    if (level != null && blocks != null) {
                        blocks.disable(level, blocker, seconds, with);
                    }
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
                        hit.weapon.hurtAndBreak(Math.max(1, (int) Math.ceil(absorbed)), hit.holder, EquipmentSlot.MAINHAND);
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
                @Override public void post(Hit hit) { hit.other.igniteForSeconds(seconds); }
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
            Identifier function = fn(GsonHelper.getAsString(json, "function"));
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
                            who.createCommandSourceStackForNameResolution(level).withPermission(LevelBasedPermissionSet.GAMEMASTER).withSuppressedOutput()),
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
