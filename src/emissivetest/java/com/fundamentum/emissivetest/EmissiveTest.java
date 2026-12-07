package com.fundamentum.emissivetest;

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
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.event.ScreenEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Test runs only ({@code gradlew runClient -Pemissivetest}): draws item models whose first element has block light 15
 * and whose second has none through the real {@link Minecraft#renderBuffers()} buffer source, the way the hotbar and
 * the hand do. It checks that nothing throws, that the glowing faces went to the unlit render type and the plain faces
 * to the model's own, then writes EMISSIVETEST PASS or FAIL to the log and emissivetest-result.txt and closes.
 */
public final class EmissiveTest {
    private EmissiveTest() { }

    private static final Logger LOG = LoggerFactory.getLogger("emissivetest");
    private static final String[] MODELS = {"cutout_glow", "translucent_glow", "default_glow"};
    private static final int FACE_VERTICES = 6 * 4;
    private static int frames;
    private static boolean done;

    static {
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

    private static ResourceLocation key(String name) {
        return new ResourceLocation("emissivetest", "item/" + name);
    }

    @Mod.EventBusSubscriber(modid = "fundamentum", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Models {
        private Models() { }

        @SubscribeEvent
        public static void register(ModelEvent.RegisterAdditional event) {
            for (String name : MODELS) {
                event.register(key(name));
            }
        }
    }

    @Mod.EventBusSubscriber(modid = "fundamentum", value = Dist.CLIENT)
    public static final class Run {
        private Run() { }

        @SubscribeEvent
        public static void frame(ScreenEvent.Render.Post event) {
            Minecraft mc = Minecraft.getInstance();
            if (done || mc.getOverlay() != null || ++frames < 5) {
                return;
            }
            done = true;
            List<String> failures = new ArrayList<>();
            int cases = 0;
            ItemStack[] stacks = {new ItemStack(Items.STICK), new ItemStack(Items.STONE), new ItemStack(Items.ENCHANTED_GOLDEN_APPLE)};
            ItemDisplayContext[] contexts = {ItemDisplayContext.GUI, ItemDisplayContext.FIRST_PERSON_RIGHT_HAND, ItemDisplayContext.GROUND};
            for (String name : MODELS) {
                BakedModel model = mc.getModelManager().getModel(key(name));
                if (model == mc.getModelManager().getMissingModel()) {
                    failures.add(name + ": test model did not load");
                    continue;
                }
                for (ItemStack stack : stacks) {
                    for (ItemDisplayContext context : contexts) {
                        cases++;
                        String label = name + " " + stack.getItem() + " " + context;
                        String fail = drawOnce(mc, model, stack, context);
                        if (fail != null) {
                            failures.add(label + ": " + fail);
                        }
                    }
                }
            }
            finish(mc, cases, failures);
        }
    }

    /** Draws one item through the real buffer source and flushes it; returns a failure or null. */
    private static String drawOnce(Minecraft mc, BakedModel model, ItemStack stack, ItemDisplayContext context) {
        MultiBufferSource.BufferSource real = mc.renderBuffers().bufferSource();
        Counting counting = new Counting(real);
        PoseStack pose = new PoseStack();
        pose.translate(40.0F, 40.0F, 100.0F);
        pose.scale(16.0F, -16.0F, 16.0F);
        try {
            mc.getItemRenderer().render(stack, context, false, pose, counting, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, model);
            real.endBatch();
        } catch (Throwable t) {
            try {
                real.endBatch();
            } catch (Throwable ignored) {
                // the buffers may be left broken by the failure itself
            }
            StringWriter trace = new StringWriter();
            t.printStackTrace(new PrintWriter(trace));
            return "threw " + trace;
        }
        int unlit = 0;
        int other = 0;
        for (Map.Entry<String, int[]> e : counting.vertices.entrySet()) {
            if (e.getKey().contains("glint")) {
                continue;
            }
            if (e.getKey().contains("entity_translucent_emissive")) {
                unlit += e.getValue()[0];
            } else {
                other += e.getValue()[0];
            }
        }
        if (unlit != FACE_VERTICES || other != FACE_VERTICES) {
            return "expected " + FACE_VERTICES + " unlit and " + FACE_VERTICES + " lit vertices, got " + unlit + " and " + other + " " + counting.summary();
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

    /** Hands out the real buffers and counts the vertices each render type receives. */
    private static final class Counting implements MultiBufferSource {
        private final MultiBufferSource real;
        final Map<String, int[]> vertices = new LinkedHashMap<>();

        Counting(MultiBufferSource real) {
            this.real = real;
        }

        @Override
        public VertexConsumer getBuffer(RenderType type) {
            int[] count = vertices.computeIfAbsent(type.toString().split(":", 2)[0], k -> new int[1]);
            return new CountingConsumer(real.getBuffer(type), count);
        }

        String summary() {
            StringBuilder b = new StringBuilder("{");
            vertices.forEach((k, v) -> b.append(k).append('=').append(v[0]).append(' '));
            return b.append('}').toString();
        }
    }

    private record CountingConsumer(VertexConsumer to, int[] count) implements VertexConsumer {
        @Override
        public VertexConsumer vertex(double x, double y, double z) {
            to.vertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer color(int r, int g, int b, int a) {
            to.color(r, g, b, a);
            return this;
        }

        @Override
        public VertexConsumer uv(float u, float v) {
            to.uv(u, v);
            return this;
        }

        @Override
        public VertexConsumer overlayCoords(int u, int v) {
            to.overlayCoords(u, v);
            return this;
        }

        @Override
        public VertexConsumer uv2(int u, int v) {
            to.uv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer normal(float x, float y, float z) {
            to.normal(x, y, z);
            return this;
        }

        @Override
        public void endVertex() {
            count[0]++;
            to.endVertex();
        }

        @Override
        public void defaultColor(int r, int g, int b, int a) {
            to.defaultColor(r, g, b, a);
        }

        @Override
        public void unsetDefaultColor() {
            to.unsetDefaultColor();
        }
    }
}
