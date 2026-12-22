package com.fundamentum.hire.client;

import com.fundamentum.client.Keys;
import com.fundamentum.hire.HireOffersMsg;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Opens the order wheel ({@link HireWheelScreen}) on the hire order key, and the offers screen when the server sends offers. */
@EventBusSubscriber(modid = "fundamentum", value = Dist.CLIENT)
public final class HireClient {
    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        while (Keys.HIRE_ORDERS.consumeClick()) {
            if (com.fundamentum.system.Systems.on(com.fundamentum.system.Systems.HIRING) && mc.player != null && mc.gui.screen() == null) mc.gui.setScreen(new HireWheelScreen());
        }
    }

    /** Opens the hire offers screen for offers the server sent. */
    public static void openOffers(HireOffersMsg msg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && !msg.offers().isEmpty()) mc.gui.setScreen(new HireOffersScreen(msg));
    }

    private HireClient() {}
}
