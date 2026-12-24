package com.fundamentum.clicktest;

import com.fundamentum.client.Emissive;
import com.fundamentum.whip.WhipCordFx;
import com.fundamentum.whip.WhipShaders;
import com.mojang.blaze3d.pipeline.PipelineCache;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import java.lang.reflect.Field;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import net.neoforged.neoforge.client.pipeline.RenderPipelineManager;

/**
 * Test runs only ({@code -Pclicktest}): checks that every blended render type of the mod has a registered pipeline for
 * each transparency stage, then turns Improved Transparency on and draws every whip cord look, the halo and the unlit
 * types in front of the camera for three seconds. Without the stages the game throws at the first frame.
 */
@EventBusSubscriber(modid = "fundamentum", value = Dist.CLIENT)
public final class OitDraw extends Screen {
    private static final Identifier WHITE = Identifier.withDefaultNamespace("textures/block/white_concrete.png");
    private static int ticks = -1;
    private static int frames;
    private static boolean before;

    public OitDraw() {
        super(Component.literal("improved transparency"));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** The world only, so a picture shows the cords. */
    @Override
    public void extractBackground(net.minecraft.client.gui.GuiGraphicsExtractor g) {
    }

    /** Every render type drawn as plain geometry. The glint ones take an item's vertices, so they are only checked. */
    private static Map<String, RenderType> drawn() {
        Map<String, RenderType> out = new LinkedHashMap<>();
        for (WhipCordFx fx : WhipCordFx.values()) out.put("cord " + fx, WhipShaders.type(fx, WHITE));
        out.put("halo", WhipShaders.halo());
        out.put("additive", Emissive.additive(null));
        out.put("unlit cutout", WhipShaders.unlit(WHITE, false));
        out.put("unlit translucent", WhipShaders.unlit(WHITE, true));
        return out;
    }

    @Override
    public void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (ticks < 0) {
            try {
                stages();
            } catch (ReflectiveOperationException e) {
                e.printStackTrace();
                GuideClick.say("FAIL could not read the transparency pipelines: " + e);
            }
            before = mc.options.improvedTransparency().get();
            mc.options.improvedTransparency().set(true);
            ticks = 0;
        } else if (ticks < 60 && ++ticks == 60) {
            GuideClick.check(frames >= 10, "drew every cord look with Improved Transparency on for " + frames + " frames");
            mc.options.improvedTransparency().set(before);
        }
    }

    @SubscribeEvent
    public static void draw(SubmitCustomGeometryEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (ticks < 0 || ticks >= 60 || !mc.gameRenderer.useImprovedTransparency()) return;
        frames++;
        Vec3 look = mc.player.getLookAngle();
        Vec3 side = look.cross(new Vec3(0, 1, 0)).normalize();
        int n = 0;
        for (RenderType type : drawn().values()) {
            Vec3 mid = look.scale(4).add(side.scale((n++ - 5) * 0.5));
            Vec3[] p = {mid.add(0, 1.2, 0), mid.add(0, 0.4, 0), mid.add(0, -0.4, 0), mid.add(0, -1.2, 0)};
            event.getSubmitNodeCollector().submitCustomGeometry(event.getPoseStack(), type,
                (at, buffer) -> Emissive.strip(at, buffer, p, 0.3, 0.3, 0xC0FFFFFF));
        }
    }

    @SuppressWarnings("unchecked")
    private static void stages() throws ReflectiveOperationException {
        Map<String, RenderType> types = drawn();
        for (boolean translucent : new boolean[] {false, true}) {
            for (boolean special : new boolean[] {false, true}) {
                types.put("glint translucent=" + translucent + " special=" + special, WhipShaders.unlitGlint(WHITE, translucent, special));
            }
        }
        // 26.4.1: NeoForge keeps mods' plain pipelines; the stages are asked for again whenever the option changes
        Field statics = RenderPipelineManager.class.getDeclaredField("STATIC_PIPELINES");
        statics.setAccessible(true);
        Set<RenderPipeline> registered = new HashSet<>();
        for (PipelineCache.Key key : (Set<PipelineCache.Key>) statics.get(null)) registered.add(key.pipeline());
        Field state = RenderType.class.getDeclaredField("state");
        state.setAccessible(true);
        Field provider = RenderSetup.class.getDeclaredField("pipelineProvider");
        provider.setAccessible(true);
        Set<RenderPipeline> seen = new HashSet<>();
        int blended = 0;
        for (Map.Entry<String, RenderType> e : types.entrySet()) {
            RenderType type = e.getValue();
            Function<OitStage, RenderPipeline> pipelines = (Function<OitStage, RenderPipeline>) provider.get(state.get(type));
            seen.add(pipelines.apply(null));
            if (!type.hasBlending()) continue;
            blended++;
            for (OitStage stage : OitStage.values()) {
                RenderPipeline p = pipelines.apply(stage);
                if (p == null || !p.getLocation().getPath().startsWith("pipeline/oit_")) {
                    GuideClick.say("FAIL " + e.getKey() + " has no pipeline for " + stage);
                }
            }
        }
        GuideClick.check(blended == 10, "blended render types with their stages checked: " + blended);
        // a blended pipeline added later must be listed above; the sky draws outside the transparency passes
        for (RenderPipeline p : registered) {
            String path = p.getLocation().getPath();
            if (!p.getLocation().getNamespace().equals("fundamentum") || path.startsWith("pipeline/oit_")
                || path.startsWith("pipeline/fractal_sky") || seen.contains(p)) continue;
            for (ColorTargetState target : p.getColorTargetStates()) {
                if (target != null && target.blendFunction().isPresent()) GuideClick.say("FAIL " + p.getLocation() + " blends but no checked render type uses it");
            }
        }
    }
}
