package com.fundamentum.scythe;

import com.fundamentum.port.FId;
import com.fundamentum.recipeview.RecipeViews;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Scythes in the recipe viewers: an information page on each scythe item, from the (synced) {@code scythes} table. */
public final class ScytheViews {
    private ScytheViews() { }

    public static void init() {
        RecipeViews.infoPages(ScytheViews::infos);
    }

    private static List<RecipeViews.Info> infos() {
        List<RecipeViews.Info> out = new ArrayList<>();
        for (ScytheSpec s : Scythes.SCYTHES.entries().values()) {
            FId id = FId.tryOf(s.item);
            Item item = id == null ? null : BuiltInRegistries.ITEM.getOptional(id.vanilla()).orElse(null);
            if (item == null) continue;
            List<Component> lines = new ArrayList<>();
            lines.add(Component.translatable("jei.fundamentum.scythe.stats", fmt(s.damage), fmt(s.reach)));
            for (var e : s.inputs.entrySet()) {
                lines.add(Component.translatable("jei.fundamentum.scythe.input." + e.getKey(), Component.translatable("jei.fundamentum.scythe.move." + e.getValue())));
            }
            if (s.sweetSpot != null) lines.add(Component.translatable("jei.fundamentum.scythe.sweet_spot", fmt(s.sweetSpot.multiplier())));
            if (s.backswing != null) lines.add(Component.translatable("jei.fundamentum.scythe.backswing"));
            if (s.harvestSouls != null) lines.add(Component.translatable("jei.fundamentum.scythe.souls", s.harvestSouls.maxSouls()));
            out.add(new RecipeViews.Info(() -> List.of(new ItemStack(item)), () -> lines));
        }
        return out;
    }

    private static String fmt(double d) {
        return d == (long) d ? Long.toString((long) d) : String.format(java.util.Locale.ROOT, "%.1f", d);
    }
}
