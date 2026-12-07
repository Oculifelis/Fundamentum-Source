package com.fundamentum.party;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * The tracker's row rules, shared by the client and the self test: the state flags each member carries, which rows
 * the client settings hide, and the sort order.
 */
public final class PartyView {
    private PartyView() { }

    public static final int ONLINE = 1;
    public static final int DEAD = 2;
    public static final int DOWNED = 4;
    public static final int OTHER_DIMENSION = 8;
    public static final int FAR = 16;
    public static final int HAS_MANA = 32;
    public static final int HAS_STAMINA = 64;
    /** Distance and compass may be shown (sharing allows it and a position was sent). */
    public static final int POSITION = 128;

    /** One row to place: {@code distance} is blocks, or {@link Double#MAX_VALUE} when unknown. */
    public record Row(UUID id, String name, int group, int order, int flags, int health, double distance) { }

    /** What the client settings let through. */
    public record Filter(boolean showSelf, boolean showFar, boolean showOtherDimension, boolean showOffline) { }

    public static boolean visible(Row r, UUID self, Filter f) {
        if (r.id().equals(self)) return f.showSelf();
        if ((r.flags() & ONLINE) == 0) return f.showOffline();
        if ((r.flags() & OTHER_DIMENSION) != 0) return f.showOtherDimension();
        if ((r.flags() & FAR) != 0) return f.showFar();
        return true;
    }

    /** The rows that pass the filter, by group, each group sorted; offline members last in every order. */
    public static List<Row> arrange(List<Row> rows, UUID self, Filter filter, PartyConfig.Sort sort) {
        List<Row> out = new ArrayList<>();
        for (Row r : rows) if (visible(r, self, filter)) out.add(r);
        Comparator<Row> by = switch (sort) {
            case NEAREST -> Comparator.comparingDouble(Row::distance);
            case LOWEST_HEALTH -> Comparator.comparingInt(Row::health);
            case NAME -> Comparator.comparing(r -> r.name().toLowerCase(java.util.Locale.ROOT));
            case JOINED -> Comparator.comparingInt(Row::order);
        };
        out.sort(Comparator.comparingInt(Row::group)
            .thenComparingInt(r -> (r.flags() & ONLINE) == 0 ? 1 : 0)
            .thenComparing(by)
            .thenComparingInt(Row::order));
        return out;
    }
}
