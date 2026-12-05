package com.fundamentum.trait;

import net.minecraft.resources.ResourceLocation;

/**
 * A trait as weapon types and assignments name it: the trait's id and an instance name, "" for the plain trait. The key
 * {@code "ns:trait#second"} puts a second copy of {@code ns:trait} on the same item, with its own tier.
 */
public record TraitKey(ResourceLocation id, String instance) {
    public static TraitKey of(ResourceLocation id) {
        return new TraitKey(id, "");
    }

    public static TraitKey parse(String key) {
        String[] parts = TraitRules.splitKey(key);
        return new TraitKey(ResourceLocation.parse(parts[0]), parts[1]);
    }

    public boolean plain() {
        return this.instance.isEmpty();
    }

    @Override
    public String toString() {
        return this.instance.isEmpty() ? this.id.toString() : this.id + "#" + this.instance;
    }
}
