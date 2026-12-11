package com.fundamentum.thrown;

import net.minecraft.world.entity.EntityType;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Client side of {@link ThrownWeapons}: the generic thrown weapon's renderer. */
@Mod.EventBusSubscriber(modid = "fundamentum", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ThrownWeaponsClient {
    @SubscribeEvent
    public static void renderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ThrownWeapons.THROWN_WEAPON.get(), ThrownWeaponRenderer::new);
        for (var type : ThrownWeapons.drawnAsItem()) {
            register(event, type.get());
        }
    }

    private static <T extends ThrownWeapon> void register(EntityRenderersEvent.RegisterRenderers event, EntityType<T> type) {
        event.registerEntityRenderer(type, context -> new ThrownWeaponRenderer<T>(context));
    }

    private ThrownWeaponsClient() {}
}
