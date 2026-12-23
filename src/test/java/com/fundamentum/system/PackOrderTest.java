package com.fundamentum.system;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class PackOrderTest {
    private static final String OLD = "mod/fundamentum:packs/", NEW = "mod/fundamentum:datapacks/";

    @Test
    void oldIdsLeaveTheEnabledListAndTheRestKeepsItsOrder() {
        List<String> saved = List.of("vanilla", OLD + "bestiary", "file/b", "file/a", OLD + "slot_hook", "mod/other:packs/bestiary");
        assertTrue(PackOrder.outdated(saved));
        assertEquals(List.of("vanilla", "file/b", "file/a", "mod/other:packs/bestiary"), PackOrder.enabled(saved));
    }

    @Test
    void aPackTurnedOffStaysOffUnderItsNewId() {
        assertEquals(List.of("file/a", NEW + "slot_wings"), PackOrder.disabled(List.of("file/a", OLD + "slot_wings", NEW + "slot_wings")));
    }

    @Test
    void anOrderSetWithTheNewIdsIsLeftAlone() {
        List<String> saved = List.of("vanilla", "file/a", NEW + "bestiary");
        assertFalse(PackOrder.outdated(saved));
        assertEquals(saved, PackOrder.enabled(saved));
    }

    @Test
    void newPacksOfOursGoToTheBottom() {
        assertEquals(List.of(NEW + "bestiary", NEW + "slot_hook", "vanilla", "mod:fundamentum", "file/a"),
            PackOrder.place(List.of("vanilla", "mod:fundamentum", "file/a", NEW + "bestiary", NEW + "slot_hook"), List.of("vanilla", "mod:fundamentum")));
    }

    @Test
    void packsTheWorldAlreadyHasStayWhereTheyAre() {
        List<String> saved = List.of("vanilla", "file/a", NEW + "bestiary");
        assertEquals(List.of(NEW + "slot_hook", "vanilla", "file/a", NEW + "bestiary", "file/late"),
            PackOrder.place(List.of("vanilla", "file/a", NEW + "bestiary", "file/late", NEW + "slot_hook"), saved));
    }
}
