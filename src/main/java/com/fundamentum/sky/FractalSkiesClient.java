package com.fundamentum.sky;

import com.fundamentum.client.IrisSky;
import com.fundamentum.moon.MoonsClient;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import java.util.Comparator;
import java.util.OptionalDouble;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.server.permission.handler.NeoPermissionProviderCheck;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * Draws the fractal sky ({@link FractalSky}) the moon, night event or dimension calls for: a cube round the camera,
 * right after the vanilla sky, through {@code fundamentum:core/fractal_sky}, which works the fractal out per pixel from
 * the view direction. It fades in and out over the sky's {@code fade_seconds}, and blends into the vanilla sky toward
 * the horizon. A sky with {@code melt} also draws the melting vision over the world ({@code fundamentum:post/melt}),
 * scaled by {@link SkyConfig}. {@code /fundamentum_sky preview <id> | off} (client command) shows a sky by id.
 * Under a shader pack it is drawn at the same point into the pack's own sky buffer ({@link IrisSky}), so the pack
 * composites it as its sky.
 */
@EventBusSubscriber(modid = "fundamentum", value = Dist.CLIENT)
public final class FractalSkiesClient {
    private FractalSkiesClient() { }

    private static RenderPipeline.Builder sky(String name) {
        return RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withLocation(Identifier.fromNamespaceAndPath("fundamentum", "pipeline/" + name))
            .withVertexShader(Identifier.fromNamespaceAndPath("fundamentum", "core/fractal_sky"))
            .withFragmentShader(Identifier.fromNamespaceAndPath("fundamentum", "core/fractal_sky"))
            .withVertexBinding(0, DefaultVertexFormat.POSITION)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
            .withCull(false);
    }

    /** In the sky's own pass, before the world: no depth test, as vanilla's sky (that pass has no depth with Improved Fog). */
    private static final RenderPipeline SKY = sky("fractal_sky").build();
    /** Under a shader pack, after the solid world: at the far plane, so only where nothing was drawn. */
    private static final RenderPipeline PACK_SKY = sky("fractal_sky_pack").withShaderDefine("SKY_AT_FAR")
        .withDepthStencilState(new DepthStencilState(DepthStencilState.DEFAULT.depthTest(), false)).build();
    private static final RenderPipeline MELT = RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
        .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
        .withLocation(Identifier.fromNamespaceAndPath("fundamentum", "pipeline/melt"))
        .withVertexShader("core/screentriangle")
        .withFragmentShader(Identifier.fromNamespaceAndPath("fundamentum", "post/melt"))
        .withBindGroupLayout(BindGroupLayouts.IN_SAMPLER)
        .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
        .withColorTargetState(ColorTargetState.DEFAULT)
        .build();

    private static GpuBuffer cube;
    private static TextureTarget copy;
    private static FractalSky shown;
    private static FractalSky preview;
    private static float alpha;
    private static float alphaO;

    @SubscribeEvent
    public static void pipelines(RegisterRenderPipelinesEvent event) {
        event.registerStaticPipeline(SKY, RenderPassLayouts.COLOR_ONLY, RenderPassLayouts.COLOR_DEPTH);
        event.registerStaticPipeline(MELT, RenderPassLayouts.COLOR_ONLY);
    }

    /** The sky a preview shows instead of the one data calls for (null: back to data). For tests and the command. */
    public static void preview(FractalSky sky) {
        preview = sky;
    }

    /** The sky being drawn now, or null. */
    public static FractalSky shown() {
        return alpha > 0.0F ? shown : null;
    }

    /** How far the shown sky has faded in, 0..1. */
    public static float alpha() {
        return alpha;
    }

