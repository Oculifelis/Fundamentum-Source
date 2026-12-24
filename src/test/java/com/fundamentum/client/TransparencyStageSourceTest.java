package com.fundamentum.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * 26.3 and later: with Improved Transparency on, the game throws for a blended render type without pipelines for its three
 * transparency stages. Reads the sources; the -Pclicktest client run checks the real render types.
 */
class TransparencyStageSourceTest {
    @Test
    void everyRenderSetupCanTakeTheStages() throws IOException {
        List<String> bad = new ArrayList<>();
        int found = 0;
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path p : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                String s = Files.readString(p);
                found += s.split("RenderSetup\\.builder\\(", -1).length - 1;
                // the builder takes a pipeline for each stage; this one says there are none
                if (s.contains("RenderSetup.nonOitBuilder(")) bad.add(p.getFileName().toString());
            }
        }
        assertTrue(found > 0, "no render setups found");
        assertEquals(List.of(), bad);
    }

    @Test
    void ourBlendedShadersDrawTheStages() throws IOException {
        for (String name : new String[] {"whip_cord", "item_unlit"}) {
            String s = Files.readString(Path.of("src/main/resources/assets/fundamentum/shaders/core/" + name + ".fsh"));
            for (String need : new String[] {"#include <minecraft:oit.glsl>", "executeAlphaOnlyPhase(", "sampleColorForAccumulation("}) {
                assertTrue(s.contains(need), name + ".fsh has no " + need);
            }
        }
    }
}
