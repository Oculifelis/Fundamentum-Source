package com.fundamentum.attribute;

import com.fundamentum.port.FId;
import com.fundamentum.port.FLife;
import com.fundamentum.port.FVanilla;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.registries.RegistryObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The movement stats test, only in {@code gradlew runServer -Pmovementtest} (world under run-movementtest). Checks that
 * fundamentum:swim_speed is Forge's swim speed, that climb_speed 2 doubles the speed of climbing a vine, and the movement
 * speed of sprinting creatures at sprint_speed 2, against creatures at base values. Writes movementtest-result.txt and stops
 * the server. Log lines start with MOVEMENTTEST.
 */
public final class MovementSelfTest {
    private MovementSelfTest() { }

    private static final Logger LOG = LoggerFactory.getLogger("Fundamentum");
    private static final BlockPos BASE = new BlockPos(0, 240, 0);
    private static final List<String> LINES = new ArrayList<>();
    private static final double EPS = 1.0E-3;
    private static boolean failed;
    private static int start = -1;

    public static void init() {
        if (System.getProperty("fundamentum.movementtest") == null) return;
        FLife.serverTick(MovementSelfTest::tick);
    }

    private static void check(boolean ok, String what) {
        String line = (ok ? "PASS " : "FAIL ") + what;
        if (!ok) failed = true;
        LINES.add(line);
        if (ok) LOG.info("MOVEMENTTEST {}", line);
        else LOG.error("MOVEMENTTEST {}", line);
    }

    private static void tick(MinecraftServer server) {
        ServerLevel level = server.overworld();
        int now = server.getTickCount();
        if (start >= 0 || now < 40) return;
        start = now;
        try {
            force(level, true);
            run(level);
        } catch (Throwable e) {
            LOG.error("MOVEMENTTEST threw", e);
            check(false, "threw " + e);
        }
        finish(server, level);
    }

    private static void finish(MinecraftServer server, ServerLevel level) {
        LINES.add(failed ? "RESULT FAIL" : "RESULT PASS");
        LOG.info("MOVEMENTTEST RESULT {}", failed ? "FAIL" : "PASS");
        try {
            Files.write(Path.of("movementtest-result.txt"), LINES);
        } catch (IOException e) {
            LOG.error("MOVEMENTTEST could not write the result file", e);
        }
        force(level, false);
        server.halt(false);
    }

    private static void run(ServerLevel level) {
        Map<String, RegistryObject<Attribute>> stats = new java.util.LinkedHashMap<>();
        stats.put("climb_speed", StatAttributes.CLIMB_SPEED);
        stats.put("sprint_speed", StatAttributes.SPRINT_SPEED);
        LivingEntity probe = husk(level, 40, 0);
        for (Map.Entry<String, RegistryObject<Attribute>> e : stats.entrySet()) {
            boolean ok = e.getValue().isPresent() && FVanilla.attribute(probe, FId.of("fundamentum", e.getKey())) != null
                && DefaultAttributes.getSupplier(EntityType.ZOMBIE).hasAttribute(e.getValue().get());
            check(ok, "fundamentum:" + e.getKey() + " is registered and every creature carries it");
        }

        // swim speed: our name is Forge's stat
        check(StatAttributes.SWIM_SPEED.get() == ForgeMod.SWIM_SPEED.get()
            && FVanilla.attribute(probe, FId.of("fundamentum", "swim_speed")) == probe.getAttribute(ForgeMod.SWIM_SPEED.get())
            && probe.getAttribute(ForgeMod.SWIM_SPEED.get()) != null, "fundamentum:swim_speed is Forge's swim speed");

        // climb speed: one step up a vine at climb_speed 2 is twice the base step
        double base = climbStep(level, 0, 1), fast = climbStep(level, 3, 2);
        check(base > 0.1 && Math.abs(fast / base - 2) < 0.01, "climb_speed 2 doubles the climb up a vine: " + fast + " vs " + base);

        // sprint speed: the sprint bonus doubles at 2, and goes when sprinting stops
        LivingEntity runner = husk(level, 6, 4), plain = husk(level, 8, 4);
        set(runner, StatAttributes.SPRINT_SPEED, 2);
        double walk = runner.getAttributeValue(Attributes.MOVEMENT_SPEED);
        runner.setSprinting(true);
        plain.setSprinting(true);
        double run = runner.getAttributeValue(Attributes.MOVEMENT_SPEED), plainRun = plain.getAttributeValue(Attributes.MOVEMENT_SPEED);
        check(Math.abs(run - walk * 1.6) < EPS && Math.abs(plainRun - walk * 1.3) < EPS,
            "sprint_speed 2 doubles the sprint bonus: " + run + " vs " + plainRun + " (walk " + walk + ")");
        runner.setSprinting(false);
        check(Math.abs(runner.getAttributeValue(Attributes.MOVEMENT_SPEED) - walk) < EPS, "the sprint_speed bonus goes when sprinting stops");
    }

    /** Puts a husk at climb_speed {@code climb} in a vine and returns how fast one climbing step moves it up. */
    private static double climbStep(ServerLevel level, int x, double climb) {
        BlockPos pos = BASE.offset(x, 0, 2);
        level.setBlock(pos.north(), Blocks.STONE.defaultBlockState(), 2);
        level.setBlock(pos, Blocks.VINE.defaultBlockState().setValue(VineBlock.NORTH, true), 2);
        LivingEntity e = husk(level, x, 2);
        set(e, StatAttributes.CLIMB_SPEED, climb);
        // a mob set to no-think never moves itself, so this one thinks again for the one step
        if (e instanceof Mob mob) mob.setNoAi(false);
        e.setJumping(true);
        e.setDeltaMovement(Vec3.ZERO);
        e.travel(Vec3.ZERO);
        double up = e.getDeltaMovement().y;
        e.discard();
        return up;
    }

    private static void set(LivingEntity e, RegistryObject<Attribute> stat, double value) {
        e.getAttribute(stat.get()).setBaseValue(value);
    }

    private static LivingEntity husk(ServerLevel level, int x, int z) {
        LivingEntity e = FVanilla.create(EntityType.HUSK, level);
        e.moveTo(BASE.getX() + x + 0.5, BASE.getY(), BASE.getZ() + z + 0.5, 0.0F, 0.0F);
        e.setNoGravity(true);
        e.setSilent(true);
        if (e instanceof Mob mob) {
            mob.setNoAi(true);
            mob.setPersistenceRequired();
        }
        e.setHealth(e.getMaxHealth());
        level.addFreshEntity(e);
        return e;
    }

    private static void force(ServerLevel level, boolean on) {
        for (int cx = -1; cx <= 3; cx++) {
            for (int cz = -1; cz <= 2; cz++) {
                level.setChunkForced(cx, cz, on);
            }
        }
    }
}
