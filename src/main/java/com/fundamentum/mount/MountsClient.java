package com.fundamentum.mount;

import com.fundamentum.client.Keys;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Sends the mount hotkey ({@link Keys#MOUNT}) to the server (see {@link Mounts}). While riding a {@link RiderActions}
 * mount, the attack key and the mount ability key ({@link Keys#MOUNT_ABILITY}) go to the mount instead.
 */
@Mod.EventBusSubscriber(modid = "fundamentum", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class MountsClient {
    private static int abilityHeld;
    private static boolean ridden;

    /** Whether the player rode a {@link RiderActions} mob since the game started, from the mount slot or not. */
    public static boolean ridden() {
        return ridden;
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        while (Keys.MOUNT.consumeClick()) {
            if (mc.player != null) {
                Mounts.CHANNEL.sendToServer(Mounts.TogglePayload.INSTANCE);
            }
        }
        boolean riding = mc.player != null && mc.player.getVehicle() instanceof RiderActions;
        if (riding) ridden = true;
        if (riding && Keys.MOUNT_ABILITY.isDown()) {
            abilityHeld++;
        } else {
            if (riding && abilityHeld > 0) {
                com.fundamentum.port.FNet.toServer(new Mounts.RiderAction(1, abilityHeld));
            }
            abilityHeld = 0;
        }
        while (Keys.MOUNT_ABILITY.consumeClick()) {
            // counted by isDown above; drain so presses don't pile up
        }
    }

    /** The attack key while riding a {@link RiderActions} mount goes to the mount instead of swinging. */
    @SubscribeEvent
    public static void attack(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.isAttack() && mc.player != null && mc.player.getVehicle() instanceof RiderActions) {
            event.setCanceled(true);
            event.setSwingHand(false);
            com.fundamentum.port.FNet.toServer(new Mounts.RiderAction(0, 0));
        }
    }

    @SubscribeEvent
    public static void loggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        Mounts.clearClient();
    }

    private MountsClient() {}
}
