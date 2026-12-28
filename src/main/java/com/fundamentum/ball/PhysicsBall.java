package com.fundamentum.ball;

import com.fundamentum.weapon.ClaimCheck;
import com.fundamentum.whip.WhipVec;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * A physics ball ({@code fundamentum:physics_ball}): rolls, bounces and flies by its {@link BallDef}, which it reads by
 * id from {@code data/<ns>/fundamentum/balls}. The server runs the motion ({@link BallSim}) and the client runs the same
 * block motion between position updates, so the ball looks smooth. It cannot be hurt: a swing or a mob's attack strikes
 * it, a projectile pushes it, bodies and raised shields bounce it. The entity's position is the bottom of the ball; the
 * physics works on its centre.
 */
public class PhysicsBall extends Entity {
    private static final EntityDataAccessor<String> BALL = SynchedEntityData.defineId(PhysicsBall.class, EntityDataSerializers.STRING);
    /** The ball a bare {@code /summon} makes. */
    public static final ResourceLocation DEFAULT_BALL = new ResourceLocation("fundamentum", "ball");

    private final BallSim sim = new BallSim(WhipVec.ZERO, WhipVec.ZERO);
    private BallDef def = BallDef.DEFAULT;
    private String defFor = "";
    private int defGeneration = -1;
    private @Nullable UUID lastHitter;
    /** The last hitter itself while it is known, so hitters that are not in the level (fake players) still count. */
    private @Nullable Entity lastHitterRef;
    private @Nullable Vec3 home;
    private @Nullable Vec3 lastGround;
    private int quietTicks;

    /** Client only: the rolling angle (radians) now and a tick ago, and the heading it rolls along (degrees). */
    public float roll, rollO, rollYaw;

    public PhysicsBall(EntityType<? extends PhysicsBall> type, Level level) {
        super(type, level);
    }

    @Override
    protected void defineSynchedData() {
        this.entityData.define(BALL, DEFAULT_BALL.toString());
    }

    // ---- what kind of ball

    public ResourceLocation ballId() {
        ResourceLocation id = ResourceLocation.tryParse(this.entityData.get(BALL));
        return id == null ? DEFAULT_BALL : id;
    }

    public void setBall(ResourceLocation id) {
        this.entityData.set(BALL, id.toString());
        refreshDimensions();
    }

    /** The definition this ball moves by (data laid over code, re-read after a datapack reload). */
    public BallDef def() {
        String id = this.entityData.get(BALL);
        if (!id.equals(this.defFor) || this.defGeneration != PhysicsBalls.generation()) {
            this.def = PhysicsBalls.def(ballId());
            this.defFor = id;
            this.defGeneration = PhysicsBalls.generation();
        }
        return this.def;
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> accessor) {
        super.onSyncedDataUpdated(accessor);
        if (BALL.equals(accessor)) refreshDimensions();
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        float d = (float) (def().radius() * 2);
        return EntityDimensions.scalable(d, d);
    }

    /** The centre of the ball. */
    public Vec3 center() {
        return position().add(0, def().radius(), 0);
    }

    /** Puts the ball's centre here. */
    public void setCenter(Vec3 c) {
        setPos(c.x, c.y - def().radius(), c.z);
    }

    /** Where a lost ball goes back to (its centre), or null for none. */
    public @Nullable Vec3 home() {
        return this.home;
    }

    public void setHome(@Nullable Vec3 center) {
        this.home = center;
    }

    /** Who last struck or pushed the ball, or null. */
    public @Nullable UUID lastHitterId() {
        return this.lastHitter;
    }

    public @Nullable Entity lastHitter() {
        if (this.lastHitter == null) return null;
        Entity e = this.lastHitterRef;
        if (e != null && !e.isRemoved() && this.lastHitter.equals(e.getUUID())) return e;
        return level() instanceof ServerLevel sl ? sl.getEntity(this.lastHitter) : null;
    }

    public void setLastHitter(@Nullable Entity e) {
        this.lastHitter = e == null ? null : e.getUUID();
        this.lastHitterRef = e;
    }

    /** Whether the ball has come to rest and stopped simulating. */
    public boolean asleep() {
        return this.sim.asleep;
    }

    // ---- motion

