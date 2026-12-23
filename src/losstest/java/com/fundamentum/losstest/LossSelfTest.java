package com.fundamentum.losstest;

import com.fundamentum.port.FLife;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Items that must never be copied, kept for free or deleted, only in {@code gradlew runServer -Plosstest} (world under
 * run-losstest): collect quests, contract items, hire refunds, large quivers and what a summoned mount wears, plus the
 * vanilla spear's damage type where the game has one. Writes losstest-result.txt and stops the server. Log lines start
 * with LOSSTEST.
 */
public final class LossSelfTest {
    private LossSelfTest() { }

    private static final Logger LOG = LoggerFactory.getLogger("Fundamentum");
    private static final List<String> LINES = new ArrayList<>();
    public static final BlockPos AT = new BlockPos(8, 200, 8);
    private static boolean failed;
    private static int ticks;

    public static void init() {
        if (System.getProperty("fundamentum.losstest") == null) return;
        FLife.serverTick(LossSelfTest::tick);
    }

    public static void check(boolean ok, String what) {
        String line = (ok ? "PASS " : "FAIL ") + what;
        if (!ok) failed = true;
        LINES.add(line);
        if (ok) LOG.info("LOSSTEST {}", line);
        else LOG.error("LOSSTEST {}", line);
    }

    /** How many of an item the player carries. */
    public static int count(ServerPlayer p, Item item) {
        int n = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (s.is(item)) n += s.getCount();
        }
        return n;
    }

    private interface Part {
        void run(ServerLevel level);
    }

    private static void part(String name, ServerLevel level, Part part) {
        try {
            part.run(level);
        } catch (Throwable t) {
            LOG.error("LOSSTEST {} threw", name, t);
            check(false, name + " threw " + t);
        }
    }

    private static void tick(MinecraftServer server) {
        ticks++;
        if (ticks == 5) server.overworld().setChunkForced(0, 0, true);
        if (ticks != 40) return;
        ServerLevel level = server.overworld();
        for (int x = -6; x <= 6; x++) {
            for (int z = -6; z <= 6; z++) {
                level.setBlockAndUpdate(AT.offset(x, -1, z), Blocks.STONE.defaultBlockState());
                for (int y = 0; y < 4; y++) level.setBlockAndUpdate(AT.offset(x, y, z), Blocks.AIR.defaultBlockState());
            }
        }
        part("quests", level, com.fundamentum.quest.QuestLossChecks::run);
        part("hiring", level, com.fundamentum.hire.HireLossChecks::run);
        part("quivers", level, QuiverLossChecks::run);
        part("mounts", level, MountLossChecks::run);
        part("spears", level, SpearChecks::run);
        LINES.add(failed ? "RESULT FAIL" : "RESULT PASS");
        LOG.info("LOSSTEST RESULT {}", failed ? "FAIL" : "PASS");
        try {
            Files.write(Path.of("losstest-result.txt"), LINES);
        } catch (IOException e) {
            LOG.error("LOSSTEST could not write the result file", e);
        }
        server.halt(false);
    }
}
