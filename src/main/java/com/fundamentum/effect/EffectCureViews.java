package com.fundamentum.effect;

import com.fundamentum.recipeview.RecipeViews;
import com.fundamentum.recipeview.ViewCategory;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Effect cures in the recipe viewers: one page for each cure tag (milk, holy, any a pack adds) listing every effect it
 * takes off, from the effect definitions that name it and the {@code effect_cures} table. Both tables reach the client, so
 * the page follows datapacks.
 */
public final class EffectCureViews {
    private static final int PER_PAGE = 12;
    private static final int PITCH = 10;

    /** One screenful of one cure. */
    record Row(ResourceLocation cure, int index, int count, List<ResourceLocation> effects) { }

    private EffectCureViews() { }

    public static void init() {
        ViewCategory<Row> c = RecipeViews.category("fundamentum:effect_cures");
        c.title(Component.translatable("jei.fundamentum.effect_cures"))
            .icon(() -> new ItemStack(Items.MILK_BUCKET))
            .size(160, 28 + PITCH * (PER_PAGE / 2));
        c.recipes(EffectCureViews::rows)
            .key(r -> r.cure().toString().replace(':', '/') + "/" + r.index())
            .fill((r, v) -> {
                v.text(Component.translatable("jei.fundamentum.effect_cures.cure", r.cure().toString()), 2, 1);
                v.text(Component.translatable("jei.fundamentum.effect_cures.takes_off"), 2, 13);
                for (int i = 0; i < r.effects().size(); i++) {
                    ResourceLocation e = r.effects().get(i);
                    v.text(Component.translatable("effect." + e.getNamespace() + "." + e.getPath()), 4 + (i % 2) * 78, 25 + (i / 2) * PITCH);
                }
                if (r.count() > 1) v.text(Component.translatable("jei.fundamentum.boss_bag.page", r.index() + 1, r.count()), 100, 1);
            });
    }

    /** Cure tag to the effects it takes off, in the order the tables list them. */
    static Map<ResourceLocation, Set<ResourceLocation>> cures() {
        Map<ResourceLocation, Set<ResourceLocation>> out = new LinkedHashMap<>();
        for (EffectDefinition d : Effects.definitions().values()) {
            for (ResourceLocation cure : d.cures()) out.computeIfAbsent(cure, k -> new LinkedHashSet<>()).add(d.id());
        }
        for (Effects.VanillaCure vc : Effects.VANILLA_CURES.entries().values()) {
            for (ResourceLocation cure : vc.cures()) out.computeIfAbsent(cure, k -> new LinkedHashSet<>()).addAll(vc.effects());
        }
        return out;
    }

    private static List<Row> rows() {
        List<Row> out = new ArrayList<>();
        for (Map.Entry<ResourceLocation, Set<ResourceLocation>> e : cures().entrySet()) {
            List<ResourceLocation> all = List.copyOf(e.getValue());
            if (all.isEmpty()) continue;
            int pages = (all.size() + PER_PAGE - 1) / PER_PAGE;
            for (int i = 0; i < pages; i++) {
                out.add(new Row(e.getKey(), i, pages, all.subList(i * PER_PAGE, Math.min(all.size(), (i + 1) * PER_PAGE))));
            }
        }
        return out;
    }
}
