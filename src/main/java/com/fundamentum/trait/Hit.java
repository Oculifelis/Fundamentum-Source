package com.fundamentum.trait;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.List;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import org.jetbrains.annotations.Nullable;

/**
 * One hit as trait effects see it. {@link #holder} holds the traited weapon and {@link #other} is the entity on the
 * other side: the target when the holder attacks, the attacker when the holder is hit (damage_absorb). {@link #damage}
 * can be changed only while the hit is still incoming; after the hit it is the damage that was dealt. A ranged hit is
 * one where a projectile or thrown weapon struck: {@link #projectile} is that entity and {@link #weapon} is the item
 * that fired or threw it.
 */
public final class Hit {
    /** Changes how much armour takes off a hit: gets the damage and the reduction armour would make, returns the new reduction. */
    @FunctionalInterface
    public interface ArmourFn {
        float modify(float damage, float reduction);
    }

    public final LivingEntity holder;
    public final LivingEntity other;
    public final ItemStack weapon;
    public final @Nullable DamageSource source;
    public final boolean crit;
    /** The projectile or thrown weapon that struck, or null for a melee hit. */
    public final @Nullable Entity projectile;
    public final boolean ranged;
    /** The damage before any trait changed it. */
    public final float base;
    private float damage;
    private final @Nullable LivingHurtEvent incoming;
    final List<ArmourFn> armour = new ArrayList<>();
    int iframes = -1;

    Hit(LivingEntity holder, LivingEntity other, ItemStack weapon, @Nullable DamageSource source, boolean crit, float damage,
        @Nullable LivingHurtEvent incoming) {
        this(holder, other, weapon, source, projectileOf(source, holder), crit, damage, incoming);
    }

    Hit(LivingEntity holder, LivingEntity other, ItemStack weapon, @Nullable DamageSource source, @Nullable Entity projectile,
        boolean crit, float damage, @Nullable LivingHurtEvent incoming) {
        this.holder = holder;
        this.other = other;
        this.weapon = weapon;
        this.source = source;
        this.projectile = projectile;
        this.ranged = projectile != null;
        this.crit = crit;
        this.base = damage;
        this.damage = damage;
        this.incoming = incoming;
    }

    /**
     * A hit for code that runs its own trait effects and wants their conditions checked (see {@link Trait.Effect#test}).
     * The hit is ranged when the source's direct entity is not the holder. Its damage cannot be changed.
     */
    public static Hit of(LivingEntity holder, LivingEntity other, ItemStack weapon, @Nullable DamageSource source, boolean crit, float damage) {
        return new Hit(holder, other, weapon, source, crit, damage, null);
    }

    static @Nullable Entity projectileOf(@Nullable DamageSource source, LivingEntity holder) {
        if (source == null) return null;
        Entity direct = source.getDirectEntity();
        return direct != null && direct != holder ? direct : null;
    }

    public LivingEntity getHolder() { return this.holder; }

    public LivingEntity getAttacker() { return this.holder; }

    public LivingEntity getTarget() { return this.other; }

    public ItemStack getWeapon() { return this.weapon; }

    public boolean isCrit() { return this.crit; }

    public boolean isRanged() { return this.ranged; }

    public @Nullable Entity getProjectile() { return this.projectile; }

    /**
     * The hit's weapon kind as a TraitRules bit: melee without a projectile, ranged when a bow, crossbow or other
     * launcher fired it, else thrown.
     */
    public int kind() {
        return TraitRules.kindOf(this.projectile != null, this.weapon.getItem() instanceof ProjectileWeaponItem);
    }

    /** "melee", "thrown" or "ranged". */
    public String getWeaponKind() { return TraitRules.kindName(kind()); }

    /**
     * The flat direction the hit travels: the projectile's flight for a ranged hit, else from the holder to the other
     * entity. Zero when it cannot be told.
     */
    public Vec3 direction() {
        Vec3 d = Vec3.ZERO;
        if (this.projectile != null) {
            Vec3 v = this.projectile.getDeltaMovement();
            d = new Vec3(v.x, 0, v.z);
            if (d.lengthSqr() < 1.0E-6) {
                Vec3 to = this.other.position().subtract(this.projectile.position());
                d = new Vec3(to.x, 0, to.z);
            }
        } else {
            Vec3 to = this.other.position().subtract(this.holder.position());
            d = new Vec3(to.x, 0, to.z);
        }
        return d.lengthSqr() < 1.0E-6 ? Vec3.ZERO : d.normalize();
    }

    public float getDamage() { return this.damage; }

    /** Sets the damage. Only works while the hit is incoming (the "damage" phase). */
    public void setDamage(float damage) {
        if (this.incoming != null) {
            this.damage = Math.max(0, damage);
        }
    }

    public boolean incoming() {
        return this.incoming != null;
    }

    /** Changes how much armour takes off this hit. */
    public void armour(ArmourFn fn) {
        if (this.incoming != null) {
            this.armour.add(fn);
        }
    }

    /** Sets the invulnerability ticks the hit entity gets afterwards. */
    public void iframes(int ticks) {
        if (this.incoming != null) {
            this.iframes = Math.max(0, ticks);
        }
    }

    public RandomSource random() {
        return this.holder.getRandom();
    }

    public @Nullable ServerLevel level() {
        return this.holder.level() instanceof ServerLevel s ? s : null;
    }
}
