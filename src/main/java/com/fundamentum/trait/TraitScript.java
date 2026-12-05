package com.fundamentum.trait;

import com.google.gson.JsonObject;
import net.minecraft.util.GsonHelper;

/**
 * A script-made effect type, registered with {@code Fundamentum.traitEffect("mypack:shock", (hit, params) => ...)}.
 * It runs after the hit dealt damage, or before it when the effect's JSON says {@code "phase": "damage"} (then
 * {@code hit.setDamage} works). Conditions apply as for any effect.
 */
@FunctionalInterface
public interface TraitScript {
    void apply(Hit hit, Params params);

    /** The effect's own JSON fields. */
    record Params(JsonObject json) {
        public double number(String name, double fallback) {
            return GsonHelper.getAsDouble(this.json, name, fallback);
        }

        public String text(String name, String fallback) {
            return GsonHelper.getAsString(this.json, name, fallback);
        }

        public boolean flag(String name, boolean fallback) {
            return GsonHelper.getAsBoolean(this.json, name, fallback);
        }
    }

    /** Registers a script as an effect type. */
    static void register(String id, TraitScript script) {
        TraitEffects.register(TraitEffects.typeId(id), json -> {
            Params params = new Params(json.deepCopy());
            String phase = GsonHelper.getAsString(json, "phase", "post");
            if (phase.equals("damage")) {
                return new TraitEffects.Bound() {
                    @Override public void damage(Hit hit) { script.apply(hit, params); }
                };
            }
            if (!phase.equals("post")) {
                throw new IllegalArgumentException("phase must be damage or post, not " + phase);
            }
            return new TraitEffects.Bound() {
                @Override public void post(Hit hit) { script.apply(hit, params); }
            };
        });
    }
}
