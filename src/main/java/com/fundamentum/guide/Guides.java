package com.fundamentum.guide;

import com.fundamentum.port.FId;
import com.fundamentum.recipeview.RecipeViews;
import com.fundamentum.recipeview.ViewCategory;
import com.fundamentum.recipeview.ViewRecipe;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The in-game guide: one book for every mod. Each mod puts pages in {@code assets/<ns>/fundamentum/guide/} and may add
 * a {@code chapters.json} there that names the mod's guide, its chapters (title, icon, order, unlock), the items that
 * open it and the screen theme it uses ({@link GuideTheme}). Pages and chapters can hide behind an unlock (com.fundamentum.unlock). The client reads them on resource
 * reload; this class holds the result and answers searches. Reference pages only, no quests. The same file on every
 * version.
 */
public final class Guides {
    private Guides() { }

    private static final Logger LOG = LoggerFactory.getLogger("Fundamentum");
    public static final String FOLDER = "fundamentum/guide";

    /** A chapter: pages with the same {@code chapter:} id, shown in {@code order} then title order. */
    public record Chapter(FId id, String title, FId icon, int order, FId unlock) { }

    /**
     * One mod's guide: its title, icon, the items that open it, its chapters, the look it picks ({@code theme}) and its
     * accent colour (the chip in the list, the selected row and the page title). A book with a {@code group} sits under
     * a folding heading of that name in the list, shared with every other book that names the same group; "" for none.
     */
    public record Book(String namespace, String title, FId icon, List<FId> openers, List<Chapter> chapters, FId theme, int accent, String group) {
        public Book(String namespace, String title, FId icon, List<FId> openers, List<Chapter> chapters) {
            this(namespace, title, icon, openers, chapters, GuideTheme.DEFAULT_ID, accentFor(namespace), "");
        }

        public Book(String namespace, String title, FId icon, List<FId> openers, List<Chapter> chapters, FId theme) {
            this(namespace, title, icon, openers, chapters, theme, accentFor(namespace), "");
        }

        public Book(String namespace, String title, FId icon, List<FId> openers, List<Chapter> chapters, FId theme, int accent) {
            this(namespace, title, icon, openers, chapters, theme, accent, "");
        }
    }

    /** A steady accent for a book that names none: a bright hue picked from its namespace. */
    public static int accentFor(String namespace) {
        float hue = (namespace.hashCode() & 0x7FFFFFFF) % 360 / 360F;
        return java.awt.Color.HSBtoRGB(hue, 0.6F, 0.95F) | 0xFF000000;
    }

    /** Everything loaded: pages by id, books by namespace, the screen themes by id, and what could not be read. */
    public record Library(Map<FId, GuidePage> pages, Map<String, Book> books, List<String> problems, Map<FId, GuideTheme> themes,
                          Map<FId, GuideTheme> schemes) {
        public static final Library EMPTY = new Library(Map.of(), Map.of(), List.of());

        public Library(Map<FId, GuidePage> pages, Map<String, Book> books, List<String> problems) {
            this(pages, books, problems, Map.of(), Map.of());
        }

        public Library(Map<FId, GuidePage> pages, Map<String, Book> books, List<String> problems, Map<FId, GuideTheme> themes) {
            this(pages, books, problems, themes, Map.of());
        }

        /** The look of a book's screen (the default theme for none). */
        public GuideTheme theme(String namespace) {
            Book b = namespace == null ? null : this.books.get(namespace);
            return GuideTheme.of(this.themes, b == null ? GuideTheme.DEFAULT_ID : b.theme());
        }

        /**
         * The look a book shows in: its own theme when it names one and the player lets books use their own, else the
         * player's pick (or the default).
         */
        public GuideTheme themeFor(String namespace, FId playerTheme, boolean ownThemes) {
            return themeFor(namespace, playerTheme, ownThemes, null);
        }

        /** As above; the player's colour scheme is laid over the player's theme when that theme takes schemes. */
        public GuideTheme themeFor(String namespace, FId playerTheme, boolean ownThemes, FId scheme) {
            return themeFor(namespace, playerTheme, ownThemes, scheme, false);
        }

        /** As above; in light mode a theme with a light variant shows that one. */
        public GuideTheme themeFor(String namespace, FId playerTheme, boolean ownThemes, FId scheme, boolean light) {
            Book b = namespace == null ? null : this.books.get(namespace);
            if (ownThemes && b != null && !b.theme().equals(GuideTheme.DEFAULT_ID) && this.themes.containsKey(b.theme())) {
                return this.themes.get(b.theme());
            }
            return GuideTheme.of(this.themes, playerTheme, light).withScheme(scheme == null ? null : this.schemes.get(scheme));
        }

        public Chapter chapter(FId id) {
            Book b = this.books.get(id.namespace());
            if (b == null) return null;
            for (Chapter c : b.chapters()) if (c.id().equals(id)) return c;
            return null;
        }
    }

