package com.fundamentum.client;

import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.registries.RegisterEvent;

/**
 * Renderers on 26.4.1, where they are entries of client registries named after the entity or block entity type. Call
 * from a {@link RegisterEvent} handler; anything but the matching registry's turn is ignored.
 */
public final class ClientEntries {
    private ClientEntries() { }

    public static <T extends Entity> void renderer(RegisterEvent event, EntityType<? extends T> type, EntityRendererProvider<T> provider) {
        // a registry takes each object once, and one lambda can stand for several types, so each type gets its own wrapper
        EntityRendererProvider<T> own = context -> provider.create(context);
        event.register(ClientRegistries.ENTITY_RENDERER, h -> h.register(BuiltInRegistries.ENTITY_TYPE.getKey(type), own));
    }

    public static <T extends BlockEntity, S extends BlockEntityRenderState> void blockRenderer(RegisterEvent event, BlockEntityType<? extends T> type,
                                                                                              BlockEntityRendererProvider<T, S> provider) {
        BlockEntityRendererProvider<T, S> own = context -> provider.create(context);
        event.register(ClientRegistries.BLOCK_ENTITY_RENDERER, h -> h.register(BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(type), own));
    }

    /** Whether this event is the turn of the entity renderers (types are registered by then, not before). */
    public static boolean entities(RegisterEvent event) {
        return event.getRegistryKey().equals(ClientRegistries.ENTITY_RENDERER);
    }
}
