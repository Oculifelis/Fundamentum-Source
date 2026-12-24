package com.fundamentum.mixin;

import com.fundamentum.sky.FractalSkiesClient;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.commands.RenderPass;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The fractal sky under a shader pack. The pack's colours are drawn in one open pass, sky and solid world together, which
 * skips pipelines the pack has no program for; Iris ends that pass here, before the pack's own passes read the
 * colours. So this ends it first (ending it twice is harmless) and draws the sky into the pack's buffer behind what
 * is there. The priority puts it outside Iris's wrapper of the same call. Without a pack nothing happens.
 */
@Mixin(value = LevelRenderer.class, priority = 1500)
public abstract class PackSkyMixin {
    @WrapOperation(method = "lambda$addMainPass$0", require = 0, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/LevelRenderer;executeClassicTransparency(Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender$ImprovedFogTextures;Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;Lcom/mojang/renderpearl/api/commands/RenderPass;Z)V"))
    private void fundamentum$packSky(LevelRenderer self, ChunkSectionsToRender chunks, ChunkSectionsToRender.ImprovedFogTextures fog,
                                     FeatureRenderDispatcher.PreparedFrame frame, RenderPass pass, boolean waterMask, Operation<Void> original) {
        if (FractalSkiesClient.packSkyWaits()) {
            pass.close();
            FractalSkiesClient.drawPackSky();
        }
        original.call(self, chunks, fog, frame, pass, waterMask);
    }
}
