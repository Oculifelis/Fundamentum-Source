package com.fundamentum.aura;

import com.fundamentum.port.FLife;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The aura base hook test, only in {@code gradlew runServer -Paurahooktest} (world under run-aurahooktest; with
 * {@code -Pnothaum} under run-aurahooktest-nothaum and without Thaumaturge). With Thaumaturge: forces a few chunks, then
 * checks that a registered bonus raises the base Thaumaturge reports, that bonuses add up and come off again, that the
 * stored base never changes, that the regrowth bonus speeds up the vis a drained chunk grows back, and that every hook was
 * applied. Without it: the table still works and nothing from Thaumaturge is loaded. Writes aurahooktest-result.txt and
 * stops the server. Log lines start with AURAHOOKTEST.
 */
public final class AuraHookSelfTest {
    private AuraHookSelfTest() { }

    private static final Logger LOG = LoggerFactory.getLogger("Fundamentum");
    private static final List<String> LINES = new ArrayList<>();
    private static final Identifier SOURCE_A = Identifier.fromNamespaceAndPath("fundamentum", "aurahooktest_a");
    private static final Identifier SOURCE_B = Identifier.fromNamespaceAndPath("fundamentum", "aurahooktest_b");
    private static final int START = 100;
    private static boolean failed;
    private static boolean done;
    private static int ticks;

    public static void init() {
        if (System.getProperty("fundamentum.aurahooktest") == null) return;
        FLife.serverTick(AuraHookSelfTest::tick);
    }

    static void check(boolean ok, String what) {
        String line = (ok ? "PASS " : "FAIL ") + what;
        if (!ok) failed = true;
        LINES.add(line);
        if (ok) LOG.info("AURAHOOKTEST {}", line);
        else LOG.error("AURAHOOKTEST {}", line);
    }

    private static void tick(MinecraftServer server) {
        if (done) return;
        ticks++;
        try {
            if (ticks == 5) {
                for (int cx = -1; cx <= 1; cx++) for (int cz = -1; cz <= 1; cz++) server.overworld().setChunkForced(cx, cz, true);
            }
            if (ticks < START) return;
            boolean finished = ModList.get().isLoaded("thaumaturge") ? WithThaum.step(server, ticks - START) : withoutThaum(server);
            if (!finished) return;
        } catch (Throwable t) {
            LOG.error("AURAHOOKTEST threw", t);
            check(false, "threw " + t);
        }
        done = true;
        LINES.add(failed ? "RESULT FAIL" : "RESULT PASS");
        LOG.info("AURAHOOKTEST RESULT {}", failed ? "FAIL" : "PASS");
        try {
            Files.write(Path.of("aurahooktest-result.txt"), LINES);
        } catch (IOException e) {
            LOG.error("AURAHOOKTEST could not write the result file", e);
        }
        server.halt(false);
    }

    private static boolean withoutThaum(MinecraftServer server) {
        ServerLevel level = server.overworld();
        ChunkPos pos = new ChunkPos(0, 0);
        check(!AuraBaseModifiers.active(), "without Thaumaturge the hook reports itself inactive");
        AuraBaseModifiers.register(level, pos, SOURCE_A, 50);
        AuraBaseModifiers.register(level, pos, SOURCE_B, 25);
        check(AuraBaseModifiers.baseBonus(level, pos) == 75, "the table still adds up without Thaumaturge");
        AuraBaseModifiers.remove(level, pos, SOURCE_A);
        AuraBaseModifiers.remove(level, pos, SOURCE_B);
        check(AuraBaseModifiers.baseBonus(level, pos) == 0, "the table still removes without Thaumaturge");
        boolean absent;
        try {
            Class.forName("com.leclowndu93150.thaumaturge.content.aura.AuraTickHandler", false, AuraHookSelfTest.class.getClassLoader());
            absent = false;
        } catch (ClassNotFoundException e) {
            absent = true;
        }
        check(absent, "no Thaumaturge classes are on the class path");
        return true;
    }

    /** Only loaded when Thaumaturge is installed. */
    private static final class WithThaum {
        private static ChunkPos pos;
        private static BlockPos block;
        private static int raw;
        private static float plainGain;

