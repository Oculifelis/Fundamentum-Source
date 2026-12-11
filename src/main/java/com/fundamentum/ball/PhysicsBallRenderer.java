package com.fundamentum.ball;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Draws a physics ball as its definition's item model (a slime ball when it names none), one block of model to the
 * ball's width, turning as it rolls.
 */
public class PhysicsBallRenderer extends EntityRenderer<PhysicsBall> {
    private final ItemRenderer items;

    public PhysicsBallRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.items = context.getItemRenderer();
    }

    @Override
    public void render(PhysicsBall ball, float entityYaw, float partialTicks, PoseStack poseStack, MultiBufferSource buffers, int light) {
        ItemStack stack = ball.itemStack();
        if (stack.isEmpty()) stack = new ItemStack(Items.SLIME_BALL);
        float radius = (float) ball.def().radius();
        poseStack.pushPose();
        poseStack.translate(0.0F, radius, 0.0F);
        poseStack.mulPose(Axis.YP.rotationDegrees(ball.rollYaw));
        poseStack.mulPose(Axis.XP.rotation(Mth.lerp(partialTicks, ball.rollO, ball.roll)));
        float size = radius * 2;
        poseStack.scale(size, size, size);
        this.items.renderStatic(stack, ItemDisplayContext.FIXED, light, OverlayTexture.NO_OVERLAY, poseStack, buffers, ball.level(), ball.getId());
        poseStack.popPose();
        super.render(ball, entityYaw, partialTicks, poseStack, buffers, light);
    }

    @Override
    @SuppressWarnings("deprecation")
    public ResourceLocation getTextureLocation(PhysicsBall ball) {
        return TextureAtlas.LOCATION_BLOCKS;
    }
}
