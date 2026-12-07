package com.fundamentum.emissivetest;

import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import java.util.Map;
import net.minecraft.client.renderer.RenderPipelines;
import java.lang.reflect.Field;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.OutlineBufferSource;
import net.minecraft.client.renderer.SubmitNodeCollection;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.geometry.QuadCollection;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemDisplayContext;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.model.standalone.SimpleUnbakedStandaloneModel;
import net.neoforged.neoforge.client.model.standalone.StandaloneModelKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Test runs only ({@code gradlew runClient -Pemissivetest}): bakes item models whose first element has
 * {@code "light_emission": 15} and whose second has none, checks the glowing quads were given the unlit item render
 * type, then submits them the way the game draws a held, dropped or framed item (plain, with foil, with a glowing
 * outline) through the real buffer sources. Writes EMISSIVETEST PASS or FAIL to the log and emissivetest-result.txt,
 * then closes.
 */
public final class EmissiveTest {
    private EmissiveTest() { }

    private static final Logger LOG = LoggerFactory.getLogger("emissivetest");
    private static final String[] MODELS = {"glow", "glow_translucent"};
    private static final List<StandaloneModelKey<QuadCollection>> KEYS = new ArrayList<>();
    private static int frames;
    private static boolean done;

    static {
        for (String name : MODELS) {
            String id = "emissivetest:item/" + name;
            KEYS.add(new StandaloneModelKey<>(() -> id));
        }
        Thread watchdog = new Thread(() -> {
            try {
                Thread.sleep(600_000L);
            } catch (InterruptedException e) {
                return;
            }
            LOG.error("EMISSIVETEST FAIL timeout");
            Runtime.getRuntime().halt(2);
        }, "emissivetest-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
    }

    @EventBusSubscriber(modid = "fundamentum", value = Dist.CLIENT)
    public static final class Events {
        private Events() { }

        @SubscribeEvent
        public static void register(ModelEvent.RegisterStandalone event) {
            for (int i = 0; i < MODELS.length; i++) {
                event.register(KEYS.get(i), SimpleUnbakedStandaloneModel.quadCollection(Identifier.fromNamespaceAndPath("emissivetest", "item/" + MODELS[i])));
            }
        }

        @SubscribeEvent
        public static void frame(ScreenEvent.Render.Post event) {
            Minecraft mc = Minecraft.getInstance();
            if (done || mc.getOverlay() != null || ++frames < 5) {
                return;
            }
            done = true;
            run(mc);
        }
    }

    private static void run(Minecraft mc) {
        List<String> failures = new ArrayList<>();
        int cases = 0;
        for (int i = 0; i < MODELS.length; i++) {
            QuadCollection model = mc.getModelManager().getStandaloneModel(KEYS.get(i));
            if (model == null || model.getAll().isEmpty()) {
                failures.add(MODELS[i] + ": test model did not load");
                continue;
            }
            List<BakedQuad> quads = model.getAll();
            int glowing = 0;
            int plain = 0;
            for (BakedQuad quad : quads) {
                BakedQuad.MaterialInfo info = quad.materialInfo();
                boolean unlit = info.itemRenderType().toString().contains("fundamentum_unlit");
                if (info.lightEmission() >= 15) {
                    glowing++;
                    if (!unlit) {
                        failures.add(MODELS[i] + ": a quad with light_emission 15 kept " + info.itemRenderType());
                        break;
                    }
                } else {
                    plain++;
                    if (unlit) {
                        failures.add(MODELS[i] + ": a quad without light_emission was drawn unlit");
                        break;
                    }
                }
            }
            if (glowing != 6 || plain != 6) {
                failures.add(MODELS[i] + ": expected 6 glowing and 6 plain quads, got " + glowing + " and " + plain);
            }
            for (ItemStackRenderState.FoilType foil : ItemStackRenderState.FoilType.values()) {
                for (int outline : new int[] {0, 0xFFFFFFFF}) {
                    for (ItemDisplayContext context : new ItemDisplayContext[] {ItemDisplayContext.GUI, ItemDisplayContext.THIRD_PERSON_RIGHT_HAND, ItemDisplayContext.GROUND}) {
                        cases++;
                        String fail = drawOnce(mc, quads, context, outline, foil);
                        if (fail != null) {
                            failures.add(MODELS[i] + " " + context + " foil=" + foil + " outline=" + Integer.toHexString(outline) + ": " + fail);
                        }
                        // The glowing faces alone: every draw they make must be unlit, the glint overlay or the outline
                        cases++;
                        List<BakedQuad> glowingOnly = quads.stream().filter(q -> q.materialInfo().lightEmission() >= 15).toList();
                        fail = checkGlowingDraws(glowingOnly, context, outline, foil);
                        if (fail != null) {
                            failures.add(MODELS[i] + " glowing faces " + context + " foil=" + foil + " outline=" + Integer.toHexString(outline) + ": " + fail);
                        }
                    }
                }
            }
        }
        cases += checkPipelines(failures);
        finish(mc, cases, failures);
    }

    /**
     * Every pipeline the mod registers: depth tested, and the same way round as this version's world (the test was
     * reversed in 26.2), except the full-screen melt pass and the sky, which ignore depth as vanilla's do.
     */
    @SuppressWarnings("unchecked")
    private static int checkPipelines(List<String> failures) {
        List<RenderPipeline> ours = new ArrayList<>();
        try {
            for (String name : new String[] {"PIPELINES_BY_LOCATION", "OPTIONAL_PIPELINES_BY_LOCATION"}) {
                Field field;
                try {
                    field = RenderPipelines.class.getDeclaredField(name);
                } catch (NoSuchFieldException e) {
                    continue;
                }
                field.setAccessible(true);
                for (RenderPipeline pipeline : ((Map<Identifier, RenderPipeline>) field.get(null)).values()) {
                    if (pipeline.getLocation().getNamespace().equals("fundamentum")) {
                        ours.add(pipeline);
                    }
                }
            }
        } catch (ReflectiveOperationException e) {
            failures.add("could not read the registered pipelines: " + e);
        }
        if (ours.isEmpty()) {
            failures.add("no fundamentum pipelines registered");
        }
        CompareOp world = DepthStencilState.DEFAULT.depthTest();
        for (RenderPipeline pipeline : ours) {
            String path = pipeline.getLocation().getPath();
            DepthStencilState depth = pipeline.getDepthStencilState();
            String fail = null;
            if (path.equals("pipeline/melt")) {
                if (depth != null) {
                    fail = "the full-screen melt pass should not test depth";
                }
            } else if (path.equals("pipeline/fractal_sky")) {
                if (depth == null || depth.depthTest() != CompareOp.ALWAYS_PASS) {
                    fail = "the sky should draw whatever the depth";
                }
            } else if (depth == null) {
                fail = "has no depth test, so it shows through walls";
            } else if (depth.depthTest() != world) {
                fail = "tests depth with " + depth.depthTest() + " but the world draws with " + world + ", so it hides in front of things and shows behind them";
            }
            if (fail != null) {
                failures.add("pipeline " + pipeline.getLocation() + ": " + fail);
            }
        }
        LOG.info("EMISSIVETEST checked {} fundamentum pipelines: {}", ours.size(), ours.stream().map(p -> p.getLocation().getPath()).sorted().toList());
        return ours.size();
    }

    /** Submits one item and draws it through the real buffer sources, as the level and GUI renderers do. */
    private static String drawOnce(Minecraft mc, List<BakedQuad> quads, ItemDisplayContext context, int outline, ItemStackRenderState.FoilType foil) {
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        OutlineBufferSource outlines = mc.renderBuffers().outlineBufferSource();
        SubmitNodeCollection collection = new SubmitNodeStorage().order(0);
        PoseStack pose = new PoseStack();
        pose.translate(40.0F, 40.0F, 100.0F);
        pose.scale(16.0F, -16.0F, 16.0F);
        collection.submitItem(pose, context, LightCoordsUtil.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, outline, new int[0], quads, foil);
        ItemFeatureRenderer renderer = new ItemFeatureRenderer();
        try {
            renderer.renderSolid(collection, buffers, outlines);
            renderer.renderTranslucent(collection, buffers, outlines);
            buffers.endBatch();
            outlines.endOutlineBatch();
        } catch (Throwable t) {
            try {
                buffers.endBatch();
                outlines.endOutlineBatch();
            } catch (Throwable ignored) {
                // the buffers may be left broken by the failure itself
            }
            StringWriter trace = new StringWriter();
            t.printStackTrace(new PrintWriter(trace));
            return "threw " + trace;
        }
        return null;
    }

    /**
     * Draws an item's glowing faces through buffer sources that note every render type asked for, then checks them: none
     * a lit vanilla item type, every one of ours depth tested, an unlit draw, the glint overlay when the item is foiled,
     * and an outline draw when it is outlined.
     */
    private static String checkGlowingDraws(List<BakedQuad> quads, ItemDisplayContext context, int outline, ItemStackRenderState.FoilType foil) {
        List<RenderType> drawn = new ArrayList<>();
        List<RenderType> outlinedTypes = new ArrayList<>();
        try (ByteBufferBuilder bytes = new ByteBufferBuilder(1 << 16)) {
            MultiBufferSource.BufferSource buffers = new MultiBufferSource.BufferSource(bytes, new LinkedHashMap<>()) {
                @Override
                public VertexConsumer getBuffer(RenderType renderType) {
                    drawn.add(renderType);
                    return super.getBuffer(renderType);
                }
            };
            OutlineBufferSource outlines = new OutlineBufferSource() {
                @Override
                public VertexConsumer getBuffer(RenderType renderType) {
                    outlinedTypes.add(renderType);
                    return super.getBuffer(renderType);
                }
            };
            SubmitNodeCollection collection = new SubmitNodeStorage().order(0);
            PoseStack pose = new PoseStack();
            pose.translate(40.0F, 40.0F, 100.0F);
            pose.scale(16.0F, -16.0F, 16.0F);
            collection.submitItem(pose, context, LightCoordsUtil.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, outline, new int[0], quads, foil);
            ItemFeatureRenderer renderer = new ItemFeatureRenderer();
            renderer.renderSolid(collection, buffers, outlines);
            renderer.renderTranslucent(collection, buffers, outlines);
            buffers.endBatch();
            outlines.endOutlineBatch();
        } catch (Throwable t) {
            StringWriter trace = new StringWriter();
            t.printStackTrace(new PrintWriter(trace));
            return "threw " + trace;
        }
        List<String> names = new ArrayList<>();
        boolean unlit = false;
        boolean glint = false;
        for (RenderType type : drawn) {
            Identifier location = type.pipeline().getLocation();
            names.add(type + "@" + location);
            boolean ours = location.getNamespace().equals("fundamentum");
            if (!ours && location.getPath().startsWith("pipeline/item_")) {
                return "drawn lit through " + type + " (" + location + "); all draws: " + names;
            }
            if (ours && type.pipeline().getDepthStencilState() == null) {
                return type + " has no depth test, so the face shows through walls";
            }
            unlit |= ours && location.getPath().startsWith("pipeline/unlit_");
            glint |= !ours && location.getPath().contains("glint");
        }
        if (!unlit) {
            return "no unlit draw; all draws: " + names;
        }
        if (foil != ItemStackRenderState.FoilType.NONE && !glint) {
            return "no glint draw; all draws: " + names;
        }
        if (outline != 0 && (outlinedTypes.isEmpty() || outlinedTypes.stream().anyMatch(t -> t.outline().isEmpty()))) {
            return "no outline draw; outlined: " + outlinedTypes;
        }
        return null;
    }

    private static void finish(Minecraft mc, int cases, List<String> failures) {
        StringBuilder out = new StringBuilder();
        for (String f : failures) {
            LOG.error("EMISSIVETEST case failed: {}", f);
            out.append("FAILED ").append(f).append('\n');
        }
        String verdict = failures.isEmpty() ? "PASS" : "FAIL";
        String line = "EMISSIVETEST " + verdict + " cases=" + cases + " failed=" + failures.size();
        LOG.info(line);
        out.append(line).append('\n');
        try {
            Files.writeString(Path.of("emissivetest-result.txt"), out.toString(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            LOG.error("EMISSIVETEST could not write the result file", e);
        }
        if (failures.isEmpty()) {
            mc.stop();
        } else {
            Runtime.getRuntime().halt(1);
        }
    }
}
