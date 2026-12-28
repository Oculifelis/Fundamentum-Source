package com.fundamentum.ball;

import com.fundamentum.port.FLife;
import com.fundamentum.port.FVanilla;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The physics ball test, only in {@code gradlew runServer -Pballtest} (world under run-balltest). Checks bounce height,
 * rolling to a stop, hit impulse by item, tag and bare hand (from a player and a mob), a body bounce, ring, gate and
 * goal-block passes (once each, with the goal id and the last hitter, none on a miss), a lost ball going home, setting
 * a ball's speed outright, rings with a rim and one counting direction (in code and as a goal block), and saving a ball
 * and the level's goals. Writes balltest-result.txt and stops the server. Log lines start with BALLTEST.
 */
public final class BallSelfTest {
    private BallSelfTest() { }

    private static final Logger LOG = LoggerFactory.getLogger("Fundamentum");
    private static final ResourceLocation TEST_BALL = ResourceLocation.fromNamespaceAndPath("fundamentum", "test_ball");
    private static final ResourceLocation FLOAT_BALL = ResourceLocation.fromNamespaceAndPath("fundamentum", "test_float");
    private static final int FLOOR = 200;
    /** The test area: every check starts on a clean floor here with nothing else in it. */
    private static final AABB AREA = new AABB(-3, FLOOR - 2, -3, 32, FLOOR + 13, 32);
    private static final List<String> LINES = new ArrayList<>();
    private static final List<String> GOALS = new ArrayList<>();
    private static final List<PhysicsBall> SPAWNED = new ArrayList<>();
    private static int bounces, losts;
    private static boolean failed;
    private static int start = -1, forced = -1;

    public static void init() {
        if (System.getProperty("fundamentum.balltest") == null) return;
        FLife.serverTick(BallSelfTest::tick);
        PhysicsBalls.listen(new BallListener() {
            @Override
            public void bounce(PhysicsBall ball, Vec3 normal, double speed, @Nullable Entity body) {
                bounces++;
            }

            @Override
            public void goal(PhysicsBall ball, @Nullable Entity lastHitter, String goalId, int side) {
                GOALS.add(goalId + " " + side + " " + (lastHitter == null ? "-" : lastHitter.getName().getString()));
            }

            @Override
            public void lost(PhysicsBall ball) {
                losts++;
            }
        });
    }

    private static void check(boolean ok, String what) {
        String line = (ok ? "PASS " : "FAIL ") + what;
        if (!ok) failed = true;
        LINES.add(line);
        if (ok) LOG.info("BALLTEST SELFTEST {}", line);
        else LOG.error("BALLTEST SELFTEST {}", line);
    }

    private static void tick(MinecraftServer server) {
        ServerLevel level = server.overworld();
        int now = server.getTickCount();
        if (start >= 0 || now < 40) return;
        // force the chunks first and give them time to load fully, so creatures there are found
        if (forced < 0) {
            forced = now;
            force(level, true);
            return;
        }
        // a reused world loads its old entities a little later; wait until the whole area is entity-ticking
        if (now < forced + 20 || (now < forced + 600 && !areaReady(level))) return;
        start = now;
        try {
            run(server, level);
        } catch (Throwable e) {
            LOG.error("BALLTEST threw", e);
            check(false, "threw " + e);
        }
        SPAWNED.forEach(Entity::discard);
        LINES.add(failed ? "RESULT FAIL" : "RESULT PASS");
        LOG.info("BALLTEST RESULT {}", failed ? "FAIL" : "PASS");
        try {
            Files.write(Path.of("balltest-result.txt"), LINES);
        } catch (IOException e) {
            LOG.error("BALLTEST could not write the result file", e);
        }
        force(level, false);
        server.halt(false);
    }

    private static boolean areaReady(ServerLevel level) {
        return level.isPositionEntityTicking(new BlockPos(-2, FLOOR, -2)) && level.isPositionEntityTicking(new BlockPos(30, FLOOR, -2))
            && level.isPositionEntityTicking(new BlockPos(-2, FLOOR, 30)) && level.isPositionEntityTicking(new BlockPos(30, FLOOR, 30));
    }

    /** Rebuilds the floor and removes every entity but players from the area. */
    private static void reset(ServerLevel level) {
        level.getEntities((Entity) null, AREA, e -> !(e instanceof Player)).forEach(Entity::discard);
        build(level);
    }

