package com.fundamentum.client;

import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The shader pack's sky buffer, for a mod's own sky drawn in the sky pass (the fractal skies).
 *
 * <p><b>Why.</b> Under Iris, vanilla's sky geometry is drawn by the pack's {@code gbuffers_skybasic} and
 * {@code gbuffers_skytextured} into the pack's colour buffer {@code colortex0}; the pack's deferred and composite passes
 * then keep that colour where nothing nearer was drawn, put its clouds, aurora and fog over it and tone-map it, and its
 * final pass overwrites Minecraft's main target. A mod pipeline Iris has no program for keeps its own shader but draws
 * into Minecraft's main target, so a sky drawn in the sky pass is lost under the pack's final picture. Handing the
 * pipeline to a pack program instead would replace its fragment shader (the pack's sky programs work their colour out
 * from the view direction or a texture, and fade custom skies out toward the horizon). So the sky keeps its own shader
 * and draws into the pack's {@code colortex0} itself: the pack composites it like its sky, with terrain, clouds and fog
 * over it. (26.4.1: once the solid world is drawn, see {@code PackSkyMixin}, since the sky no longer has a pass of its own.)
 *
 * <p>Everything is reflection on Iris 1.12 internals ({@code IrisRenderingPipeline.renderTargets}, the colour target
 * the gbuffers write after the prepare passes); {@link #colorTarget} is null without Iris, without a pack, or if
 * Iris's internals have changed, and the caller then draws as without a pack.
 */
public final class IrisSky {
    private static final Logger LOG = LoggerFactory.getLogger("fundamentum");

    private static boolean ready;
    private static Method getManager;
    private static Method getPipeline;
    private static Class<?> irisPipeline;
    private static Field renderTargets;
    private static Method flippedAfterPrepare;
    private static Method get;
    private static Method textureView;

    static {
        try {
            Class<?> iris = Class.forName("net.irisshaders.iris.Iris");
            getManager = iris.getMethod("getPipelineManager");
            getPipeline = Class.forName("net.irisshaders.iris.pipeline.PipelineManager").getMethod("getPipelineNullable");
            irisPipeline = Class.forName("net.irisshaders.iris.pipeline.IrisRenderingPipeline");
            renderTargets = irisPipeline.getDeclaredField("renderTargets");
            renderTargets.setAccessible(true);
            flippedAfterPrepare = irisPipeline.getMethod("getFlippedAfterPrepare");
            get = Class.forName("net.irisshaders.iris.targets.RenderTargets").getMethod("get", int.class);
            Class<?> target = Class.forName("net.irisshaders.iris.targets.RenderTarget");
            textureView = target.getMethod("getTextureView", boolean.class, boolean.class);
            ready = true;
        } catch (Throwable t) {
            ready = false;        // no Iris, or internals this doesn't know: draw as without a pack
        }
    }

    private IrisSky() { }

    private static boolean warned;

    /**
     * The pack's {@code colortex0} as the gbuffers (the sky included) write it this frame, as a render target for a
     * {@code RenderPass}, or null when no pack is on or it can't be found. Never close it: Iris owns the texture.
     */
    public static @Nullable GpuTextureView colorTarget() {
        if (!ready || !Emissive.shadersOn()) {
            return null;
        }
        try {
            Object pipeline = getPipeline.invoke(getManager.invoke(null));
            if (!irisPipeline.isInstance(pipeline)) {
                return null;
            }
            Object target = get.invoke(renderTargets.get(pipeline), 0);
            if (target == null) {
                return null;
            }
            boolean flipped = ((Set<?>) flippedAfterPrepare.invoke(pipeline)).contains(0);
            return (GpuTextureView) textureView.invoke(target, flipped, false);
        } catch (Throwable t) {
            if (!warned) {
                warned = true;
                LOG.warn("Fundamentum: can't find the shader pack's sky buffer, the fractal sky draws as without a pack", t);
            }
            ready = false;
            return null;
        }
    }
}
