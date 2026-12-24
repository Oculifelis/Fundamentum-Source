package com.fundamentum.thrown;

import net.minecraft.world.entity.EntityType;
import com.fundamentum.client.ClientEntries;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

/** Client side of {@link ThrownWeapons}: the generic thrown weapon's renderer. */
@EventBusSubscriber(modid = "fundamentum", value = Dist.CLIENT)
public final class ThrownWeaponsClient {
    @SubscribeEvent
    public static void renderers(RegisterEvent event) {
        if (!ClientEntries.entities(event)) return;
        ClientEntries.renderer(event, ThrownWeapons.THROWN_WEAPON.get(), ThrownWeaponRenderer::new);
        for (var type : ThrownWeapons.drawnAsItem()) {
            register(event, type.get());
        }
    }

    private static <T extends ThrownWeapon> void register(RegisterEvent event, EntityType<T> type) {
        ClientEntries.renderer(event, type, context -> new ThrownWeaponRenderer<T>(context));
    }

    private ThrownWeaponsClient() {}
}
