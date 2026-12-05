package com.fundamentum.guide;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** A book can name a group in chapters.json; books naming the same group share one heading in the list. */
class GuideGroupTest {
    @Test
    void groupNamesAreTrimmed() {
        assertEquals("Carte Blanche", GuideGroups.name("Carte Blanche"));
        assertEquals("Carte Blanche", GuideGroups.name(" Carte Blanche "));
    }

    @Test
    void noGroupMeansTheTop() {
        assertEquals("", GuideGroups.name(null));
        assertEquals("", GuideGroups.name("   "));
    }
}
