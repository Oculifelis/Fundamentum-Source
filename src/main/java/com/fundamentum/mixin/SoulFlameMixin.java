package com.fundamentum.mixin;

import com.fundamentum.soulfire.SoulFireSprites;
import com.fundamentum.soulfire.SoulFlames;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.Material;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A soul-burning entity's third-person flames use vanilla's soul_fire_0/1 sprites, same render type as vanilla fire. */
@Mixin(EntityRenderDispatcher.class)
public abstract class SoulFlameMixin {
    @WrapOperation(method = "renderFlame", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/resources/model/Material;sprite()Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;"))
    private TextureAtlasSprite fundamentum$soulSprite(Material sprite, Operation<TextureAtlasSprite> original,
                                                      @Local(argsOnly = true) Entity entity) {
        return original.call(SoulFlames.isSoulBurning(entity) ? SoulFireSprites.swap(sprite) : sprite);
    }
}
