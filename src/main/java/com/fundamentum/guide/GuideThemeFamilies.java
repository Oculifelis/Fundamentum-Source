package com.fundamentum.guide;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Groups themes into families for the theme picker: a parent and its variants share one cell, with a row of small chips,
 * one per look. Pure logic with no game classes, so tests can run it; {@code K} is the theme id type.
 */
public final class GuideThemeFamilies {
    private GuideThemeFamilies() { }

    /** A chip's size and the step from one chip to the next. */
    public static final int CHIP = 9;
    public static final int STEP = 11;

    /**
     * One cell: the parent id (the family's name and the id a plain click picks) and its looks. The first look is what the
     * parent shows, its default variant or the parent itself; the other variants follow by name.
     */
    public record Family<K>(K parent, List<K> looks) {
        public Family {
            looks = List.copyOf(looks);
        }

        /** Whether this id is the parent or one of the looks. */
        public boolean has(K id) {
            return this.parent.equals(id) || this.looks.contains(id);
        }

        /** The look this id shows when it belongs to the family, else null. The parent shows the first look. */
        public K inUse(K id) {
            if (id == null) return null;
            if (id.equals(this.parent)) return this.looks.get(0);
            return this.looks.contains(id) ? id : null;
        }

        /** Whether the cell gets a chip row: two or more looks. */
        public boolean chips() {
            return this.looks.size() > 1;
        }
    }

    /**
     * The families of these themes, sorted by the parent's name. A variant joins its parent's family when that parent is
     * one of the ids and is not a variant itself; otherwise the variant gets a cell of its own.
     */
    public static <K> List<Family<K>> group(Collection<K> ids, Function<K, K> parentOf, Function<K, K> defaultVariantOf,
                                            Comparator<K> byName) {
        Set<K> all = new LinkedHashSet<>(ids);
        Map<K, List<K>> variants = new LinkedHashMap<>();
        for (K id : all) {
            K p = parentOf.apply(id);
            if (p == null || !all.contains(p) || parentOf.apply(p) != null) variants.putIfAbsent(id, new ArrayList<>());
        }
        for (K id : all) {
            if (variants.containsKey(id)) continue;
            variants.computeIfAbsent(parentOf.apply(id), k -> new ArrayList<>()).add(id);
        }
        List<Family<K>> out = new ArrayList<>();
        for (Map.Entry<K, List<K>> e : variants.entrySet()) {
            K parent = e.getKey();
            List<K> vs = new ArrayList<>(e.getValue());
            vs.sort(byName);
            K first = defaultVariantOf.apply(parent);
            List<K> looks = new ArrayList<>();
            if (first != null && vs.remove(first)) looks.add(first);
            else looks.add(parent);
            looks.addAll(vs);
            out.add(new Family<>(parent, looks));
        }
        out.sort(Comparator.comparing(Family::parent, byName));
        return out;
    }

    /** How many chips fit along the bottom of a cell this wide. */
    public static int fit(int cellW) {
        return Math.max(0, (cellW - 8) / STEP);
    }

    /** The left edge of a row of {@code n} chips in a cell at x, kept to the cell's bottom right corner. */
    public static int rowX(int x, int cellW, int n) {
        return x + cellW - 4 - n * STEP;
    }

    /** The top edge of the chip row in a cell at y. */
    public static int rowY(int y, int cellH) {
        return y + cellH - 15;
    }

    /** The chip under the mouse in a row of {@code n} chips in the cell at x, y, else -1. Each chip takes its full step. */
    public static int chipAt(double mx, double my, int x, int y, int cellW, int cellH, int n) {
        if (n <= 0) return -1;
        int sx = rowX(x, cellW, n);
        int sy = rowY(y, cellH);
        if (my < sy - 1 || my >= sy + CHIP + 1 || mx < sx - 1) return -1;
        int k = (int) Math.floor((mx - sx + 1) / STEP);
        return k < n ? k : -1;
    }
}
