package com.fundamentum.ball;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Draws a physics ball as its definition's item model (a slime ball when it names none), one block of model to the
 * ball's width, turning as it rolls.
 */
public class PhysicsBallRenderer extends EntityRenderer<PhysicsBall, PhysicsBallRenderer.State> {
    private final ItemModelResolver items;

    public PhysicsBallRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.items = context.getItemModelResolver();
    }

    public static final class State extends EntityRenderState {
        public final ItemStackRenderState item = new ItemStackRenderState();
        public float radius;
        public float roll;
        public float yaw;
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(PhysicsBall ball, State state, float partialTicks) {
        super.extractRenderState(ball, state, partialTicks);
        ItemStack stack = ball.itemStack();
        this.items.updateForNonLiving(state.item, stack.isEmpty() ? new ItemStack(Items.SLIME_BALL) : stack, ItemDisplayContext.FIXED, ball);
        state.radius = (float) ball.def().radius();
        state.roll = Mth.lerp(partialTicks, ball.rollO, ball.roll);
        state.yaw = ball.rollYaw;
    }

    @Override
    public void submit(State state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {
        poseStack.pushPose();
        poseStack.translate(0.0F, state.radius, 0.0F);
        poseStack.mulPose(Axis.YP.rotationDegrees(state.yaw));
        poseStack.mulPose(Axis.XP.rotation(state.roll));
        float size = state.radius * 2;
        poseStack.scale(size, size, size);
        state.item.submit(poseStack, collector, state.lightCoords, OverlayTexture.NO_OVERLAY, state.outlineColor);
        poseStack.popPose();
        super.submit(state, poseStack, collector, camera);
    }
}