        static boolean step(MinecraftServer server, int t) throws ReflectiveOperationException {
            ServerLevel level = server.overworld();
            if (t == 0) {
                checkHooks();
                for (int cx = -1; cx <= 1 && pos == null; cx++) {
                    for (int cz = -1; cz <= 1 && pos == null; cz++) {
                        ChunkPos at = new ChunkPos(cx, cz);
                        if (com.leclowndu93150.thaumaturge.content.aura.AuraManager.chunkAt(level, at).getBase() > 0) pos = at;
                    }
                }
                check(pos != null, "a forced chunk has an aura");
                if (pos == null) return true;
                block = new BlockPos(pos.getMinBlockX() + 8, 64, pos.getMinBlockZ() + 8);
                raw = data(level).getBase();
                check(baseCapacity(level) == raw, "with no bonus Thaumaturge reports the stored base " + raw);
                AuraBaseModifiers.register(level, pos, SOURCE_A, 50);
                check(baseCapacity(level) == raw + 50, "one source raises the base by 50 (" + baseCapacity(level) + ")");
                AuraBaseModifiers.register(level, pos, SOURCE_B, 25);
                check(baseCapacity(level) == raw + 75, "two sources add up to 75 (" + baseCapacity(level) + ")");
                check(com.leclowndu93150.thaumaturge.api.aura.AuraHelper.getAuraBase(level, block) == raw + 75,
                        "AuraHelper.getAuraBase reports the raised base");
                check(data(level).getBase() == raw, "the stored base is unchanged, so nothing is saved");
                ServerLevel nether = server.getLevel(net.minecraft.world.level.Level.NETHER);
                check(nether != null && AuraBaseModifiers.baseBonus(nether, pos) == 0, "the bonus stays in its own level");
                AuraBaseModifiers.register(level, pos, SOURCE_A, -100000);
                check(baseCapacity(level) == 1, "a large negative bonus leaves the base at 1 (" + baseCapacity(level) + ")");
                AuraBaseModifiers.remove(level, pos, SOURCE_A);
                AuraBaseModifiers.remove(level, pos, SOURCE_B);
                check(baseCapacity(level) == raw, "after removing both sources the base is back to " + raw);
                drain(level);
                return false;
            }
            if (t == 20) {
                plainGain = data(level).getVis();
                LOG.info("AURAHOOKTEST vis grown back in one second without a bonus: {}", plainGain);
                AuraBaseModifiers.registerRegrowth(level, pos, SOURCE_A, 40F);
                drain(level);
                return false;
            }
            if (t == 40) {
                float boosted = data(level).getVis();
                LOG.info("AURAHOOKTEST vis grown back in one second with a 40 regrowth bonus: {}", boosted);
                check(boosted >= plainGain + 30F, "the regrowth bonus speeds up regrowth (" + plainGain + " to " + boosted + ")");
                check(data(level).getBase() == raw, "regrowth leaves the stored base unchanged");
                AuraBaseModifiers.register(level, pos, SOURCE_B, 10);
                AuraBaseModifiers.clear(level);
                check(AuraBaseModifiers.baseBonus(level, pos) == 0 && AuraBaseModifiers.regrowthBonus(level, pos) == 0
                        && baseCapacity(level) == raw, "clearing the level drops every bonus");
                return true;
            }
            return false;
        }

        private static com.leclowndu93150.thaumaturge.content.aura.AuraData data(ServerLevel level) {
            return com.leclowndu93150.thaumaturge.content.aura.AuraManager.chunkAt(level, pos);
        }

        private static int baseCapacity(ServerLevel level) {
            return baseCapacity(level, block);
        }

        private static int baseCapacity(ServerLevel level, BlockPos at) {
            return com.leclowndu93150.thaumaturge.content.aura.AuraManager.baseCapacity(level, at);
        }

        private static void drain(ServerLevel level) {
            var data = data(level);
            data.setVis(0F);
            data.setFlux(0F);
        }

        private static void checkHooks() throws ClassNotFoundException {
            ClassLoader loader = AuraHookSelfTest.class.getClassLoader();
            hook(Class.forName("com.leclowndu93150.thaumaturge.content.aura.AuraTickHandler", true, loader),
                    "fundamentum$auraEnter", "fundamentum$auraLeave", "fundamentum$auraBase", "fundamentum$auraNeighbourBase", "fundamentum$auraRegrowth");
            hook(Class.forName("com.leclowndu93150.thaumaturge.content.aura.AuraManager", true, loader), "fundamentum$auraBase");
            hook(Class.forName("com.leclowndu93150.thaumaturge.network.ServerboundRequestAuraChunkPayload", true, loader), "fundamentum$auraReadout");
        }

        private static void hook(Class<?> target, String... handlers) {
            for (String handler : handlers) {
                boolean found = false;
                for (Method m : target.getDeclaredMethods()) if (m.getName().contains(handler)) found = true;
                check(found, "hook " + handler + " applied to " + target.getSimpleName());
            }
        }
    }
}