    private static void build(ServerLevel level) {
        for (int x = -2; x <= 30; x++) {
            for (int z = -2; z <= 30; z++) {
                level.setBlock(new BlockPos(x, FLOOR - 1, z), Blocks.STONE.defaultBlockState(), 2);
                for (int y = FLOOR; y < FLOOR + 12; y++) level.setBlock(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState(), 2);
            }
        }
    }

    private static PhysicsBall ball(ServerLevel level, ResourceLocation id, double x, double cy, double z, Vec3 vel) {
        PhysicsBall b = PhysicsBalls.spawn(level, id, new Vec3(x, cy, z), vel);
        SPAWNED.add(b);
        return b;
    }

    private static void ticks(PhysicsBall b, int n) {
        for (int i = 0; i < n && !b.isRemoved(); i++) b.tick();
    }

    private static void run(MinecraftServer server, ServerLevel level) {
        BallDef def = PhysicsBalls.def(TEST_BALL);
        check(def.mass() == 2 && def.hits().size() == 2 && def.radius() == 0.25, "the test ball's data loaded: " + def);
        double r = def.radius();

        // goals an earlier run saved in this world
        PhysicsBalls.removeGoal(level, "test:ring");
        PhysicsBalls.removeGoal(level, "test:gate");
        PhysicsBalls.removeGoal(level, "test:hoop");
        reset(level);
        // bounce: dropped from 5 blocks, it rises again to about bounciness squared of that
        PhysicsBall drop = ball(level, TEST_BALL, 2.5, FLOOR + 5 + r, 2.5, Vec3.ZERO);
        bounces = 0;
        double peak = 0;
        boolean up = false;
        for (int t = 0; t < 200; t++) {
            int before = bounces;
            drop.tick();
            if (bounces > before && !up) {
                up = true;
                continue;
            }
            if (up) {
                peak = Math.max(peak, drop.getY() - FLOOR);
                if (drop.getDeltaMovement().y < 0 && peak > 0) break;
            }
        }
        check(up && Math.abs(peak - 0.36 * 5) < 0.3, "a 5 block drop bounces back up " + peak + " (about 1.8)");

        // rolling: friction on the ground brings it to rest
        reset(level);
        PhysicsBall roll = ball(level, TEST_BALL, 2.5, FLOOR + r, 6.5, new Vec3(0.6, 0, 0));
        int t = 0;
        while (!roll.asleep() && t < 1000) {
            roll.tick();
            t++;
        }
        check(roll.asleep() && roll.getDeltaMovement().length() == 0 && roll.getX() > 4 && Math.abs(roll.getY() - FLOOR) < 0.02,
            "a rolling ball comes to rest on the floor after " + t + " ticks at x " + roll.getX());

        reset(level);
        // hits: bare hand, an item in the tag, an item named (it beats its tag); impulse over mass 2
        ServerPlayer player = FVanilla.fakePlayer(level, "balltest");
        player.moveTo(8.5, FLOOR, 2.5, -90.0F, 0.0F);
        player.setOldPosAndRot();
        PhysicsBall hit = ball(level, TEST_BALL, 10.5, FLOOR + r, 2.5, Vec3.ZERO);
        double bare = strike(hit, player, ItemStack.EMPTY), tagged = strike(hit, player, new ItemStack(Items.BLAZE_ROD)),
            named = strike(hit, player, new ItemStack(Items.STICK));
        check(Math.abs(bare - 0.3) < 1e-6 && Math.abs(tagged - 0.6) < 1e-6 && Math.abs(named - 1.0) < 1e-6,
            "hit impulse by bare hand, tag and item: " + bare + ", " + tagged + ", " + named);
        check(player.getUUID().equals(hit.lastHitterId()), "the striking player is the last hitter");
        hit.setDeltaMovement(Vec3.ZERO);
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        player.attack(hit);
        check(hit.getDeltaMovement().x > 0 && Math.abs(hit.getDeltaMovement().z) < 1e-6, "a player's swing strikes the ball along the look: " + hit.getDeltaMovement());

        // a mob's attack strikes it too
        Zombie zombie = zombie(level, 14.5, 2.5, 0.0F);
        hit.setDeltaMovement(Vec3.ZERO);
        hit.hurt(level.damageSources().mobAttack(zombie), 3);
        check(Math.abs(hit.getDeltaMovement().z - 0.3) < 1e-6 && hit.isAlive() && zombie.getUUID().equals(hit.lastHitterId()),
            "a mob's attack strikes the ball and does it no harm: " + hit.getDeltaMovement());
        hit.discard();

        // body: a ball rolled into a standing zombie bounces back
        reset(level);
        Zombie wall = zombie(level, 20.5, 6.5, 0.0F);
        PhysicsBall body = ball(level, TEST_BALL, 17.5, FLOOR + r, 6.5, new Vec3(0.5, 0, 0));
        bounces = 0;
        check(level.getEntities((Entity) null, wall.getBoundingBox(), e -> e == wall).size() == 1, "the test zombie is in the level");
        ticks(body, 12);
        check(body.getDeltaMovement().x < 0 && body.getX() < wall.getX() - 0.3, "a ball rolled into a body bounces back: " + body.getDeltaMovement());
        body.discard();
        wall.discard();
        zombie.discard();

        // knock: a player's ball shoves a body only where a claim lets the player touch it
        reset(level);
        ResourceLocation heavy = ResourceLocation.fromNamespaceAndPath("fundamentum", "test_heavy");
        PhysicsBalls.register(heavy, BallDef.fromJson(com.google.gson.JsonParser.parseString(
            "{\"gravity\": 0, \"drag\": 0, \"mass\": 2, \"body\": {\"knock\": 1}}").getAsJsonObject()));
        Zombie shoved = zombie(level, 20.5, 6.5, 0.0F);
        Zombie[] refused = {shoved};
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.player.AttackEntityEvent e) -> {
            if (e.getTarget() == refused[0]) e.setCanceled(true);
        });
        PhysicsBall claimed = ball(level, heavy, 17.5, FLOOR + 1, 6.5, new Vec3(0.5, 0, 0));
        claimed.setLastHitter(player);
        ticks(claimed, 12);
        check(claimed.getDeltaMovement().x < 0 && shoved.getDeltaMovement().horizontalDistance() < 1e-6,
            "a player's ball bounces off a claimed body without moving it: " + shoved.getDeltaMovement());
        claimed.discard();
        refused[0] = null;
        PhysicsBall free = ball(level, heavy, 17.5, FLOOR + 1, 6.5, new Vec3(0.5, 0, 0));
        free.setLastHitter(player);
        ticks(free, 12);
        check(shoved.getDeltaMovement().x > 0, "a player's ball shoves a body nothing guards: " + shoved.getDeltaMovement());
        free.discard();
        shoved.discard();

        reset(level);
        // goals: a ring, a gate and a goal block, each passed once; a miss counts nothing
        PhysicsBalls.addGoal(level, "test:ring", PhysicsBalls.ring(new Vec3(10.5, FLOOR + 2, 12.5), new Vec3(0, 0, 1), 0.75));
        PhysicsBalls.addGoal(level, "test:gate", PhysicsBalls.gate(new BlockPos(20, FLOOR, 12), new BlockPos(24, FLOOR, 12), 2));
        level.setBlock(new BlockPos(5, FLOOR + 2, 20), Blocks.LIGHT.defaultBlockState(), 2);
        GOALS.clear();
        PhysicsBall through = ball(level, FLOAT_BALL, 10.5, FLOOR + 2, 9.5, Vec3.ZERO);
        through.kick(new Vec3(0, 0, 0.5), player);
        ticks(through, 14);
        check(GOALS.equals(List.of("test:ring 1 balltest")), "a ball through the ring scores once for its hitter: " + GOALS);
        GOALS.clear();
        PhysicsBall wide = ball(level, FLOAT_BALL, 12.5, FLOOR + 2, 9.5, new Vec3(0, 0, 0.5));
        ticks(wide, 14);
        check(GOALS.isEmpty(), "a ball past the ring scores nothing: " + GOALS);
        GOALS.clear();
        PhysicsBall gate = ball(level, FLOAT_BALL, 22.5, FLOOR + 1, 9.5, new Vec3(0, 0, 0.5));
        ticks(gate, 14);
        check(GOALS.size() == 1 && GOALS.get(0).startsWith("test:gate ") && GOALS.get(0).endsWith(" -"),
            "a ball between the posts scores the gate, with no hitter: " + GOALS);
        GOALS.clear();
        PhysicsBall block = ball(level, FLOAT_BALL, 5.5, FLOOR + 2.5, 17.5, new Vec3(0, 0, 0.5));
        ticks(block, 14);
        check(GOALS.equals(List.of("fundamentum:test_ring@5," + (FLOOR + 2) + ",20 1 -")), "a ball through a goal block scores it: " + GOALS);
        GOALS.clear();
        // a ball of another kind with the same motion: the goal block names only test_float
        ResourceLocation unnamed = ResourceLocation.fromNamespaceAndPath("fundamentum", "test_unnamed");
        PhysicsBalls.register(unnamed, PhysicsBalls.def(FLOAT_BALL));
        PhysicsBall other = ball(level, unnamed, 5.5, FLOOR + 2.5, 17.5, new Vec3(0, 0, 0.5));
        ticks(other, 14);
        check(other.getZ() > 21, "the other ball went through the goal block's spot: " + other.getZ());
        check(GOALS.stream().noneMatch(g -> g.startsWith("fundamentum:test_ring")), "a goal block counts only the balls it names: " + GOALS);

        // lost: below the world it goes back home
        reset(level);
        PhysicsBall lost = ball(level, TEST_BALL, 15.5, FLOOR + 1, 15.5, Vec3.ZERO);
        losts = 0;
        lost.setCenter(new Vec3(15.5, level.getMinBuildHeight() - 100, 15.5));
        lost.tick();
        check(losts == 1 && lost.isAlive() && lost.center().distanceTo(new Vec3(15.5, FLOOR + 1, 15.5)) < 0.5,
            "a ball below the world goes back home: " + lost.center());

        // setting the speed outright: not added to the old speed, wakes a resting ball, names the hitter, capped
        reset(level);
        PhysicsBall set = ball(level, TEST_BALL, 4.5, FLOOR + r, 4.5, Vec3.ZERO);
        ticks(set, 3);
        boolean slept = set.asleep();
        set.kick(new Vec3(0.4, 0, 0), null);
        Vec3 want = new Vec3(-0.1, 0.2, 0.3);
        set.setVelocity(want, player);
        check(slept && !set.asleep() && set.getDeltaMovement().distanceTo(want) < 1e-9 && player.getUUID().equals(set.lastHitterId()),
            "setVelocity sets the speed outright, wakes the ball and names the hitter: " + set.getDeltaMovement());
        set.setVelocity(new Vec3(0, 0, 50), null);
        check(Math.abs(set.getDeltaMovement().length() - def.maxSpeed()) < 1e-9 && player.getUUID().equals(set.lastHitterId()),
            "setVelocity is capped at the top speed and a null hitter keeps the last one: " + set.getDeltaMovement());

        // a ring with a rim, counting only along its facing (+z): through the opening once, not back, not through the rim
        reset(level);
        double hy = FLOOR + 3;
        PhysicsBalls.addGoal(level, "test:hoop", PhysicsBalls.ring(new Vec3(10.5, hy, 12.5), new Vec3(0, 0, 1), 0.5).withRim(0.3, 0.3).withDirection(1));
        GOALS.clear();
        PhysicsBall in = ball(level, FLOAT_BALL, 10.5, hy, 9.5, Vec3.ZERO);
        in.setVelocity(new Vec3(0, 0, 0.5), player);
        ticks(in, 14);
        check(GOALS.equals(List.of("test:hoop 1 balltest")) && in.getZ() > 14, "a ball through the ring's opening scores once along its facing: " + GOALS);
        in.discard();
        GOALS.clear();
        PhysicsBall back = ball(level, FLOAT_BALL, 10.5, hy, 15.5, new Vec3(0, 0, -0.5));
        ticks(back, 14);
        check(GOALS.isEmpty() && back.getZ() < 11, "a pass the wrong way through a one-way ring scores nothing: " + GOALS + " at z " + back.getZ());
        back.discard();
        GOALS.clear();
        bounces = 0;
        PhysicsBall rim = ball(level, FLOAT_BALL, 10.5 + 0.65, hy, 9.5, new Vec3(0, 0, 0.5));
        ticks(rim, 14);
        check(GOALS.isEmpty() && bounces > 0 && rim.getZ() < 12.5 && rim.getDeltaMovement().z < 0,
            "a ball into the rim bounces off and scores nothing: " + GOALS + " at z " + rim.getZ());
        rim.discard();
        PhysicsBalls.removeGoal(level, "test:hoop");

        // the same from data: test_hoop faces +x, counts only against it (-x), and has a rim
        reset(level);
        level.setBlock(new BlockPos(20, FLOOR + 2, 20), Blocks.STRUCTURE_VOID.defaultBlockState(), 2);
        GOALS.clear();
        PhysicsBall west = ball(level, FLOAT_BALL, 23.5, FLOOR + 2.5, 20.5, new Vec3(-0.5, 0, 0));
        ticks(west, 14);
        check(GOALS.equals(List.of("fundamentum:test_hoop@20," + (FLOOR + 2) + ",20 -1 -")), "a ball through a one-way goal block scores its way: " + GOALS);
        GOALS.clear();
        PhysicsBall east = ball(level, FLOAT_BALL, 17.5, FLOOR + 2.5, 20.5, new Vec3(0.5, 0, 0));
        ticks(east, 14);
        check(GOALS.isEmpty() && east.getX() > 21, "the other way through it scores nothing: " + GOALS + " at x " + east.getX());
        GOALS.clear();
        PhysicsBall edge = ball(level, FLOAT_BALL, 23.5, FLOOR + 2.5, 20.5 + 0.65, new Vec3(-0.5, 0, 0));
        ticks(edge, 14);
        check(GOALS.isEmpty() && edge.getX() > 21, "a ball into the goal block's rim bounces off: " + GOALS + " at x " + edge.getX());

        reset(level);
        // saving: the ball keeps its kind, home, last hitter and speed; the level keeps its goals
        PhysicsBall saved = ball(level, TEST_BALL, 25.5, FLOOR + 3, 25.5, new Vec3(0.1, 0.2, -0.3));
        saved.kick(Vec3.ZERO, player);
        CompoundTag tag = FVanilla.saveEntity(saved);
        Entity loaded = FVanilla.loadEntity(tag, level);
        check(loaded instanceof PhysicsBall lb && lb.ballId().equals(TEST_BALL) && player.getUUID().equals(lb.lastHitterId())
            && saved.home() != null && saved.home().equals(lb.home()) && lb.getDeltaMovement().distanceTo(saved.getDeltaMovement()) < 1e-9
            && lb.def().mass() == 2, "a saved ball loads back the same");
        FVanilla.saveWorld(server);
        try {
            Map<String, String> disk = PhysicsBalls.GOALS.readFromDisk(level);
            check(disk != null && disk.containsKey("test:ring") && disk.containsKey("test:gate"), "the level's goals are saved: " + (disk == null ? null : disk.keySet()));
        } catch (IOException e) {
            check(false, "the level's goals could not be read back: " + e);
        }
        PhysicsBalls.removeGoal(level, "test:ring");
        check(!PhysicsBalls.goals(level).containsKey("test:ring") && PhysicsBalls.goals(level).containsKey("test:gate"), "a goal can be removed");
    }

    /** Strikes the resting ball with {@code stack} at full charge and returns the speed it got. */
    private static double strike(PhysicsBall ball, ServerPlayer player, ItemStack stack) {
        ball.setDeltaMovement(Vec3.ZERO);
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        ball.strike(player, 1);
        return ball.getDeltaMovement().length();
    }

    private static Zombie zombie(ServerLevel level, double x, double z, float yaw) {
        Zombie e = FVanilla.create(EntityType.ZOMBIE, level);
        e.moveTo(x, FLOOR, z, yaw, 0.0F);
        e.setOldPosAndRot();
        e.setSilent(true);
        e.setNoAi(true);
        if (e instanceof Mob mob) mob.setPersistenceRequired();
        if (!level.addFreshEntity(e)) LOG.warn("BALLTEST the level refused a test zombie at {} {}", x, z);
        return e;
    }

    private static void force(ServerLevel level, boolean on) {
        for (int cx = -1; cx <= 2; cx++) {
            for (int cz = -1; cz <= 2; cz++) {
                level.setChunkForced(cx, cz, on);
            }
        }
    }
}
