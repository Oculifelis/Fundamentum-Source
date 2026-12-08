package com.fundamentum.arrow;

import net.minecraft.world.entity.EntityType;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** With the {@code arrows_3d} system on, shot vanilla arrows (plain, tipped, spectral) are drawn as small 3D models (see {@link Arrow3DRenderer}). */
@Mod.EventBusSubscriber(modid = "fundamentum", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ArrowsClient {
    @SubscribeEvent
    public static void layers(EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(Arrow3DModel.LAYER, Arrow3DModel::createBodyLayer);
    }

    @SubscribeEvent
    public static void renderers(EntityRenderersEvent.RegisterRenderers event) {
        // vanilla arrows keep their own look unless the arrows_3d system is on (mods' arrows pick Arrow3DRenderer themselves)
        if (!com.fundamentum.system.Systems.on(com.fundamentum.system.Systems.ARROWS_3D)) return;
        event.registerEntityRenderer(EntityType.ARROW, Arrow3DRenderer::tippable);
        event.registerEntityRenderer(EntityType.SPECTRAL_ARROW, ctx -> Arrow3DRenderer.of(ctx, Arrow3DRenderer.SPECTRAL));
    }

    private ArrowsClient() {}
}
