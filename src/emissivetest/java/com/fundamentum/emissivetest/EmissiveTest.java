package com.fundamentum.emissivetest;

import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import java.util.Map;
import net.minecraft.client.renderer.RenderPipelines;
import com.mojang.blaze3d.vertex.PoseStack;
import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.feature.FeatureFrameContext;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import net.minecraft.client.renderer.feature.RenderTypeFeatureRenderer;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.geometry.QuadCollection;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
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
 * type and that it has an outline (so a glowing-effect item keeps its whole silhouette), then prepares them the way the
 * item feature renderer does for a held, dropped or framed item (plain, with foil, outlined). Writes EMISSIVETEST PASS
 * or FAIL to the log and emissivetest-result.txt, then closes.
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
            if (done || !mc.isGameLoadFinished() || ++frames < 5) {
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
            int wrong = 0;
            for (BakedQuad quad : quads) {
                RenderType type = quad.materialInfo().itemRenderType();
                boolean unlit = type.toString().contains("fundamentum_unlit");
                if (quad.materialInfo().lightEmission() >= 15) {
                    glowing++;
                    if (glowing == 1) {
                        LOG.info("EMISSIVETEST {} glowing face types: plain={} glint={} glint_special={}", MODELS[i], type,
                            quad.materialInfo().itemGlintRenderType(), quad.materialInfo().itemGlintSpecialRenderType());
                    }
                    if (!unlit) {
                        if (wrong++ == 0) {
                            failures.add(MODELS[i] + ": a quad with light_emission 15 kept " + type);
                        }
                    } else if (type.outline().isEmpty()) {
                        if (wrong++ == 0) {
                            failures.add(MODELS[i] + ": the unlit type has no outline, so an outlined item loses its glowing faces");
                        }
                    }
                } else {
                    plain++;
                    if (unlit && wrong++ == 0) {
                        failures.add(MODELS[i] + ": a quad without light_emission was drawn unlit");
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
                        String fail = prepareOnce(quads, context, outline, foil, new ArrayList<>());
                        if (fail != null) {
                            failures.add(MODELS[i] + " " + context + " foil=" + foil + " outline=" + Integer.toHexString(outline) + ": " + fail);
                        }
                        // The glowing faces alone: every draw they make must be unlit (glint included) or the outline
                        cases++;
                        List<BakedQuad> glowingOnly = quads.stream().filter(q -> q.materialInfo().lightEmission() >= 15).toList();
                        List<PreparedRenderType> drawn = new ArrayList<>();
                        fail = prepareOnce(glowingOnly, context, outline, foil, drawn);
                        if (fail == null) {
                            fail = checkDrawn(drawn, outline, foil);
                        }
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

    /** Builds the vertex data for one item submit through the real item feature renderer (no GPU draw). */
    private static String prepareOnce(List<BakedQuad> quads, ItemDisplayContext context, int outline, ItemStackRenderState.FoilType foil,
                                      List<PreparedRenderType> drawn) {
        PoseStack pose = new PoseStack();
        pose.translate(40.0F, 40.0F, 100.0F);
        pose.scale(16.0F, -16.0F, 16.0F);
        ItemFeatureRenderer.Submit submit = new ItemFeatureRenderer.Submit(pose.last().copy(), context, LightCoordsUtil.FULL_BRIGHT,
            OverlayTexture.NO_OVERLAY, outline, new int[0], quads, foil);
        ItemFeatureRenderer renderer = new ItemFeatureRenderer();
        try (StagedVertexBuffer staged = new StagedVertexBuffer(() -> "emissivetest", 1 << 16)) {
            FeatureFrameContext frame = new FeatureFrameContext(null, null, null, null, null, null, null, staged);
            try {
                renderer.beginPrepare(frame);
                renderer.prepareGroup(frame, List.of(submit), true);
                drawn.addAll(drawnTypes(renderer));
                renderer.finishPrepare(frame);
            } finally {
                renderer.finishExecute(frame);
                staged.endDraw();
            }
        } catch (Throwable t) {
            StringWriter trace = new StringWriter();
            t.printStackTrace(new PrintWriter(trace));
            return "threw " + trace;
        }
        return null;
    }

    /** The render types the renderer's prepared groups would draw with, in order. */
    @SuppressWarnings("unchecked")
    private static List<PreparedRenderType> drawnTypes(ItemFeatureRenderer renderer) throws ReflectiveOperationException {
        Field groupsField = RenderTypeFeatureRenderer.class.getDeclaredField("groups");
        groupsField.setAccessible(true);
        List<PreparedRenderType> out = new ArrayList<>();
        for (Object group : (List<Object>) groupsField.get(renderer)) {
            Field types = group.getClass().getDeclaredField("drawRenderTypes");
            types.setAccessible(true);
            out.addAll((List<PreparedRenderType>) types.get(group));
        }
        return out;
    }

    /**
     * Checks the draws of an item's glowing faces: none through a lit vanilla item pipeline, every one of ours depth
     * tested, an unlit draw for the face, which carries the glint (the standard or the special one) when the item is
     * foiled, and an outline draw when it is outlined.
     */
    private static String checkDrawn(List<PreparedRenderType> drawn, int outline, ItemStackRenderState.FoilType foil) {
        List<String> names = new ArrayList<>();
        boolean unlit = false;
        boolean outlined = false;
        for (PreparedRenderType type : drawn) {
            Identifier location = type.pipeline().getLocation();
            names.add(type.name() + "@" + location);
            boolean ours = location.getNamespace().equals("fundamentum");
            if (!ours && location.getPath().startsWith("pipeline/item_")) {
                return "drawn lit through " + type.name() + " (" + location + "); all draws: " + names;
            }
            if (ours && type.pipeline().getDepthStencilState() == null) {
                return type.name() + " has no depth test, so the face shows through walls";
            }
            if (type.name().startsWith("fundamentum_unlit")) {
                boolean glint = type.textures().stream().anyMatch(t -> t.name().equals("GlintSampler"));
                boolean special = type.name().endsWith("_glint_special");
                if (foil == ItemStackRenderState.FoilType.NONE && glint) {
                    return "an unfoiled face drew with the glint: " + type.name();
                }
                if (foil != ItemStackRenderState.FoilType.NONE && !glint) {
                    return "a foiled face drew without the glint: " + type.name();
                }
                if (foil == ItemStackRenderState.FoilType.SPECIAL && !special || foil == ItemStackRenderState.FoilType.STANDARD && special) {
                    return "a " + foil + " foiled face drew with the wrong glint: " + type.name();
                }
                unlit = true;
            }
            if (location.getPath().contains("outline")) {
                outlined = true;
            }
        }
        if (outline == 0 && !unlit) {
            return "no unlit draw; all draws: " + names;
        }
        if (outline != 0 && !outlined) {
            return "no outline draw; all draws: " + names;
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
