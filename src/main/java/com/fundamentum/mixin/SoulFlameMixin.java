package com.fundamentum.mixin;

import com.fundamentum.soulfire.SoulFireSprites;
import com.fundamentum.soulfire.SoulFireState;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.FlameFeatureRenderer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.sprite.AtlasManager;
import net.minecraft.client.resources.model.sprite.SpriteId;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A soul-burning entity's third-person flames use vanilla's soul_fire_0/1 sprites, same render type as vanilla fire. */
@Mixin(FlameFeatureRenderer.class)
public abstract class SoulFlameMixin {
    @WrapOperation(method = "renderFlame", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/resources/model/sprite/AtlasManager;get(Lnet/minecraft/client/resources/model/sprite/SpriteId;)Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;"))
    private TextureAtlasSprite fundamentum$soulSprite(AtlasManager atlas, SpriteId sprite, Operation<TextureAtlasSprite> original,
                                                      @Local(argsOnly = true) EntityRenderState state) {
        return original.call(atlas, ((SoulFireState) state).fundamentum$soulFire() ? SoulFireSprites.swap(sprite) : sprite);
    }
}