    private static FractalSky wanted() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return null;
        }
        if (preview != null) {
            return preview;
        }
        String dim = mc.level.dimension().identifier().toString();
        return FractalSkies.all().stream().filter(s -> s.matches(MoonsClient.moon(), MoonsClient.event(), dim))
            .max(Comparator.comparingInt(FractalSky::priority)).orElse(null);
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        FractalSky want = wanted();
        alphaO = alpha;
        if (want != null && shown == null) {
            shown = want;
        }
        if (shown != null && cube == null) {
            cube = buildCube();                              // here, since nothing can be uploaded inside a render pass
        }
        float step = shown == null ? 1.0F : 1.0F / (20.0F * shown.fadeSeconds());
        if (want != null && want.equals(shown)) {
            alpha = Math.min(1.0F, alpha + step);
        } else {
            alpha = Math.max(0.0F, alpha - step);           // fade the old one out before the next comes in
            if (alpha <= 0.0F) {
                shown = want;
            }
        }
    }

    private static float alpha(float partialTick) {
        return alphaO + (alpha - alphaO) * partialTick;
    }

    /** For screenshots: the sky's clock in seconds, or -1 for the real one. */
    static float timeOverride = -1.0F;

    private static float seconds() {
        if (timeOverride >= 0.0F) {
            return timeOverride;
        }
        return (float) (Util.getMillis() % 100_000_000L / 1000.0);
    }

    /** This frame's sky, held back for {@link #drawPackSky} because a shader pack is on. */
    private static GpuBufferSlice packTransforms;

    /** Called in the render pass vanilla's sky was just drawn in. */
    public static void afterSky(RenderPass pass) {
        packTransforms = null;
        FractalSky sky = shown;
        float a = alpha(Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false));
        if (sky == null || a <= 0.0F || cube == null || !SkyConfig.FRACTAL_SKIES.getAsBoolean()) {
            return;
        }
        GpuBufferSlice transforms = transforms(sky, a, RenderSystem.getModelViewMatrixCopy());
        if (IrisSky.colorTarget() != null) {
            packTransforms = transforms;
        } else {
            draw(pass, SKY, transforms);
        }
    }

    /** Whether {@link #drawPackSky} has a sky to draw this frame. */
    public static boolean packSkyWaits() {
        return packTransforms != null;
    }

    /**
     * Under a shader pack, into the pack's sky buffer, which it composites as its own sky (its final pass would draw over
     * anything else; its tone mapping keeps the colours close to the shaders-off sky, so they go in as they are).
     * The pack's depth is Minecraft's, so the depth target stays main's. No render pass may be open.
     */
    public static void drawPackSky() {
        GpuBufferSlice transforms = packTransforms;
        packTransforms = null;
        GpuTextureView colour = IrisSky.colorTarget();
        GpuTextureView depth = Minecraft.getInstance().gameRenderer.mainRenderTarget().getDepthTextureView();
        if (transforms == null || colour == null || depth == null) {
            return;
        }
        RenderPassLayout layout = RenderPassLayout.simple("Fundamentum pack sky", colour.texture().getFormat(), depth.texture().getFormat());
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "Fundamentum fractal sky", layout,
                colour, Optional.empty(), depth, OptionalDouble.empty())) {
            draw(pass, PACK_SKY, transforms);
        }
    }

    private static void draw(RenderPass pass, RenderPipeline pipeline, GpuBufferSlice transforms) {
        pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline, pass.activeSubpass()));
        RenderSystem.bindDefaultUniforms(pass);
        pass.setUniform("DynamicTransforms", transforms);
        pass.setVertexBuffer(0, cube.slice());
        pass.draw(36, 1, 0, 0);
    }

    private static GpuBufferSlice transforms(FractalSky s, float a, Matrix4f modelView) {
        Matrix4f params = new Matrix4f(
            s.fractal(), s.iterations(), seconds(), a,
            s.zoomSpeed(), s.zoomDepth(), s.paletteSpeed(), s.morphSpeed(),
            s.centerX(), s.centerY(), s.brightness(), s.rotationSpeed(),
            s.palette(), s.horizon(), s.mapping(), s.scale());
        Vector4f tint = new Vector4f((s.tint() >> 16 & 255) / 255.0F, (s.tint() >> 8 & 255) / 255.0F, (s.tint() & 255) / 255.0F, 1.0F);
        return RenderSystem.getDynamicUniforms().writeTransform(modelView, tint, new Vector3f(s.tour() ? 1.0F : 0.0F, 0.0F, 0.0F), params);
    }

    @SubscribeEvent
    public static void afterLevel(RenderLevelStageEvent.AfterLevel event) {
        FractalSky sky = shown;
        if (sky == null || sky.melt() <= 0.0F || !SkyConfig.MELT.getAsBoolean()) {
            return;
        }
        float k = alpha(Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false)) * sky.melt()
            * SkyConfig.MELT_INTENSITY.get().floatValue();
        if (k > 0.001F) {
            melt(k);
        }
    }

    private static void melt(float strength) {
        RenderTarget main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        if (main.getColorTexture() == null) {
            return;
        }
        if (copy == null || copy.width != main.width || copy.height != main.height) {
            if (copy != null) {
                copy.destroyBuffers();
            }
            copy = new TextureTarget("Fundamentum melt", main.width, main.height, main.getColorTexture().getFormat(), null);
        }
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        encoder.copyTextureToTexture(main.getColorTexture(), copy.getColorTexture(), 0, 0, 0, 0, 0, main.width, main.height);
        GpuBufferSlice transforms = RenderSystem.getDynamicUniforms().writeTransform(new Matrix4f(),
            new Vector4f(strength, seconds(), 0.0F, 0.0F), new Vector3f(), new Matrix4f());
        try (RenderPass pass = encoder.createRenderPass(() -> "Fundamentum melt", RenderPassLayouts.COLOR_ONLY, main.getColorTextureView(), Optional.empty())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(MELT, pass.activeSubpass()));
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("DynamicTransforms", transforms);
            pass.setUniform("InSampler", copy.getColorTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            pass.draw(3, 1, 0, 0);
        }
    }

    /** Six faces 100 blocks out, two triangles each. */
    private static GpuBuffer buildCube() {
        try (ByteBufferBuilder bytes = ByteBufferBuilder.exactlySized(36 * DefaultVertexFormat.POSITION.getVertexSize())) {
            BufferBuilder b = new BufferBuilder(bytes, PrimitiveTopology.TRIANGLES, DefaultVertexFormat.POSITION);
            float r = 100.0F;
            float[][] corners = new float[8][];
            for (int i = 0; i < 8; i++) {
                corners[i] = new float[] {(i & 1) == 0 ? -r : r, (i & 2) == 0 ? -r : r, (i & 4) == 0 ? -r : r};
            }
            int[][] faces = {{0, 1, 3, 2}, {4, 6, 7, 5}, {0, 4, 5, 1}, {2, 3, 7, 6}, {0, 2, 6, 4}, {1, 5, 7, 3}};
            for (int[] f : faces) {
                for (int i : new int[] {f[0], f[1], f[2], f[0], f[2], f[3]}) {
                    b.addVertex(corners[i][0], corners[i][1], corners[i][2]);
                }
            }
            try (MeshData mesh = b.buildOrThrow()) {
                return RenderSystem.getDevice().createBuffer(() -> "Fundamentum fractal sky cube", GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST,
                    mesh.vertexBuffer());
            }
        }
    }

    @SubscribeEvent
    public static void commands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("fundamentum_sky")
            // only with a sky to show: another mod's or pack's, or the Psychedelic Moon switched on
            .requires(new NeoPermissionProviderCheck<>(s -> FractalSkies.all().stream().anyMatch(k -> !k.id().toString().startsWith("fundamentum:"))
                || PsychedelicMoon.ENABLED.get()))
            .then(Commands.literal("off").executes(c -> {
                preview(null);
                c.getSource().sendSuccess(() -> Component.translatable("commands.fundamentum.sky.off"), false);
                return 1;
            }))
            .then(Commands.literal("preview").then(Commands.argument("id", StringArgument.greedyString()).executes(c -> {
                String id = StringArgument.getString(c, "id");
                FractalSky sky = FractalSkies.all().stream().filter(s -> s.id().toString().equals(id)).findFirst().orElse(null);
                if (sky == null) {
                    c.getSource().sendFailure(Component.translatable("commands.fundamentum.sky.unknown", id));
                    return 0;
                }
                preview(sky);
                c.getSource().sendSuccess(() -> Component.translatable("commands.fundamentum.sky.preview", id), false);
                return 1;
            }))));
    }
}
