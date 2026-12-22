package com.fundamentum.clicktest;

import com.fundamentum.guide.client.GuideScreen;
import com.fundamentum.port.FId;
import com.mojang.blaze3d.platform.InputConstants;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.network.chat.Component;

/**
 * Test runs only ({@code -Pclicktest}): opened by the hidden client's {@code screen} step. Opens the guide at a page,
 * clicks another row of its list through the screen's own mouse handling and reads back that the guide moved there.
 */
public final class GuideClick extends Screen {
    private static boolean done;

    public GuideClick() {
        super(Component.literal("guide click"));
    }

    @Override
    public void tick() {
        if (done) return;
        done = true;
        Minecraft mc = Minecraft.getInstance();
        try {
            run(mc);
        } catch (Exception e) {
            e.printStackTrace();
            say("FAIL guide click threw " + e);
        }
        mc.gui.setScreen(null);
    }

    private static void run(Minecraft mc) throws Exception {
        mc.gui.setScreen(GuideScreen.at(FId.of("guidetest", "basics")));
        Screen guide = mc.gui.screen();
        Object before = get(guide, "view");
        List<?> rows = (List<?>) get(guide, "rows");
        int tx = ((Number) get(guide, "tx")).intValue();
        int ty = ((Number) get(guide, "ty")).intValue();
        int th = ((Number) get(guide, "th")).intValue();
        int scroll = ((Number) get(guide, "listScroll")).intValue();
        int row = ((Number) get(guide, "ROW")).intValue();
        for (int i = 0; i < rows.size(); i++) {
            Object target = call(rows.get(i), "target");
            double y = ty - scroll + i * row + row / 2.0;
            if (!"PAGE".equals(String.valueOf(call(rows.get(i), "kind"))) || target == null || target.equals(before) || y < ty || y >= ty + th) continue;
            press(guide, tx + 24, y, InputConstants.MOUSE_BUTTON_RIGHT);
            check(before.equals(get(guide, "view")), "guide ignores a right click on a page");
            press(guide, tx + 24, y, InputConstants.MOUSE_BUTTON_LEFT);
            Object after = get(guide, "view");
            check(target.equals(after), "guide left click opened the page: " + before + " -> " + after + ", wanted " + target);
            return;
        }
        say("FAIL guide click found no other page in the list: " + rows);
    }

    private static void press(Screen guide, double x, double y, int button) {
        MouseButtonEvent event = new MouseButtonEvent(x, y, new MouseButtonInfo(button, 0));
        guide.mouseClicked(event, false);
        guide.mouseReleased(event);
    }

    private static Object get(Object o, String name) throws ReflectiveOperationException {
        Field f = GuideScreen.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    private static Object call(Object o, String name) throws ReflectiveOperationException {
        Method m = o.getClass().getDeclaredMethod(name);
        m.setAccessible(true);
        return m.invoke(o);
    }

    static void check(boolean ok, String what) {
        say((ok ? "PASS " : "FAIL ") + what);
    }

    /** HIDDENTEST FAIL lines stop the hidden client run. */
    static void say(String line) {
        System.out.println("HIDDENTEST " + line);
    }
}
