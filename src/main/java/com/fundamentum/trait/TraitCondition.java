package com.fundamentum.trait;

import com.fundamentum.condition.Conditions;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.phys.Vec3;

/**
 * A condition on one hit, read from an effect's {@code conditions}. Trait types: {@code crit}, {@code target_tag}
 * ({@code tag}, an entity type tag), {@code target_unarmoured} ({@code max} armour, default 0; or {@code slot}, one slot
 * or a list that must be empty, then {@code max} only when given), {@code from_behind} ({@code angle}, the width of the
 * cone behind the target in degrees, default 120; a ranged hit is judged by the projectile's flight), {@code ranged},
 * {@code weapon_kind} ({@code kind}: melee, thrown, ranged or a list), {@code mounted}, {@code sprinting}, {@code chance} ({@code chance}), and {@code not}, {@code any}, {@code all} over
 * {@code of}. Any other type is a
 * Fundamentum condition (see Conditions), checked against the holder and the weapon. Unknown types make the file invalid.
 */
@FunctionalInterface
public interface TraitCondition {
    boolean test(Hit hit);

    TraitCondition ALWAYS = h -> true;

    static TraitCondition parse(JsonElement json) {
        if (json == null || json.isJsonNull()) {
            return ALWAYS;
        }
        if (json.isJsonArray()) {
            List<TraitCondition> all = new ArrayList<>();
            json.getAsJsonArray().forEach(e -> all.add(parse(e)));
            if (all.isEmpty()) {
                return ALWAYS;
            }
            return h -> {
                for (TraitCondition c : all) {
                    if (!c.test(h)) return false;
                }
                return true;
            };
        }
        JsonObject o = json.getAsJsonObject();
        String type = GsonHelper.getAsString(o, "type");
        return switch (type) {
            case "crit" -> h -> h.crit;
            case "ranged" -> h -> h.ranged;
            case "weapon_kind" -> {
                int kinds = TraitRules.kinds(o.get("kind"));
                yield h -> (h.kind() & kinds) != 0;
            }
            case "mounted" -> h -> h.holder.isPassenger();
            case "sprinting" -> h -> h.holder.isSprinting();
            case "chance" -> {
                float chance = GsonHelper.getAsFloat(o, "chance");
                yield h -> h.random().nextFloat() < chance;
            }
            case "target_tag" -> {
                TagKey<EntityType<?>> tag = TagKey.create(Registries.ENTITY_TYPE,
                    new ResourceLocation(GsonHelper.getAsString(o, "tag").replaceFirst("^#", "")));
                boolean undead = tag.location().equals(new ResourceLocation("minecraft", "undead"));
                yield h -> h.other.getType().builtInRegistryHolder().is(tag) || (undead && h.other.getMobType() == MobType.UNDEAD);
            }
            case "target_unarmoured" -> {
                if (!o.has("slot")) {
                    int max = GsonHelper.getAsInt(o, "max", 0);
                    yield h -> h.other.getArmorValue() <= max;
                }
                List<EquipmentSlot> slots = new ArrayList<>();
                JsonElement s = o.get("slot");
                if (s.isJsonArray()) s.getAsJsonArray().forEach(e -> slots.add(EquipmentSlot.byName(e.getAsString())));
                else slots.add(EquipmentSlot.byName(s.getAsString()));
                if (slots.isEmpty()) {
                    throw new IllegalArgumentException("slot names no slots");
                }
                int max = o.has("max") ? GsonHelper.getAsInt(o, "max") : Integer.MAX_VALUE;
                yield h -> {
                    for (EquipmentSlot slot : slots) {
                        if (!h.other.getItemBySlot(slot).isEmpty()) return false;
                    }
                    return h.other.getArmorValue() <= max;
                };
            }
            case "from_behind" -> {
                double half = Math.toRadians(GsonHelper.getAsDouble(o, "angle", 120)) / 2;
                yield h -> behind(h, half);
            }
            case "not" -> {
                TraitCondition c = parse(o.get("of"));
                yield h -> !c.test(h);
            }
            case "all" -> parse(o.get("of"));
            case "any" -> {
                List<TraitCondition> any = new ArrayList<>();
                JsonElement of = o.get("of");
                if (of != null && of.isJsonArray()) of.getAsJsonArray().forEach(e -> any.add(parse(e)));
                else any.add(parse(of));
                yield h -> {
                    for (TraitCondition c : any) {
                        if (c.test(h)) return true;
                    }
                    return false;
                };
            }
            default -> {
                if (!Conditions.known(type)) {
                    throw new IllegalArgumentException("unknown condition type " + type);
                }
                yield h -> Conditions.test(o, new Conditions.Context(h.holder, h.weapon));
            }
        };
    }

    /**
     * True when the hit comes from inside the cone behind the other entity: the holder stands there, or for a ranged hit
     * the projectile flies in from there.
     */
    private static boolean behind(Hit h, double half) {
        Vec3 facing = Vec3.directionFromRotation(0, h.other.yBodyRot);
        Vec3 travel = h.direction();
        if (travel.lengthSqr() < 1.0E-6) {
            return false;
        }
        double angle = Math.acos(Math.max(-1, Math.min(1, facing.dot(travel))));
        return angle <= half;
    }
}
