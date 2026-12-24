package com.fundamentum.mixin;

import com.fundamentum.system.PackOrder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.DataPackConfig;
import net.minecraft.world.level.WorldDataConfiguration;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Takes the ids our built-in datapacks had up to 2.8.0.2 out of a world's saved pack order (see {@link PackOrder}). */
@Mixin(MinecraftServer.class)
public abstract class SavedPackOrderMixin {
    @ModifyVariable(method = "configurePackRepository", at = @At("HEAD"), argsOnly = true)
    private static WorldDataConfiguration fundamentum$oldPackIds(WorldDataConfiguration saved) {
        DataPackConfig packs = saved.dataPacks();
        if (!PackOrder.outdated(packs.getEnabled()) && !PackOrder.outdated(packs.getDisabled())) return saved;
        LoggerFactory.getLogger("fundamentum/systems").info("Moving Fundamentum's built-in datapacks below this world's own");
        return new WorldDataConfiguration(new DataPackConfig(PackOrder.enabled(packs.getEnabled()), PackOrder.disabled(packs.getDisabled())), saved.enabledFeatures());
    }
}
