package com.fundamentum.ball;

import com.fundamentum.data.DataTable;
import com.fundamentum.data.DataTables;
import com.fundamentum.port.FId;
import com.fundamentum.port.FLevelData;
import com.fundamentum.whip.WhipVec;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.jetbrains.annotations.Nullable;

/**
 * Physics balls: the {@link PhysicsBall} entity, its definitions, goals and events.
 * <ul>
 * <li><b>Balls:</b> {@code data/<ns>/fundamentum/balls/<name>.json}, keyed by file id (see {@link BallDef} for the
 * fields), laid over code defaults from {@link #register}. Synced to clients.</li>
 * <li><b>Goals:</b> {@link #addGoal} adds a ring or gate to a level by id (saved with the level). Blocks named in
 * {@code data/<ns>/fundamentum/ball_goal_blocks/<name>.json} are rings wherever they stand, with no code.</li>
 * <li><b>Events:</b> {@link #listen} gets hits, bounces, goals and lost balls.</li>
 * </ul>
 */
public final class PhysicsBalls {
    private PhysicsBalls() { }

    /** Ball definitions by id. */
    public static final DataTable<JsonObject> BALLS = DataTables
        .registerJson(new ResourceLocation("fundamentum", "balls"), "fundamentum/balls")
        .synced()
        .onLoad(t -> reload());

    /**
     * Goal blocks: {@code "block"} (an id) or {@code "tag"}, {@code "radius"} (default 1), {@code "axis"} ("x", "y", "z"
     * or "auto" to read the block's facing or axis, the default), {@code "offset"} along the facing (default 0),
     * {@code "rim"} and {@code "depth"} for a solid rim around the hole (default none; depth defaults to rim),
     * {@code "direction"} ("both", the default, "along" or "against" the facing) and {@code "balls"}, the ball ids it
     * counts (default every ball). The goal id is the entry id, then {@code @x,y,z}.
     */
    public static final DataTable<JsonObject> GOAL_BLOCKS = DataTables
        .registerJson(new ResourceLocation("fundamentum", "ball_goal_blocks"), "fundamentum/ball_goal_blocks")
        .onLoad(t -> reloadGoalBlocks());

