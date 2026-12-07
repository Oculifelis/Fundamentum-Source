package com.fundamentum.mixin;

import com.fundamentum.whip.WhipShaders;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.model.IQuadTransformer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Item model faces with block light 15 (an element face's or a flat layer's {@code neoforge_data}, {@code "block_light": 15};
 * 1.21.1 has no {@code light_emission}) draw unlit (1.22.2): full colour whatever the light, through
 * {@link WhipShaders#unlit}. Vanilla only raises their block light to 15, which still goes through the lightmap, so a
 * glowing handle looked torch-lit and dimmed at night. Blocks placed in the world are drawn by their chunk layer and are
 * unchanged.
 * <p>
 * On this version a quad has no render type of its own and {@link ItemRenderer#render} takes the model's buffer once
 * for the whole model. Asking the buffer source for the unlit buffer in the middle of that model ends the model's own
 * batch when both share the source's common buffer (a named {@code render_type}, or the translucent item sheet), and the
 * next plain face then hit a finished buffer ("Not building!"). So, as on 1.20.1, the emissive faces are held back while
 * the model draws and drawn through the unlit type right after it, with the item's foil. Items drawn outside
 * {@code ItemRenderer.render} (a mod calling {@code renderModelLists} itself) are left as they are.
 */
@Mixin(ItemRenderer.class)
public abstract class QuadEmissionMixin {
    private static final String RENDER = "render(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;ZLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IILnet/minecraft/client/resources/model/BakedModel;)V";
    private static final String MODEL_LISTS = "Lnet/minecraft/client/renderer/entity/ItemRenderer;renderModelLists(Lnet/minecraft/client/resources/model/BakedModel;Lnet/minecraft/world/item/ItemStack;IILcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;)V";

    @Unique
    private static MultiBufferSource fundamentum$buffers;
    @Unique
    private static boolean fundamentum$translucent;
    @Unique
    private static boolean fundamentum$foil;
    /** Held-back faces, as the model would have drawn them (plain lists: a mixin package may not hold classes of its own). */
    @Unique
    private static final List<PoseStack.Pose> fundamentum$poses = new ArrayList<>();
    @Unique
    private static final List<BakedQuad> fundamentum$quads = new ArrayList<>();
    @Unique
    private static final List<float[]> fundamentum$colors = new ArrayList<>();
    @Unique
    private static final List<Integer> fundamentum$overlays = new ArrayList<>();

    @Inject(method = RENDER, at = @At(value = "INVOKE", target = MODEL_LISTS), require = 0)
    private void fundamentum$begin(ItemStack stack, ItemDisplayContext context, boolean leftHand, PoseStack pose, MultiBufferSource buffers,
                                   int light, int overlay, BakedModel model, CallbackInfo ci, @Local RenderType type) {
        fundamentum$buffers = buffers;
        fundamentum$translucent = type.sortOnUpload();
        fundamentum$foil = stack.hasFoil();
        fundamentum$clear();
    }

    @Inject(method = RENDER, at = @At(value = "INVOKE", target = MODEL_LISTS, shift = At.Shift.AFTER), require = 0)
    private void fundamentum$drawHeld(ItemStack stack, ItemDisplayContext context, boolean leftHand, PoseStack pose, MultiBufferSource buffers,
                                      int light, int overlay, BakedModel model, CallbackInfo ci) {
        MultiBufferSource source = fundamentum$buffers;
        fundamentum$buffers = null;
        if (source == null || fundamentum$quads.isEmpty()) {
            return;
        }
        for (int i = 0; i < fundamentum$quads.size(); i++) {
            BakedQuad quad = fundamentum$quads.get(i);
            float[] c = fundamentum$colors.get(i);
            RenderType unlit = WhipShaders.unlit(quad.getSprite().atlasLocation(), fundamentum$translucent);
            VertexConsumer to = ItemRenderer.getFoilBufferDirect(source, unlit, true, fundamentum$foil);
            to.putBulkData(fundamentum$poses.get(i), quad, c[0], c[1], c[2], c[3], LightTexture.FULL_BRIGHT, fundamentum$overlays.get(i), true);
        }
        fundamentum$clear();
    }

    @Inject(method = RENDER, at = @At("RETURN"), require = 0)
    private void fundamentum$end(ItemStack stack, ItemDisplayContext context, boolean leftHand, PoseStack pose, MultiBufferSource buffers,
                                 int light, int overlay, BakedModel model, CallbackInfo ci) {
        fundamentum$buffers = null;
        fundamentum$clear();
    }

    @WrapOperation(method = "renderQuadList", at = @At(value = "INVOKE",
        target = "Lcom/mojang/blaze3d/vertex/VertexConsumer;putBulkData(Lcom/mojang/blaze3d/vertex/PoseStack$Pose;Lnet/minecraft/client/renderer/block/model/BakedQuad;FFFFIIZ)V"),
        require = 0)
    private void fundamentum$holdBack(VertexConsumer consumer, PoseStack.Pose pose, BakedQuad quad, float r, float g, float b, float a,
                                      int light, int overlay, boolean readColor, Operation<Void> original) {
        if (fundamentum$buffers != null && fundamentum$emissive(quad)) {
            fundamentum$poses.add(pose.copy());
            fundamentum$quads.add(quad);
            fundamentum$colors.add(new float[] {r, g, b, a});
            fundamentum$overlays.add(overlay);
            return;
        }
        original.call(consumer, pose, quad, r, g, b, a, light, overlay, readColor);
    }

    @Unique
    private static void fundamentum$clear() {
        fundamentum$poses.clear();
        fundamentum$quads.clear();
        fundamentum$colors.clear();
        fundamentum$overlays.clear();
    }

    /** Block light 15 baked into every corner (Neo's face data writes it into the quad's lightmap coordinates). */
    @Unique
    private static boolean fundamentum$emissive(BakedQuad quad) {
        int[] v = quad.getVertices();
        if (v.length < 4 * IQuadTransformer.STRIDE) {
            return false;
        }
        for (int i = 0; i < 4; i++) {
            if ((v[i * IQuadTransformer.STRIDE + IQuadTransformer.UV2] & 0xFFFF) < 0xF0) {
                return false;
            }
        }
        return true;
    }
}
