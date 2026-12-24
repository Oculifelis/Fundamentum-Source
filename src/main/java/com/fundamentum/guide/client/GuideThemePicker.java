package com.fundamentum.guide.client;

import com.fundamentum.guide.GuideTheme;
import com.fundamentum.guide.GuideThemeFamilies;
import com.fundamentum.guide.GuideThemeFamilies.Family;
import com.fundamentum.guide.Guides;
import com.fundamentum.port.FId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

/**
 * Picks the guide's theme: one small preview per theme family, filtered by a search, by tag chips (match all or any)
 * and by colour scheme. The Tags and Colours bars sit one of three ways, picked with the Layout switch in the header and
 * kept in the guide's client config: folded into two header lines (the default), scrolling away above the themes, or in
 * a rail at the left that folds to a strip. A family with variants shows the look in use and a row of colour chips in
 * its corner, one per look; clicking a chip applies that look, and clicking the preview applies the family. Everything
 * applies at once. Also holds the "books may use their own theme" switch and says where loose theme files go. Opened
 * from the guide with T or the Theme button; Escape returns to the guide. Client only; the same file on every version.
 */
public final class GuideThemePicker extends Screen {
    private static final int MIN_COLS = GuidePrefs.MIN_COLS;
    private static final int MAX_COLS = GuidePrefs.MAX_COLS;
    /** Themes per row; Ctrl and the mouse wheel change it, and it is kept in the guide's client config. */
    private int cols = GuidePrefs.themeCols();
    /** Themes per row as drawn: the picked count, fewer when cells would get too narrow for the sample lines and chips. */
    private int perRow = cols;
    /** The narrowest a theme cell gets; below this its look chips run into the sample lines. */
    private static final int MIN_CELL = 104;
    private static final int GAP = 6;

    private static final Set<String> chosenTags = new LinkedHashSet<>();
    private static boolean matchAll = true;
    private static String lastSearch = "";

    /** Where the Tags and Colours bars sit. */
    enum Layout {
        FOLD("guide.fundamentum.layout_fold", "Fold headers"),
        SCROLL("guide.fundamentum.layout_scroll", "Scroll away"),
        RAIL("guide.fundamentum.layout_rail", "Side rail");

        final String key;
        final String fallback;

        Layout(String key, String fallback) {
            this.key = key;
            this.fallback = fallback;
        }

        String label() {
            return Component.translatableWithFallback(this.key, this.fallback).getString();
        }

        static Layout of(String name) {
            for (Layout l : values()) if (l.name().equalsIgnoreCase(name)) return l;
            return FOLD;
        }
    }

    /** The fold headers and the rail: kept open or folded in the guide's client config. */
    private static final String TAGS_KEY = "#theme_tags";
    private static final String COLOURS_KEY = "#theme_colours";
    private static final String RAIL_KEY = "#theme_rail";
    private static final int RAIL_OPEN = 128;
    private static final int RAIL_FOLDED = 14;
    private static final int STRIP = 12;

    private final Screen parent;
    private String query = lastSearch;
    private int scroll;
    private int railScroll;
    private EditBox search;

    // layout, set in init()
    private GuideTheme theme = GuideTheme.DEFAULT;
    private Layout layout = Layout.FOLD;
    private int px, py, pw, ph;
    private int gx, gy, gw, gh, cellW, cellH;
    private final List<Chip> chips = new ArrayList<>();
    private Map<FId, GuideTheme> themes = Map.of();
    private List<Family<FId>> shown = List.of();
    private int total;
    private boolean tagsOpen, coloursOpen, railOpen;
    private int headY;
    private Head tagsHead, coloursHead;
    /** How far the bars reach above the first row of themes when they scroll with them; 0 otherwise. */
    private int barsH;
    private int railX, railY, railW, railH, railContentH;

    private record Chip(String tag, int x, int y, int w) { }

    /** A colour scheme chip; {@code id} is null for the theme's own colours. */
    private record SChip(FId id, String name, int x, int y, int w) { }

    /** A fold header: an arrow, its word, and a short summary of what is picked, cut to fit. */
    private record Head(String word, String summary, int x, int w) { }

    private final List<SChip> schemeChips = new ArrayList<>();
    private GuideTheme scheme;
    private Map<FId, GuideTheme> schemes = Map.of();
    private int schemeLabelY = -1;
    private int schemeRuleY = -1;

    public GuideThemePicker(Screen parent) {
        super(Component.translatableWithFallback("screen.fundamentum.guide_themes", "Guide themes"));
        this.parent = parent;
    }

    private static FId current() {
        FId id = GuidePrefs.theme();
        return id == null ? GuideTheme.DEFAULT_ID : id;
    }

