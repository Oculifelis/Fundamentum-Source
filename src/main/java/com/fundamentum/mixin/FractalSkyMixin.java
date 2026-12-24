package com.fundamentum.mixin;

import com.fundamentum.sky.FractalSkiesClient;
import com.mojang.renderpearl.api.commands.RenderPass;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The fractal sky right after vanilla's. 26.4.1 draws the sky inside an open render pass (its own with Improved Fog, the
 * main one without) and no other pass can start before that one ends, so ours goes into the same pass. NeoForge's
 * after-sky event does not hand the pass over and is not sent at all without Improved Fog.
 *
 * <p>Left out on 26.4.1: the fractal sky over another mod's custom skybox renderer, which NeoForge runs in place of this
 * method. Its after-sky event would have to hand over the open render pass, as the later stages do.
 */
@Mixin(SkyRenderer.class)
public abstract class FractalSkyMixin {
    @Inject(method = "render", at = @At("RETURN"))
    private void fundamentum$fractalSky(SkyRenderState state, RenderPass pass, Vector4f fogColour, CallbackInfo ci) {
        FractalSkiesClient.afterSky(pass);
    }
}
