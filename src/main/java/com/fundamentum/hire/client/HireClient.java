package com.fundamentum.hire.client;

import com.fundamentum.client.Keys;
import com.fundamentum.hire.HireOffersMsg;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Opens the order wheel ({@link HireWheelScreen}) on the hire order key, and the offers screen when the server sends offers. */
@Mod.EventBusSubscriber(modid = "fundamentum", value = Dist.CLIENT)
public final class HireClient {
    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        while (Keys.HIRE_ORDERS.consumeClick()) {
            if (com.fundamentum.system.Systems.on(com.fundamentum.system.Systems.HIRING) && mc.player != null && mc.screen == null) mc.setScreen(new HireWheelScreen());
        }
    }

    /** Opens the hire offers screen for offers the server sent. */
    public static void openOffers(HireOffersMsg msg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && !msg.offers().isEmpty()) mc.setScreen(new HireOffersScreen(msg));
    }

    private HireClient() {}
}