    private static volatile Library library = Library.EMPTY;
    private static Consumer<FId> opener = id -> { };
    private static boolean initialised;

    /** Nothing to register on the server; kept so every system starts the same way. */
    public static synchronized void init() {
        if (initialised) return;
        initialised = true;
    }

    public static Library library() {
        return library;
    }

    public static void set(Library lib) {
        library = lib;
        if (!lib.problems().isEmpty()) lib.problems().forEach(p -> LOG.warn("Guide: {}", p));
        LOG.info("Guide loaded {} pages in {} books", lib.pages().size(), lib.books().size());
    }

    /** The client sets this to open the guide screen at a page (or at a book's front with {@code ns:}). */
    public static void setOpener(Consumer<FId> open) {
        opener = open;
    }

    /** Opens the guide at {@code page} on the client; does nothing on a server. */
    public static void open(FId page) {
        opener.accept(page);
    }

    // ---- building

    /**
     * Builds the library from page sources (page id to file text) and chapter files (namespace to chapters.json text).
     * A chapter that pages name but no file declares is made with the chapter's path as its title.
     */
    public static Library build(Map<FId, String> pageSources, Map<String, String> chapterFiles) {
        return build(pageSources, chapterFiles, Map.of());
    }

    /** As above, plus theme files (theme id to JSON text); a book names its theme with {@code "theme"} in chapters.json. */
    public static Library build(Map<FId, String> pageSources, Map<String, String> chapterFiles, Map<FId, String> themeFiles) {
        List<String> problems = new ArrayList<>();
        Map<FId, GuideTheme> themes = new TreeMap<>();
        Map<String, com.google.gson.JsonObject> raw = new TreeMap<>();
        for (Map.Entry<FId, String> e : new TreeMap<>(themeFiles).entrySet()) {
            try {
                raw.put(e.getKey().toString(), JsonParser.parseString(e.getValue()).getAsJsonObject());
            } catch (Exception ex) {
                problems.add("theme " + e.getKey() + ": skipped: " + ex.getMessage());
            }
        }
        // colour schemes are theme files marked "scheme": true; they are kept apart from the themes
        Map<FId, GuideTheme> schemes = new TreeMap<>();
        for (java.util.Iterator<Map.Entry<String, com.google.gson.JsonObject>> it = raw.entrySet().iterator(); it.hasNext();) {
            Map.Entry<String, com.google.gson.JsonObject> e = it.next();
            if (!GuideTheme.isScheme(e.getValue())) continue;
            String key = e.getKey();
            com.google.gson.JsonObject value = e.getValue();
            it.remove();
            List<String> bad = new ArrayList<>();
            try {
                schemes.put(FId.of(key), GuideTheme.parse(value, bad));
            } catch (Exception ex) {
                bad.add("skipped: " + ex.getMessage());
            }
            for (String p : bad) problems.add("scheme " + key + ": " + p);
        }
        // variants are their parent's file with new colours on top; one level deep
        for (Map.Entry<String, com.google.gson.JsonObject> e : GuideThemeVariants.resolve(raw, problems).entrySet()) {
            List<String> bad = new ArrayList<>();
            try {
                themes.put(FId.of(e.getKey()), GuideTheme.parse(e.getValue(), bad));
            } catch (Exception ex) {
                bad.add("skipped: " + ex.getMessage());
            }
            for (String p : bad) problems.add("theme " + e.getKey() + ": " + p);
        }
        Map<String, FId> picks = new TreeMap<>();
        Map<FId, GuidePage> pages = new TreeMap<>();
        for (Map.Entry<FId, String> e : new TreeMap<>(pageSources).entrySet()) {
            GuidePage page = GuideParser.parse(e.getKey(), e.getValue());
            for (String p : page.problems()) problems.add(e.getKey() + ": " + p);
            pages.put(page.id(), page);
        }
        Map<String, Book> books = new TreeMap<>();
        Map<String, Map<FId, Chapter>> chapters = new TreeMap<>();
        Map<String, String[]> heads = new TreeMap<>();
        Map<String, List<FId>> openers = new TreeMap<>();
        Map<String, Integer> accents = new TreeMap<>();
        Map<String, String> groups = new TreeMap<>();
        for (Map.Entry<String, String> e : new TreeMap<>(chapterFiles).entrySet()) {
            String ns = e.getKey();
            try {
                JsonObject json = JsonParser.parseString(e.getValue()).getAsJsonObject();
                heads.put(ns, new String[] {str(json, "title", ns), str(json, "icon", null)});
                String group = str(json, "group", null);
                if (!GuideGroups.name(group).isEmpty()) groups.put(ns, GuideGroups.name(group));
                String theme = str(json, "theme", null);
                if (theme != null) {
                    FId t = GuideParser.id(theme, "fundamentum", "theme", problems);
                    if (t != null && !themes.containsKey(t)) problems.add(ns + ":chapters.json names theme " + t + ", which no pack has; using the default");
                    else if (t != null) picks.put(ns, t);
                }
                if (json.has("accent")) accents.put(ns, GuideTheme.colour(json.get("accent"), ns + ":chapters.json accent", problems));
                List<FId> open = new ArrayList<>();
                if (json.has("openers")) {
                    for (JsonElement x : json.getAsJsonArray("openers")) {
                        FId id = GuideParser.id(x.getAsString(), "minecraft", "opener", problems);
                        if (id != null) open.add(id);
                    }
                }
                openers.put(ns, open);
                Map<FId, Chapter> map = chapters.computeIfAbsent(ns, k -> new LinkedHashMap<>());
                if (json.has("chapters")) {
                    JsonArray arr = json.getAsJsonArray("chapters");
                    int n = 0;
                    for (JsonElement x : arr) {
                        JsonObject c = x.getAsJsonObject();
                        FId id = GuideParser.id(str(c, "id", "main"), ns, "chapter", problems);
                        if (id == null) continue;
                        String icon = str(c, "icon", null);
                        String unlock = str(c, "unlock", null);
                        map.put(id, new Chapter(id, str(c, "title", id.path()),
                            icon == null ? null : GuideParser.id(icon, "minecraft", "icon", problems),
                            c.has("order") ? c.get("order").getAsInt() : n,
                            unlock == null ? null : GuideParser.id(unlock, ns, "unlock", problems)));
                        n++;
                    }
                }
            } catch (Exception ex) {
                problems.add(ns + ":chapters.json skipped: " + ex.getMessage());
            }
        }
        for (GuidePage p : pages.values()) {
            Map<FId, Chapter> map = chapters.computeIfAbsent(p.chapter().namespace(), k -> new LinkedHashMap<>());
            if (!map.containsKey(p.chapter())) {
                map.put(p.chapter(), new Chapter(p.chapter(), titleCase(p.chapter().path()), null, 1000, null));
            }
        }
        for (Map.Entry<String, Map<FId, Chapter>> e : chapters.entrySet()) {
            String ns = e.getKey();
            String[] head = heads.getOrDefault(ns, new String[] {titleCase(ns), null});
            List<Chapter> list = new ArrayList<>(e.getValue().values());
            list.sort(Comparator.comparingInt(Chapter::order).thenComparing(Chapter::title));
            books.put(ns, new Book(ns, head[0], head[1] == null ? null : GuideParser.id(head[1], "minecraft", "icon", problems),
                List.copyOf(openers.getOrDefault(ns, List.of())), List.copyOf(list), picks.getOrDefault(ns, GuideTheme.DEFAULT_ID),
                accents.getOrDefault(ns, accentFor(ns)), groups.getOrDefault(ns, "")));
        }
        return new Library(java.util.Collections.unmodifiableMap(pages), java.util.Collections.unmodifiableMap(books), List.copyOf(problems),
            java.util.Collections.unmodifiableMap(themes), java.util.Collections.unmodifiableMap(schemes));
    }

