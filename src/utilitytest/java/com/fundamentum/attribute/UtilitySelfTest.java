package com.fundamentum.attribute;

import com.fundamentum.port.FId;
import com.fundamentum.port.FLife;
import com.fundamentum.port.FVanilla;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The utility stats test, only in {@code gradlew runServer -Putilitytest} (world under run-utilitytest). Checks luck_loot on
 * a player's luck, that the fishing_luck hook is on fishing, fortune_bonus on diamond ore drops, xp_cost_reduction on an
 * anvil and the enchanting table, and durability_saving on wear, against players and creatures at base values. Writes
 * utilitytest-result.txt and stops the server. Log lines start with UTILITYTEST.
 */
public final class UtilitySelfTest {
    private UtilitySelfTest() { }

    private static final Logger LOG = LoggerFactory.getLogger("Fundamentum");
    private static final BlockPos BASE = new BlockPos(0, 240, 0);
    private static final List<String> LINES = new ArrayList<>();
    private static boolean failed;
    private static int start = -1;

    public static void init() {
        if (System.getProperty("fundamentum.utilitytest") == null) return;
        FLife.serverTick(UtilitySelfTest::tick);
    }

    private static void check(boolean ok, String what) {
        String line = (ok ? "PASS " : "FAIL ") + what;
        if (!ok) failed = true;
        LINES.add(line);
        if (ok) LOG.info("UTILITYTEST {}", line);
        else LOG.error("UTILITYTEST {}", line);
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
            LOG.error("UTILITYTEST threw", e);
            check(false, "threw " + e);
        }
        finish(server, level);
    }

    private static void finish(MinecraftServer server, ServerLevel level) {
        LINES.add(failed ? "RESULT FAIL" : "RESULT PASS");
        LOG.info("UTILITYTEST RESULT {}", failed ? "FAIL" : "PASS");
        try {
            Files.write(Path.of("utilitytest-result.txt"), LINES);
        } catch (IOException e) {
            LOG.error("UTILITYTEST could not write the result file", e);
        }
        force(level, false);
        server.halt(false);
    }

    private static void run(ServerLevel level) throws ReflectiveOperationException {
        Map<String, Holder<Attribute>> stats = new java.util.LinkedHashMap<>();
        stats.put("luck_loot", StatAttributes.LUCK_LOOT);
        stats.put("fishing_luck", StatAttributes.FISHING_LUCK);
        stats.put("fortune_bonus", StatAttributes.FORTUNE_BONUS);
        stats.put("xp_cost_reduction", StatAttributes.XP_COST_REDUCTION);
        stats.put("durability_saving", StatAttributes.DURABILITY_SAVING);
        LivingEntity probe = husk(level, 40, 0);
        for (Map.Entry<String, Holder<Attribute>> e : stats.entrySet()) {
            boolean ok = e.getValue().isBound() && FVanilla.attribute(probe, FId.of("fundamentum", e.getKey())) != null
                && DefaultAttributes.getSupplier(EntityTypes.ZOMBIE).hasAttribute(e.getValue());
            check(ok, "fundamentum:" + e.getKey() + " is registered and every creature carries it");
        }
        ServerPlayer lucky = FVanilla.fakePlayer(level, "utilitytest_lucky"), plain = FVanilla.fakePlayer(level, "utilitytest_plain");
        try {
            players(level, lucky, plain);
        } finally {
            stats.values().forEach(s -> set(lucky, s, s.value().getDefaultValue()));
        }

        // durability saving: a creature at 1 never wears its sword, one at 0.5 wears it about half the time
        LivingEntity careful = husk(level, 0, 4), halfway = husk(level, 2, 4), rough = husk(level, 4, 4);
        set(careful, StatAttributes.DURABILITY_SAVING, 1);
        set(halfway, StatAttributes.DURABILITY_SAVING, 0.5);
        int kept = wear(level, careful), half = wear(level, halfway), worn = wear(level, rough);
        check(kept == 0 && worn == 100 && half > 20 && half < 80,
            "durability_saving skips wear: " + kept + " at 1, " + half + " at 0.5, " + worn + " at 0 (of 100)");
    }

    private static void players(ServerLevel level, ServerPlayer lucky, ServerPlayer plain) throws ReflectiveOperationException {
        // luck: luck_loot 2 adds 2 to the player's luck
        set(lucky, StatAttributes.LUCK_LOOT, 2);
        check(Math.abs(lucky.getLuck() - 2) < 1.0E-4 && Math.abs(plain.getLuck()) < 1.0E-4,
            "luck_loot 2 adds 2 luck: " + lucky.getLuck() + " vs " + plain.getLuck());

        // fishing luck: the hook is on fishing (its handler is in FishingHook), and the angler's value is what it adds
        boolean hooked = false;
        for (Method m : FishingHook.class.getDeclaredMethods()) {
            hooked |= m.getName().contains("fundamentum$fishingLuck");
        }
        set(lucky, StatAttributes.FISHING_LUCK, 3);
        check(hooked && UtilityStats.fishingLuck(lucky) == 3 && UtilityStats.fishingLuck(plain) == 0,
            "fishing_luck 3 adds 3 luck to the angler's catch: hook on fishing " + hooked);

        // fortune bonus: diamond ore broken by a player at 3 drops more than one diamond a block on average
        set(lucky, StatAttributes.FORTUNE_BONUS, 3);
        int bonus = diamonds(level, lucky), base = diamonds(level, plain);
        check(base == 200 && bonus > 300, "fortune_bonus 3 adds Fortune to ore drops: " + bonus + " vs " + base + " diamonds from 200 ores");

        // xp cost reduction: an anvil cost of 16 is 8 at 0.5; an enchant of 3 levels costs 2
        set(lucky, StatAttributes.XP_COST_REDUCTION, 0.5);
        int cheap = anvilCost(lucky), full = anvilCost(plain);
        check(full == 16 && cheap == 8, "xp_cost_reduction 0.5 halves an anvil cost: " + cheap + " vs " + full);
        lucky.experienceLevel = 30;
        plain.experienceLevel = 30;
        lucky.onEnchantmentPerformed(new ItemStack(Items.BOOK), 3);
        plain.onEnchantmentPerformed(new ItemStack(Items.BOOK), 3);
        check(lucky.experienceLevel == 28 && plain.experienceLevel == 27,
            "xp_cost_reduction 0.5 takes a level off a 3-level enchant: " + lucky.experienceLevel + " vs " + plain.experienceLevel);
    }

    private static int diamonds(ServerLevel level, ServerPlayer breaker) {
        BlockState ore = Blocks.DIAMOND_ORE.defaultBlockState();
        ItemStack pick = new ItemStack(Items.DIAMOND_PICKAXE);
        int total = 0;
        for (int i = 0; i < 200; i++) {
            for (ItemStack drop : Block.getDrops(ore, level, BASE, null, breaker, pick)) {
                if (drop.is(Items.DIAMOND)) total += drop.getCount();
            }
        }
        return total;
    }

    /** The anvil cost of renaming a sword whose earlier work costs 15 levels. */
    private static int anvilCost(ServerPlayer player) {
        AnvilMenu menu = new AnvilMenu(0, player.getInventory());
        ItemStack sword = new ItemStack(Items.IRON_SWORD);
        sword.set(DataComponents.REPAIR_COST, 15);
        menu.getSlot(0).set(sword);
        menu.setItemName("utility");
        return menu.getCost();
    }

    private static int wear(ServerLevel level, LivingEntity holder) {
        ItemStack sword = new ItemStack(Items.IRON_SWORD);
        for (int i = 0; i < 100; i++) {
            sword.hurtAndBreak(1, level, holder, item -> { });
        }
        return sword.getDamageValue();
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
