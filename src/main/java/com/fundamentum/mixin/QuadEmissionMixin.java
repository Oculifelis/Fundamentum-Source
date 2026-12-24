package com.fundamentum.mixin;

import com.fundamentum.whip.WhipShaders;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Item model faces with {@code "light_emission": 15} (an element's, or a flat layer's {@code neoforge_data}) draw unlit
 * (1.22.2): full colour whatever the light, no directional shade. Vanilla only raises their block light to 15, which
 * still goes through the lightmap, so a glowing handle looked torch-lit and dimmed at night. Blocks placed in the world
 * are drawn by their chunk layer and are unchanged.
 */
@Mixin(BakedQuad.MaterialInfo.class)
public abstract class QuadEmissionMixin {
    @Shadow
    @Final
    @Mutable
    private RenderType itemRenderType;
    @Shadow
    @Final
    @Mutable
    private RenderType itemGlintRenderType;
    @Shadow
    @Final
    @Mutable
    private RenderType itemGlintSpecialRenderType;

    // The canonical constructor (with NeoForge's ambientOcclusion flag) is the one MaterialInfo.of and every other
    // path ends in; a bare "<init>" with a handler shaped like the old 6-argument constructor never ran there.
    @Inject(method = "<init>(Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;Lnet/minecraft/client/renderer/rendertype/RenderType;Lnet/minecraft/client/renderer/rendertype/RenderType;Lnet/minecraft/client/renderer/rendertype/RenderType;ILnet/minecraft/core/Direction;IZ)V", at = @At("RETURN"), require = 0)
    private void fundamentum$unlitWhenEmissive(TextureAtlasSprite sprite, ChunkSectionLayer layer, RenderType itemRenderType,
                                              RenderType itemGlintRenderType, RenderType itemGlintSpecialRenderType, int tintIndex,
                                              net.minecraft.core.Direction shadeDirectionOverride, int lightEmission, boolean ambientOcclusion,
                                              CallbackInfo ci) {
        if (lightEmission >= 15) {
            boolean translucent = itemRenderType.hasBlending();
            this.itemRenderType = WhipShaders.unlit(sprite.atlasLocation(), translucent);
            // 26.3 draws a foiled item's faces through the glint types instead, in one pass, so they need the unlit glint
            this.itemGlintRenderType = WhipShaders.unlitGlint(sprite.atlasLocation(), translucent, false);
            this.itemGlintSpecialRenderType = WhipShaders.unlitGlint(sprite.atlasLocation(), translucent, true);
        }
    }
}
