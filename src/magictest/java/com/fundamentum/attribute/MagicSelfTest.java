package com.fundamentum.attribute;

import com.fundamentum.mana.Mana;
import com.fundamentum.mana.ManaSource;
import com.fundamentum.port.FId;
import com.fundamentum.port.FLife;
import com.fundamentum.port.FVanilla;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraftforge.registries.RegistryObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The magic stats test, only in {@code gradlew runServer -Pmagictest} (world under run-magictest). Sets each magic stat on
 * a husk and checks magic hits, mana costs through a test pool, helpful effect times, summon health and the values spell
 * mods read, against a husk at base values. Writes magictest-result.txt and stops the server. Log lines start with
 * MAGICTEST.
 */
public final class MagicSelfTest {
    private MagicSelfTest() { }

    private static final Logger LOG = LoggerFactory.getLogger("Fundamentum");
    private static final BlockPos BASE = new BlockPos(0, 240, 0);
    private static final List<String> LINES = new ArrayList<>();
    private static final double EPS = 1.0E-3;
    private static boolean failed;
    private static int start = -1;
    private static final Map<LivingEntity, Double> POOL = new WeakHashMap<>();
    private static final ResourceLocation POOL_ID = FId.of("fundamentum", "magictest_pool").vanilla();

    public static void init() {
        if (System.getProperty("fundamentum.magictest") == null) return;
        FLife.serverTick(MagicSelfTest::tick);
    }

