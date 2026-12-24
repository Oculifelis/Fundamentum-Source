package com.fundamentum.guide;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** The picker shows one cell per theme family, with a chip per look along the cell's bottom. */
class GuideThemeFamiliesTest {
    private static final Map<String, String> DEFAULT = new HashMap<>();

    private static List<GuideThemeFamilies.Family<String>> group(Map<String, String> parent, Map<String, String> dv, String... ids) {
        return GuideThemeFamilies.group(List.of(ids), parent::get, dv::get, Comparator.naturalOrder());
    }

    @Test
    void parentAndVariantsShareOneCellWithTheDefaultFirst() {
        Map<String, String> parent = Map.of("oak", "planks", "spruce", "planks", "cherry", "planks");
        Map<String, String> dv = Map.of("planks", "oak");
        List<GuideThemeFamilies.Family<String>> f = group(parent, dv, "spruce", "dark", "planks", "oak", "cherry");
        assertEquals(2, f.size());
        assertEquals("dark", f.get(0).parent());
        assertEquals(List.of("dark"), f.get(0).looks());
        assertFalse(f.get(0).chips());
        assertEquals("planks", f.get(1).parent());
        assertEquals(List.of("oak", "cherry", "spruce"), f.get(1).looks());
        assertTrue(f.get(1).chips());
    }

    @Test
    void parentWithoutDefaultIsItsOwnFirstLook() {
        List<GuideThemeFamilies.Family<String>> f = group(Map.of("umber", "parchment", "sepia", "parchment"), DEFAULT,
            "umber", "parchment", "sepia");
        assertEquals(1, f.size());
        assertEquals(List.of("parchment", "sepia", "umber"), f.get(0).looks());
    }

    @Test
    void variantWithoutItsParentGetsItsOwnCell() {
        List<GuideThemeFamilies.Family<String>> f = group(Map.of("ash", "missing"), DEFAULT, "ash", "dark");
        assertEquals(List.of("ash", "dark"), f.stream().map(GuideThemeFamilies.Family::parent).toList());
        assertEquals(List.of("ash"), f.get(0).looks());
    }

    @Test
    void lookInUse() {
        GuideThemeFamilies.Family<String> f = new GuideThemeFamilies.Family<>("planks", List.of("oak", "cherry"));
        assertEquals("oak", f.inUse("planks"));
        assertEquals("cherry", f.inUse("cherry"));
        assertNull(f.inUse("dark"));
        assertNull(f.inUse(null));
        assertTrue(f.has("planks"));
        assertTrue(f.has("oak"));
        assertFalse(f.has("dark"));
    }

    @Test
    void chipRowSitsInTheBottomRightCorner() {
        // 141 x 79 cells, as on a full size picker
        assertEquals(12, GuideThemeFamilies.fit(141));
        int sx = GuideThemeFamilies.rowX(100, 141, 5);
        assertEquals(100 + 141 - 6 - 5 * 11 + 2, sx);
        int sy = GuideThemeFamilies.rowY(50, 79);
        assertEquals(50 + 79 - 15, sy);
        assertEquals(0, GuideThemeFamilies.chipAt(sx, sy, 100, 50, 141, 79, 5));
        assertEquals(0, GuideThemeFamilies.chipAt(sx - 1, sy + 4, 100, 50, 141, 79, 5));
        assertEquals(1, GuideThemeFamilies.chipAt(sx + 11, sy + 8, 100, 50, 141, 79, 5));
        assertEquals(4, GuideThemeFamilies.chipAt(sx + 4 * 11 + 8, sy, 100, 50, 141, 79, 5));
        assertEquals(-1, GuideThemeFamilies.chipAt(sx + 5 * 11, sy, 100, 50, 141, 79, 5));
        assertEquals(-1, GuideThemeFamilies.chipAt(sx - 2, sy, 100, 50, 141, 79, 5));
        assertEquals(-1, GuideThemeFamilies.chipAt(sx, sy - 2, 100, 50, 141, 79, 5));
        assertEquals(-1, GuideThemeFamilies.chipAt(sx, sy + 10, 100, 50, 141, 79, 5));
        assertEquals(-1, GuideThemeFamilies.chipAt(sx, sy, 100, 50, 141, 79, 0));
    }