    private static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, "fundamentum");
    /** The ball entity; what kind of ball it is comes from its ball id. */
    public static final RegistryObject<EntityType<PhysicsBall>> PHYSICS_BALL = ENTITIES.register("physics_ball",
        () -> EntityType.Builder.<PhysicsBall>of(PhysicsBall::new, MobCategory.MISC).sized(0.5F, 0.5F).fireImmune()
            .clientTrackingRange(8).updateInterval(1).build("physics_ball"));

    private static final Map<ResourceLocation, BallDef> REGISTERED = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, BallDef> RESOLVED = new ConcurrentHashMap<>();
    private static volatile int generation;
    private static final List<BallListener> LISTENERS = new CopyOnWriteArrayList<>();

    private record GoalBlock(String id, @Nullable Block block, @Nullable TagKey<Block> tag, double radius, String axis,
                             double offset, double rim, double depth, int direction, List<String> balls) { }
    private static volatile List<GoalBlock> goalBlocks = List.of();
    private static volatile double goalBlockReach = 0;
    private static volatile boolean goalBlockRims = false;

    /** Goals added in code, per level: goal id to its JSON (see {@link BallGoal#toJson}). */
    static final FLevelData<Map<String, String>> GOALS = FLevelData.of(FId.of("fundamentum", "ball_goals"),
        Codec.unboundedMap(Codec.STRING, Codec.STRING), HashMap::new);
    private static final Map<ServerLevel, Map<String, BallGoal>> GOAL_CACHE = Collections.synchronizedMap(new WeakHashMap<>());

    public static void init(IEventBus modBus) {
        ENTITIES.register(modBus);
    }

    // ---- definitions

    /** Code defaults for the ball {@code id}; a data file with the same id lays over them. */
    public static void register(ResourceLocation id, BallDef def) {
        REGISTERED.put(id, def);
        reload();
    }

    /** The definition of ball {@code id}: code defaults, then data, then {@link BallDef#DEFAULT} for what neither sets. */
    public static BallDef def(ResourceLocation id) {
        return RESOLVED.computeIfAbsent(id, k -> {
            BallDef base = REGISTERED.getOrDefault(k, BallDef.DEFAULT);
            JsonObject data = BALLS.raw(k);
            return data == null ? base : com.fundamentum.data.Limits.reading("ball " + k, () -> base.withJson(data));
        });
    }

    /** Goes up by one every time the definitions change, so balls re-read theirs. */
    public static int generation() {
        return generation;
    }

    private static void reload() {
        RESOLVED.clear();
        generation++;
    }

    // ---- spawning and hitting

    /** A new ball of kind {@code id} with its centre at {@code center}, moving at {@code velocity}; it returns to {@code center} when lost. */
    public static PhysicsBall spawn(ServerLevel level, ResourceLocation id, Vec3 center, Vec3 velocity) {
        PhysicsBall ball = new PhysicsBall(PHYSICS_BALL.get(), level);
        ball.setBall(id);
        ball.setCenter(center);
        ball.setHome(center);
        ball.setDeltaMovement(velocity);
        level.addFreshEntity(ball);
        return ball;
    }

    /** {@code hitter} strikes the ball at full strength with its main-hand item (for mobs playing the game). */
    public static void strike(PhysicsBall ball, LivingEntity hitter) {
        ball.strike(hitter, 1);
    }

    // ---- goals

    /** Adds (or replaces) the goal {@code id} in this level; it is saved with the level. */
    public static void addGoal(ServerLevel level, String id, BallGoal goal) {
        GOALS.update(level, m -> {
            Map<String, String> copy = new HashMap<>(m);
            copy.put(id, goal.toJson().toString());
            return copy;
        });
        GOAL_CACHE.remove(level);
    }

    public static void removeGoal(ServerLevel level, String id) {
        GOALS.update(level, m -> {
            Map<String, String> copy = new HashMap<>(m);
            copy.remove(id);
            return copy;
        });
        GOAL_CACHE.remove(level);
    }

    /** The goals added in code in this level, by id. */
    public static Map<String, BallGoal> goals(ServerLevel level) {
        return GOAL_CACHE.computeIfAbsent(level, l -> {
            Map<String, BallGoal> out = new LinkedHashMap<>();
            GOALS.get(l).forEach((id, json) -> {
                try {
                    BallGoal g = BallGoal.fromJson(JsonParser.parseString(json).getAsJsonObject());
                    if (g != null) out.put(id, g);
                } catch (RuntimeException ignored) {
                    // a broken entry counts as no goal
                }
            });
            return out;
        });
    }

    /**
     * A ring of {@code radius} around {@code center}, facing along {@code facing}. Add a solid rim, one counting
     * direction or a ball list with {@link BallGoal.Ring#withRim}, {@link BallGoal.Ring#withDirection} and
     * {@link BallGoal.Ring#withBalls}.
     */
    public static BallGoal.Ring ring(Vec3 center, Vec3 facing, double radius) {
        return new BallGoal.Ring(PhysicsBall.vec(center), PhysicsBall.vec(facing).normalize(new WhipVec(0, 0, 1)), radius);
    }

    /** The gap between posts standing at {@code a} and {@code b}, {@code height} blocks tall. */
    public static BallGoal gate(BlockPos a, BlockPos b, double height) {
        return new BallGoal.Gate(new WhipVec(a.getX(), a.getY(), a.getZ()), new WhipVec(b.getX(), b.getY(), b.getZ()), height);
    }

    static void checkGoals(PhysicsBall ball, WhipVec p0, WhipVec p1) {
        if (!(ball.level() instanceof ServerLevel level) || p0.equals(p1)) return;
        String ballId = ball.ballId().toString();
        for (Map.Entry<String, BallGoal> e : goals(level).entrySet()) {
            if (!e.getValue().counts(ballId)) continue;
            int side = e.getValue().crossed(p0, p1);
            if (side != 0) fireGoal(ball, e.getKey(), side);
        }
        if (goalBlocks.isEmpty()) return;
        goalBlockRings(level, p0, p1, 1, (id, ring) -> {
            if (!ring.counts(ballId)) return;
            int side = ring.crossed(p0, p1);
            if (side != 0) fireGoal(ball, id, side);
        });
    }

    /**
     * The ring rims a ball moving from {@code p0} by about {@code move} this tick could touch: rings added in code and
     * goal blocks with a rim. Every ball bounces off a rim, whichever balls the ring counts.
     */
    static List<BallGoal.Ring> rimsNear(ServerLevel level, WhipVec p0, WhipVec move, double r) {
        List<BallGoal.Ring> out = new ArrayList<>(0);
        WhipVec p1 = p0.add(move);
        double reach = move.length() + r + 1;
        for (BallGoal g : goals(level).values()) {
            if (g instanceof BallGoal.Ring ring && ring.rim() > 0
                && Math.min(ring.center().distanceTo(p0), ring.center().distanceTo(p1)) < ring.reach() + reach) out.add(ring);
        }
        if (goalBlockRims) {
            goalBlockRings(level, p0, p1, r + 1, (id, ring) -> {
                if (ring.rim() > 0) out.add(ring);
            });
        }
        return out;
    }

    /** Every goal block ring within reach of the line from {@code p0} to {@code p1}, grown by {@code margin}. */
    private static void goalBlockRings(ServerLevel level, WhipVec p0, WhipVec p1, double margin,
                                       java.util.function.BiConsumer<String, BallGoal.Ring> found) {
        List<GoalBlock> blocks = goalBlocks;
        if (blocks.isEmpty()) return;
        double m = goalBlockReach + margin;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = (int) Math.floor(Math.min(p0.x(), p1.x()) - m); x <= (int) Math.floor(Math.max(p0.x(), p1.x()) + m); x++) {
            for (int y = (int) Math.floor(Math.min(p0.y(), p1.y()) - m); y <= (int) Math.floor(Math.max(p0.y(), p1.y()) + m); y++) {
                for (int z = (int) Math.floor(Math.min(p0.z(), p1.z()) - m); z <= (int) Math.floor(Math.max(p0.z(), p1.z()) + m); z++) {
                    pos.set(x, y, z);
                    if (!level.hasChunk(x >> 4, z >> 4)) continue;
                    BlockState state = level.getBlockState(pos);
                    if (state.isAir()) continue;
                    for (GoalBlock g : blocks) {
                        if (g.block != null ? !state.is(g.block) : g.tag == null || !state.is(g.tag)) continue;
                        WhipVec facing = facing(state, g.axis);
                        WhipVec center = new WhipVec(x + 0.5, y + 0.5, z + 0.5).addScaled(facing, g.offset);
                        found.accept(g.id + "@" + x + "," + y + "," + z,
                            new BallGoal.Ring(center, facing, g.radius, g.rim, g.depth, g.direction, g.balls));
                    }
                }
            }
        }
    }

    /**
     * The way a goal block faces: its fixed axis, or its facing or axis property. A facing property points the way it
     * names (north is -z); an axis points along +x, +y or +z.
     */
    private static WhipVec facing(BlockState state, String axis) {
        String a = axis;
        if (a.equals("auto")) {
            a = "z";
            for (Property<?> p : state.getProperties()) {
                if (p.getName().equals("facing") || p.getName().equals("axis") || p.getName().equals("horizontal_facing")) {
                    a = String.valueOf(state.getValue(p));
                    break;
                }
            }
        }
        return switch (a) {
            case "x", "east" -> new WhipVec(1, 0, 0);
            case "west" -> new WhipVec(-1, 0, 0);
            case "y", "up" -> new WhipVec(0, 1, 0);
            case "down" -> new WhipVec(0, -1, 0);
            case "north" -> new WhipVec(0, 0, -1);
            default -> new WhipVec(0, 0, 1);
        };
    }

    private static void reloadGoalBlocks() {
        List<GoalBlock> out = new ArrayList<>();
        double reach = 0;
        boolean rims = false;
        for (Map.Entry<ResourceLocation, JsonObject> e : GOAL_BLOCKS.rawEntries().entrySet()) {
            JsonObject o = e.getValue();
            try {
                Block block = null;
                TagKey<Block> tag = null;
                if (o.has("block")) {
                    ResourceLocation id = ResourceLocation.tryParse(o.get("block").getAsString());
                    if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) continue;
                    block = BuiltInRegistries.BLOCK.get(id);
                } else if (o.has("tag")) {
                    ResourceLocation id = ResourceLocation.tryParse(o.get("tag").getAsString().replace("#", ""));
                    if (id == null) continue;
                    tag = TagKey.create(Registries.BLOCK, id);
                } else {
                    continue;
                }
                double radius = goalSize(e.getKey(), o, "radius", 1);
                double offset = goalSize(e.getKey(), o, "offset", 0);
                double rim = Math.max(0, goalSize(e.getKey(), o, "rim", 0));
                double depth = Math.max(0, goalSize(e.getKey(), o, "depth", rim));
                int direction = BallGoal.Ring.direction(o.has("direction") ? o.get("direction").getAsString() : "both");
                List<String> balls = new ArrayList<>();
                if (o.has("balls") && o.get("balls").isJsonArray()) {
                    for (JsonElement b : o.getAsJsonArray("balls")) balls.add(b.getAsString());
                }
                out.add(new GoalBlock(e.getKey().toString(), block, tag, radius,
                    o.has("axis") ? o.get("axis").getAsString() : "auto", offset, rim, depth, direction, List.copyOf(balls)));
                double span = Math.max(radius + rim, depth / 2) + Math.abs(offset);
                reach = Math.max(reach, com.fundamentum.data.Limits.reading("ball goal block " + e.getKey(),
                    () -> com.fundamentum.data.Limits.most("radius + rim + offset", span, 32)));
                rims |= rim > 0;
            } catch (RuntimeException ignored) {
                // a broken entry is skipped
            }
        }
        goalBlocks = List.copyOf(out);
        goalBlockReach = reach;
        goalBlockRims = rims;
    }

    /** A goal block's size in blocks, at most 32: a moving ball looks through every block that far around it. */
    private static double goalSize(ResourceLocation id, JsonObject o, String field, double fallback) {
        if (!o.has(field)) return fallback;
        double v = o.get(field).getAsDouble();
        return Math.max(-32, com.fundamentum.data.Limits.reading("ball goal block " + id, () -> com.fundamentum.data.Limits.most(field, v, 32)));
    }

    // ---- events

    /** Adds a listener for hits, bounces, goals and lost balls (server side). */
    public static void listen(BallListener listener) {
        LISTENERS.add(listener);
    }

    public static void unlisten(BallListener listener) {
        LISTENERS.remove(listener);
    }

    static void fireHit(PhysicsBall ball, Entity hitter, Vec3 change) {
        if (ball.level().isClientSide()) return;
        for (BallListener l : LISTENERS) l.hit(ball, hitter, change);
    }

    static void fireBounce(PhysicsBall ball, Vec3 normal, double speed, @Nullable Entity body) {
        for (BallListener l : LISTENERS) l.bounce(ball, normal, speed, body);
    }

    static void fireGoal(PhysicsBall ball, String goalId, int side) {
        Entity hitter = ball.lastHitter();
        for (BallListener l : LISTENERS) l.goal(ball, hitter, goalId, side);
    }

    static void fireLost(PhysicsBall ball) {
        for (BallListener l : LISTENERS) l.lost(ball);
    }
}
