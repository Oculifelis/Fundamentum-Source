package com.fundamentum.spear;

import com.fundamentum.client.ClientEntries;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

/** Thrown spears are drawn by {@link ThrownSpearRenderer}. */
@EventBusSubscriber(modid = "fundamentum", value = Dist.CLIENT)
public final class SpearsClient {
    @SubscribeEvent
    public static void renderers(RegisterEvent event) {
        if (!ClientEntries.entities(event)) return;
        ClientEntries.renderer(event, Spears.THROWN_SPEAR.get(), ThrownSpearRenderer::new);
    }

    private SpearsClient() {}
}
