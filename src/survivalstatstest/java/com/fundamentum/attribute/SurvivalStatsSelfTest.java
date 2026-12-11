package com.fundamentum.attribute;

import com.fundamentum.survival.Meter;
import com.google.gson.JsonParser;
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
import net.minecraft.core.Holder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The survival stats test, only in {@code gradlew runServer -Psurvivalstatstest} (world under run-survivalstatstest). Checks the
 * hunger a player uses at hunger_efficiency 2, and how meter rules that name thirst_efficiency or
 * temperature_resistance read those stats, against creatures at base values. Writes survivalstatstest-result.txt and stops
 * the server. Log lines start with SURVIVALSTATSTEST.
 */
public final class SurvivalStatsSelfTest {
    private SurvivalStatsSelfTest() { }

    private static final Logger LOG = LoggerFactory.getLogger("Fundamentum");
    private static final BlockPos BASE = new BlockPos(0, 240, 0);
    private static final List<String> LINES = new ArrayList<>();
    private static final double EPS = 1.0E-3;
    private static boolean failed;
    private static int start = -1;

    public static void init() {
        if (System.getProperty("fundamentum.survivalstatstest") == null) return;
        FLife.serverTick(SurvivalStatsSelfTest::tick);
    }

    private static void check(boolean ok, String what) {
        String line = (ok ? "PASS " : "FAIL ") + what;
        if (!ok) failed = true;
        LINES.add(line);
        if (ok) LOG.info("SURVIVALSTATSTEST {}", line);
        else LOG.error("SURVIVALSTATSTEST {}", line);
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
            LOG.error("SURVIVALSTATSTEST threw", e);
            check(false, "threw " + e);
        }
        finish(server, level);
    }

    private static void finish(MinecraftServer server, ServerLevel level) {
        LINES.add(failed ? "RESULT FAIL" : "RESULT PASS");
        LOG.info("SURVIVALSTATSTEST RESULT {}", failed ? "FAIL" : "PASS");
        try {
            Files.write(Path.of("survivalstatstest-result.txt"), LINES);
        } catch (IOException e) {
            LOG.error("SURVIVALSTATSTEST could not write the result file", e);
        }
        force(level, false);
        server.halt(false);
    }

    private static void run(ServerLevel level) {
        Map<String, Holder<Attribute>> stats = new java.util.LinkedHashMap<>();
        stats.put("hunger_efficiency", StatAttributes.HUNGER_EFFICIENCY);
        stats.put("thirst_efficiency", StatAttributes.THIRST_EFFICIENCY);
        stats.put("temperature_resistance", StatAttributes.TEMPERATURE_RESISTANCE);
        LivingEntity probe = husk(level, 40, 0);
        for (Map.Entry<String, Holder<Attribute>> e : stats.entrySet()) {
            boolean ok = e.getValue().isBound() && FVanilla.attribute(probe, FId.of("fundamentum", e.getKey())) != null
                && DefaultAttributes.getSupplier(EntityTypes.ZOMBIE).hasAttribute(e.getValue());
            check(ok, "fundamentum:" + e.getKey() + " is registered and every creature carries it");
        }

        // hunger efficiency: a player at 2 gets half the food exhaustion
        ServerPlayer frugal = FVanilla.fakePlayer(level, "fundamentum_survivalstats");
        ServerPlayer plain = FVanilla.fakePlayer(level, "fundamentum_survivalbase");
        set(frugal, StatAttributes.HUNGER_EFFICIENCY, 2);
        exhaustion(frugal, 0);
        exhaustion(plain, 0);
        frugal.causeFoodExhaustion(2);
        plain.causeFoodExhaustion(2);
        float used = exhaustion(frugal, -1), baseUsed = exhaustion(plain, -1);
        check(near(used, 1) && near(baseUsed, 2), "hunger_efficiency 2 halves the hunger used: " + used + " vs " + baseUsed);
        set(frugal, StatAttributes.HUNGER_EFFICIENCY, 1);

        // meter rules: the "stat" field is read, drains and climate rates follow the named stat
        Meter meter = Meter.parse(FId.of("fundamentum", "survival_stats_test"), JsonParser.parseString(
            "{\"rules\": [{\"amount\": -0.1, \"stat\": \"fundamentum:thirst_efficiency\"}, {\"amount\": -0.1},"
            + " {\"type\": \"climate\", \"value\": \"temperature\", \"rate\": 0.1, \"stat\": \"fundamentum:temperature_resistance\"}]}").getAsJsonObject());
        Meter.Rule thirst = meter.rules().get(0), bare = meter.rules().get(1), climate = meter.rules().get(2);
        check(FId.of("fundamentum", "thirst_efficiency").equals(thirst.stat()) && bare.stat() == null
            && FId.of("fundamentum", "temperature_resistance").equals(climate.stat()), "meter rules read their stat field");

        LivingEntity camel = husk(level, 0, 0), hardy = husk(level, 2, 0), immune = husk(level, 4, 0), plainHusk = husk(level, 6, 0);
        set(camel, StatAttributes.THIRST_EFFICIENCY, 2);
        set(hardy, StatAttributes.TEMPERATURE_RESISTANCE, 0.5);
        set(immune, StatAttributes.TEMPERATURE_RESISTANCE, 1);
        double drain = SurvivalStats.amount(camel, thirst.stat(), thirst.amount());
        check(Math.abs(drain + 0.05) < EPS && Math.abs(SurvivalStats.amount(plainHusk, thirst.stat(), thirst.amount()) + 0.1) < EPS,
            "thirst_efficiency 2 halves a drain that names it: " + drain);
        check(Math.abs(SurvivalStats.amount(camel, bare.stat(), bare.amount()) + 0.1) < EPS, "a rule that names no stat keeps its drain");
        check(Math.abs(SurvivalStats.amount(camel, thirst.stat(), 0.5) - 0.5) < EPS, "thirst_efficiency leaves fills alone");
        double half = SurvivalStats.rate(hardy, climate.stat(), climate.rate()), none = SurvivalStats.rate(immune, climate.stat(), climate.rate());
        check(Math.abs(half - 0.05) < EPS && none == 0 && Math.abs(SurvivalStats.rate(plainHusk, climate.stat(), climate.rate()) - 0.1) < EPS,
            "temperature_resistance slows a climate rule that names it: " + half + ", " + none);
    }

    /** The food exhaustion of a player (FoodData has no getter here), set first when {@code to} is 0 or more. */
    private static float exhaustion(ServerPlayer p, float to) {
        try {
            java.lang.reflect.Field f = net.minecraft.world.food.FoodData.class.getDeclaredField("exhaustionLevel");
            f.setAccessible(true);
            if (to >= 0) f.setFloat(p.getFoodData(), to);
            return f.getFloat(p.getFoodData());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean near(float a, float b) {
        return Math.abs(a - b) < EPS;
    }

    private static float loss(LivingEntity e) {
        return e.getMaxHealth() - e.getHealth();
    }

    private static void set(LivingEntity e, Holder<Attribute> stat, double value) {
        e.getAttribute(stat).setBaseValue(value);
    }

    private static LivingEntity husk(ServerLevel level, int x, int z) {
        LivingEntity e = FVanilla.create(EntityTypes.HUSK, level);
        e.snapTo(BASE.getX() + x + 0.5, BASE.getY(), BASE.getZ() + z + 0.5, 0.0F, 0.0F);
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
