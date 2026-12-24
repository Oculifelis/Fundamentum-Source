package com.fundamentum.arrow;

import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.entity.projectile.arrow.SpectralArrow;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** With the {@code arrows_3d} system on, shot vanilla arrows (plain, tipped, spectral) are drawn as small 3D models (see {@link Arrow3DRenderer}). */
@EventBusSubscriber(modid = "fundamentum", value = Dist.CLIENT)
public final class ArrowsClient {
    @SubscribeEvent
    public static void layers(EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(Arrow3DModel.LAYER, Arrow3DModel::createBodyLayer);
    }

    private static final EntityRendererProvider<Arrow> ARROW = Arrow3DRenderer::tippable;
    private static final EntityRendererProvider<SpectralArrow> SPECTRAL = ctx -> Arrow3DRenderer.of(ctx, Arrow3DRenderer.SPECTRAL);

    /** The renderer for a type as the game makes its renderers: ours for vanilla's arrows with the system on, else {@code vanilla}. */
    public static Object replace(EntityType<?> type, Object vanilla) {
        // vanilla arrows keep their own look unless the arrows_3d system is on (mods' arrows pick Arrow3DRenderer themselves)
        if (type != EntityTypes.ARROW && type != EntityTypes.SPECTRAL_ARROW) return vanilla;
        if (!com.fundamentum.system.Systems.on(com.fundamentum.system.Systems.ARROWS_3D)) return vanilla;
        return type == EntityTypes.ARROW ? ARROW : SPECTRAL;
    }

    private ArrowsClient() {}
}
