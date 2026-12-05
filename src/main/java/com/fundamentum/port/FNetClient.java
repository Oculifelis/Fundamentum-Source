package com.fundamentum.port;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

/** Client-only bridge for {@link FNet#toServer} so common code never imports client network classes. */
final class FNetClient {
    private FNetClient() { }

    static void sendToServer(CustomPacketPayload payload) {
        ClientPacketDistributor.sendToServer(payload);
    }
}
