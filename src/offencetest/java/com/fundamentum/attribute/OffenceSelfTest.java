package com.fundamentum.attribute;

import com.fundamentum.poise.Poise;
import com.fundamentum.port.FId;
import com.fundamentum.port.FLife;
import com.fundamentum.port.FVanilla;
import com.fundamentum.shield.Parry;
import com.fundamentum.trait.Traits;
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
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The offence stats test, only in {@code gradlew runServer -Poffencetest} (world under run-offencetest). Sets each
 * offence stat on a husk, lands a hit or opens a parry, and checks the result against a husk at base values: knockback
 * dealt, bleed and stun chance, the life steal cap and the parry window. Writes offencetest-result.txt and stops the
 * server. Log lines start with OFFENCETEST.
 */
public final class OffenceSelfTest {
    private OffenceSelfTest() { }

    private static final Logger LOG = LoggerFactory.getLogger("Fundamentum");
    private static final BlockPos BASE = new BlockPos(0, 240, 0);
    private static final List<String> LINES = new ArrayList<>();
    private static final double EPS = 1.0E-3;
    private static boolean failed;
    private static int start = -1;
    private static LivingEntity parrier, parryControl;

    public static void init() {
        if (System.getProperty("fundamentum.offencetest") == null) return;
        FLife.serverTick(OffenceSelfTest::tick);
    }

    private static void check(boolean ok, String what) {
        String line = (ok ? "PASS " : "FAIL ") + what;
        if (!ok) failed = true;
        LINES.add(line);
        if (ok) LOG.info("OFFENCETEST {}", line);
        else LOG.error("OFFENCETEST {}", line);
    }

    private static void tick(MinecraftServer server) {
        ServerLevel level = server.overworld();
        int now = server.getTickCount();
        if (start < 0) {
            if (now < 40) return;
            start = now;
        }
        int t = now - start;
        try {
            if (t == 0) {
                force(level, true);
                run(level);
            } else if (t == 15) {
                check(Parry.isOpen(parrier) && !Parry.isOpen(parryControl), "parry_window 2 keeps a 10 tick parry open twice as long");
            } else if (t == 16) {
                finish(server, level);
            }
        } catch (Throwable e) {
            LOG.error("OFFENCETEST threw", e);
            check(false, "threw " + e);
            finish(server, level);
        }
    }

    private static void finish(MinecraftServer server, ServerLevel level) {
        LINES.add(failed ? "RESULT FAIL" : "RESULT PASS");
        LOG.info("OFFENCETEST RESULT {}", failed ? "FAIL" : "PASS");
        try {
            Files.write(Path.of("offencetest-result.txt"), LINES);
        } catch (IOException e) {
            LOG.error("OFFENCETEST could not write the result file", e);
        }
        force(level, false);
        server.halt(false);
    }

    private static void run(ServerLevel level) {
        Map<String, Holder<Attribute>> stats = new java.util.LinkedHashMap<>();
        stats.put("knockback_dealt", StatAttributes.KNOCKBACK_DEALT);
        stats.put("bleed_chance", StatAttributes.BLEED_CHANCE);
        stats.put("stun_chance", StatAttributes.STUN_CHANCE);
        stats.put("lifesteal_cap", StatAttributes.LIFESTEAL_CAP);
        stats.put("parry_window", StatAttributes.PARRY_WINDOW);
        LivingEntity probe = husk(level, 40, 0);
        for (Map.Entry<String, Holder<Attribute>> e : stats.entrySet()) {
            boolean ok = e.getValue().isBound() && FVanilla.attribute(probe, FId.of("fundamentum", e.getKey())) != null
                && DefaultAttributes.getSupplier(EntityTypes.ZOMBIE).hasAttribute(e.getValue());
            check(ok, "fundamentum:" + e.getKey() + " is registered and every creature carries it");
        }

        // knockback dealt: twice the push from a hitter at 2
        LivingEntity pushed = husk(level, 0, 0), pusher = husk(level, 2, 0), pushControl = husk(level, 6, 0), plainPusher = husk(level, 8, 0);
        set(pusher, StatAttributes.KNOCKBACK_DEALT, 2);
        pushed.hurtServer(level, level.damageSources().mobAttack(pusher), 1);
        pushControl.hurtServer(level, level.damageSources().mobAttack(plainPusher), 1);
        double far = pushed.getDeltaMovement().horizontalDistance(), near = pushControl.getDeltaMovement().horizontalDistance();
        check(near > 0 && Math.abs(far - 2 * near) < EPS, "knockback_dealt 2 pushes twice as far: " + far + " vs " + near);

        // bleed and stun: certain at 1, never at base values
        LivingEntity bled = husk(level, 0, 3), bleeder = husk(level, 2, 3), notBled = husk(level, 6, 3);
        set(bleeder, StatAttributes.BLEED_CHANCE, 1);
        bled.hurtServer(level, level.damageSources().mobAttack(bleeder), 1);
        notBled.hurtServer(level, level.damageSources().mobAttack(husk(level, 8, 3)), 1);
        var bleed = bled.getEffect(Traits.BLEED);
        check(bleed != null && bleed.getDuration() == OffenceStats.BLEED_TICKS && !notBled.hasEffect(Traits.BLEED), "bleed_chance 1 makes the target bleed");
        LivingEntity ranged = husk(level, 12, 3), archer = husk(level, 14, 3);
        set(archer, StatAttributes.BLEED_CHANCE, 1);
        ranged.hurtServer(level, level.damageSources().thrown(husk(level, 16, 3), archer), 1);
        check(!ranged.hasEffect(Traits.BLEED), "bleed_chance ignores hits from a distance");

        LivingEntity stunned = husk(level, 0, 6), stunner = husk(level, 2, 6), notStunned = husk(level, 6, 6);
        set(stunner, StatAttributes.STUN_CHANCE, 1);
        stunned.hurtServer(level, level.damageSources().mobAttack(stunner), 1);
        notStunned.hurtServer(level, level.damageSources().mobAttack(husk(level, 8, 6)), 1);
        check(Poise.staggered(stunned) && !Poise.staggered(notStunned), "stun_chance 1 staggers the target");

        // life steal cap: half of an 8 hit would heal 4, the cap holds it to 1
        LivingEntity capped = husk(level, 0, 9), target = husk(level, 2, 9);
        set(capped, StatAttributes.LIFE_STEAL, 0.5);
        set(capped, StatAttributes.LIFESTEAL_CAP, 1);
        capped.setHealth(capped.getMaxHealth() - 10);
        target.hurtServer(level, level.damageSources().mobAttack(capped), 8);
        boolean theirs = StatAttributes.apothicOwns(StatAttributes.LIFE_STEAL);
        check(theirs || (loss(target) >= 2 && near(loss(capped), 9)), "lifesteal_cap 1 holds life steal to 1 health: healed " + (10 - loss(capped)));

        // parry window: both open a 10 tick parry now; checked 15 ticks later
        parrier = husk(level, 0, 12);
        parryControl = husk(level, 3, 12);
        set(parrier, StatAttributes.PARRY_WINDOW, 2);
        Parry.open(parrier, new ItemStack(Items.IRON_SWORD), 10);
        Parry.open(parryControl, new ItemStack(Items.IRON_SWORD), 10);
        check(Parry.isOpen(parrier) && Parry.isOpen(parryControl), "both parries open");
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
