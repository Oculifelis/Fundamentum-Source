package com.fundamentum.hudshot;

import com.fundamentum.client.Keys;
import com.fundamentum.hud.HudLayers;
import com.fundamentum.hud.client.HudLayerRenderer;
import com.fundamentum.party.client.PartyHud;
import com.fundamentum.party.PartyConfig;
import com.fundamentum.party.PartySync;
import com.fundamentum.party.PartyView;
import com.fundamentum.stat.client.StatClient;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.lwjgl.glfw.GLFW;

/**
 * Test runs only ({@code gradlew runClient -Phudshot=party}): a one-player client cannot show a party, so this feeds the
 * party tracker made-up rosters and member states (as the server's messages would) and saves
 * screenshots/hudshot-party-*.png at 1920x1080: a party of three, a party with a faction company, a large party in
 * COMPACT and in SCROLL with the party key held, away rows, downed and dead, and away rows hidden. The server's own
 * tracker messages are stopped for the run so they do not replace the made-up ones. Log lines start with HUDSHOT; the
 * last is DONE failed=N.
 */
@EventBusSubscriber(modid = "fundamentum", value = Dist.CLIENT)
public final class PartyShot {
    private PartyShot() { }

    private static final int PARTY = 0;
    private static final int COMPANY = 2;
    private static final int NEAR = PartyView.ONLINE | PartyView.POSITION | PartyView.HAS_MANA | PartyView.HAS_STAMINA;

    private static int t;
    private static int failed;
    private static boolean holdKey;

    /** One made-up member: where it stands relative to the player (blocks east, south) and its state. */
    private record Fake(String name, int flags, int health, int absorption, int mana, int stamina, int dx, int dz,
                        String dimension, int downed, String effectA, String effectB) {
        static Fake near(String name, int health, int dx, int dz, String a, String b) {
            return new Fake(name, NEAR, health, 0, 200, 150, dx, dz, "minecraft:overworld", 0, a, b);
        }
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (!"party".equals(HudPerf.MODE) || !HudPerf.done) return;
        Minecraft mc = Minecraft.getInstance();
        MinecraftServer server = mc.getSingleplayerServer();
        if (mc.player == null || server == null) return;
        stopServerSync();
        if (holdKey) Keys.PARTY.setDown(true);
        t++;
        try {
            step(mc, server);
        } catch (Exception e) {
            fail("step " + t + " threw " + e);
            e.printStackTrace();
        }
    }

