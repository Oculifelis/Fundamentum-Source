package com.fundamentum.gauntlet;

import java.util.Collections;
import java.util.Map;
import java.util.Optional;

/** Read access to a table of named finisher actions, with no game types (unit tested). */
public final class ActionLookup {
    private ActionLookup() {}

    /** The entry under {@code id}, or empty (also for a null id). */
    public static <K, V> Optional<V> find(Map<K, V> table, K id) {
        return id == null ? Optional.empty() : Optional.ofNullable(table.get(id));
    }

    /** A live, read-only view of {@code table}: later registrations show up, and writes throw. */
    public static <K, V> Map<K, V> view(Map<K, V> table) {
        return Collections.unmodifiableMap(table);
    }
}