    @Override
    protected void init() {
        Guides.Library lib = Guides.library();
        this.schemes = lib.schemes();
        this.scheme = GuidePrefs.scheme() == null ? null : this.schemes.get(GuidePrefs.scheme());
        this.theme = GuideTheme.of(lib.themes(), GuidePrefs.theme(), GuidePrefs.light()).withScheme(this.scheme);
        this.layout = Layout.of(GuidePrefs.themeLayout());
        this.pw = Math.min(608, this.width - 16);
        this.ph = Math.min(336, this.height - 16);
        this.px = (this.width - this.pw) / 2;
        this.py = (this.height - this.ph) / 2;

        // the tags and colour schemes, laid out for the picked layout; the first scheme chip keeps each theme's own colours
        Set<String> tags = new TreeSet<>();
        for (GuideTheme t : lib.themes().values()) tags.addAll(t.tags());
        chosenTags.retainAll(tags);
        List<FId> order = new ArrayList<>(this.schemes.keySet());
        order.sort(Comparator.comparing((FId id) -> this.schemes.get(id).label(id), String.CASE_INSENSITIVE_ORDER));
        order.add(0, null);
        this.chips.clear();
        this.schemeChips.clear();
        this.schemeLabelY = -1;
        this.schemeRuleY = -1;
        this.tagsHead = null;
        this.coloursHead = null;
        this.barsH = 0;
        this.railW = 0;
        int top = this.py + 40;
        int bottom = this.py + this.ph - 30;
        switch (this.layout) {
            case FOLD -> layoutFold(tags, order);
            case SCROLL -> layoutScroll(tags, order, top);
            case RAIL -> layoutRail(tags, order, top, bottom);
        }

        // the families with a matching theme, by name
        Map<FId, GuideTheme> all = lib.themes();
        this.themes = all;
        String q = this.query.trim().toLowerCase(Locale.ROOT);
        Set<FId> halves = GuideTheme.lightHalves(all);
        List<Family<FId>> families = GuideThemeFamilies.group(all.keySet().stream().filter(id -> !halves.contains(id)).toList(), id -> all.get(id).parent(),
            id -> all.get(id).defaultVariant(), Comparator.comparing((FId id) -> all.get(id).label(id), String.CASE_INSENSITIVE_ORDER));
        List<Family<FId>> list = new ArrayList<>();
        for (Family<FId> f : families) {
            boolean ok = matches(f.parent(), q);
            for (FId look : f.looks()) ok |= matches(look, q);
            if (ok) list.add(f);
        }
        this.shown = list;
        this.total = families.size();

        this.gw = this.px + this.pw - 15 - this.gx;
        this.gh = bottom - this.gy;
        this.perRow = Math.max(MIN_COLS, Math.min(cols, (this.gw + GAP) / (MIN_CELL + GAP)));
        this.cellW = (this.gw - (perRow - 1) * GAP) / perRow;
        this.cellH = this.cellW * 9 / 16;
        this.scroll = Math.max(0, Math.min(this.scroll, maxScroll()));

        addRenderableWidget(new GuideSurface(this.width, this.height, new Frame()));

        GuideTheme.Colours c = this.theme.colours();
        this.search = new EditBox(this.font, this.px + 16, this.py + 25, 150, 9,
            Component.translatableWithFallback("guide.fundamentum.search", "Search"));
        this.search.setBordered(false);
        this.search.setTextColor(c.text());
        this.search.setHint(Component.translatableWithFallback("guide.fundamentum.theme_search", "search themes")
            .withStyle(Style.EMPTY.withColor(c.muted() & 0xFFFFFF)));
        this.search.setValue(this.query);
        this.search.setResponder(text -> {
            if (text.equals(this.query)) return;
            this.query = text;
            lastSearch = text;
            this.scroll = 0;
            rebuild();
            this.setFocused(this.search);
            this.search.setFocused(true);
        });
        addRenderableWidget(this.search);
    }

    /** Fold headers: two header lines under the search line; an open one shows its chips below it. */
    private void layoutFold(Set<String> tags, List<FId> order) {
        this.tagsOpen = GuidePrefs.isOpen(TAGS_KEY, false);
        this.coloursOpen = !this.schemes.isEmpty() && GuidePrefs.isOpen(COLOURS_KEY, false);
        this.headY = this.py + 39;
        this.tagsHead = head(tagsWord(), tagsSummary(), this.px + 8, this.px + this.pw / 2);
        if (!this.schemes.isEmpty()) {
            this.coloursHead = head(coloursWord(), coloursSummary(), this.tagsHead.x() + this.tagsHead.w() + 4, this.px + this.pw - 8);
        }
        int y = this.headY + 15;
        if (this.tagsOpen) y = wrapTags(tags, this.px + 8, y, this.px + this.pw - 8) + 17;
        if (this.coloursOpen) y = wrapSchemes(order, this.px + 8, y, this.px + this.pw - 8) + 17;
        this.gx = this.px + 8;
        this.gy = y + 2;
    }

    /** Scroll away: the bars sit above the first row and scroll off with the themes; a strip then brings them back. */
    private void layoutScroll(Set<String> tags, List<FId> order, int top) {
        this.gx = this.px + 8;
        this.gy = top;
        int right = this.px + this.pw - 15;
        int y = wrapTags(tags, this.px + 8, top + 2, right);
        if (!this.schemes.isEmpty()) {
            y += 19;
            this.schemeRuleY = y - 4;
            this.schemeLabelY = y + 2;
            y = wrapSchemes(order, this.px + 14 + this.font.width(coloursWord()), y, right);
        }
        this.barsH = y + 18 - top;
    }

