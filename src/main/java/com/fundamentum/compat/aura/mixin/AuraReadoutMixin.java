package com.fundamentum.compat.aura.mixin;

import com.fundamentum.aura.AuraBaseModifiers;
import com.leclowndu93150.thaumaturge.content.aura.AuraData;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The chunk aura a player's goggles ask the server for: the base sent back includes the bonuses from
 * {@link AuraBaseModifiers}, so the readout matches what the balance uses. Applied only when Thaumaturge is installed.
 */
@Mixin(targets = "com.leclowndu93150.thaumaturge.network.ServerboundRequestAuraChunkPayload", remap = false)
public abstract class AuraReadoutMixin {
    @WrapOperation(method = "handle", at = @At(value = "INVOKE",
            target = "Lcom/leclowndu93150/thaumaturge/content/aura/AuraData;getBase()S"), require = 0)
    private static short fundamentum$auraReadout(AuraData data, Operation<Short> original, @Local(argsOnly = true) IPayloadContext context) {
        short base = original.call(data);
        ChunkPos pos = data.getChunkPos();
        if (pos == null || context.player() == null) return base;
        return (short) AuraBaseModifiers.raised(context.player().level(), pos.x(), pos.z(), base);
    }
}