    private static void check(boolean ok, String what) {
        String line = (ok ? "PASS " : "FAIL ") + what;
        if (!ok) failed = true;
        LINES.add(line);
        if (ok) LOG.info("MAGICTEST {}", line);
        else LOG.error("MAGICTEST {}", line);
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
            LOG.error("MAGICTEST threw", e);
            check(false, "threw " + e);
        }
        finish(server, level);
    }

    private static void finish(MinecraftServer server, ServerLevel level) {
        Mana.unregister(POOL_ID);
        LINES.add(failed ? "RESULT FAIL" : "RESULT PASS");
        LOG.info("MAGICTEST RESULT {}", failed ? "FAIL" : "PASS");
        try {
            Files.write(Path.of("magictest-result.txt"), LINES);
        } catch (IOException e) {
            LOG.error("MAGICTEST could not write the result file", e);
        }
        force(level, false);
        server.halt(false);
    }

    private static void run(ServerLevel level) {
        Map<String, RegistryObject<Attribute>> stats = new java.util.LinkedHashMap<>();
        stats.put("magic_damage", StatAttributes.MAGIC_DAMAGE);
        stats.put("spell_cost", StatAttributes.SPELL_COST);
        stats.put("cast_speed", StatAttributes.CAST_SPEED);
        stats.put("max_mana", StatAttributes.MAX_MANA);
        stats.put("potion_duration", StatAttributes.POTION_DURATION);
        stats.put("summon_health", StatAttributes.SUMMON_HEALTH);
        stats.put("minion_duration", StatAttributes.MINION_DURATION);
        LivingEntity probe = husk(level, 40, 0);
        for (Map.Entry<String, RegistryObject<Attribute>> e : stats.entrySet()) {
            boolean ok = e.getValue().isPresent() && FVanilla.attribute(probe, FId.of("fundamentum", e.getKey())) != null
                && DefaultAttributes.getSupplier(EntityType.ZOMBIE).hasAttribute(e.getValue().get());
            check(ok, "fundamentum:" + e.getKey() + " is registered and every creature carries it");
        }

        // magic damage: a caster at 2 doubles its magic hits, not its plain ones
        LivingEntity hexed = husk(level, 0, 0), caster = husk(level, 2, 0), hexControl = husk(level, 6, 0), plainCaster = husk(level, 8, 0);
        LivingEntity punched = husk(level, 12, 0);
        set(caster, StatAttributes.MAGIC_DAMAGE, 2);
        hexed.hurt(level.damageSources().indirectMagic(caster, caster), 4);
        hexControl.hurt(level.damageSources().indirectMagic(plainCaster, plainCaster), 4);
        punched.hurt(level.damageSources().mobAttack(caster), 2);
        check(near(loss(hexed), 8) && near(loss(hexControl), 4), "magic_damage 2 doubles a magic hit: " + loss(hexed) + " vs " + loss(hexControl));
        check(loss(punched) > 0 && loss(punched) <= 2 + EPS, "magic_damage leaves plain hits alone: " + loss(punched));

        // spell cost, through a test mana pool of 20
        Mana.register(new ManaSource() {
            public ResourceLocation id() { return POOL_ID; }
            public int priority() { return 1000; }
            public boolean handles(LivingEntity e) { return POOL.containsKey(e); }
            public double get(LivingEntity e) { return POOL.getOrDefault(e, 0.0); }
            public double max(LivingEntity e) { return 20; }
            public boolean spend(LivingEntity e, double amount) { POOL.put(e, get(e) - amount); return true; }
            public double restore(LivingEntity e, double amount) { POOL.put(e, get(e) + amount); return amount; }
        });
        LivingEntity thrifty = husk(level, 0, 3), wasteful = husk(level, 2, 3), plainMage = husk(level, 4, 3);
        POOL.put(thrifty, 20.0);
        POOL.put(wasteful, 20.0);
        POOL.put(plainMage, 20.0);
        set(thrifty, StatAttributes.SPELL_COST, 0.5);
        set(wasteful, StatAttributes.SPELL_COST, 2);
        boolean thriftyCan = Mana.canSpend(thrifty, 30), thriftySpent = Mana.spend(thrifty, 10);
        boolean wastefulCan = Mana.canSpend(wasteful, 15), wastefulSpent = Mana.spend(wasteful, 5);
        Mana.spend(plainMage, 5);
        check(thriftyCan && thriftySpent && near(POOL.get(thrifty).floatValue(), 15), "spell_cost 0.5 halves what a spell takes: " + POOL.get(thrifty));
        check(!wastefulCan && wastefulSpent && near(POOL.get(wasteful).floatValue(), 10), "spell_cost 2 doubles what a spell takes: " + POOL.get(wasteful));
        check(near(POOL.get(plainMage).floatValue(), 15), "at base values a spell takes its own cost");

        // values that spell mods and pools read
        LivingEntity quick = husk(level, 6, 3);
        set(quick, StatAttributes.CAST_SPEED, 2);
        set(quick, StatAttributes.MAX_MANA, 50);
        check(MagicStats.castTicks(quick, 20) == 10 && MagicStats.castTicks(plainMage, 20) == 20, "cast_speed 2 halves a cast: " + MagicStats.castTicks(quick, 20));
        check(MagicStats.bonusMana(quick) == 50 && MagicStats.bonusMana(plainMage) == 0, "max_mana gives its value to mana pools");

        // potion duration: helpful effects only
        LivingEntity lasting = husk(level, 0, 6), shortLived = husk(level, 2, 6), plainDrinker = husk(level, 4, 6);
        set(lasting, StatAttributes.POTION_DURATION, 2);
        set(shortLived, StatAttributes.POTION_DURATION, 0.5);
        for (LivingEntity e : List.of(lasting, shortLived, plainDrinker)) {
            FVanilla.addEffect(e, speed(), 100, 0);
            FVanilla.addEffect(e, slowness(), 100, 0);
        }
        check(duration(lasting, speed()) == 200 && duration(shortLived, speed()) == 50 && duration(plainDrinker, speed()) == 100,
            "potion_duration scales a helpful effect: " + duration(lasting, speed()) + ", " + duration(shortLived, speed()));
        check(duration(lasting, slowness()) == 100 && duration(shortLived, slowness()) == 100, "potion_duration leaves harmful effects alone");

        // summon health: a summon of a player at 2 has twice the max health
        LivingEntity summoner = husk(level, 0, 9), summon = husk(level, 2, 9), plainSummon = husk(level, 4, 9);
        set(summoner, StatAttributes.SUMMON_HEALTH, 2);
        double before = summon.getAttributeBaseValue(Attributes.MAX_HEALTH);
        MagicStats.scaleSummon(summon, summoner);
        MagicStats.scaleSummon(plainSummon, plainMage);
        check(near(summon.getMaxHealth(), (float) before * 2) && near(plainSummon.getMaxHealth(), (float) before),
            "summon_health 2 doubles a summon's max health: " + summon.getMaxHealth());

        // minion duration: a player at 2 keeps timed summons and sentries twice as long; no timer stays no timer
        set(summoner, StatAttributes.MINION_DURATION, 2);
        check(MagicStats.lifetime(summoner, 100) == 200 && MagicStats.lifetime(plainMage, 100) == 100 && MagicStats.lifetime(summoner, 0) == 0,
            "minion_duration 2 doubles a timed summon's time: " + MagicStats.lifetime(summoner, 100));
        summon.getPersistentData().putLong("fundamentum:summon_expires", 50);
        check(!com.fundamentum.summon.Summons.expired(plainSummon, 1000) && !com.fundamentum.summon.Summons.expired(summon, 49)
            && com.fundamentum.summon.Summons.expired(summon, 50), "a timed minion goes when its time runs out, an untimed one never");
    }

    private static MobEffect slowness() {
        return MobEffects.MOVEMENT_SLOWDOWN;
    }

    private static MobEffect speed() {
        return MobEffects.MOVEMENT_SPEED;
    }

    private static int duration(LivingEntity e, MobEffect effect) {
        MobEffectInstance i = e.getEffect(effect);
        return i == null ? -1 : i.getDuration();
    }

    private static boolean near(float a, float b) {
        return Math.abs(a - b) < EPS;
    }

    private static float loss(LivingEntity e) {
        return e.getMaxHealth() - e.getHealth();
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
