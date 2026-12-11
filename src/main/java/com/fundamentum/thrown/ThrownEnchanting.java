package com.fundamentum.thrown;

import java.util.Set;

/**
 * The rules of {@code #fundamentum:thrown_enchantable} ({@link ThrownWeapons#THROWN_ENCHANTABLE}), with no game types
 * (unit tested, the same on every version). A thrown weapon in that tag takes Mending, Unbreaking and Infinity even
 * when it has no durability; a consumable one with Infinity keeps its stack when thrown, and the throw cannot be picked
 * up (like an arrow from an Infinity bow).
 */
public final class ThrownEnchanting {
    /** The enchantments the tag adds, by id. */
    public static final Set<String> EXTRA = Set.of("minecraft:mending", "minecraft:unbreaking", "minecraft:infinity");

    private ThrownEnchanting() {}

    /** Whether the enchantment with this id goes on a stack because it is ({@code tagged}) in the tag. */
    public static boolean allows(String enchantmentId, boolean tagged) {
        return tagged && EXTRA.contains(enchantmentId);
    }

    /** Whether a throw leaves the stack as it was: a consumable throw in the tag with Infinity on it. */
    public static boolean keepsStack(boolean consumable, boolean tagged, int infinity) {
        return consumable && tagged && infinity > 0;
    }
}
