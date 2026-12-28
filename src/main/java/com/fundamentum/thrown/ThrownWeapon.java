package com.fundamentum.thrown;

import com.fundamentum.enchant.FEnchantments;
import com.fundamentum.enchant.WeaponHook;

import com.fundamentum.event.Events;
import com.fundamentum.event.FEvents;
import com.fundamentum.port.FId;
import com.fundamentum.weapon.ClaimCheck;
import com.fundamentum.whip.WhipVec;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.MobType;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import java.util.Map;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * A thrown weapon in flight. The server runs its {@link ThrownFlight} each tick. A returning throw flies home to the
 * thrower and is caught into the slot it left ({@link ThrownWeapons#giveBack}), or drops when the thrower is gone, too
 * far or it times out. Any other throw falls after its last pierce and then sticks in the block it lands on (anyone can
 * walk into it to pick it up), drops as an item, or breaks. Each creature is hit at most once per leg; a hit deals the
 * stats' damage through the item's damage enchantments and is a thrower-class hit (its weapon is the thrown item, which
 * {@code Elements.weapon} reads in place of 1.21's {@code getWeaponItem}).
 * Extend it for your own effects through the hooks ({@link #onThrown}, {@link #flightTick}, {@link #onStrike},
 * {@link #onRicochet}, {@link #onGlance}, {@link #onTurnHome}, {@link #onCaught}, {@link #onFall}, {@link #onLand},
 * {@link #onStick}, {@link #onStickEntity}, {@link #onBreak}) and choose what it chases with {@link #isTarget}; the
 * generic {@link ThrownWeapons#THROWN_WEAPON} is this class as it is. A subclass with its own entity type (see
 * {@link ThrownWeapons#typeBuilder} and {@link ThrownWeapons#drawAsItem}) reloads from a save as itself.
 */
public class ThrownWeapon extends ThrowableItemProjectile {
    /** Furthest the thrower of a returning throw may be before it drops. */
    public static final double LEASH = 64;
    /** How far a ricochet looks for its next enemy by default (a throw's {@code ricochet_reach} sets its own). */
    public static final double RICOCHET_REACH = 8;

    private static final EntityDataAccessor<Boolean> STUCK = SynchedEntityData.defineId(ThrownWeapon.class, EntityDataSerializers.BOOLEAN);
    /** The creature it is stuck in, or -1 (synced, so the client keeps it moving with that creature). */
    private static final EntityDataAccessor<Integer> STUCK_IN = SynchedEntityData.defineId(ThrownWeapon.class, EntityDataSerializers.INT);

    private ThrownFlight flight = new ThrownFlight(ThrownStats.DEFAULT);
    private final Set<Integer> hit = new HashSet<>();
    /** The inventory slot it was thrown from; a returning throw goes back there. */
    public int origin = ThrownWeapons.NO_SLOT;
    /** Whether it can be picked up or caught as an item (false for creative throws: they just vanish). */
    public boolean pickup = true;
    private @Nullable Entity stuckIn;
    private Vec3 stuckOffset = Vec3.ZERO;

    public ThrownWeapon(EntityType<? extends ThrownWeapon> type, Level level) {
        super(type, level);
    }

    /** Sets it off from {@code thrower}'s eyes along their look, with these stats. {@link ThrownWeapons#throwFrom} calls it. */
    public void launch(LivingEntity thrower, ItemStack stack, ThrownStats stats, int slot) {
        setOwner(thrower);
        setItem(stack);
        flight = new ThrownFlight(stats);
        origin = slot;
        setPos(thrower.getX(), thrower.getEyeY() - 0.1, thrower.getZ());
        // Straight along the look at the stat speed. shootFromRotation would add the thrower's own movement, so a
        // running or falling throw would fly faster, slower or off line.
        Vec3 look = thrower.getViewVector(1.0F);
        shoot(look.x, look.y, look.z, (float) stats.throwSpeed(), 0.0F);
    }

    public ThrownFlight flight() {
        return flight;
    }

    public ThrownStats stats() {
        return flight.stats();
    }

    public boolean returning() {
        return flight.returning();
    }

    /** Stuck in a block or a creature (synced, so the client stops its spin). */
    public boolean isStuck() {
        return entityData.get(STUCK);
    }

    /** The id of the creature it is stuck in, or -1 (synced). */
    public int stuckInId() {
        return entityData.get(STUCK_IN);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(STUCK, false);
        entityData.define(STUCK_IN, -1);
    }

    /** Not drawn in its first two ticks close to the camera (as vanilla's thrown items): it would fill the thrower's view. */
    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return (tickCount >= 2 || distance >= 12.25) && super.shouldRenderAtSqrDistance(distance);
    }

    @Override
    protected Item getDefaultItem() {
        return Items.STICK;
    }

    @Override
    protected float getGravity() {
        return 0.0F;
    }

    @Override
    public void tick() {
        if (!level().isClientSide() && level() instanceof ServerLevel level) {
            Entity owner = getOwner();
            if (flight.expired() || stats().returning() && (owner == null || !owner.isAlive() || owner.level() != level
                || owner.distanceToSqr(this) > LEASH * LEASH)) {
                drop(level);
                return;
            }
            if (stuckIn != null) {
                if (stuckIn.isAlive() && !stuckIn.isRemoved() && stuckIn.level() == level) {
                    Vec3 at = stuckIn.position().add(stuckOffset);
                    setPos(at.x, at.y, at.z);
                    setDeltaMovement(Vec3.ZERO);
                    return;
                }
                // the creature it was in died or left: it falls from there
                stuckIn = null;
                entityData.set(STUCK_IN, -1);
                flight.unstick();
                entityData.set(STUCK, false);
            }
            if (flight.stuck()) {
                if (level.noCollision(this, getBoundingBox().inflate(0.06))) {
                    // the block it was in is gone
                    flight.unstick();
                    entityData.set(STUCK, false);
                } else {
                    setDeltaMovement(Vec3.ZERO);
                    return;
                }
            }
            WhipVec home = owner == null ? vec(position()) : vec(owner.getEyePosition());
            WhipVec pos = vec(position());
            if (owner != null && flight.caught(pos, home)) {
                caught(level, owner);
                return;
            }
            boolean wasReturning = flight.returning();
            if (flight.phase() == ThrownFlight.Phase.OUTBOUND && stats().seekReach() > 0) {
                seek(level, owner);
            }
            WhipVec v = flight.tick(pos, vec(getDeltaMovement()), home);
            if (flight.returning() && !wasReturning) {
                hit.clear();
                onTurnHome(level);
            }
            noPhysics = flight.returning();
            setDeltaMovement(v.x(), v.y(), v.z());
            flightTick(level);
        } else if (isStuck() && stuckInId() < 0) {
            return;
        }
        super.tick();
        if (!waterDrag() && isInWater() && !isStuck()) {
            // Undo the water's drag (vanilla keeps 0.8 of the speed a tick in water, 0.99 in air).
            setDeltaMovement(getDeltaMovement().scale(0.99 / 0.8));
        }
    }

    /** False for weapons that fly through water as fast as through air: those tagged {@code #fundamentum:thrown/no_water_drag}. */
    protected boolean waterDrag() {
        return !getItem().is(ThrownWeapons.NO_WATER_DRAG);
    }

    /** The damage of a hit on {@code target}, after enchantments; subclasses may change it. */
    protected float strikeDamage(ServerLevel level, Entity target, float damage) {
        return damage;
    }

    @Override
    protected boolean canHitEntity(Entity target) {
        return super.canHitEntity(target) && target != getOwner() && !hit.contains(target.getId()) && flight.canHit();
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        Entity target = result.getEntity();
        if (!(level() instanceof ServerLevel level) || hit.contains(target.getId()) || !flight.canHit()) {
            return;
        }
        hit.add(target.getId());
        Entity owner = getOwner();
        if (!ClaimCheck.mayHit(owner, target)) {
            return; // claimed or protected: it flies on through
        }
        DamageSource source = damageSources().thrown(this, owner == null ? this : owner);
        ItemStack weapon = getItem();
        MobType type = target instanceof LivingEntity living ? living.getMobType() : MobType.UNDEFINED;
        float damage = (float) flight.hitDamage() + EnchantmentHelper.getDamageBonus(weapon, type);
        Runnable accepted = () -> { };
        if (owner instanceof LivingEntity user) {
            WeaponHook fired = FEnchantments.fireHit(new WeaponHook("on_thrown_hit", level, user, weapon, target).damage(damage)
                .mode(flight.returning() ? "return" : "out"));
            damage = fired.damage;
            accepted = fired::landed;
        }
        damage = strikeDamage(level, target, damage);
        // fundamentum:thrown_weapon_hit, cancelled: no damage
        boolean struck = !FEvents.post(new Events.ThrownWeaponHit(owner instanceof LivingEntity thrower ? thrower : null, target, weapon));
        boolean hurt = struck && ClaimCheck.strike(target, source, damage, accepted) == ClaimCheck.Answer.HURT;
        if (hurt) {
            postAttack(target, owner, weapon);
        }
        onStrike(level, target, hurt);
        ThrownFlight.HitResult then = flight.onHit();
        if (then == ThrownFlight.HitResult.RICOCHET) {
            LivingEntity next = nextEnemy(level, owner);
            if (next != null) {
                Vec3 to = next.getBoundingBox().getCenter().subtract(position());
                flight.ricochet(to.length());
                setDeltaMovement(to.normalize().scale(flight.ricochetSpeed(getDeltaMovement().length())));
                onRicochet(level, next);
            } else {
                then = flight.noRicochetTarget();
            }
        }
        switch (then) {
            case TURN_HOME -> {
                hit.clear();
                hit.add(target.getId());
                onTurnHome(level);
            }
            case FALL -> {
                if (stats().sticksInEntity() && hurt && target.isAlive()) {
                    stickIn(level, target);
                } else {
                    setDeltaMovement(getDeltaMovement().scale(ThrownFlight.DEFLECT));
                    onFall(level, target);
                }
            }
            case BREAK -> breakApart(level);
            default -> { }
        }
    }

    /**
     * The thrown item's after-hit enchantment effects, as 1.21 runs them with the item as the source: the target's own
     * (Thorns) and the weapon's (Bane of Arthropods' slowness, Fire Aspect's burn). 1.20.1's helper reads the attacker's
     * held item instead, which no longer holds this weapon, so they are run from the thrown stack here.
     */
    protected void postAttack(Entity target, @Nullable Entity owner, ItemStack weapon) {
        LivingEntity attacker = owner instanceof LivingEntity living ? living : null;
        if (target instanceof LivingEntity victim && attacker != null) {
            EnchantmentHelper.doPostHurtEffects(victim, attacker);
        }
        if (attacker != null) {
            for (Map.Entry<Enchantment, Integer> e : EnchantmentHelper.getEnchantments(weapon).entrySet()) {
                e.getKey().doPostAttack(attacker, target, e.getValue());
            }
        }
        int fire = EnchantmentHelper.getItemEnchantmentLevel(Enchantments.FIRE_ASPECT, weapon);
        if (fire > 0) {
            target.setSecondsOnFire(4 * fire);
        }
    }

    /**
     * Whether it may chase or ricochet to {@code e} ({@link #seek} and {@link #nextEnemy} both ask): by default a living
     * enemy that is not the thrower. Creatures already hit this leg are left out before this is asked.
     */
    protected boolean isTarget(Entity e) {
        return e instanceof LivingEntity living && living.isAlive() && e != getOwner() && e instanceof Enemy;
    }

    /** Turns the outbound heading part of the way toward the nearest target within its seek reach (a shulker bullet's chase). */
    protected void seek(ServerLevel level, @Nullable Entity owner) {
        double reach = stats().seekReach();
        LivingEntity best = null;
        double bestD = reach * reach;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(reach),
            e -> !hit.contains(e.getId()) && isTarget(e))) {
            double d = e.distanceToSqr(this);
            if (d < bestD) {
                bestD = d;
                best = e;
            }
        }
        Vec3 move = getDeltaMovement();
        if (best == null || move.lengthSqr() < 1.0E-6) {
            return;
        }
        Vec3 to = best.getBoundingBox().getCenter().subtract(position()).normalize();
        Vec3 dir = move.normalize();
        setDeltaMovement(dir.add(to.subtract(dir).scale(stats().seekRate())).normalize().scale(move.length()));
    }

    /** The nearest target ({@link #isTarget}) in ricochet reach not yet hit this leg, or null. */
    protected @Nullable LivingEntity nextEnemy(ServerLevel level, @Nullable Entity owner) {
        LivingEntity best = null;
        double bestD = Double.MAX_VALUE;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(flight.ricochetReach()),
            e -> !hit.contains(e.getId()) && isTarget(e))) {
            double d = e.distanceToSqr(this);
            if (d < bestD) {
                bestD = d;
                best = e;
            }
        }
        return best;
    }

    @Override
    protected void onHitBlock(BlockHitResult result) {
        super.onHitBlock(result);
        if (!(level() instanceof ServerLevel level)) {
            return;
        }
        switch (flight.onBlock()) {
            case GLANCE -> {
                Direction face = result.getDirection();
                WhipVec v = ThrownFlight.reflect(vec(getDeltaMovement()), new WhipVec(face.getStepX(), face.getStepY(), face.getStepZ()));
                double k = flight.glanceSpeed();
                setDeltaMovement(v.x() * k, v.y() * k, v.z() * k);
                onGlance(level, result);
            }
            case TURN_HOME -> {
                hit.clear();
                onTurnHome(level);
            }
            case STICK -> {
                onLand(level, result);
                Vec3 move = getDeltaMovement();
                if (move.lengthSqr() > 1.0E-6) {
                    setYRot((float) (Mth.atan2(move.x, move.z) * (180.0 / Math.PI)));
                    setXRot((float) (Mth.atan2(move.y, move.horizontalDistance()) * (180.0 / Math.PI)));
                }
                Vec3 at = result.getLocation().subtract(move.normalize().scale(0.05));
                setPos(at.x, at.y, at.z);
                setDeltaMovement(Vec3.ZERO);
                entityData.set(STUCK, true);
                onStick(level, result);
            }
            case DROP -> {
                onLand(level, result);
                drop(level);
            }
            case BREAK -> breakApart(level);
            case NONE -> { }
        }
    }

    /** Sticks it in {@code target} where it is: it moves with the creature and falls when that creature dies. */
    protected void stickIn(ServerLevel level, Entity target) {
        flight.stickInCreature();
        stuckIn = target;
        stuckOffset = position().subtract(target.position());
        setDeltaMovement(Vec3.ZERO);
        entityData.set(STUCK, true);
        entityData.set(STUCK_IN, target.getId());
        onStickEntity(level, target);
    }

    /** A stuck or spent throw is picked up by the player who walks into it (not while it is stuck in a creature). */
    @Override
    public void playerTouch(Player player) {
        if (level().isClientSide() || stuckIn != null || !(flight.stuck() || flight.phase() == ThrownFlight.Phase.FALLING && onGround())) {
            return;
        }
        if (!pickup) {
            discard();
        } else if (player.getInventory().add(getItem().copy())) {
            player.take(this, 1);
            discard();
        }
    }

    // hooks for subclasses (all server side)

    /** Just thrown (it is in the level). Plays the throw sound. */
    public void onThrown(ServerLevel level) {
        if (getOwner() instanceof LivingEntity thrower) {
            ThrownWeapons.throwSound(level, thrower);
        }
    }

    /** Every server tick in flight, after the flight has moved on: trails, sounds, effects on the ground below. */
    protected void flightTick(ServerLevel level) {
        if (stats().returning() && !stats().returns().silentReturn() && tickCount % 4 == 0) {
            level.playSound(null, blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 0.4F, 1.6F);
        }
    }

    /** A creature was struck ({@code hurt}: whether the damage went through). */
    protected void onStrike(ServerLevel level, Entity target, boolean hurt) { }

    /** A ricochet just aimed it at {@code next}. */
    protected void onRicochet(ServerLevel level, LivingEntity next) { }

    /** It glanced off a block. */
    protected void onGlance(ServerLevel level, BlockHitResult result) { }

    /** A returning throw just turned home. */
    protected void onTurnHome(ServerLevel level) { }

    /** A throw that does not come back spent its pierce on {@code target} and is falling from it. */
    protected void onFall(ServerLevel level, Entity target) { }

    /** A throw that does not come back came down on a block: about to stick in it or drop. */
    protected void onLand(ServerLevel level, BlockHitResult result) { }

    /** It just stuck in a creature ({@code "sticks_in_entity"}). Plays the trident's hit. */
    protected void onStickEntity(ServerLevel level, Entity target) {
        level.playSound(null, blockPosition(), SoundEvents.TRIDENT_HIT, SoundSource.PLAYERS, 0.8F, 1.2F);
    }

    /** It just stuck in a block. Plays the trident's thunk. */
    protected void onStick(ServerLevel level, BlockHitResult result) {
        level.playSound(null, blockPosition(), SoundEvents.TRIDENT_HIT_GROUND, SoundSource.PLAYERS, 0.8F, 1.2F);
    }

    /** It is breaking on a hit (before it is removed): a molotov's fire, a bomb's blast. Shows the item's pieces. */
    protected void onBreak(ServerLevel level) {
        level.sendParticles(new ItemParticleOption(ParticleTypes.ITEM, getItem()), getX(), getY(), getZ(), 8, 0.1, 0.1, 0.1, 0.08);
        level.playSound(null, blockPosition(), SoundEvents.ITEM_BREAK, SoundSource.PLAYERS, 0.8F, 1.0F);
    }

    /** A returning throw was caught (before it is removed). */
    protected void onCaught(ServerLevel level, Entity owner) {
        level.playSound(null, owner.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.5F, 1.2F);
    }

    /** Home: into the slot it left (or the first free one); dropped at the thrower's feet when the inventory is full. */
    protected void caught(ServerLevel level, Entity owner) {
        if (!(owner instanceof Player player) || !pickup || player.getAbilities().instabuild || ThrownWeapons.giveBack(player, getItem(), origin)) {
            onCaught(level, owner);
            discard();
        } else {
            drop(level);
        }
    }

    /** Drops it as an item where it is (creative throws just vanish). */
    protected void drop(ServerLevel level) {
        if (pickup) {
            level.addFreshEntity(new ItemEntity(level, getX(), getY(), getZ(), getItem()));
        }
        discard();
    }

    /** Breaks it: {@link #onBreak}, then gone. */
    protected void breakApart(ServerLevel level) {
        onBreak(level);
        discard();
    }

    @Override
    public void addAdditionalSaveData(CompoundTag output) {
        super.addAdditionalSaveData(output);
        // stuck in a creature does not survive a reload: it falls from where it was
        output.putString("flight", stuckIn != null ? ThrownFlight.Phase.FALLING.name() : flight.phase().name());
        output.putInt("age", flight.age());
        output.putInt("origin", origin);
        output.putBoolean("pickup", pickup);
        output.putDouble("travelled", flight.travelled());
        output.putInt("pierced", flight.pierced());
        output.putInt("bounces_used", flight.bouncesUsed());
        output.putInt("home_ticks", flight.homeTicks());
        output.putInt("glances_used", flight.glancesUsed());
        output.putInt("ricochets_used", flight.ricochetsUsed());
        output.putString("stats", stats().toJson().toString());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag input) {
        super.readAdditionalSaveData(input);
        String json = input.getString("stats");
        ThrownStats stats = ThrownWeapons.stats(getItem(), null);
        if (!json.isEmpty()) {
            stats = stats.withJson(parse(json));
        }
        flight = new ThrownFlight(stats);
        flight.restore(input.getString("flight"), input.getDouble("travelled"), input.getInt("pierced"),
            input.getInt("bounces_used"), input.getInt("age"), input.getInt("home_ticks"),
            input.getInt("glances_used"), input.getInt("ricochets_used"));
        origin = input.contains("origin") ? input.getInt("origin") : ThrownWeapons.NO_SLOT;
        pickup = !input.contains("pickup") || input.getBoolean("pickup");
        entityData.set(STUCK, flight.stuck());
    }

    private static JsonObject parse(String json) {
        try {
            return JsonParser.parseString(json).getAsJsonObject();
        } catch (RuntimeException e) {
            return new JsonObject();
        }
    }

    protected static WhipVec vec(Vec3 v) {
        return new WhipVec(v.x, v.y, v.z);
    }
}
