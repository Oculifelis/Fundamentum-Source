package com.fundamentum.whip;

import com.fundamentum.client.Emissive;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Test runs only ({@code gradlew runClient -Pglowdrawtest}, started through the hidden test kit): draws one ribbon with
 * every cord, halo and unlit render type in front of the player, with the world's ticks frozen, and takes the same picture with
 * Improved Transparency off and on, in clear air and in thick fog, near and far. Each ribbon must show in clear air, and must
 * look the same with the option off and on. Writes GLOWDRAWTEST PASS or FAIL to the log and glowdrawtest-result.txt, and
 * the pictures glowdraw-<clear|fog-near|fog-far>-<off|on>.png to the screenshots folder.
 */
@EventBusSubscriber(modid = "fundamentum", value = Dist.CLIENT)
public final class GlowDrawTest {
    private static final Logger LOG = LoggerFactory.getLogger("glowdrawtest");
    private static final Identifier WHITE = Identifier.fromNamespaceAndPath("fundamentum", "textures/misc/white.png");
    private static final double NEAR = 5, FAR = 11, GAP = 0.8, HALF_HEIGHT = 1.2, WIDTH = 0.5;
    /** The most a ribbon's average colour may move, 0 to 255 (the transparency stages keep less precision than one blend). */
    private static final double SAME = 10;

    /** {@code oneSided}: a look that hides faces seen from behind, as {@link Emissive#strip}'s are; it gets quads facing the player. */
    private record Ribbon(String name, RenderType type, int argb, boolean oneSided) {
        Ribbon(String name, RenderType type, int argb) {
            this(name, type, argb, false);
        }
    }

    private static List<Ribbon> ribbons = List.of();
    private static int ticks;
    private static NativeImage bare;
    private static final Map<String, NativeImage> OFF = new HashMap<>();
    private static final List<String> FAILURES = new ArrayList<>();
    private static final StringBuilder REPORT = new StringBuilder();
    private static int compared;
    private static double distance = NEAR;
    private static boolean fog;
    private static boolean done;

    private GlowDrawTest() { }

    private static List<Ribbon> make() {
        List<Ribbon> out = new ArrayList<>();
        for (WhipCordFx fx : WhipCordFx.values()) {
            if (fx != WhipCordFx.NONE) out.add(new Ribbon(fx.name().toLowerCase(Locale.ROOT), WhipShaders.type(fx, WHITE), 0xE060A0FF));
        }
        out.add(new Ribbon("halo", Emissive.halo(), 0xFFFFA040));
        out.add(new Ribbon("additive", Emissive.additive(null), 0x8060FF80));
        out.add(new Ribbon("unlit_translucent", Emissive.translucent(WHITE), 0x80FF4060, true));
        out.add(new Ribbon("unlit_cutout", Emissive.solid(WHITE), 0xFFFF4060, true));
        // not full red: the glint would take it over full, which only the transparency stages keep (core/item does the same)
        out.add(new Ribbon("unlit_translucent_glint", WhipShaders.unlitGlint(WHITE, true, false), 0x80A04060, true));
        return out;
    }

    /** Sideways place of ribbon {@code i}; the player looks along +z, so +x is on the left. */
    private static double side(int i) {
        return ((ribbons.size() - 1) / 2.0 - i) * GAP;
    }

    @SubscribeEvent
    public static void draw(SubmitCustomGeometryEvent event) {
        double width = WIDTH * distance / NEAR;
        for (int i = 0; i < ribbons.size(); i++) {
            Vec3[] path = new Vec3[13];
            for (int k = 0; k < path.length; k++) {
                // further off and as much larger, so every picture has the ribbons in the same place
                path[k] = new Vec3(side(i), HALF_HEIGHT * (1 - 2.0 * k / (path.length - 1)), NEAR).scale(distance / NEAR);
            }
            Ribbon ribbon = ribbons.get(i);
            event.getSubmitNodeCollector().submitCustomGeometry(event.getPoseStack(), ribbon.type, (at, buffer) -> {
                if (ribbon.oneSided) facing(at, buffer, path[0], path[path.length - 1], width / 2, ribbon.argb);
                else Emissive.strip(at, buffer, path, width, width, ribbon.argb);
            });
        }
    }