    /** Side rail: one row per tag and the colour chips in a rail at the left that scrolls on its own and folds to a strip. */
    private void layoutRail(Set<String> tags, List<FId> order, int top, int bottom) {
        this.railOpen = GuidePrefs.isOpen(RAIL_KEY, true);
        this.railX = this.px + 8;
        this.railY = top;
        this.railH = bottom - top;
        this.railW = this.railOpen ? RAIL_OPEN : RAIL_FOLDED;
        int y = this.railY + 15;
        if (this.railOpen) {
            for (String tag : tags) {
                this.chips.add(new Chip(tag, this.railX + 3, y, this.railW - 6));
                y += 12;
            }
            if (!this.schemes.isEmpty()) {
                y += 6;
                this.schemeRuleY = y - 3;
                this.schemeLabelY = y + 1;
                y = wrapSchemes(order, this.railX + 3, y + 12, this.railX + this.railW - 3) + 13;
            }
        }
        this.railContentH = y - (this.railY + 15);
        this.railScroll = Math.max(0, Math.min(this.railScroll, railMax()));
        this.gx = this.railX + this.railW + 6;
        this.gy = top;
    }

    /** Lays tag chips out from x0, wrapping back to x0 at right; returns the last row's y. */
    private int wrapTags(Set<String> tags, int x0, int y, int right) {
        int x = x0;
        for (String tag : tags) {
            int w = this.font.width(tag) + 8;
            if (x + w > right && x > x0) {
                x = x0;
                y += 13;
            }
            this.chips.add(new Chip(tag, x, y, w));
            x += w + 3;
        }
        return y;
    }

    /** Lays the colour scheme chips out from x0, wrapping back to x0 at right; returns the last row's y. */
    private int wrapSchemes(List<FId> order, int x0, int y, int right) {
        int x = x0;
        for (FId id : order) {
            String name = id == null ? ownWord() : this.schemes.get(id).label(id);
            int w = this.font.width(name) + 8;
            if (x + w > right && x > x0) {
                x = x0;
                y += 13;
            }
            this.schemeChips.add(new SChip(id, name, x, y, w));
            x += w + 3;
        }
        return y;
    }

    private Head head(String word, String summary, int x, int maxRight) {
        int room = maxRight - x - 10 - this.font.width(word) - 6 - 6;
        if (this.font.width(summary) > room) {
            summary = this.font.plainSubstrByWidth(summary, Math.max(0, room - this.font.width(".."))) + "..";
        }
        return new Head(word, summary, x, 10 + this.font.width(word) + 6 + this.font.width(summary) + 6);
    }

    private static String tagsWord() {
        return Component.translatableWithFallback("guide.fundamentum.tags", "Tags").getString();
    }

    private static String coloursWord() {
        return Component.translatableWithFallback("guide.fundamentum.schemes", "Colours").getString();
    }

    private static String ownWord() {
        return Component.translatableWithFallback("guide.fundamentum.scheme_none", "Own").getString();
    }

    /** The chosen tags and whether all or any must match, or "all" when none is chosen. */
    private static String tagsSummary() {
        if (chosenTags.isEmpty()) return Component.translatableWithFallback("guide.fundamentum.tags_none", "all").getString();
        return String.join(", ", chosenTags) + " (" + (matchAll
            ? Component.translatableWithFallback("guide.fundamentum.tags_all", "all")
            : Component.translatableWithFallback("guide.fundamentum.tags_any", "any")).getString() + ")";
    }

    /** The picked colour scheme's name, or "Own". */
    private String coloursSummary() {
        return this.scheme == null || GuidePrefs.scheme() == null ? ownWord() : this.scheme.label(GuidePrefs.scheme());
    }

    private boolean matches(FId id, String q) {
        GuideTheme t = this.themes.get(id);
        if (!q.isEmpty() && !t.label(id).toLowerCase(Locale.ROOT).contains(q)
            && t.tags().stream().noneMatch(tag -> tag.contains(q))) return false;
        if (chosenTags.isEmpty()) return true;
        return matchAll ? t.tags().containsAll(chosenTags) : chosenTags.stream().anyMatch(t.tags()::contains);
    }

    /** How many chips a family's cell shows. */
    private int chipCount(Family<FId> f) {
        return f.chips() ? Math.min(f.looks().size(), GuideThemeFamilies.fit(this.cellW)) : 0;
    }

    private int rowsOf() {
        return (this.shown.size() + perRow - 1) / perRow;
    }

    private int maxScroll() {
        return Math.max(0, this.barsH + rowsOf() * (this.cellH + GAP) - GAP - this.gh);
    }

    private int railMax() {
        return Math.max(0, this.railContentH - (this.railH - 15));
    }

    /** Whether the bars have scrolled out of sight, so the strip that brings them back shows. */
    private boolean strip() {
        return this.layout == Layout.SCROLL && this.barsH > 0 && this.scroll > this.barsH - STRIP - 2;
    }

    /** How far the chips are moved from where init() put them: by the list's scroll, the rail's, or not at all. */
    private int chipDy() {
        return switch (this.layout) {
            case SCROLL -> -this.scroll;
            case RAIL -> -this.railScroll;
            case FOLD -> 0;
        };
    }