    @Override
    public void tick() {
        super.tick();
        if (isRemoved()) return;
        boolean server = !level().isClientSide();
        if (server && isInLava()) {
            lose();
            return;
        }
        BallDef d = def();
        double r = d.radius();
        Vec3 c0 = center();
        this.sim.pos = vec(c0);
        this.sim.vel = vec(getDeltaMovement());
        if (this.sim.vel.lengthSqr() > 0) this.sim.asleep = false;
        WhipVec p0 = this.sim.pos;
        List<BallGoal.Ring> rims = level() instanceof ServerLevel sl ? PhysicsBalls.rimsNear(sl, p0, this.sim.vel, r) : List.of();
        List<BallSim.Contact> contacts = this.sim.step(d, this::boxes, isInWater(), rims);
        boolean struck = server && collideBodies(d, p0);
        setPos(this.sim.pos.x(), this.sim.pos.y() - r, this.sim.pos.z());
        setDeltaMovement(mc(this.sim.vel));
        setOnGround(this.sim.onGround);
        if (this.sim.onGround) this.lastGround = position();
        if (server) {
            for (BallSim.Contact c : contacts) PhysicsBalls.fireBounce(this, mc(c.normal()), c.speed(), null);
            PhysicsBalls.checkGoals(this, p0, this.sim.pos);
            // the client predicts gravity and drag itself: send the speed when something else changed it, and now and then
            if (!contacts.isEmpty() || struck || !this.sim.asleep && ++this.quietTicks >= 10) {
                this.hasImpulse = true;
                this.quietTicks = 0;
            }
        } else {
            WhipVec moved = this.sim.pos.sub(vec(c0));
            double flat = Math.sqrt(moved.x() * moved.x() + moved.z() * moved.z());
            this.rollO = this.roll;
            if (flat > 1e-4) {
                this.rollYaw = (float) Math.toDegrees(Math.atan2(moved.x(), moved.z()));
                this.roll += (float) (flat / r);
            }
        }
    }

    /** The solid block boxes in a region, for {@link BallSim}. Unloaded chunks count as solid. */
    private void boxes(double x0, double y0, double z0, double x1, double y1, double z1, List<double[]> out) {
        Level level = level();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        CollisionContext ctx = CollisionContext.of(this);
        for (int x = (int) Math.floor(x0); x <= (int) Math.floor(x1); x++) {
            for (int y = (int) Math.floor(y0); y <= (int) Math.floor(y1); y++) {
                for (int z = (int) Math.floor(z0); z <= (int) Math.floor(z1); z++) {
                    m.set(x, y, z);
                    if (!level.hasChunk(x >> 4, z >> 4)) {
                        out.add(new double[] {x, y, z, x + 1, y + 1, z + 1});
                        continue;
                    }
                    BlockState state = level.getBlockState(m);
                    if (state.isAir()) continue;
                    VoxelShape shape = state.getCollisionShape(level, m, ctx);
                    if (shape.isEmpty()) continue;
                    for (AABB b : shape.toAabbs()) {
                        out.add(new double[] {b.minX + x, b.minY + y, b.minZ + z, b.maxX + x, b.maxY + y, b.maxZ + z});
                    }
                }
            }
        }
    }

