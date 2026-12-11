package com.fundamentum.biome;

import com.mojang.datafixers.util.Either;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.FeatureSorter;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.SurfaceRules;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

/**
 * Worldgen fields the biome-slice mixins read or replace. They go through reflection by SRG name (Forge maps it
 * to the dev name too), not {@code @Shadow} with aliases: Mixin refuses an alias once another mod's access transformer
 * makes the field public (Mekanism and Blueprint both do this to featuresPerStep), and that stopped the game from starting.
 * Reflection works whatever access the field ends up with. Each field is looked up once, on first use.
 */
public final class WorldgenFields {
    private WorldgenFields() {}

    private static final class Chunk {
        static final Field FEATURES_PER_STEP = ObfuscationReflectionHelper.findField(ChunkGenerator.class, "f_223020_");
        static final Field GENERATION_SETTINGS_GETTER = ObfuscationReflectionHelper.findField(ChunkGenerator.class, "f_223021_");
    }

    private static final class MultiNoise {
        static final Field PARAMETERS = ObfuscationReflectionHelper.findField(MultiNoiseBiomeSource.class, "f_48435_");
    }

    private static final class Source {
        static final Field POSSIBLE_BIOMES = ObfuscationReflectionHelper.findField(BiomeSource.class, "f_47891_");
    }

    private static final class Noise {
        static final Field SURFACE_RULE = ObfuscationReflectionHelper.findField(NoiseGeneratorSettings.class, "f_188871_");
    }

    @SuppressWarnings("unchecked")
    public static Function<Holder<Biome>, BiomeGenerationSettings> generationSettingsGetter(ChunkGenerator generator) {
        return (Function<Holder<Biome>, BiomeGenerationSettings>) get(Chunk.GENERATION_SETTINGS_GETTER, generator);
    }

    public static void setFeaturesPerStep(ChunkGenerator generator, Supplier<List<FeatureSorter.StepFeatureData>> featuresPerStep) {
        try {
            Chunk.FEATURES_PER_STEP.set(generator, featuresPerStep);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Could not set " + Chunk.FEATURES_PER_STEP, e);
        }
    }

    public static void setPossibleBiomes(BiomeSource source, Supplier<Set<Holder<Biome>>> possibleBiomes) {
        try {
            Source.POSSIBLE_BIOMES.set(source, possibleBiomes);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Could not set " + Source.POSSIBLE_BIOMES, e);
        }
    }

    @SuppressWarnings("unchecked")
    public static Either<Climate.ParameterList<Holder<Biome>>, Holder<MultiNoiseBiomeSourceParameterList>> parameters(MultiNoiseBiomeSource source) {
        return (Either<Climate.ParameterList<Holder<Biome>>, Holder<MultiNoiseBiomeSourceParameterList>>) get(MultiNoise.PARAMETERS, source);
    }

    /** The settings' own rule, read from the field because {@code surfaceRule()} returns the combined one once set. */
    public static SurfaceRules.RuleSource surfaceRule(NoiseGeneratorSettings settings) {
        return (SurfaceRules.RuleSource) get(Noise.SURFACE_RULE, settings);
    }

    private static Object get(Field field, Object owner) {
        try {
            return field.get(owner);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Could not read " + field, e);
        }
    }
}
