package com.fundamentum.mixin;

import com.fundamentum.system.PackOrder;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.world.level.DataPackConfig;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** The place of our built-in datapacks when a world is made or loaded (see {@link PackOrder}). */
@Mixin(MinecraftServer.class)
public abstract class SavedPackOrderMixin {
    /** The saved pack order being loaded. @ModifyArg cannot take the outer method's arguments, so it is kept here. */
    @Unique
    private static List<String> fundamentum$saved = List.of();

    /** Takes the ids they had up to 2.8.0.2 out of a world's saved pack order. */
    @ModifyVariable(method = "configurePackRepository", at = @At("HEAD"), argsOnly = true)
    private static DataPackConfig fundamentum$oldPackIds(DataPackConfig saved) {
        if (PackOrder.outdated(saved.getEnabled()) || PackOrder.outdated(saved.getDisabled())) {
            LoggerFactory.getLogger("fundamentum/systems").info("Moving Fundamentum's built-in datapacks below this world's own");
            saved = new DataPackConfig(PackOrder.enabled(saved.getEnabled()), PackOrder.disabled(saved.getDisabled()));
        }
        fundamentum$saved = saved.getEnabled();
        return saved;
    }

    /** Puts the ones new to the world at the bottom. Forge has no such step for new packs. */
    @ModifyArg(method = "configurePackRepository", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/packs/repository/PackRepository;setSelected(Ljava/util/Collection;)V"))
    private static Collection<String> fundamentum$placePacks(Collection<String> selected) {
        return new LinkedHashSet<>(PackOrder.place(selected, fundamentum$saved));
    }
}
