package com.fundamentum.whip;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;

/** The claim test's hold on a whip (-Pclaimtest only): a fake player's swing is ticked by its caller. */
public final class WhipClaimStep {
    private WhipClaimStep() { }

    public static void register(Item item) {
        var id = BuiltInRegistries.ITEM.getKey(item);
        Whips.register(id, WhipDefinition.builder(id).build());
    }

    public static void swing(ServerPlayer player) {
        Whips.swing(player);
    }

    public static void tick(ServerPlayer player) {
        Whips.tick(player);
    }
}
