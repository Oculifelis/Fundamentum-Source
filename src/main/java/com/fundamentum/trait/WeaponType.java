package com.fundamentum.trait;

import com.fundamentum.attribute.AttributeBonus;
import com.fundamentum.item.ItemMatcher;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.Item;
import org.jetbrains.annotations.Nullable;

/**
 * A weapon type, {@code data/<ns>/fundamentum/weapon_types/<name>.json}: every item in {@code items} (usually one type
 * tag) gets its traits and base stats, whatever its class. {@code attack_damage} and {@code attack_speed} are totals as
 * the tooltip shows them; they are left alone for items that have an item_stats entry. {@code skip_namespaces} leaves
 * out items of those mods, and {@code skip_classes} items whose class extends or implements one of the named classes
 * (full Java names), for mods that already give their items the same behaviour in code. {@code classes} matches items
 * by class the same way, beside or instead of {@code items}. {@code hide_tooltip} hides the trait lines of its items.
 */
public record WeaponType(ItemMatcher items, Set<String> classes, Map<TraitKey, Integer> traits, @Nullable Double damage, @Nullable Double speed,
                         List<Extra> attributes, Set<String> skip, Set<String> skipClasses, @Nullable Boolean hideTooltip, int priority, boolean active) {
    public record Extra(Holder<Attribute> attribute, double amount, AttributeModifier.Operation op, EquipmentSlotGroup slot) { }

    /** True when the item is left out by {@code skip_namespaces} or {@code skip_classes}. */
    public boolean skips(ResourceLocation itemId, Object item) {
        if (this.skip.contains(itemId.getNamespace())) return true;
        return TraitRules.extendsAny(item.getClass(), this.skipClasses);
    }

    /** True when the item is listed in {@code items} or its class is, extends or implements one of {@code classes}. */
    public boolean matches(Item item) {
        return this.items.test(item) || TraitRules.extendsAny(item.getClass(), this.classes);
    }

    public static WeaponType fromJson(JsonObject json) {
        List<Extra> extras = new ArrayList<>();
        if (json.has("attributes")) {
            for (JsonElement e : GsonHelper.getAsJsonArray(json, "attributes")) {
                JsonObject o = e.getAsJsonObject();
                AttributeBonus b = AttributeBonus.parse(o);
                if (b.attribute() == null) {
                    throw new IllegalArgumentException("weapon type attributes take an attribute, not a stat");
                }
                extras.add(new Extra(b.attribute(), b.amount(), TraitEffects.op(b.operation()),
                    TraitEffects.slot(GsonHelper.getAsString(o, "slot", "mainhand"))));
            }
        }
        Set<String> skip = new TreeSet<>();
        if (json.has("skip_namespaces")) {
            GsonHelper.getAsJsonArray(json, "skip_namespaces").forEach(e -> skip.add(e.getAsString()));
        }
        Set<String> skipClasses = new TreeSet<>();
        if (json.has("skip_classes")) {
            GsonHelper.getAsJsonArray(json, "skip_classes").forEach(e -> skipClasses.add(e.getAsString()));
        }
        return new WeaponType(TraitAssign.items(json), TraitAssign.classes(json), TraitAssign.traits(json),
            json.has("attack_damage") ? GsonHelper.getAsDouble(json, "attack_damage") : null,
            json.has("attack_speed") ? GsonHelper.getAsDouble(json, "attack_speed") : null,
            List.copyOf(extras), Set.copyOf(skip), Set.copyOf(skipClasses), TraitAssign.hideTooltip(json), GsonHelper.getAsInt(json, "priority", 0), Trait.needsMet(json));
    }
}
