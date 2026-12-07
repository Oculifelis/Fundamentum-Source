package com.fundamentum.flail;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.logging.LogUtils;
import java.io.Reader;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ModelEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.slf4j.Logger;

/**
 * Draws a flail's {@code parts} block in the world: each link and the head as its own model on its segment of the
 * flail's chain. The models are named in {@code assets/<ns>/fundamentum/flail_models/<name>.json} as
 * {@code {"models": [...]}} so they are loaded; the held item keeps its own model.
 */
@EventBusSubscriber(modid = "fundamentum", value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class FlailPartsDraw {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();
    private static final Map<FlailParts, Piece[]> PREPARED = new WeakHashMap<>();

    /** One part: its model id, its joint in its own model (blocks), its turn from model axis to rest direction. */
    private record Piece(ResourceLocation model, Vector3f pivot, Quaternionf restTurn, Vector3f restDir) {
    }

    private FlailPartsDraw() {}

    @SubscribeEvent
    public static void models(ModelEvent.RegisterAdditional event) {
        Map<ResourceLocation, Resource> files = Minecraft.getInstance().getResourceManager()
            .listResources("fundamentum/flail_models", p -> p.getPath().endsWith(".json"));
        files.forEach((file, resource) -> {
            try (Reader reader = resource.openAsReader()) {
                JsonObject o = JsonParser.parseReader(reader).getAsJsonObject();
                for (JsonElement e : o.getAsJsonArray("models")) {
                    ResourceLocation id = ResourceLocation.tryParse(e.getAsString());
                    if (id == null) {
                        LOGGER.error("Flail model list {} names a bad model id {}", file, e);
                    } else {
                        event.register(ModelResourceLocation.standalone(id));
                    }
                }
            } catch (Exception ex) {
                LOGGER.error("Flail model list {} could not be read: {}", file, ex.toString());
            }
        });
    }

    private static Piece[] prepare(FlailParts parts) {
        double[][] rest = parts.restPoints();
        int n = parts.count();
        Piece[] out = new Piece[n];
        for (int k = 0; k < n; k++) {
            FlailParts.Part part = parts.segment(k);
            Vector3f restDir = new Vector3f((float) (rest[k + 1][0] - rest[k][0]), (float) (rest[k + 1][1] - rest[k][1]),
                (float) (rest[k + 1][2] - rest[k][2]));
            if (restDir.lengthSquared() < 1e-12F) {
                restDir.set(0, -1, 0);
            }
            restDir.normalize();
            Vector3f axis = new Vector3f((float) part.axis()[0], (float) part.axis()[1], (float) part.axis()[2]).normalize();
            Vector3f pivot = new Vector3f((float) part.pivot()[0], (float) part.pivot()[1], (float) part.pivot()[2]).div(16.0F);
            ResourceLocation id = ResourceLocation.tryParse(part.model());
            out[k] = new Piece(id == null ? ResourceLocation.withDefaultNamespace("missing") : id, pivot,
                new Quaternionf().rotationTo(axis, restDir), restDir);
        }
        return out;
    }

    /** The parts on the chain {@code p} (camera relative, the hand first), lit at each joint. */
    static void draw(PoseStack poseStack, MultiBufferSource buffers, Vec3[] p, int[] light, FlailParts parts) {
        Piece[] pieces;
        synchronized (PREPARED) {
            pieces = PREPARED.computeIfAbsent(parts, FlailPartsDraw::prepare);
        }
        Minecraft mc = Minecraft.getInstance();
        BakedModel missing = mc.getModelManager().getMissingModel();
        ModelBlockRenderer renderer = mc.getBlockRenderer().getModelRenderer();
        VertexConsumer buffer = buffers.getBuffer(Sheets.cutoutBlockSheet());
        float scale = (float) parts.scale;
        for (int i = 0; i < pieces.length && i + 1 < p.length; i++) {
            Piece piece = pieces[i];
            BakedModel model = mc.getModelManager().getModel(ModelResourceLocation.standalone(piece.model()));
            if (model == null || model == missing) {
                if (WARNED.add(piece.model().toString())) {
                    LOGGER.warn("Flail part model {} is not in any fundamentum/flail_models list, so it was never loaded", piece.model());
                }
                continue;
            }
            Vector3f dir = new Vector3f((float) (p[i + 1].x - p[i].x), (float) (p[i + 1].y - p[i].y), (float) (p[i + 1].z - p[i].z));
            Quaternionf turn = dir.lengthSquared() < 1e-12F ? new Quaternionf() : new Quaternionf().rotationTo(piece.restDir(), dir.normalize());
            poseStack.pushPose();
            poseStack.translate(p[i].x, p[i].y, p[i].z);
            poseStack.mulPose(turn);
            poseStack.mulPose(piece.restTurn());
            poseStack.scale(scale, scale, scale);
            poseStack.translate(-piece.pivot().x(), -piece.pivot().y(), -piece.pivot().z());
            renderer.renderModel(poseStack.last(), buffer, null, model, 1.0F, 1.0F, 1.0F, light[i], OverlayTexture.NO_OVERLAY);
            poseStack.popPose();
        }
    }
}
