package com.fundamentum.spear;

import java.util.HashSet;
import java.util.Set;

/**
 * The creatures one thrown spear has been told to spare (an {@code on_spear_hit} listener called
 * {@link com.fundamentum.enchant.WeaponHook#cancel}): the spear flies on through them and never hits them again. Pure
 * data (entity ids, no game types), so it runs in unit tests.
 */
public final class SparedTargets {
    private final Set<Integer> ids = new HashSet<>();

    /** Spares the creature with this entity id for the rest of the flight. */
    public void spare(int id) {
        ids.add(id);
    }

    /** Whether the creature with this entity id is spared. */
    public boolean spared(int id) {
        return ids.contains(id);
    }

    /** How many creatures are spared. */
    public int size() {
        return ids.size();
    }

    /**
     * Settles one hit: a cancelled hit spares {@code id} and returns false (no hit lands); any other hit returns true.
     */
    public boolean settle(int id, boolean cancelled) {
        if (cancelled) {
            spare(id);
            return false;
        }
        return true;
    }
}