    /**
     * Sweeps the ball's move this tick against creatures' boxes and bounces off the first it meets: off a raised shield
     * facing the ball with the shield's bounce and push, otherwise off the body, carrying some of the body's own movement.
     * Returns true when it met one.
     */
    private boolean collideBodies(BallDef d, WhipVec p0) {
        double r = d.radius();
        WhipVec p1 = this.sim.pos;
        AABB area = new AABB(Math.min(p0.x(), p1.x()), Math.min(p0.y(), p1.y()), Math.min(p0.z(), p1.z()),
            Math.max(p0.x(), p1.x()), Math.max(p0.y(), p1.y()), Math.max(p0.z(), p1.z())).inflate(r + 0.1);
        Entity best = null;
        BallSim.Sweep bestHit = null;
        double[] bestBox = null;
        for (Entity e : level().getEntities(this, area, e -> e instanceof LivingEntity && e.isAlive() && !e.isSpectator())) {
            AABB bb = e.getBoundingBox();
            double[] box = {bb.minX, bb.minY, bb.minZ, bb.maxX, bb.maxY, bb.maxZ};
            BallSim.Sweep hit = BallSim.sweep(p0, p1, r, box);
            if (hit != null && (bestHit == null || hit.t() < bestHit.t())) {
                best = e;
                bestHit = hit;
                bestBox = box;
            }
        }
        if (best == null) return false;
        WhipVec n = bestHit.normal();
        this.sim.pos = BallSim.pushOut(p0.lerp(p1, bestHit.t()), r, bestBox, n);
        WhipVec bodyVel = vec(best.position().subtract(best.xo, best.yo, best.zo));
        LivingEntity body = (LivingEntity) best;
        Vec3 look = body.getLookAngle();
        boolean shield = body.isBlocking() && look.dot(mc(this.sim.pos).subtract(body.getEyePosition())) > 0;
        double speed;
        if (shield) {
            speed = this.sim.bounceOff(n, bodyVel, d.shield().bounciness(), 1, d);
            this.sim.push(vec(look).scale(d.shield().impulse() / d.mass()), d);
            setLastHitter(body);
        } else {
            speed = this.sim.bounceOff(n, bodyVel, d.body().bounciness(), d.body().push(), d);
            if (speed > 0 && d.body().knock() > 0 && ClaimCheck.mayTouch(lastHitter(), body)) {
                Vec3 knock = mc(n.scale(-d.body().knock() * speed * d.mass()));
                body.push(knock.x, knock.y, knock.z);
                body.hurtMarked = true;
            }
            if (speed > 0 && bodyVel.dot(n) < 0) setLastHitter(body);
        }
        if (speed > 0) PhysicsBalls.fireBounce(this, mc(n), speed, body);
        return true;
    }

    // ---- being hit

    /**
     * {@code hitter} strikes the ball with its main-hand item: the ball's speed toward the hitter is cancelled, then it
     * takes the item's hit along the hitter's look, times {@code strength} (0 to 1, a player's swing charge).
     */
    public void strike(LivingEntity hitter, float strength) {
        BallDef d = def();
        ItemStack stack = hitter.getMainHandItem();
        String item = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        BallDef.Hit hit = d.hitFor(item, tag -> {
            ResourceLocation id = ResourceLocation.tryParse(tag);
            return id != null && stack.is(TagKey.create(Registries.ITEM, id));
        });
        WhipVec look = vec(hitter.getLookAngle()).normalize(WhipVec.UP);
        WhipVec v = vec(getDeltaMovement());
        double into = v.dot(look);
        if (into < 0) v = v.sub(look.scale(into));
        WhipVec dv = look.scale(hit.impulse() * strength / d.mass()).add(new WhipVec(0, hit.lift() * strength / d.mass(), 0));
        Vec3 before = getDeltaMovement();
        this.sim.vel = v;
        this.sim.push(dv, d);
        setDeltaMovement(mc(this.sim.vel));
        setLastHitter(hitter);
        this.hasImpulse = true;
        PhysicsBalls.fireHit(this, hitter, getDeltaMovement().subtract(before));
    }

    /** Adds a change of speed (blocks a tick, already divided by the mass) from {@code by} (may be null). */
    public void kick(Vec3 change, @Nullable Entity by) {
        this.sim.vel = vec(getDeltaMovement());
        this.sim.push(vec(change), def());
        setDeltaMovement(mc(this.sim.vel));
        this.hasImpulse = true;
        if (by != null) {
            setLastHitter(by);
            PhysicsBalls.fireHit(this, by, change);
        }
    }

    /**
     * Sets the ball's speed outright (blocks a tick, capped at the definition's {@code max_speed}), from {@code by}
     * (may be null). Like {@link #kick}, it wakes a resting ball, and a non-null {@code by} becomes the last hitter and
     * fires {@link BallListener#hit} with the change of speed; a null {@code by} leaves the last hitter as it was.
     */
    public void setVelocity(Vec3 velocity, @Nullable Entity by) {
        Vec3 before = getDeltaMovement();
        this.sim.vel = BallSim.cap(vec(velocity), def().maxSpeed());
        this.sim.asleep = false;
        setDeltaMovement(mc(this.sim.vel));
        this.hasImpulse = true;
        if (by != null) {
            setLastHitter(by);
            PhysicsBalls.fireHit(this, by, getDeltaMovement().subtract(before));
        }
    }

