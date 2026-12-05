package com.fundamentum.guide;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/** Theme variants take their parent's look and change only colours, accents and frame tint, one level deep. */
class GuideThemeVariantsTest {
    private static final String PARENT = """
        {"name": "Umber", "style": "plate", "tags": ["dark"],
         "colors": {"title": "#F0D8A0", "text": "#E8D8B8"},
         "plate": {"texture": "fundamentum:textures/gui/guide_plates/umber.png", "width": 65, "height": 38, "border": 5}}
        """;

    private static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    private static Map<String, JsonObject> themes(String... idsAndJson) {
        Map<String, JsonObject> m = new TreeMap<>();
        for (int i = 0; i < idsAndJson.length; i += 2) m.put(idsAndJson[i], json(idsAndJson[i + 1]));
        return m;
    }

    @Test
    void variantKeepsParentLookAndTakesNewColours() {
        List<String> problems = new ArrayList<>();
        Map<String, JsonObject> out = GuideThemeVariants.resolve(themes(
            "fundamentum:umber", PARENT,
            "fundamentum:umber_ash", "{\"parent\": \"fundamentum:umber\", \"name\": \"Umber Ash\", \"colors\": {\"title\": \"#C0C0C0\"},"
                + " \"plate\": {\"tint\": \"#30FFFFFF\"}}"), problems);
        assertTrue(problems.isEmpty(), problems.toString());
        JsonObject v = out.get("fundamentum:umber_ash");
        assertEquals("fundamentum:umber", v.get("parent").getAsString());
        assertEquals("Umber Ash", v.get("name").getAsString());
        assertEquals("plate", v.get("style").getAsString());
        assertEquals("#C0C0C0", v.getAsJsonObject("colors").get("title").getAsString());
        assertEquals("#E8D8B8", v.getAsJsonObject("colors").get("text").getAsString());
        assertEquals("fundamentum:textures/gui/guide_plates/umber.png", v.getAsJsonObject("plate").get("texture").getAsString());
        assertEquals("#30FFFFFF", v.getAsJsonObject("plate").get("tint").getAsString());
        // the parent is left as it was
        assertEquals("#F0D8A0", out.get("fundamentum:umber").getAsJsonObject("colors").get("title").getAsString());
        assertFalse(out.get("fundamentum:umber").getAsJsonObject("plate").has("tint"));
    }

    @Test
    void variantOfVariantIsRejected() {
        List<String> problems = new ArrayList<>();
        Map<String, JsonObject> out = GuideThemeVariants.resolve(themes(
            "fundamentum:umber", PARENT,
            "fundamentum:umber_ash", "{\"parent\": \"fundamentum:umber\"}",
            "fundamentum:umber_ash_dark", "{\"parent\": \"fundamentum:umber_ash\"}"), problems);
        assertTrue(out.containsKey("fundamentum:umber_ash"));
        assertFalse(out.containsKey("fundamentum:umber_ash_dark"));
        assertEquals(1, problems.size());
        assertTrue(problems.get(0).contains("one level deep"), problems.get(0));
    }

    @Test
    void missingParentIsRejected() {
        List<String> problems = new ArrayList<>();
        Map<String, JsonObject> out = GuideThemeVariants.resolve(themes("mymod:red", "{\"parent\": \"mymod:nothing\"}"), problems);
        assertTrue(out.isEmpty());
        assertEquals(1, problems.size());
    }

    @Test
    void variantMaySwapSpritesButNotStyle() {
        List<String> problems = new ArrayList<>();
        Map<String, JsonObject> out = GuideThemeVariants.resolve(themes(
            "fundamentum:umber", PARENT.replace("\"style\"", "\"sprites\": {\"bar\": \"fundamentum:gui/bar\"}, \"style\""),
            "mymod:umber_ink", "{\"parent\": \"umber\", \"style\": \"flat\", \"plate\": {\"texture\": \"mymod:ink.png\", \"tint\": \"#20000000\"},"
                + " \"sprites\": {\"bar\": \"mymod:gui/ink_bar\"}}"),
            problems);
        JsonObject v = out.get("mymod:umber_ink");
        assertEquals("fundamentum:umber", v.get("parent").getAsString());
        assertEquals("plate", v.get("style").getAsString());
        assertEquals("mymod:ink.png", v.getAsJsonObject("plate").get("texture").getAsString());
        assertEquals(65, v.getAsJsonObject("plate").get("width").getAsInt());
        assertEquals("#20000000", v.getAsJsonObject("plate").get("tint").getAsString());
        assertEquals("mymod:gui/ink_bar", v.getAsJsonObject("sprites").get("bar").getAsString());
        assertEquals(1, problems.size(), problems.toString());
        assertTrue(problems.get(0).contains("style"), problems.get(0));
    }

    @Test
    void parentNamesItsDefaultVariant() {
        List<String> problems = new ArrayList<>();
        Map<String, JsonObject> out = GuideThemeVariants.resolve(themes(
            "aov:class", "{\"name\": \"Class\", \"default_variant\": \"class_ribbon\"}",
            "aov:class_ribbon", "{\"parent\": \"aov:class\", \"name\": \"Class ribbon\"}",
            "aov:class_ink", "{\"parent\": \"aov:class\", \"name\": \"Class ink\"}"), problems);
        assertTrue(problems.isEmpty(), problems.toString());
        assertEquals("aov:class_ribbon", out.get("aov:class").get("default_variant").getAsString());
        // variants do not inherit the parent's default
        assertFalse(out.get("aov:class_ink").has("default_variant"));
    }

    @Test
    void defaultVariantMustBelongToTheParent() {
        List<String> problems = new ArrayList<>();
        Map<String, JsonObject> out = GuideThemeVariants.resolve(themes(
            "fundamentum:umber", PARENT,
            "fundamentum:umber_ash", "{\"parent\": \"fundamentum:umber\"}",
            "aov:class", "{\"default_variant\": \"fundamentum:umber_ash\"}"), problems);
        assertFalse(out.get("aov:class").has("default_variant"));
        assertEquals(1, problems.size(), problems.toString());
    }

    @Test
    void bareParentLooksInOwnNamespaceFirst() {
        List<String> problems = new ArrayList<>();
        Map<String, JsonObject> out = GuideThemeVariants.resolve(themes(
            "fundamentum:umber", PARENT,
            "mymod:umber", "{\"name\": \"My Umber\"}",
            "mymod:umber_red", "{\"parent\": \"umber\"}"), problems);
        assertEquals("mymod:umber", out.get("mymod:umber_red").get("parent").getAsString());
        assertEquals("My Umber", out.get("mymod:umber_red").get("name").getAsString());
    }
}