    /** One upright quad whose front is towards the player, who looks along +z. */
    private static void facing(PoseStack.Pose at, VertexConsumer buffer, Vec3 top, Vec3 bottom, double half, int argb) {
        corner(at, buffer, top.add(half, 0, 0), 0, 0, argb);
        corner(at, buffer, bottom.add(half, 0, 0), 0, 1, argb);
        corner(at, buffer, bottom.add(-half, 0, 0), 1, 1, argb);
        corner(at, buffer, top.add(-half, 0, 0), 1, 0, argb);
    }

    private static void corner(PoseStack.Pose at, VertexConsumer buffer, Vec3 p, float u, float v, int argb) {
        buffer.addVertex(at, (float) p.x, (float) p.y, (float) p.z).setColor(argb).setUv(u, v)
            .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(at, 0, 0, -1);
    }

    @SubscribeEvent
    public static void thickFog(ViewportEvent.RenderFog event) {
        if (fog) {
            event.setNearPlaneDistance(1);
            event.setFarPlaneDistance(14);
        }
    }

    @SubscribeEvent
    public static void fogColour(ViewportEvent.ComputeFogColor event) {
        if (fog) {
            event.setRed(0.55F);
            event.setGreen(0.6F);
            event.setBlue(0.7F);
        }
    }

