package com.fundamentum.relic.client;

import com.fundamentum.guide.client.GuidePreviewProbe;
import com.fundamentum.relic.RelicDef;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.PoseStack;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Test runs only ({@code gradlew runClient -Prelicdrawtest}, started through the hidden test kit, which makes the world and
 * keeps the client muted, unfocused and off screen): once a world is open, draws the relic item of several living mobs
 * through the relic renderer (the path a placed relic, a held relic and a dropped relic all take), and reads the guide's
 * preview of the same mobs. Each must draw without its renderer failing. Writes RELICDRAWTEST PASS or FAIL to the log and
 * relicdrawtest-result.txt in the game folder.
 */
@EventBusSubscriber(modid = "fundamentum", value = Dist.CLIENT)
public final class RelicDrawTest {
    private static final Logger LOG = LoggerFactory.getLogger("relicdrawtest");
    /** Living mobs of several renderer families: humanoid with hand items, illager-like, villager, golem, plain mob, boss. */
    private static final String[] MOBS = {
        "minecraft:zombie", "minecraft:skeleton", "minecraft:piglin", "minecraft:villager",
        "minecraft:iron_golem", "minecraft:pig", "minecraft:wither"
    };
    private static int ticks;
    private static boolean done;

    private RelicDrawTest() { }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (done || mc.level == null || mc.player == null) {
            return;
        }
        if (++ticks < 40) {
            return;
        }
        done = true;
        List<String> failures = new ArrayList<>();
        RelicRenderer r = RelicRenderer.current;
        if (r == null) {
            failures.add("no relic renderer was made");
        } else {
            for (String mob : MOBS) {
                JsonObject json = new JsonObject();
                json.addProperty("boss", mob);
                RelicDef def = RelicDef.parse(json, "relicdrawtest_" + mob.substring(mob.indexOf(':') + 1));
                try {
                    r.drawItem(def, new PoseStack(), new RelicMeasure(), 0xF000F0, OverlayTexture.NO_OVERLAY, 0);
                } catch (RuntimeException ex) {
                    failures.add(mob + ": relic item threw " + ex);
                    continue;
                }
                if (!RelicRenderer.drawn(mob, 1)) {
                    failures.add(mob + ": the relic's figure could not be drawn");
                }
            }
        }
        for (String mob : MOBS) {
            String fail = GuidePreviewProbe.check(mob);
            if (fail != null) {
                failures.add(mob + ": guide preview: " + fail);
            }
        }
        String line = failures.isEmpty() ? "RELICDRAWTEST PASS " + MOBS.length + " relics, " + MOBS.length + " guide previews"
            : "RELICDRAWTEST FAIL " + failures.size() + ": " + String.join("; ", failures);
        if (failures.isEmpty()) {
            LOG.info(line);
        } else {
            LOG.error(line);
        }
        try {
            Files.writeString(mc.gameDirectory.toPath().resolve("relicdrawtest-result.txt"), line + System.lineSeparator(), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            LOG.error("RELICDRAWTEST could not write the result file", ex);
        }
    }
}
