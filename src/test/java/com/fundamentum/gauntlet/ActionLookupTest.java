package com.fundamentum.gauntlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;

/** Gauntlets.action(id) and Gauntlets.actions(): an Optional lookup and a live read-only view. */
class ActionLookupTest {
    @Test
    void findsRegisteredActionsOnly() {
        Map<String, String> table = new ConcurrentHashMap<>();
        table.put("a:slam", "slam");
        assertEquals(Optional.of("slam"), ActionLookup.find(table, "a:slam"));
        assertTrue(ActionLookup.find(table, "a:none").isEmpty());
        assertTrue(ActionLookup.find(table, null).isEmpty());
    }

    @Test
    void viewIsLiveAndReadOnly() {
        Map<String, String> table = new ConcurrentHashMap<>();
        Map<String, String> view = ActionLookup.view(table);
        table.put("a:slam", "slam");
        assertEquals("slam", view.get("a:slam"));
        assertThrows(UnsupportedOperationException.class, () -> view.put("a:x", "x"));
        assertThrows(UnsupportedOperationException.class, () -> view.remove("a:slam"));
        assertEquals(1, table.size());
    }
}
