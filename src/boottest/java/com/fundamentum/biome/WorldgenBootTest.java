package com.fundamentum.biome;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.SurfaceRules;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The worldgen boot test, only in {@code gradlew runServer -Pboottest} (or -Pmektest / -Pblueprinttest, which also put
 * Mekanism or Blueprint on the dev runtime). Those mods make ChunkGenerator.featuresPerStep public, which used to stop the
 * game at mixin time. Once the server is up this runs the worldgen field paths on the overworld (feature order
 * rebuild, multi-noise parameters, possible biomes reset, surface rule prepend), logs the access featuresPerStep ended up with, writes
 * boottest-result.txt and stops the server. Log lines start with BOOTTEST.
 */
@Mod.EventBusSubscriber(modid = "fundamentum")
public final class WorldgenBootTest {
    private WorldgenBootTest() { }

    private static final Logger LOG = LoggerFactory.getLogger("Fundamentum");

    @SubscribeEvent
    public static void started(ServerStartedEvent event) {
        MinecraftServer server = event.getServer();
        List<String> lines = new ArrayList<>();
        boolean ok = true;
        try {
            ServerLevel level = server.overworld();
            ChunkGenerator generator = level.getChunkSource().getGenerator();
            int mods = ChunkGenerator.class.getDeclaredField(fieldName()).getModifiers();
            lines.add("featuresPerStep access: " + Modifier.toString(mods));
            ((FeaturesPerStepReset) generator).fundamentum$refreshFeaturesPerStep();
            lines.add("PASS feature order rebuilt, " + generator.getBiomeSource().possibleBiomes().size() + " biomes");
            if (generator.getBiomeSource() instanceof MultiNoiseBiomeSource source) {
                int points = ((SlicedBiomeSource) source).fundamentum$original().values().size();
                ok &= points > 0;
                lines.add((points > 0 ? "PASS" : "FAIL") + " multi-noise parameters read, " + points + " points");
            } else {
                ok = false;
                lines.add("FAIL overworld source is not multi-noise");
            }
            var biomeSource = generator.getBiomeSource();
            var before = java.util.Set.copyOf(biomeSource.possibleBiomes());
            var one = before.iterator().next();
            ((PossibleBiomesReset) biomeSource).fundamentum$resetPossibleBiomes(() -> java.util.stream.Stream.of(one));
            boolean narrowed = biomeSource.possibleBiomes().size() == 1;
            ((PossibleBiomesReset) biomeSource).fundamentum$resetPossibleBiomes(before::stream);
            boolean back = biomeSource.possibleBiomes().equals(before);
            ok &= narrowed && back;
            lines.add((narrowed && back ? "PASS" : "FAIL") + " possible biomes replaced and restored, " + before.size() + " biomes");
            if (generator instanceof NoiseBasedChunkGenerator noise) {
                NoiseGeneratorSettings settings = noise.generatorSettings().value();
                SurfaceRules.RuleSource own = WorldgenFields.surfaceRule(settings);
                ((SlicedSurfaceRules) (Object) settings).fundamentum$prependSurfaceRule(
                    SurfaceRules.state(Blocks.STONE.defaultBlockState()));
                boolean changed = settings.surfaceRule() != own;
                ((SlicedSurfaceRules) (Object) settings).fundamentum$prependSurfaceRule(null);
                boolean restored = settings.surfaceRule() == own;
                ok &= own != null && changed && restored;
                lines.add((own != null && changed && restored ? "PASS" : "FAIL") + " surface rule read and prepended");
            } else {
                ok = false;
                lines.add("FAIL overworld generator is not noise based");
            }
        } catch (Throwable t) {
            ok = false;
            LOG.error("BOOTTEST threw", t);
            lines.add("FAIL threw " + t);
        }
        lines.add(ok ? "RESULT PASS" : "RESULT FAIL");
        for (String line : lines) LOG.info("BOOTTEST {}", line);
        try {
            Files.write(Path.of("boottest-result.txt"), lines);
        } catch (IOException e) {
            LOG.error("BOOTTEST could not write the result file", e);
        }
        server.halt(false);
    }

    /** featuresPerStep under the names in use: Mojang names in dev, SRG in a built jar. */
    private static String fieldName() {
        for (var f : ChunkGenerator.class.getDeclaredFields()) {
            if (f.getName().equals("featuresPerStep") || f.getName().equals("f_223020_")) return f.getName();
        }
        return "featuresPerStep";
    }
}