    /** The rows where chips can be seen and clicked. */
    private int chipTop() {
        return switch (this.layout) {
            case SCROLL -> this.gy + (strip() ? STRIP : 0);
            case RAIL -> this.railY + 13;
            case FOLD -> 0;
        };
    }

    private int chipBottom() {
        return switch (this.layout) {
            case SCROLL -> this.gy + this.gh;
            case RAIL -> this.railY + this.railH;
            case FOLD -> this.height;
        };
    }

    private void rebuild() {
        clearWidgets();
        init();
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) this.minecraft.gui.setScreen(this.parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private final class Frame implements GuidePaint.Layer {
        private int darkX, lightX, doneX, doneW, modeX, modeW, ownY, ownW, folderX, folderW, layoutX, layoutW;

        @Override
        public void paint(GuidePaint p, int mx, int my) {
            GuideTheme t = theme;
            p.font(t.font());
            GuideTheme.Colours c = t.colours();
            boolean sh = t.shadow();
            int accent = t.accent(Guides.accentFor("fundamentum"));
            GuideSkin.rect(p, 0, 0, width, height, t.backdrop());
            GuideSkin.background(p, t, px, py, pw, ph, System.currentTimeMillis());
            if (GuideSkin.boxed(t)) GuideSkin.box(p, t, gx - 3, gy - 3, px + pw - 2 - gx, gh + 6);
            else {
                GuideSkin.rect(p, px + 6, py + 20, pw - 12, 1, c.rule());
                GuideSkin.rect(p, px + 6, py + ph - 26, pw - 12, 1, c.rule());
            }

            // header: the title, the layout switch, the count and Done
            String titleText = title.getString();
            p.text(Component.literal(titleText).withStyle(ChatFormatting.BOLD), px + 8, py + 7, c.title(), sh);
            String done = Component.translatableWithFallback("gui.done", "Done").getString();
            this.doneW = font.width(done);
            this.doneX = px + pw - 8 - this.doneW;
            word(p, done, this.doneX, py + 7, mx, my, c.soft(), accent, sh);
            String count = Component.translatableWithFallback("guide.fundamentum.theme_count", "%s of %s", shown.size(), total).getString();
            int countX = this.doneX - 14 - font.width(count);
            p.text(Component.literal(count), countX, py + 7, c.muted(), sh);
            String layoutWord = Component.translatableWithFallback("guide.fundamentum.layout", "Layout:").getString();
            String layoutName = layout.label();
            int lx = px + 8 + font.width(titleText) + titleText.length() + 14;
            this.layoutX = lx + font.width(layoutWord) + 4;
            this.layoutW = font.width(layoutName);
            Component tip = null;
            if (this.layoutX + this.layoutW + 10 < countX) {
                p.text(Component.literal(layoutWord), lx, py + 7, c.muted(), sh);
                word(p, layoutName, this.layoutX, py + 7, mx, my, c.soft(), accent, sh);
                if (in(mx, my, this.layoutX - 2, py + 5, this.layoutW + 4, 12)) {
                    tip = Component.translatableWithFallback("guide.fundamentum.layout_help",
                        "Click to switch how the tags and colours sit: Fold headers, Scroll away or Side rail.");
                }
            } else {
                this.layoutW = 0;
            }

            // search and the all/any switch
            p.text(Component.literal("/"), px + 8, py + 25, c.muted(), sh);
            String mode = (matchAll
                ? Component.translatableWithFallback("guide.fundamentum.match_all", "Match all tags")
                : Component.translatableWithFallback("guide.fundamentum.match_any", "Match any tag")).getString();
            this.modeW = font.width(mode);
            this.modeX = px + pw - 8 - this.modeW;
            word(p, mode, this.modeX, py + 25, mx, my, c.soft(), accent, sh);

            // dark or light, for every theme that has both
            String darkWord = Component.translatableWithFallback("guide.fundamentum.mode_dark", "Dark").getString();
            String lightWord = Component.translatableWithFallback("guide.fundamentum.mode_light", "Light").getString();
            int lightW = font.width(lightWord) + 8;
            int darkW = font.width(darkWord) + 8;
            this.lightX = this.modeX - 12 - lightW;
            this.darkX = this.lightX - 3 - darkW;
            boolean isLight = GuidePrefs.light();
            for (int k = 0; k < 2; k++) {
                boolean on = (k == 1) == isLight;
                int bx = k == 0 ? this.darkX : this.lightX;
                int bw = k == 0 ? darkW : lightW;
                boolean over = in(mx, my, bx, py + 23, bw, 11);
                GuideSkin.rect(p, bx, py + 23, bw, 11, on ? GuideSkin.alpha(accent, Math.min(255, t.selection() + 60))
                    : GuideSkin.alpha(c.muted(), over ? 0x40 : 0x20));
                if (on) GuideSkin.outline(p, bx, py + 23, bw, 11, accent);
                p.text(Component.literal(k == 0 ? darkWord : lightWord), bx + 4, py + 25, on ? c.strong() : c.soft(), sh);
            }

            bars(p, mx, my, t, c, accent, sh);

            // the previews
            // below the strip once the bars have scrolled away, so no card text shows through it
            p.scissor(gx, gy + (strip() ? STRIP : 0), gx + gw, gy + gh);
            FId cur = current();
            long now = System.currentTimeMillis();
            boolean overGrid = my >= gy + (strip() ? STRIP : 0) && my < gy + gh;
            for (int i = 0; i < shown.size(); i++) {
                int x = gx + (i % perRow) * (cellW + GAP);
                int y = gy + barsH + (i / perRow) * (cellH + GAP) - scroll;
                if (y + cellH <= gy || y >= gy + gh) continue;
                Family<FId> f = shown.get(i);
                FId inUse = f.inUse(cur);
                FId look = inUse != null ? inUse : f.looks().get(0);
                GuideTheme th = GuideTheme.of(themes, look, GuidePrefs.light()).withScheme(scheme);
                p.font(th.font());
                preview(p, th, themes.get(f.parent()).label(f.parent()), x, y, now);
                p.font(t.font());
                boolean over = in(mx, my, x, y, cellW, cellH) && overGrid;
                if (inUse != null) {
                    GuideSkin.outline(p, x - 2, y - 2, cellW + 4, cellH + 4, c.strong());
                    GuideSkin.outline(p, x - 1, y - 1, cellW + 2, cellH + 2, accent);
                } else if (over) {
                    GuideSkin.outline(p, x - 1, y - 1, cellW + 2, cellH + 2, c.muted());
                }
                int n = chipCount(f);
                int hit = over ? GuideThemeFamilies.chipAt(mx, my, x, y, cellW, cellH, n) : -1;
                if (n > 0) {
                    // the looks along the bottom right, on a dark strip so they read on any theme
                    int sx = GuideThemeFamilies.rowX(x, cellW, n);
                    int sy = GuideThemeFamilies.rowY(y, cellH);
                    int s = GuideThemeFamilies.CHIP;
                    GuideSkin.rect(p, sx - 3, sy - 3, n * GuideThemeFamilies.STEP + 4, 15, 0xB0000000);
                    for (int k = 0; k < n; k++) {
                        FId id = f.looks().get(k);
                        int cx = sx + k * GuideThemeFamilies.STEP;
                        GuideSkin.chip(p, themes.get(id).withScheme(scheme), cx, sy, s);
                        if (id.equals(inUse)) GuideSkin.outline(p, cx - 1, sy - 1, s + 2, s + 2, 0xFFFFFFFF);
                        else if (k == hit) GuideSkin.outline(p, cx - 1, sy - 1, s + 2, s + 2, 0x90FFFFFF);
                    }
                }
                if (hit >= 0) {
                    FId id = f.looks().get(hit);
                    tip = Component.literal(themes.get(id).label(id));
                } else if (over && !th.tags().isEmpty()) {
                    tip = Component.literal(String.join(", ", th.tags()));
                }
            }
            p.endScissor();
            if (strip()) {
                // the bars have scrolled away: one line that says what is picked and brings them back
                boolean over = in(mx, my, gx, gy, gw, STRIP);
                GuideSkin.rect(p, gx, gy, gw, STRIP, c.fill() | 0xFF000000);
                GuideSkin.rect(p, gx, gy, gw, STRIP, GuideSkin.alpha(c.muted(), over ? 0x40 : 0x28));
                GuideSkin.rect(p, gx, gy + STRIP - 1, gw, 1, c.rule());
                arrow(p, gx + 3, gy + 3, true, c.strong());
                String line = tagsWord() + ": " + tagsSummary() + (schemes.isEmpty() ? "" : "   " + coloursWord() + ": " + coloursSummary());
                int room = gw - 16;
                if (font.width(line) > room) line = font.plainSubstrByWidth(line, Math.max(0, room - font.width(".."))) + "..";
                p.text(Component.literal(line), gx + 11, gy + 2, over ? accent : c.soft(), sh);
            }
            int max = maxScroll();
            if (max > 0) {
                int full = barsH + rowsOf() * (cellH + GAP);
                GuideSkin.scrollbar(p, t, gx + gw + 1, gy, gh, Math.max(10, gh * gh / Math.max(1, full)), scroll / (double) max);
            }
            if (shown.isEmpty()) {
                String none = Component.translatableWithFallback("guide.fundamentum.no_themes", "No theme matches.").getString();
                int ny = layout == Layout.SCROLL ? gy + barsH - scroll + 8 : gy + gh / 2 - 4;
                if (ny >= gy && ny < gy + gh) p.text(Component.literal(none), gx + (gw - font.width(none)) / 2, ny, c.muted(), sh);
            }

            // footer: the books switch, the folder, more later
            int fy = py + ph - 18;
            this.ownY = fy;
            boolean own = GuidePrefs.ownThemes();
            String ownLabel = Component.translatableWithFallback("guide.fundamentum.own_themes", "Books may use their own theme").getString();
            this.ownW = 12 + font.width(ownLabel);
            GuideSkin.outline(p, px + 8, fy - 1, 9, 9, c.soft());
            if (own) GuideSkin.rect(p, px + 10, fy + 1, 5, 5, accent);
            boolean overOwn = in(mx, my, px + 6, fy - 2, this.ownW + 4, 12);
            p.text(Component.literal(ownLabel), px + 20, fy, overOwn ? accent : c.text(), sh);

            String folder = Component.translatableWithFallback("guide.fundamentum.theme_folder", "More themes: config/fundamentum/guide_themes").getString();
            this.folderX = px + 20 + font.width(ownLabel) + 18;
            int folderRoom = px + pw - 8 - this.folderX;
            if (font.width(folder) > folderRoom) folder = font.plainSubstrByWidth(folder, Math.max(0, folderRoom - font.width("..."))) + "...";
            this.folderW = font.width(folder);
            boolean overFolder = in(mx, my, this.folderX - 2, fy - 2, this.folderW + 4, 12);
            p.text(Component.literal(folder), this.folderX, fy, overFolder ? accent : c.muted(), sh);
            String later = Component.translatableWithFallback("guide.fundamentum.get_more", "Get more (coming later)").getString();
            int lx2 = px + pw - 8 - font.width(later);
            if (lx2 > this.folderX + this.folderW + 10) p.text(Component.literal(later), lx2, fy, GuideSkin.alpha(c.muted(), 0x80), false);

            if (overFolder) {
                tip = Component.translatableWithFallback("guide.fundamentum.theme_help",
                    "A theme is a .json file. Drop one in this folder and reload resources (F3+T). Click for how to install and make themes.");
            }
            if (tip != null) p.tooltip(tip, mx, my);
        }

        /** The Tags and Colours bars in the picked layout: fold headers, chips over the list, or the rail. */
        private void bars(GuidePaint p, int mx, int my, GuideTheme t, GuideTheme.Colours c, int accent, boolean sh) {
            if (layout == Layout.FOLD) {
                foldHead(p, tagsHead, tagsOpen, mx, my, c, accent, sh);
                if (coloursHead != null) foldHead(p, coloursHead, coloursOpen, mx, my, c, accent, sh);
            } else if (layout == Layout.RAIL) {
                GuideSkin.rect(p, railX, railY, railW, railH, GuideSkin.alpha(c.muted(), 0x18));
                boolean over = in(mx, my, railX, railY, railW, 11);
                GuideSkin.rect(p, railX, railY, railW, 11, GuideSkin.alpha(c.muted(), over ? 0x40 : 0x28));
                arrow(p, railX + 4, railY + 3, railOpen, over ? accent : c.strong());
                if (!railOpen) return;
                String filters = Component.translatableWithFallback("guide.fundamentum.filters", "Tags and colours").getString();
                p.text(Component.literal(filters), railX + 12, railY + 2, over ? accent : c.strong(), sh);
            }
            boolean clip = layout != Layout.FOLD;
            if (clip) p.scissor(layout == Layout.RAIL ? railX : gx, chipTop(), layout == Layout.RAIL ? railX + railW : gx + gw, chipBottom());
            int dy = chipDy();
            boolean seen = my >= chipTop() && my < chipBottom();
            for (Chip chip : chips) {
                int y = chip.y() + dy;
                if (y + 11 <= chipTop() || y >= chipBottom()) continue;
                boolean on = chosenTags.contains(chip.tag());
                boolean over = seen && in(mx, my, chip.x(), y, chip.w(), 11);
                if (layout == Layout.RAIL) {
                    // one row per tag: a tick box and the tag
                    if (over) GuideSkin.rect(p, chip.x(), y, chip.w(), 11, GuideSkin.alpha(c.muted(), 0x30));
                    GuideSkin.outline(p, chip.x() + 1, y + 1, 9, 9, on ? accent : c.soft());
                    if (on) GuideSkin.rect(p, chip.x() + 3, y + 3, 5, 5, accent);
                    String tag = chip.tag();
                    int room = chip.w() - 15;
                    if (font.width(tag) > room) tag = font.plainSubstrByWidth(tag, Math.max(0, room - font.width(".."))) + "..";
                    p.text(Component.literal(tag), chip.x() + 14, y + 2, on ? c.strong() : over ? accent : c.soft(), sh);
                    continue;
                }
                GuideSkin.rect(p, chip.x(), y, chip.w(), 11, on ? GuideSkin.alpha(accent, Math.min(255, t.selection() + 60))
                    : GuideSkin.alpha(c.muted(), over ? 0x40 : 0x20));
                if (on) GuideSkin.outline(p, chip.x(), y, chip.w(), 11, accent);
                p.text(Component.literal(chip.tag()), chip.x() + 4, y + 2, on ? c.strong() : c.soft(), sh);
            }

            int left = layout == Layout.RAIL ? railX + 3 : px + 8;
            int ruleW = layout == Layout.RAIL ? railW - 6 : gw;
            if (schemeRuleY >= 0) GuideSkin.rect(p, left, schemeRuleY + dy, ruleW, 1, GuideSkin.alpha(c.muted(), 0x40));
            if (schemeLabelY >= 0) p.text(Component.literal(coloursWord()), left, schemeLabelY + dy, c.muted(), sh);
            FId pickedScheme = GuidePrefs.scheme();
            for (SChip sc : schemeChips) {
                int y = sc.y() + dy;
                if (y + 11 <= chipTop() || y >= chipBottom()) continue;
                GuideTheme st = sc.id() == null ? null : schemes.get(sc.id());
                boolean on = Objects.equals(sc.id(), pickedScheme);
                boolean over = seen && in(mx, my, sc.x(), y, sc.w(), 11);
                int bg = st == null ? GuideSkin.alpha(c.muted(), over ? 0x40 : 0x20) : st.colours().fill() | 0xFF000000;
                GuideSkin.rect(p, sc.x(), y, sc.w(), 11, bg);
                if (st != null) GuideSkin.outline(p, sc.x(), y, sc.w(), 11, over ? 0xFFFFFFFF : st.colours().frame() | 0xFF000000);
                if (on) GuideSkin.outline(p, sc.x() - 1, y - 1, sc.w() + 2, 13, accent);
                p.text(Component.literal(sc.name()), sc.x() + 4, y + 2, st == null ? (on ? c.strong() : c.soft()) : st.colours().title() | 0xFF000000, false);
            }
            if (clip) p.endScissor();
            if (layout == Layout.RAIL && railMax() > 0) {
                GuideSkin.scrollbar(p, t, railX + railW - 3, railY + 13, railH - 13,
                    Math.max(10, (railH - 15) * (railH - 13) / Math.max(1, railContentH)), railScroll / (double) railMax());
            }
        }

        /** A small arrow drawn from rects: pointing down when open, right when folded. */
        private void arrow(GuidePaint p, int ax, int ay, boolean open, int colour) {
            for (int i = 0; i < 3; i++) {
                if (open) GuideSkin.rect(p, ax + i, ay + 1 + i, 5 - 2 * i, 1, colour);
                else GuideSkin.rect(p, ax + 1 + i, ay + i, 1, 5 - 2 * i, colour);
            }
        }

        /** A fold header: a box, a right or down arrow, the word, then the summary in the muted colour. */
        private void foldHead(GuidePaint p, Head h, boolean open, int mx, int my, GuideTheme.Colours c, int accent, boolean sh) {
            boolean over = in(mx, my, h.x(), headY, h.w(), 11);
            GuideSkin.rect(p, h.x(), headY, h.w(), 11, GuideSkin.alpha(c.muted(), open || over ? 0x40 : 0x20));
            if (open) GuideSkin.outline(p, h.x(), headY, h.w(), 11, accent);
            arrow(p, h.x() + 3, headY + 3, open, c.strong());
            p.text(Component.literal(h.word()), h.x() + 10, headY + 2, over ? accent : c.strong(), sh);
            p.text(Component.literal(h.summary()), h.x() + 16 + font.width(h.word()), headY + 2, c.muted(), sh);
        }

        /** One theme in small: its panel, a name, a line of text and a chip in the book's colour. */
        private void preview(GuidePaint p, GuideTheme th, String label, int x, int y, long now) {
            GuideTheme.Colours c = th.colours();
            GuideSkin.rect(p, x, y, cellW, cellH, th.backdrop() | 0xFF000000);
            GuideSkin.background(p, th, x, y, cellW, cellH, now);
            if (GuideSkin.boxed(th)) GuideSkin.box(p, th, x + 4, y + 16, cellW - 8, cellH - 20);
            else GuideSkin.rect(p, x + 4, y + 15, cellW - 8, 1, c.rule());
            int acc = th.accent(Guides.accentFor("fundamentum"));
            // a tiled frame runs right up to the title row; one pixel lower keeps the letters off it
            int top = th.style() == GuideTheme.Style.TEXTURED && th.texture() != null && th.texture().borderWidth() >= 5 ? 1 : 0;
            GuideSkin.rect(p, x + 6, y + 7 + top, 4, 4, acc);
            String name = label;
            if (font.width(name) + name.length() > cellW - 17) {   // bold text is one pixel wider per letter
                while (name.length() > 1 && font.width(name + "..") + name.length() + 2 > cellW - 17) name = name.substring(0, name.length() - 1);
                name = name.stripTrailing() + "..";
            }
            p.text(Component.literal(name).withStyle(ChatFormatting.BOLD), x + 13, y + 5 + top, c.title(), th.shadow());
            GuideTheme.Page pal = th.page().withAccent(acc);
            int ty = y + 20;
            if (ty + 9 < y + cellH - 4) p.text(Component.literal("Aa").withStyle(ChatFormatting.BOLD), x + 8, ty, pal.heading(), pal.shadow());
            if (ty + 9 < y + cellH - 4) p.text(Component.literal("text"), x + 24, ty, pal.text(), pal.shadow());
            if (ty + 21 < y + cellH - 4) p.text(Component.literal("link").withStyle(Style.EMPTY.withUnderlined(true)), x + 8, ty + 11, pal.link(), pal.shadow());
            if (ty + 21 < y + cellH - 4) p.text(Component.literal("more"), x + 32, ty + 11, c.muted(), th.shadow());
        }

        private void word(GuidePaint p, String s, int x, int y, int mx, int my, int colour, int accent, boolean sh) {
            boolean over = in(mx, my, x - 2, y - 2, font.width(s) + 4, 12);
            p.text(Component.literal(s).withStyle(over ? Style.EMPTY.withUnderlined(true) : Style.EMPTY), x, y, over ? accent : colour, sh);
        }

        @Override
        public boolean click(double mx, double my) {
            if (in(mx, my, this.doneX - 2, py + 5, this.doneW + 4, 12)) {
                onClose();
                return true;
            }
            if (this.layoutW > 0 && in(mx, my, this.layoutX - 2, py + 5, this.layoutW + 4, 12)) {
                Layout next = Layout.values()[(layout.ordinal() + 1) % Layout.values().length];
                GuidePrefs.setThemeLayout(next.name().toLowerCase(Locale.ROOT));
                scroll = 0;
                railScroll = 0;
                rebuild();
                return true;
            }
            for (int k = 0; k < 2; k++) {
                int bx = k == 0 ? this.darkX : this.lightX;
                int bw = font.width(k == 0 ? "Dark" : "Light") + 8;
                if (in(mx, my, bx, py + 23, bw, 11)) {
                    GuidePrefs.setLight(k == 1);
                    rebuild();
                    return true;
                }
            }
            if (in(mx, my, this.modeX - 2, py + 23, this.modeW + 4, 12)) {
                matchAll = !matchAll;
                scroll = 0;
                rebuild();
                return true;
            }
            if (layout == Layout.FOLD) {
                if (in(mx, my, tagsHead.x(), headY, tagsHead.w(), 11)) {
                    GuidePrefs.toggle(TAGS_KEY, false);
                    rebuild();
                    return true;
                }
                if (coloursHead != null && in(mx, my, coloursHead.x(), headY, coloursHead.w(), 11)) {
                    GuidePrefs.toggle(COLOURS_KEY, false);
                    rebuild();
                    return true;
                }
            }
            if (layout == Layout.RAIL && in(mx, my, railX, railY, railW, 11)) {
                GuidePrefs.toggle(RAIL_KEY, true);
                railScroll = 0;
                rebuild();
                return true;
            }
            if (strip() && in(mx, my, gx, gy, gw, STRIP)) {
                scroll = 0;
                return true;
            }
            if (my >= chipTop() && my < chipBottom()) {
                int dy = chipDy();
                for (SChip sc : schemeChips) {
                    if (in(mx, my, sc.x(), sc.y() + dy, sc.w(), 11)) {
                        GuidePrefs.setScheme(sc.id() != null && sc.id().equals(GuidePrefs.scheme()) ? null : sc.id());
                        rebuild();
                        return true;
                    }
                }
                for (Chip chip : chips) {
                    if (in(mx, my, chip.x(), chip.y() + dy, chip.w(), 11)) {
                        if (!chosenTags.remove(chip.tag())) chosenTags.add(chip.tag());
                        if (layout != Layout.SCROLL) scroll = 0;
                        rebuild();
                        return true;
                    }
                }
            }
            if (in(mx, my, this.folderX - 2, this.ownY - 2, this.folderW + 4, 12)) {
                if (minecraft != null) minecraft.gui.setScreen(GuideScreen.at(FId.of("fundamentum", "themes/install")));
                return true;
            }
            if (in(mx, my, px + 6, this.ownY - 2, this.ownW + 4, 12)) {
                GuidePrefs.setOwnThemes(!GuidePrefs.ownThemes());
                return true;
            }
            if (in(mx, my, gx, gy, gw, gh)) {
                int rel = (int) (my - gy - barsH + scroll);
                if (rel < 0) return true;
                int col = (int) ((mx - gx) / (cellW + GAP));
                int row = rel / (cellH + GAP);
                int cx = gx + col * (cellW + GAP);
                int cy = gy + barsH + row * (cellH + GAP) - scroll;
                int i = row * perRow + col;
                if (col < perRow && i >= 0 && i < shown.size() && in(mx, my, cx, cy, cellW, cellH)) {
                    Family<FId> f = shown.get(i);
                    int k = GuideThemeFamilies.chipAt(mx, my, cx, cy, cellW, cellH, chipCount(f));
                    if (k >= 0) GuidePrefs.setTheme(f.looks().get(k));
                    else if (f.inUse(current()) == null) GuidePrefs.setTheme(f.parent());
                    rebuild();
                }
                return true;
            }
            return false;
        }

        @Override
        public boolean over(double mx, double my) {
            return in(mx, my, px, py, pw, ph) && !in(mx, my, px + 16, py + 23, 150, 12);
        }

        @Override
        public boolean scroll(double mx, double my, double amount) {
            if (layout == Layout.RAIL && in(mx, my, railX, railY, railW, railH)) {
                railScroll = (int) Math.max(0, Math.min(railMax(), railScroll - amount * 12));
                return true;
            }
            if (!in(mx, my, gx, gy, gw + 8, gh)) return false;
            if (net.minecraft.client.Minecraft.getInstance().hasControlDown()) {
                int next = Math.max(MIN_COLS, Math.min(MAX_COLS, perRow + (amount > 0 ? -1 : 1)));
                if (next != perRow) {
                    cols = next;
                    GuidePrefs.setThemeCols(next);
                    rebuildWidgets();
                }
                return true;
            }
            scroll = (int) Math.max(0, Math.min(maxScroll(), scroll - amount * (cellH + GAP) / 2));
            return true;
        }
    }
}
