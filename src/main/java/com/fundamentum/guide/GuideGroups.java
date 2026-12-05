package com.fundamentum.guide;

/** The group a book names in chapters.json. */
final class GuideGroups {
    private GuideGroups() {}

    /** The group, trimmed; "" for none. */
    static String name(String raw) {
        return raw == null ? "" : raw.strip();
    }
}
