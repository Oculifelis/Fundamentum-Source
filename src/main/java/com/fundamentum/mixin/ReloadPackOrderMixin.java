package com.fundamentum.mixin;

import com.fundamentum.system.PackOrder;
import java.util.Collection;
import net.minecraft.server.commands.ReloadCommand;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.world.level.storage.WorldData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Puts our built-in datapacks that /reload finds at the bottom, as {@link SavedPackOrderMixin} does on a world load. */
@Mixin(ReloadCommand.class)
public abstract class ReloadPackOrderMixin {
    @Inject(method = "discoverNewPacks", at = @At("RETURN"), cancellable = true)
    private static void fundamentum$placePacks(PackRepository packs, WorldData world, Collection<String> before, CallbackInfoReturnable<Collection<String>> cir) {
        cir.setReturnValue(PackOrder.place(cir.getReturnValue(), before));
    }
}
