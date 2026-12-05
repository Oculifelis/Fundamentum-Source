package com.fundamentum.trait;

import com.fundamentum.port.FVanilla;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.GsonHelper;
import org.jetbrains.annotations.Nullable;

/**
 * A trait file, {@code data/<ns>/fundamentum/traits/<name>.json}: a name, a colour, a description and any number of
 * tiers. A tier is a list of effects, or an object with {@code effects} and its own {@code description} key and
 * {@code args}. {@code args} (on the trait or a tier) fills the description's format arguments from the tier's effect
 * fields (see TraitRules.args). {@code show_numeral} false drops the tier numeral from the name. {@code weapon_kind}
 * (melee, thrown, ranged or a list) on the trait or an effect limits effects to hits of those kinds.
 */
public record Trait(@Nullable String name, @Nullable String description, @Nullable TextColor colour, List<Tier> tiers, boolean active,
                    boolean showNumeral) {
    public Trait(@Nullable String name, @Nullable String description, @Nullable TextColor colour, List<Tier> tiers, boolean active) {
        this(name, description, colour, tiers, active, true);
    }

    /**
     * One effect with its conditions, its type and the JSON it was read from (with every pack override applied), so code
     * that runs its own effects can read the numbers and check the conditions.
     */
    public record Effect(TraitEffects.Bound bound, TraitCondition condition, @Nullable ResourceLocation type, JsonObject json) {
        public Effect(TraitEffects.Bound bound, TraitCondition condition) {
            this(bound, condition, null, new JsonObject());
        }

        /** A copy of the effect's JSON. */
        @Override
        public JsonObject json() {
            return this.json.deepCopy();
        }

        /** True when the effect's conditions hold for this hit. */
        public boolean test(Hit hit) {
            return this.condition.test(hit);
        }

        static Effect parse(JsonObject json, int traitKinds) {
            JsonElement c = json.has("conditions") ? json.get("conditions") : json.get("condition");
            TraitCondition condition = TraitCondition.parse(c);
            int kinds = traitKinds & TraitRules.kinds(json.get("weapon_kind"));
            if (kinds != TraitRules.ALL_KINDS) {
                TraitCondition rest = condition;
                condition = h -> (h.kind() & kinds) != 0 && rest.test(h);
            }
            return new Effect(TraitEffects.parse(json), condition,
                TraitEffects.typeId(GsonHelper.getAsString(json, "type")), json.deepCopy());
        }
    }

    /** One tier: its effects, its own description key or null, and the description's format arguments. */
    public record Tier(List<Effect> effects, @Nullable String description, List<String> args) {
        public Tier(List<Effect> effects, @Nullable String description) {
            this(effects, description, List.of());
        }

        static Tier parse(JsonElement json, @Nullable JsonElement traitArgs, int traitKinds) {
            JsonArray list;
            String desc = null;
            JsonElement args = traitArgs;
            if (json.isJsonArray()) {
                list = json.getAsJsonArray();
            } else {
                JsonObject o = json.getAsJsonObject();
                list = GsonHelper.getAsJsonArray(o, "effects");
                desc = o.has("description") ? GsonHelper.getAsString(o, "description") : null;
                if (o.has("args")) args = o.get("args");
            }
            List<Effect> effects = new ArrayList<>();
            List<JsonObject> raw = new ArrayList<>();
            list.forEach(e -> {
                effects.add(Effect.parse(e.getAsJsonObject(), traitKinds));
                raw.add(e.getAsJsonObject());
            });
            return new Tier(List.copyOf(effects), desc, TraitRules.args(args, raw));
        }
    }

    public static Trait fromJson(JsonObject json) {
        TextColor colour = null;
        if (json.has("colour") || json.has("color")) {
            String c = GsonHelper.getAsString(json, json.has("colour") ? "colour" : "color");
            colour = TextColor.parseColor(c);
            if (colour == null) throw new IllegalArgumentException("bad colour " + c);
        }
        JsonArray tiers = GsonHelper.getAsJsonArray(json, "tiers");
        if (tiers.isEmpty()) {
            throw new IllegalArgumentException("a trait needs at least one tier");
        }
        JsonElement args = json.get("args");
        int kinds = TraitRules.kinds(json.get("weapon_kind"));
        List<Tier> out = new ArrayList<>();
        tiers.forEach(t -> out.add(Tier.parse(t, args, kinds)));
        return new Trait(json.has("name") ? GsonHelper.getAsString(json, "name") : null,
            json.has("description") ? GsonHelper.getAsString(json, "description") : null, colour, List.copyOf(out), needsMet(json),
            GsonHelper.getAsBoolean(json, "show_numeral", true));
    }

    /** The tier for a level from 1; levels past the last tier use the last one. */
    public Tier tier(int level) {
        return this.tiers.get(Math.max(0, Math.min(this.tiers.size(), level) - 1));
    }

    /** False when the file's {@code needs_mod} names a mod that is not loaded. */
    static boolean needsMet(JsonObject json) {
        if (!json.has("needs_mod")) {
            return true;
        }
        JsonElement e = json.get("needs_mod");
        if (e.isJsonArray()) {
            for (JsonElement m : e.getAsJsonArray()) {
                if (FVanilla.modLoaded(m.getAsString())) return true;
            }
            return false;
        }
        return FVanilla.modLoaded(e.getAsString());
    }
}