    @Override
    public boolean skipAttackInteraction(Entity attacker) {
        // a player's swing: strike instead of hurting, scaled by the swing charge
        if (!level().isClientSide() && attacker instanceof Player player) {
            float charge = player.getAttackStrengthScale(0.5F);
            player.resetAttackStrengthTicker();
            strike(player, charge);
        }
        return true;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (level().isClientSide()) return false;
        Entity direct = source.getDirectEntity();
        if (direct instanceof Projectile p) {
            Entity owner = p.getOwner();
            kick(p.getDeltaMovement().scale(def().projectile() / def().mass()), owner != null ? owner : p);
        } else if (direct instanceof LivingEntity hitter) {
            strike(hitter, hitter instanceof Player pl ? pl.getAttackStrengthScale(0.5F) : 1);
        }
        return false;
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        BallDef d = def();
        if (!d.pickup() || hand != InteractionHand.MAIN_HAND || !player.isSecondaryUseActive() || !player.getMainHandItem().isEmpty()) {
            return InteractionResult.PASS;
        }
        ItemStack stack = itemStack();
        if (stack.isEmpty()) return InteractionResult.PASS;
        if (!level().isClientSide()) {
            player.setItemInHand(hand, stack);
            discard();
        }
        return InteractionResult.SUCCESS;
    }

    /** The ball as an item (empty when its definition names none). */
    public ItemStack itemStack() {
        ResourceLocation id = ResourceLocation.tryParse(def().item());
        if (id == null || def().item().isEmpty()) return ItemStack.EMPTY;
        Item item = BuiltInRegistries.ITEM.get(id);
        return item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
    }

    // ---- lost balls

    @Override
    protected void onBelowWorld() {
        if (level().isClientSide()) return;
        lose();
    }

    private void lose() {
        PhysicsBalls.fireLost(this);
        if (isRemoved()) return;
        BallDef.Lost rule = def().lost();
        if (rule == BallDef.Lost.RETURN && this.home != null) {
            setCenter(this.home);
            setDeltaMovement(Vec3.ZERO);
            clearFire();
            this.sim.asleep = false;
            this.hasImpulse = true;
            return;
        }
        if (rule != BallDef.Lost.REMOVE) {
            ItemStack stack = itemStack();
            Vec3 at = this.lastGround != null ? this.lastGround : this.home;
            if (!stack.isEmpty() && at != null) {
                ItemEntity drop = new ItemEntity(level(), at.x, at.y + 0.25, at.z, stack);
                level().addFreshEntity(drop);
            }
        }
        discard();
    }

    // ---- entity settings

    @Override
    public boolean isPickable() {
        return !isRemoved();
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean isPushedByFluid() {
        return false;
    }

    @Override
    public ItemStack getPickResult() {
        ItemStack s = itemStack();
        return s.isEmpty() ? null : s;
    }

    // ---- saving

    @Override
    protected void addAdditionalSaveData(CompoundTag output) {
        output.putString("ball", this.entityData.get(BALL));
        if (this.lastHitter != null) output.putString("last_hitter", this.lastHitter.toString());
        if (this.home != null) {
            output.putDouble("home_x", this.home.x);
            output.putDouble("home_y", this.home.y);
            output.putDouble("home_z", this.home.z);
        }
        output.putBoolean("asleep", this.sim.asleep);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag input) {
        ResourceLocation id = ResourceLocation.tryParse(input.contains("ball") ? input.getString("ball") : DEFAULT_BALL.toString());
        setBall(id == null ? DEFAULT_BALL : id);
        String hitter = input.getString("last_hitter");
        try {
            this.lastHitter = hitter.isEmpty() ? null : UUID.fromString(hitter);
        } catch (IllegalArgumentException e) {
            this.lastHitter = null;
        }
        double hy = input.contains("home_y") ? input.getDouble("home_y") : Double.NaN;
        this.home = Double.isNaN(hy) ? null : new Vec3(input.getDouble("home_x"), hy, input.getDouble("home_z"));
        this.sim.asleep = input.getBoolean("asleep");
    }

    static WhipVec vec(Vec3 v) {
        return new WhipVec(v.x, v.y, v.z);
    }

    static Vec3 mc(WhipVec v) {
        return new Vec3(v.x(), v.y(), v.z());
    }
}