    private static String str(JsonObject json, String key, String def) {
        return json.has(key) && json.get(key).isJsonPrimitive() ? json.get(key).getAsString() : def;
    }

    private static String titleCase(String path) {
        String s = path.replace('_', ' ').replace('/', ' ');
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    // ---- gating and lookups

    /** Whether the chapter shows: no unlock, or the unlock is held. */
    public static boolean visible(Library lib, Chapter chapter, Predicate<FId> unlocked) {
        return chapter == null || chapter.unlock() == null || unlocked.test(chapter.unlock());
    }

    /** Whether the page shows: its own unlock and its chapter's are both held (or absent). */
    public static boolean visible(Library lib, GuidePage page, Predicate<FId> unlocked) {
        if (page.unlock() != null && !unlocked.test(page.unlock())) return false;
        return visible(lib, lib.chapter(page.chapter()), unlocked);
    }

    /** The books that have at least one visible page, by namespace. */
    public static List<Book> books(Library lib, Predicate<FId> unlocked) {
        List<Book> out = new ArrayList<>();
        for (Book b : lib.books().values()) {
            boolean any = false;
            for (Chapter c : b.chapters()) {
                if (!pages(lib, c.id(), unlocked).isEmpty()) {
                    any = true;
                    break;
                }
            }
            if (any) out.add(b);
        }
        return out;
    }

    /** A book's visible chapters with at least one visible page, in order. */
    public static List<Chapter> chapters(Library lib, String namespace, Predicate<FId> unlocked) {
        Book b = lib.books().get(namespace);
        if (b == null) return List.of();
        List<Chapter> out = new ArrayList<>();
        for (Chapter c : b.chapters()) if (visible(lib, c, unlocked) && !pages(lib, c.id(), unlocked).isEmpty()) out.add(c);
        return out;
    }

    /** A chapter's visible pages, by order then title. */
    public static List<GuidePage> pages(Library lib, FId chapter, Predicate<FId> unlocked) {
        List<GuidePage> out = new ArrayList<>();
        for (GuidePage p : lib.pages().values()) if (p.chapter().equals(chapter) && visible(lib, p, unlocked)) out.add(p);
        out.sort(Comparator.comparingInt(GuidePage::order).thenComparing(GuidePage::title).thenComparing(GuidePage::id));
        return out;
    }

    /** The visible page that explains this item, or null. */
    public static GuidePage pageFor(Library lib, FId item, Predicate<FId> unlocked) {
        for (GuidePage p : lib.pages().values()) if (p.items().contains(item) && visible(lib, p, unlocked)) return p;
        return null;
    }

    /** The book this item opens (named in a chapters.json {@code openers} list), or null. */
    public static Book bookOpenedBy(Library lib, FId item) {
        for (Book b : lib.books().values()) if (b.openers().contains(item)) return b;
        return null;
    }

    /**
     * Visible pages matching every word of {@code query} in their title, text or item ids. Title matches come first,
     * then the rest, each by title.
     */
    public static List<GuidePage> search(Library lib, String query, Predicate<FId> unlocked) {
        String[] words = query.toLowerCase(Locale.ROOT).trim().split("\\s+");
        List<GuidePage> title = new ArrayList<>();
        List<GuidePage> body = new ArrayList<>();
        if (query.isBlank()) return List.of();
        for (GuidePage p : lib.pages().values()) {
            if (!visible(lib, p, unlocked)) continue;
            String t = p.title().toLowerCase(Locale.ROOT);
            String all = p.searchText();
            boolean inTitle = true;
            boolean inAll = true;
            for (String w : words) {
                if (!t.contains(w)) inTitle = false;
                if (!all.contains(w)) inAll = false;
            }
            if (inTitle) title.add(p);
            else if (inAll) body.add(p);
        }
        Comparator<GuidePage> byTitle = Comparator.comparing(GuidePage::title).thenComparing(GuidePage::id);
        title.sort(byTitle);
        body.sort(byTitle);
        List<GuidePage> out = new ArrayList<>(title);
        out.addAll(body);
        return out;
    }

    /** The recipe a page embeds: recipe {@code <category>/<key>} from the recipe viewer, or null when it doesn't exist. */
    public static ViewRecipe resolveRecipe(String category, String key) {
        ViewCategory<?> cat = RecipeViews.find(category);
        if (cat == null) return null;
        String id = category + "/" + key;
        try {
            for (ViewRecipe r : cat.build()) if (r.id().equals(id)) return r;
        } catch (RuntimeException e) {
            LOG.warn("Guide: recipe category {} failed to build: {}", category, e.toString());
        }
        return null;
    }
}
