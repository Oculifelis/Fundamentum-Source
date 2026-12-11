package com.fundamentum.compat.aura.mixin;

import com.fundamentum.aura.AuraBaseModifiers;
import com.fundamentum.compat.aura.AuraHookContext;
import com.leclowndu93150.thaumaturge.content.aura.AuraData;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Thaumaturge's once-a-second aura balance: each chunk's base, as read by the balance (the vis it grows back to, the flux
 * floor and how much flux it passes on, and how much room a neighbour has), gets the bonuses from {@link AuraBaseModifiers},
 * and the vis it grows back each second gets the regrowth bonus. The stored base is never written, so nothing is saved.
 * Applied only when Thaumaturge is installed ({@link AuraMixinPlugin}).
 */
@Mixin(targets = "com.leclowndu93150.thaumaturge.content.aura.AuraTickHandler", remap = false)
public abstract class AuraTickMixin {
    private static final String GET_BASE = "Lcom/leclowndu93150/thaumaturge/content/aura/AuraData;getBase()S";

    @Inject(method = "tickLevel", at = @At("HEAD"), require = 0)
    private static void fundamentum$auraEnter(ServerLevel level, CallbackInfo ci) {
        AuraHookContext.level = level;
        AuraHookContext.regrowth = 0;
    }

    @Inject(method = "tickLevel", at = @At("RETURN"), require = 0)
    private static void fundamentum$auraLeave(ServerLevel level, CallbackInfo ci) {
        AuraHookContext.level = null;
        AuraHookContext.regrowth = 0;
    }

    /** The balanced chunk's own base; also notes its regrowth bonus for {@link #fundamentum$auraRegrowth}. */
    @WrapOperation(method = "balanceChunk", at = @At(value = "INVOKE", target = GET_BASE), require = 0)
    private static short fundamentum$auraBase(AuraData data, Operation<Short> original,
                                              @Local(argsOnly = true) ServerLevel level, @Local(argsOnly = true) ChunkPos pos) {
        short base = original.call(data);
        AuraHookContext.regrowth = AuraBaseModifiers.regrowth(level, pos.x(), pos.z());
        return (short) AuraBaseModifiers.raised(level, pos.x(), pos.z(), base);
    }

    /** A neighbour's base, when the balance checks whether it has room for more vis. */
    @WrapOperation(method = "lambda$pickVisReceiver$0", at = @At(value = "INVOKE", target = GET_BASE), require = 0)
    private static short fundamentum$auraNeighbourBase(AuraData data, Operation<Short> original) {
        short base = original.call(data);
        ChunkPos pos = data.getChunkPos();
        return pos == null ? base : (short) AuraBaseModifiers.raised(AuraHookContext.level, pos.x(), pos.z(), base);
    }

    /** The vis a chunk under its base grows back this second, plus the chunk's regrowth bonus. */
    @ModifyExpressionValue(method = "settle", at = @At(value = "INVOKE",
            target = "Lcom/leclowndu93150/thaumaturge/content/aura/AuraTickHandler$MoonProfile;visRegeneration()F"), require = 0)
    private static float fundamentum$auraRegrowth(float regen) {
        float bonus = AuraHookContext.regrowth;
        return bonus == 0 ? regen : Math.max(0, regen + bonus);
    }
}
