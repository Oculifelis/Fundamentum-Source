package com.fundamentum.guide.client;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.sounds.SoundSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.lwjgl.sdl.SDLVideo;

/**
 * Dev client only: {@code gradlew runClient -Pguideshot} (or {@code -Dfundamentum.guideshot=true}). Muted and off screen,
 * from the title screen: the guide theme picker in each layout (fold headers, scroll away, side rail) at GUI scale 2 and
 * 3, each before and after scrolling the grid. Pictures go to run/screenshots/guideshot-*.png; log lines start with
 * GUIDESHOT. The player's own layout pick is put back before the client closes.
 */
@EventBusSubscriber(modid = "fundamentum", value = Dist.CLIENT)
public final class GuideShot {
    static final boolean ON = Boolean.getBoolean("fundamentum.guideshot");

    private static boolean hidden;
    private static int wait = -1;
    private static String before;
    private static final List<Runnable> STEPS = new ArrayList<>();

    private GuideShot() {}

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (!ON) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (!hidden) {
            hidden = true;
            SDLVideo.SDL_SetWindowPosition(mc.getWindow().handle(), -4000, -4000);
            SDLVideo.SDL_SetWindowSize(mc.getWindow().handle(), 1280, 720);
            mc.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0);
            mc.options.pauseOnLostFocus = false;
        }
        if (wait < 0) {
            if (mc.gui.screen() instanceof TitleScreen && mc.gui.overlay() == null) {
                plan(mc);
                wait = 40;
            }
            return;
        }
        if (wait > 0) {
            wait--;
            return;
        }
        if (STEPS.isEmpty()) {
            return;
        }
        STEPS.remove(0).run();
        wait = 15;
    }

    private static void plan(Minecraft mc) {
        before = GuidePrefs.themeLayout();
        say("window " + mc.getWindow().getWidth() + "x" + mc.getWindow().getHeight() + ", layout before " + before);
        for (int scale : new int[] {2, 3}) {
            for (String layout : GuidePrefs.LAYOUTS) {
                String name = layout + "-s" + scale;
                STEPS.add(() -> {
                    mc.options.guiScale().set(scale);
                    mc.resizeGui();
                    GuidePrefs.setThemeLayout(layout);
                    mc.gui.setScreen(new GuideThemePicker(new TitleScreen()));
                });
                STEPS.add(() -> grab(mc, name));
                STEPS.add(() -> {
                    Screen s = mc.gui.screen();
                    if (s != null) {
                        // the grid sits in the panel's middle (right of the rail in the rail layout)
                        double x = s.width / 2.0 + (layout.equals("rail") ? s.width / 8.0 : 0);
                        double y = s.height / 2.0 + 20;
                        for (int i = 0; i < 6; i++) s.mouseScrolled(x, y, 0, -1);
                    }
                });
                STEPS.add(() -> grab(mc, name + "-scrolled"));
            }
        }
        STEPS.add(() -> {
            GuidePrefs.setThemeLayout(before);
            mc.gui.setScreen(new TitleScreen());
            say("DONE");
        });
        STEPS.add(mc::stop);
    }

    private static void grab(Minecraft mc, String name) {
        Screenshot.grab(mc.gameDirectory, "guideshot-" + name + ".png", mc.gameRenderer.mainRenderTarget(), 1, msg -> say("saved " + name));
    }

    private static void say(String line) {
        System.out.println("GUIDESHOT " + line);
    }
}
