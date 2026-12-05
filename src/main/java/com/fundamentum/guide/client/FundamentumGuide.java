package com.fundamentum.guide.client;

import com.fundamentum.guide.GuideTheme;
import com.fundamentum.guide.Guides;
import com.fundamentum.port.FId;
import java.util.List;
import java.util.Map;

/**
 * Public client calls for other mods that want to match the guide's look: the player's chosen theme, every loaded
 * theme id, and a theme's colours, textures and plate. Client only, the same file on every version.
 */
public final class FundamentumGuide {
    private FundamentumGuide() { }

    /** The id the player picked in the theme picker (a variant id when a variant was picked), or {@link GuideTheme#DEFAULT_ID}. */
    public static FId selectedTheme() {
        FId id = GuidePrefs.theme();
        return id != null ? id : GuideTheme.DEFAULT_ID;
    }

    /** The parent theme of the player's pick: the pick's parent when a variant was picked, else the pick itself. */
    public static FId selectedParent() {
        FId pick = selectedTheme();
        FId parent = parentOf(pick);
        return parent != null ? parent : pick;
    }

    /**
     * The variant the player sees: the pick when a variant was picked, else the parent's default variant, else null when
     * the theme has no variant in use.
     */
    public static FId selectedVariant() {
        FId pick = selectedTheme();
        if (parentOf(pick) != null) return pick;
        GuideTheme t = themes().get(pick);
        if (t == null || t.defaultVariant() == null) return null;
        GuideTheme v = themes().get(t.defaultVariant());
        return v != null && pick.equals(v.parent()) ? t.defaultVariant() : null;
    }

    /** Whether the player lets a book that names its own theme show in it, rather than in the player's pick. */
    public static boolean booksKeepOwnThemes() {
        return GuidePrefs.ownThemes();
    }

    /** Every loaded guide theme id, built-in, from packs and from loose config files, sorted. */
    public static List<FId> themeIds() {
        return List.copyOf(themes().keySet());
    }

    /** The theme this one is a variant of, or null when it is a theme of its own (or does not load). */
    public static FId parentOf(FId id) {
        GuideTheme t = themes().get(id);
        return t == null ? null : t.parent();
    }

    /** Every loaded variant id with the theme it is a variant of, sorted by variant id. */
    public static Map<FId, FId> variants() {
        Map<FId, FId> out = new java.util.TreeMap<>();
        for (Map.Entry<FId, GuideTheme> e : themes().entrySet()) if (e.getValue().parent() != null) out.put(e.getKey(), e.getValue().parent());
        return java.util.Collections.unmodifiableMap(out);
    }

    /**
     * The theme with this id ready to draw (colours, panel style, texture, plate and sprites, with a parent's default
     * variant applied), or the default theme when none has it.
     */
    public static GuideTheme theme(FId id) {
        return GuideTheme.of(themes(), id);
    }

    /** The theme file with this id as it is, with no default variant applied; null when none loads. */
    public static GuideTheme own(FId id) {
        return themes().get(id);
    }

    /** The variant ids of one parent theme, sorted. */
    public static List<FId> variantsOf(FId parent) {
        return variants().entrySet().stream().filter(e -> e.getValue().equals(parent)).map(Map.Entry::getKey).toList();
    }

    /**
     * The theme the player picked with its variant and colour scheme applied, ready to draw; the default theme when the
     * pick no longer loads.
     */
    public static GuideTheme selected() {
        Guides.Library lib = Guides.library();
        FId sc = GuidePrefs.scheme();
        return GuideTheme.of(themes(), selectedTheme(), GuidePrefs.light()).withScheme(lib == null || sc == null ? null : lib.schemes().get(sc));
    }

    /** The colour scheme the player picked, or null for each theme's own colours. */
    public static FId selectedScheme() {
        return GuidePrefs.scheme();
    }

    /** Every loaded colour scheme id, sorted. */
    public static List<FId> schemeIds() {
        Guides.Library lib = Guides.library();
        return lib == null ? List.of() : List.copyOf(lib.schemes().keySet());
    }

    /** The theme a book's screen shows in, after the player's pick and the book's own theme are weighed. */
    public static GuideTheme forBook(String namespace) {
        Guides.Library lib = Guides.library();
        return lib == null ? GuideTheme.DEFAULT : lib.themeFor(namespace, GuidePrefs.theme(), GuidePrefs.ownThemes(), GuidePrefs.scheme(), GuidePrefs.light());
    }

    private static Map<FId, GuideTheme> themes() {
        Guides.Library lib = Guides.library();
        return lib == null || lib.themes() == null ? Map.of() : lib.themes();
    }
}