    private static void scene(boolean foggy, double at) {
        fog = foggy;
        distance = at;
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        MinecraftServer server = mc.getSingleplayerServer();
        if (done || mc.level == null || mc.player == null || server == null) return;
        try {
            switch (++ticks) {
                case 300 -> {
                    String who = mc.player.getScoreboardName();
                    server.execute(() -> {
                        for (String c : List.of("time set midnight", "weather clear", "gamemode spectator " + who, "tp " + who + " 0.5 120 0.5 0 0")) {
                            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), c);
                        }
                    });
                    if (!mc.gui.hud.isHidden()) mc.gui.hud.toggle();
                    mc.options.improvedTransparency().set(false);
                    // the game draws clouds over light with the option off and behind it with it on, for every mod's light
                    mc.options.cloudStatus().set(CloudStatus.OFF);
                    // flying widens the view, and compare() works out the ribbons' places from the plain one
                    mc.options.fovEffectScale().set(0.0);
                    // the glint moves by the clock, not by ticks, so it would sit elsewhere in each picture
                    mc.options.glintSpeed().set(0.0);
                }
                case 360 -> server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "tick freeze"));
                case 400 -> shot(mc, "glowdraw-none", image -> bare = image);
                case 410 -> ribbons = make();
                case 440 -> take(mc, "clear", false);
                case 450 -> scene(true, NEAR);
                case 470 -> take(mc, "fog-near", false);
                case 480 -> scene(true, FAR);
                case 500 -> take(mc, "fog-far", false);
                case 510 -> {
                    scene(false, NEAR);
                    mc.options.improvedTransparency().set(true);
                }
                case 650 -> take(mc, "clear", true);
                case 660 -> scene(true, NEAR);
                case 680 -> take(mc, "fog-near", true);
                case 690 -> scene(true, FAR);
                case 710 -> take(mc, "fog-far", true);
                case 780 -> throw new IllegalStateException("the pictures never came back");
                default -> { }
            }
        } catch (RuntimeException e) {
            LOG.error("GLOWDRAWTEST threw", e);
            finish(mc, List.of(e.toString()), "");
        }
    }

    private static void take(Minecraft mc, String scene, boolean improved) {
        if (mc.gameRenderer.useImprovedTransparency() != improved) {
            throw new IllegalStateException("Improved Transparency did not switch " + (improved ? "on" : "off"));
        }
        shot(mc, "glowdraw-" + scene + (improved ? "-on" : "-off"), image -> {
            if (!improved) {
                OFF.put(scene, image);
            } else {
                compare(mc, scene, image);
                if (++compared == 3) finish(mc, FAILURES, REPORT.toString());
            }
        });
    }

    private static void shot(Minecraft mc, String name, java.util.function.Consumer<NativeImage> then) {
        Screenshot.takeScreenshot(mc.gameRenderer.mainRenderTarget(), image -> {
            try {
                Path dir = mc.gameDirectory.toPath().resolve("screenshots");
                Files.createDirectories(dir);
                image.writeToFile(dir.resolve(name + ".png"));
            } catch (java.io.IOException e) {
                LOG.error("GLOWDRAWTEST could not write {}", name, e);
            }
            then.accept(image);
        });
    }

    private static void compare(Minecraft mc, String scene, NativeImage on) {
        NativeImage off = OFF.get(scene);
        if (off == null || bare == null) {
            FAILURES.add("an earlier picture is missing for " + scene);
            return;
        }
        double perBlock = on.getHeight() / 2.0 / (NEAR * Math.tan(Math.toRadians(mc.options.fov().get() / 2.0)));
        for (int i = 0; i < ribbons.size(); i++) {
            int cx = (int) (on.getWidth() / 2.0 - side(i) * perBlock);
            int cy = on.getHeight() / 2;
            int rx = (int) (WIDTH * perBlock * 0.4), ry = (int) (HALF_HEIGHT * perBlock * 0.8);
            double[] a = mean(bare, cx, cy, rx, ry), b = mean(off, cx, cy, rx, ry), c = mean(on, cx, cy, rx, ry);
            double shows = far(a, b), showsOn = far(a, c), moved = far(b, c);
            String name = scene + " " + ribbons.get(i).name;
            REPORT.append(String.format(Locale.ROOT, "%s: shows %.1f off, %.1f on, moved %.1f%n", name, shows, showsOn, moved));
            if (scene.equals("clear") && (shows < 4 || showsOn < 4)) FAILURES.add(name + " is not drawn");
            if (moved > SAME) FAILURES.add(name + " looks different (" + String.format(Locale.ROOT, "%.1f", moved) + ")");
        }
    }

    private static double[] mean(NativeImage image, int cx, int cy, int rx, int ry) {
        double[] sum = new double[3];
        int n = 0;
        for (int y = Math.max(0, cy - ry); y < Math.min(image.getHeight(), cy + ry); y++) {
            for (int x = Math.max(0, cx - rx); x < Math.min(image.getWidth(), cx + rx); x++) {
                int p = image.getPixel(x, y);
                sum[0] += p >> 16 & 255;
                sum[1] += p >> 8 & 255;
                sum[2] += p & 255;
                n++;
            }
        }
        for (int i = 0; i < 3; i++) sum[i] /= Math.max(1, n);
        return sum;
    }

    /** The largest channel difference. */
    private static double far(double[] a, double[] b) {
        return Math.max(Math.abs(a[0] - b[0]), Math.max(Math.abs(a[1] - b[1]), Math.abs(a[2] - b[2])));
    }

    private static void finish(Minecraft mc, List<String> failures, String report) {
        if (done) return;
        done = true;
        String line = failures.isEmpty() ? "GLOWDRAWTEST PASS " + ribbons.size() + " render types, 3 scenes" : "GLOWDRAWTEST FAIL " + String.join("; ", failures);
        LOG.info("{}\n{}", line, report);
        try {
            Files.writeString(mc.gameDirectory.toPath().resolve("glowdrawtest-result.txt"), line + System.lineSeparator() + report, StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            LOG.error("GLOWDRAWTEST could not write the result file", e);
        }
    }
}
