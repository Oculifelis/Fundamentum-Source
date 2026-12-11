package com.fundamentum.ball;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** Client side of {@link PhysicsBalls}: the ball's renderer. */
@EventBusSubscriber(modid = "fundamentum", value = Dist.CLIENT)
public final class PhysicsBallsClient {
    @SubscribeEvent
    public static void renderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(PhysicsBalls.PHYSICS_BALL.get(), PhysicsBallRenderer::new);
    }

    private PhysicsBallsClient() {}
}