    /** The shipped themes load with no problems, and the families are Planks, Stone, Solarized and the rest. */
    @Test
    void shippedThemesFormTheirFamilies() throws IOException {
        Path dir = Path.of("src/main/resources/assets/fundamentum/fundamentum/guide_themes");
        Map<String, JsonObject> raw = new TreeMap<>();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".json")).toList()) {
                String name = f.getFileName().toString();
                raw.put("fundamentum:" + name.substring(0, name.length() - 5), JsonParser.parseString(Files.readString(f)).getAsJsonObject());
            }
        }
        List<String> problems = new ArrayList<>();
        Map<String, JsonObject> out = GuideThemeVariants.resolve(raw, problems);
        assertTrue(problems.isEmpty(), problems.toString());
        assertEquals(raw.keySet(), out.keySet());
        Map<String, String> parent = new HashMap<>();
        Map<String, String> dv = new HashMap<>();
        Map<String, String> names = new HashMap<>();
        out.forEach((id, j) -> {
            if (j.has("parent")) parent.put(id, j.get("parent").getAsString());
            if (j.has("default_variant")) dv.put(id, j.get("default_variant").getAsString());
            names.put(id, j.has("name") ? j.get("name").getAsString() : id);
        });
        java.util.Set<String> halves = new java.util.HashSet<>();
        out.forEach((id, j) -> {
            if (j.has("light_variant")) halves.add(j.get("light_variant").getAsString());
        });
        List<GuideThemeFamilies.Family<String>> f = GuideThemeFamilies.group(
            out.keySet().stream().filter(id -> !halves.contains(id)).toList(), parent::get, dv::get,
            Comparator.comparing(names::get, String.CASE_INSENSITIVE_ORDER));
        Map<String, List<String>> fams = new HashMap<>();
        for (GuideThemeFamilies.Family<String> x : f) fams.put(x.parent(), x.looks());
        assertEquals(List.of("fundamentum:oak_planks", "fundamentum:cherry", "fundamentum:crimson", "fundamentum:spruce",
            "fundamentum:warped"), fams.get("fundamentum:planks"));
        assertEquals(List.of("fundamentum:deepslate", "fundamentum:blackstone", "fundamentum:nether"), fams.get("fundamentum:stone"));
        assertEquals("Planks", names.get("fundamentum:planks"));
        assertEquals("Stone", names.get("fundamentum:stone"));
        // dark and light are one theme with a mode: the light look is a light_variant, not a cell or a chip
        assertEquals(List.of("fundamentum:bracket", "fundamentum:bracket_carbon", "fundamentum:bracket_dracula",
            "fundamentum:bracket_gruvbox", "fundamentum:bracket_hyperfuse", "fundamentum:bracket_solarized_dark"),
            fams.get("fundamentum:bracket"));
        assertEquals("fundamentum:bracket_light", out.get("fundamentum:bracket").get("light_variant").getAsString());
        assertEquals(List.of("fundamentum:plain"), fams.get("fundamentum:plain"));
        assertEquals("fundamentum:light", out.get("fundamentum:plain").get("light_variant").getAsString());
        assertFalse(out.containsKey("fundamentum:dark"));
        assertFalse(out.get("fundamentum:bracket_light").has("light_variant"));
        assertEquals("Bracket", names.get("fundamentum:bracket"));
        assertEquals(List.of("fundamentum:parchment", "fundamentum:umber"), fams.get("fundamentum:parchment"));
        // old ids keep their look: the variant takes the old file's tiles
        assertEquals(out.get("fundamentum:planks").get("texture"), out.get("fundamentum:oak_planks").get("texture"));
        assertEquals(f.size(), out.size() - parent.size());
    }

    /** A theme with dark page text names a dark heading too; the default heading is white and vanishes on a light page. */
    @Test
    void shippedLightThemesHaveDarkHeadings() throws IOException {
        Path dir = Path.of("src/main/resources/assets/fundamentum/fundamentum/guide_themes");
        Map<String, JsonObject> raw = new TreeMap<>();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".json")).toList()) {
                String name = f.getFileName().toString();
                raw.put("fundamentum:" + name.substring(0, name.length() - 5), JsonParser.parseString(Files.readString(f)).getAsJsonObject());
            }
        }
        List<String> problems = new ArrayList<>();
        List<String> white = new ArrayList<>();
        GuideThemeVariants.resolve(raw, problems).forEach((id, j) -> {
            JsonObject page = j.has("page") ? j.getAsJsonObject("page") : new JsonObject();
            String text = page.has("text") ? page.get("text").getAsString() : "#FFFFFF";
            String heading = page.has("heading") ? page.get("heading").getAsString() : "#FFFFFF";
            if (luma(text) < 0.5 && luma(heading) >= 0.5) white.add(id);
        });
        assertTrue(white.isEmpty(), "light headings on a light page: " + white);
    }

    private static double luma(String hex) {
        int c = (int) Long.parseLong(hex.substring(1), 16);
        return (0.2126 * (c >> 16 & 0xFF) + 0.7152 * (c >> 8 & 0xFF) + 0.0722 * (c & 0xFF)) / 255;
    }
}