    private static void step(Minecraft mc, MinecraftServer server) throws Exception {
        switch (t) {
            case 1 -> {
                if (mc.screen != null) mc.setScreen(null);
                // The stat list from the test data shares the top-left corner; only the tracker is on these shots.
                HudLayers.setEnabled(StatClient.LAYER, false);
                cmd(server, "time set 6000");
                cmd(server, "weather clear 1000000");
                server.execute(() -> {
                    var p = server.getPlayerList().getPlayers().get(0);
                    p.snapTo(p.getX(), p.getY(), p.getZ(), 135.0F, 8.0F);
                });
                mc.options.hideGui = false;
                mc.options.guiScale().set(3);
                size(mc);
            }
            case 20 -> {
                var w = mc.getWindow();
                if (w.getWidth() != 1920 || w.getHeight() != 1080) {
                    say("the OS kept " + w.getWidth() + "x" + w.getHeight() + ", driving the resize to 1920x1080");
                    windowCall(w, "onResize", 1920, 1080);
                    windowCall(w, "onFramebufferResize", 1920, 1080);
                }
                mc.options.guiScale().set(3);
                mc.resizeGui();
            }
            case 40 -> {
                var w = mc.getWindow();
                var rt = mc.getMainRenderTarget();
                say("window " + w.getWidth() + "x" + w.getHeight() + " target " + rt.width + "x" + rt.height + " gui scale " + w.getGuiScale());
                check(rt.width == 1920 && rt.height == 1080, " the render target is 1920x1080");
                // 1. a small party of three
                settings(PartyConfig.LargeParty.COMPACT, true);
                push(List.of(party()), List.of(List.of(
                    Fake.near("Kai", 230, 9, 8, "minecraft:speed", ""),
                    Fake.near("Zuri", 120, -22, 22, "minecraft:poison", "minecraft:regeneration"),
                    Fake.near("Alex", 255, 5, -6, "", ""))));
            }
            case 80 -> shot(mc, "1-party-of-three", 3);
            case 85 -> {
                // 2. a party and a faction company
                push(List.of(party(), company()), List.of(
                    List.of(Fake.near("Kai", 230, 9, 8, "minecraft:speed", ""),
                        Fake.near("Zuri", 120, -22, 22, "minecraft:poison", "")),
                    List.of(Fake.near("Bram", 200, 30, -12, "minecraft:strength", ""),
                        Fake.near("Ines", 90, -15, -40, "minecraft:weakness", "minecraft:speed"),
                        Fake.near("Oskar", 255, 60, 5, "", ""))));
            }
            case 125 -> shot(mc, "2-party-and-company", 5);
            case 130 -> {
                // 3. a large party, compact rows past the fourth
                settings(PartyConfig.LargeParty.COMPACT, true);
                push(List.of(party()), List.of(large()));
            }
            case 170 -> shot(mc, "3-large-compact", 9);
            case 175 -> {
                // 4. the same party in SCROLL with the party key held
                settings(PartyConfig.LargeParty.SCROLL, true);
                holdKey = true;
                Keys.PARTY.setDown(true);
            }
            case 215 -> {
                check(Keys.PARTY.isDown() && mc.screen == null, " the party key is held");
                shot(mc, "4-large-scroll-held", 9);
            }
            case 220 -> {
                holdKey = false;
                Keys.PARTY.setDown(false);
                // 5. away rows: far, other dimension, offline
                settings(PartyConfig.LargeParty.COMPACT, true);
                push(List.of(party()), List.of(away()));
            }
            case 260 -> shot(mc, "5-away", 5);
            case 265 -> {
                // 6. one downed and one dead member: the downed one started at 30 s and has 18 s left
                List<Fake> members = List.of(
                    Fake.near("Kai", 230, 9, 8, "minecraft:speed", ""),
                    new Fake("Zuri", PartyView.ONLINE | PartyView.POSITION | PartyView.DOWNED, 0, 0, 0, 0, -14, 12, "minecraft:overworld", 30, "", ""),
                    new Fake("Alex", PartyView.ONLINE | PartyView.POSITION | PartyView.DEAD, 0, 0, 0, 0, 20, -25, "minecraft:overworld", 0, "", ""),
                    Fake.near("Noor", 170, -6, -10, "", ""));
                push(List.of(party()), List.of(members));
                state(mc, List.of(new PartySync.Delta(1, PartySync.F_DOWNED, 0, 0, 0, 0, 0, 0, 0, "", 18, "", "")));
            }
            case 305 -> shot(mc, "6-downed-and-dead", 4);
            case 310 -> {
                // 7. the away rows again with show_far, show_other_dimension and show_offline off
                settings(PartyConfig.LargeParty.COMPACT, false);
                push(List.of(party()), List.of(away()));
            }
            case 350 -> shot(mc, "7-away-hidden", 2);
            case 355 -> {
                // 8. the stat list back on: the tracker sits under it in the same corner
                settings(PartyConfig.LargeParty.COMPACT, true);
                HudLayers.setEnabled(StatClient.LAYER, null);
                push(List.of(party()), List.of(List.of(
                    Fake.near("Kai", 230, 9, 8, "minecraft:speed", ""),
                    Fake.near("Zuri", 120, -22, 22, "minecraft:poison", "minecraft:regeneration"),
                    Fake.near("Alex", 255, 5, -6, "", ""))));
            }
            case 395 -> {
                var w = mc.getWindow();
                int[] stats = HudLayerRenderer.box(StatClient.LAYER, w.getGuiScaledWidth(), w.getGuiScaledHeight());
                int[] party = HudLayerRenderer.box(PartyHud.LAYER, w.getGuiScaledWidth(), w.getGuiScaledHeight());
                say("stats box " + java.util.Arrays.toString(stats) + " party box " + java.util.Arrays.toString(party));
                check(stats != null && stats[3] > 0 && stats[2] > 0, " the stat list shows");
                check(stats != null && party != null && party[1] >= stats[1] + stats[3], " the tracker starts under the stat list");
                shot(mc, "8-below-stats", 3);
            }
            case 405 -> {
                say("DONE failed=" + failed);
                mc.stop();
            }
            default -> { }
        }
    }

