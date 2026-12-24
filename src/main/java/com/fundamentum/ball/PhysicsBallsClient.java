package com.fundamentum.ball;

import com.fundamentum.client.ClientEntries;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

/** Client side of {@link PhysicsBalls}: the ball's renderer. */
@EventBusSubscriber(modid = "fundamentum", value = Dist.CLIENT)
public final class PhysicsBallsClient {
    @SubscribeEvent
    public static void renderers(RegisterEvent event) {
        if (!ClientEntries.entities(event)) return;
        ClientEntries.renderer(event, PhysicsBalls.PHYSICS_BALL.get(), PhysicsBallRenderer::new);
    }

    private PhysicsBallsClient() {}
}
