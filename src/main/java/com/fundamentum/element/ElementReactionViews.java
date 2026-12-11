package com.fundamentum.element;

import com.fundamentum.recipeview.RecipeViews;
import com.fundamentum.recipeview.ViewCategory;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Element reactions in the recipe viewers: one page for each reaction, showing the element that triggers it, the element
 * it needs on the target, and what happens. Follows the {@code element_reaction} table, which reaches clients.
 */
public final class ElementReactionViews {
    private static final int LINE = 10;

    private ElementReactionViews() { }

    public static void init() {
        ViewCategory<Map.Entry<ResourceLocation, ElementReactions.Reaction>> c = RecipeViews.category("fundamentum:element_reactions");
        c.title(Component.translatable("jei.fundamentum.element_reactions"))
            .icon(() -> new ItemStack(Items.BLAZE_POWDER))
            .size(160, 100);
        c.recipes(ElementReactions::all)
            .key(e -> e.getKey().toString().replace(':', '/'))
            .fill((e, v) -> {
                ElementReactions.Reaction r = e.getValue();
                v.text(Component.translatable("jei.fundamentum.element_reactions.when", names(r.trigger()), names(r.aura())), 2, 1);
                int y = 1 + LINE;
                for (Component line : lines(r)) {
                    v.text(line, 2, y);
                    y += LINE;
                }
            });
    }

    private static Component names(List<ElementRef> refs) {
        MutableComponent out = Component.empty();
        for (int i = 0; i < refs.size(); i++) {
            if (i > 0) out.append(Component.literal(" / "));
            out.append(refs.get(i).name());
        }
        return out;
    }

    private static List<Component> lines(ElementReactions.Reaction r) {
        List<Component> out = new ArrayList<>();
        ElementReactions.DamageMod d = r.damage();
        if (d.multiplier() != 1F) out.add(Component.translatable("jei.fundamentum.element_reactions.damage", fmt(d.multiplier())));
        if (d.bonus() != 0F) out.add(Component.translatable("jei.fundamentum.element_reactions.bonus", fmt(d.bonus())));
        if (d.perStack() != 0F) out.add(Component.translatable("jei.fundamentum.element_reactions.per_stack", fmt(d.perStack())));
        r.convertTo().ifPresent(id -> out.add(Component.translatable("jei.fundamentum.element_reactions.convert", id.toString())));
        for (ElementReactions.Effect e : r.effects()) {
            out.add(Component.translatable("jei.fundamentum.element_reactions.effect", e.id().value().getDisplayName(), e.amplifier() + 1, e.duration() / 20));
        }
        r.knockback().ifPresent(k -> out.add(Component.translatable("jei.fundamentum.element_reactions.knockback")));
        r.burst().ifPresent(b -> out.add(Component.translatable("jei.fundamentum.element_reactions.burst", fmt(b.radius()))));
        if (r.ignite() > 0) out.add(Component.translatable("jei.fundamentum.element_reactions.ignite", r.ignite()));
        if (r.extinguish()) out.add(Component.translatable("jei.fundamentum.element_reactions.extinguish"));
        if (r.consume() == ElementReactions.Consume.NONE) out.add(Component.translatable("jei.fundamentum.element_reactions.keeps"));
        if (out.isEmpty()) out.add(Component.translatable("jei.fundamentum.element_reactions.none"));
        return out;
    }

    private static String fmt(float f) {
        return f == (int) f ? Integer.toString((int) f) : String.format(java.util.Locale.ROOT, "%.2f", f);
    }
}