    private static List<Fake> large() {
        String[] names = {"Kai", "Zuri", "Alex", "Noor", "Bram", "Ines", "Tomas", "Lena", "Hugo", "Mira", "Oskar", "Yuki"};
        int[] health = {230, 120, 255, 170, 200, 90, 255, 60, 210, 140, 255, 180};
        List<Fake> out = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            double a = i * 2.4;
            int r = 6 + i * 7;
            out.add(Fake.near(names[i], health[i], (int) (Math.cos(a) * r), (int) (Math.sin(a) * r),
                i % 3 == 1 ? "minecraft:poison" : i % 4 == 0 ? "minecraft:speed" : "", ""));
        }
        return out;
    }

    private static List<Fake> away() {
        return List.of(
            Fake.near("Kai", 230, 9, 8, "minecraft:speed", ""),
            Fake.near("Alex", 200, 5, -6, "", ""),
            new Fake("Zuri", PartyView.ONLINE | PartyView.POSITION | PartyView.FAR | PartyView.HAS_MANA, 160, 0, 0, 0, 240, -180, "minecraft:overworld", 0, "", ""),
            new Fake("Noor", PartyView.ONLINE | PartyView.POSITION | PartyView.OTHER_DIMENSION, 210, 0, 0, 0, 40, 12, "minecraft:the_nether", 0, "", ""),
            new Fake("Bram", 0, 150, 0, 0, 0, 0, 0, "", 0, "", ""));
    }

    private static PartySync.GroupInfo party() {
        return new PartySync.GroupInfo(PARTY, "party:shot", 0, "", "", true);
    }

    private static PartySync.GroupInfo company() {
        return new PartySync.GroupInfo(COMPANY, "Lantern Guild", 0x40C060, "minecraft:lantern", "honored", false);
    }

    private static void settings(PartyConfig.LargeParty large, boolean showAway) {
        PartyConfig.largeParty.set(large);
        PartyConfig.showFar.set(showAway);
        PartyConfig.showOtherDimension.set(showAway);
        PartyConfig.showOffline.set(showAway);
        PartyConfig.sharePosition.set(PartyConfig.Sharing.PARTY);
    }

    /** Sends the client a roster of these groups and every member's full state, as the server would. */
    private static void push(List<PartySync.GroupInfo> groups, List<List<Fake>> members) throws Exception {
        Minecraft mc = Minecraft.getInstance();
        List<PartySync.MemberInfo> ms = new ArrayList<>();
        List<PartySync.Delta> ds = new ArrayList<>();
        int px = mc.player.getBlockX();
        int pz = mc.player.getBlockZ();
        for (int g = 0; g < groups.size(); g++) {
            int order = 0;
            for (Fake f : members.get(g)) {
                UUID id = UUID.nameUUIDFromBytes(("partyshot:" + f.name()).getBytes(StandardCharsets.UTF_8));
                int index = ms.size();
                ms.add(new PartySync.MemberInfo(id, f.name(), g, order++));
                boolean share = groups.get(g).sharesPosition() && (f.flags() & PartyView.POSITION) != 0;
                int flags = share ? f.flags() : f.flags() & ~(PartyView.POSITION | PartyView.FAR | PartyView.OTHER_DIMENSION);
                ds.add(new PartySync.Delta(index, PartySync.F_ALL, flags, f.health(), f.absorption(), f.mana(), f.stamina(),
                    share ? px + f.dx() : 0, share ? pz + f.dz() : 0, share ? f.dimension() : "", f.downed(), f.effectA(), f.effectB()));
            }
        }
        Method roster = PartySync.class.getDeclaredMethod("clientRoster", PartySync.Roster.class);
        roster.setAccessible(true);
        roster.invoke(null, new PartySync.Roster(List.copyOf(groups), List.copyOf(ms)));
        state(mc, ds);
        say("pushed " + groups.size() + " group(s), " + ms.size() + " member(s)");
    }

    private static void state(Minecraft mc, List<PartySync.Delta> deltas) throws Exception {
        Method state = PartySync.class.getDeclaredMethod("clientState", PartySync.State.class);
        state.setAccessible(true);
        state.invoke(null, new PartySync.State(List.copyOf(deltas)));
    }

    /** Stops the integrated server sending tracker messages, so the made-up roster stays. */
    @SuppressWarnings("unchecked")
    private static void stopServerSync() {
        try {
            Field on = PartySync.class.getDeclaredField("ON");
            on.setAccessible(true);
            ((Set<UUID>) on.get(null)).clear();
        } catch (ReflectiveOperationException e) {
            fail("cannot reach PartySync.ON: " + e);
        }
    }

    private static void shot(Minecraft mc, String name, int rows) throws Exception {
        Class<?> hud = Class.forName("com.fundamentum.party.client.PartyHud");
        Method lines = hud.getDeclaredMethod("lines");
        lines.setAccessible(true);
        List<?> l = (List<?>) lines.invoke(null);
        int members = 0;
        for (Object o : l) {
            String s = o.toString();
            if (s.contains("FULL") || s.contains("COMPACT")) members++;
        }
        check(members == rows, " " + name + " draws " + rows + " member rows: " + members + " " + l);
        HudPerf.shot(mc, "party-" + name);
    }

    private static void size(Minecraft mc) {
        long handle = mc.getWindow().handle();
        GLFW.glfwSetWindowPos(handle, -4000, -4000);
        GLFW.glfwSetWindowSize(handle, 1920, 1080);
    }

    /** Calls the window's private resize callback (handle, w, h) as if the OS had sent that size. */
    private static void windowCall(com.mojang.blaze3d.platform.Window win, String name, int w, int h) {
        try {
            for (Method m : com.mojang.blaze3d.platform.Window.class.getDeclaredMethods()) {
                if (m.getName().equals(name) && m.getParameterCount() == 3) {
                    m.setAccessible(true);
                    m.invoke(win, win.handle(), w, h);
                    return;
                }
            }
            say("no Window." + name);
        } catch (Exception e) {
            say("Window." + name + " threw " + e);
        }
    }

    private static void cmd(MinecraftServer server, String command) {
        server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command));
    }

    private static void check(boolean ok, String what) {
        if (ok) say("PASS" + what);
        else fail(what.trim());
    }

    private static void fail(String why) {
        failed++;
        say("FAIL " + why);
    }

    private static void say(String line) {
        HudPerf.say(line);
    }
}
