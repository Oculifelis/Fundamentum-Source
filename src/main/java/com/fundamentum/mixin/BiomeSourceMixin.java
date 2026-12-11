package com.fundamentum.mixin;

import com.fundamentum.biome.PossibleBiomesReset;
import com.fundamentum.biome.WorldgenFields;
import com.google.common.base.Suppliers;
import com.google.common.collect.ImmutableSet;
import java.util.function.Supplier;
import java.util.stream.Stream;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Lets biome slices make a source count its possible biomes again (features are placed only in those). The field is
 * written through {@link WorldgenFields}, not an aliased shadow, so it works whatever access other mods give it.
 */
@Mixin(BiomeSource.class)
public abstract class BiomeSourceMixin implements PossibleBiomesReset {
    @Override
    public void fundamentum$resetPossibleBiomes(Supplier<Stream<Holder<Biome>>> biomes) {
        WorldgenFields.setPossibleBiomes((BiomeSource) (Object) this, Suppliers.memoize(() -> biomes.get().distinct().collect(ImmutableSet.toImmutableSet())));
    }
}
