package com.fundamentum.armorset;

import com.fundamentum.recipeview.RecipeViews;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Armor sets in the recipe viewers: one information page for each set, on its pieces, listing what each tier gives. */
public final class ArmorSetViews {
    private ArmorSetViews() { }

    public static void init() {
        RecipeViews.infoPages(ArmorSetViews::infos);
    }

    private static List<RecipeViews.Info> infos() {
        List<RecipeViews.Info> out = new ArrayList<>();
        for (ArmorSetDefinition set : ArmorSets.sets().values()) {
            List<ItemStack> members = new ArrayList<>();
            for (Item item : BuiltInRegistries.ITEM) {
                ItemStack s = new ItemStack(item);
                if (set.isMember(s)) members.add(s);
            }
            if (members.isEmpty()) continue;
            List<Component> lines = new ArrayList<>();
            lines.add(Component.translatable("jei.fundamentum.armor_set.title", set.name(), set.maxPieces()));
            for (ArmorSetDefinition.Tier t : set.tiers()) {
                List<String> parts = new ArrayList<>();
                for (ArmorSetDefinition.EffectGrant g : t.effects()) parts.add(g.effect() + " " + (g.amplifier() + 1));
                if (!t.attributes().isEmpty()) parts.add(t.attributes().size() + " attribute bonuses");
                parts.addAll(t.flags());
                lines.add(Component.translatable("jei.fundamentum.armor_set.tier", t.pieces(), String.join(", ", parts)));
            }
            out.add(new RecipeViews.Info(() -> members, () -> lines));
        }
        return out;
    }
}
