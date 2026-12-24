package com.fundamentum.mixin;

import com.fundamentum.arrow.ArrowsClient;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.entity.EntityRenderers;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.EntityType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * With the {@code arrows_3d} system on, the 3D renderers for vanilla's arrows (see {@link ArrowsClient}). 26.4.1 keeps
 * renderers in a registry that takes no second entry for a type, so vanilla's is swapped as the renderers are made.
 */
@Mixin(EntityRenderers.class)
public abstract class VanillaArrowRendererMixin {
    @ModifyExpressionValue(method = "createEntityRenderers", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/core/Registry;getValue(Lnet/minecraft/resources/ResourceKey;)Ljava/lang/Object;"))
    private static Object fundamentum$arrows3d(Object provider, @Local Holder.Reference<EntityType<?>> type) {
        return ArrowsClient.replace(type.value(), provider);
    }
}
