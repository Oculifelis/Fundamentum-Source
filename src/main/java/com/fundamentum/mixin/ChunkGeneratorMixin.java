package com.fundamentum.mixin;

import com.fundamentum.biome.FeaturesPerStepReset;
import com.fundamentum.biome.WorldgenFields;
import com.google.common.base.Suppliers;
import java.util.List;
import java.util.function.Function;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.FeatureSorter;
import net.minecraft.world.level.chunk.ChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;

/**
 * 1.20.1 has no refreshFeaturesPerStep: biome slices rebuild the per-step feature order here, the way the constructor
 * builds it, after a source's biomes change. The two fields go through {@link WorldgenFields}, so this works whether or
 * not another mod has made them public, and needs no refmap.
 */
@Mixin(ChunkGenerator.class)
public abstract class ChunkGeneratorMixin implements FeaturesPerStepReset {
    @Override
    public void fundamentum$refreshFeaturesPerStep() {
        ChunkGenerator self = (ChunkGenerator) (Object) this;
        Function<Holder<Biome>, BiomeGenerationSettings> settings = WorldgenFields.generationSettingsGetter(self);
        WorldgenFields.setFeaturesPerStep(self, Suppliers.memoize(() -> FeatureSorter.buildFeaturesPerStep(
            List.copyOf(self.getBiomeSource().possibleBiomes()), b -> settings.apply(b).features(), true)));
    }
}
