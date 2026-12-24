package com.fundamentum.moon;

import com.fundamentum.port.FId;
import com.fundamentum.recipeview.RecipeViews;
import com.fundamentum.recipeview.ViewCategory;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Moons and night events in the recipe viewers: a page for each moon and each night event, from the {@code moons} and
 * {@code night_events} tables (both reach clients), plus an information page on each item that calls a moon.
 */
public final class MoonViews {
    private static final int LINE = 10;
    private static final int MAX_LINES = 8;

    private MoonViews() { }

    public static void init() {
        ViewCategory<Moon> m = RecipeViews.category("fundamentum:moons");
        m.title(Component.translatable("jei.fundamentum.moons")).icon(() -> new ItemStack(Items.CLOCK)).size(200, 14 + LINE * MAX_LINES);
        int in = m.input(2, 0);
        m.recipes(() -> new ArrayList<>(Moons.all()))
            .key(x -> x.id().replace(':', '/'))
            .fill((x, v) -> {
                ItemStack summon = stack(x.summonItem());
                if (!summon.isEmpty()) v.item(in, summon);
                v.text(Component.literal(x.id()), 24, 1);
                int y = 22;
                for (Component line : moonLines(x)) {
                    v.text(line, 2, y);
                    y += LINE;
                }
            });

        ViewCategory<NightEvent> e = RecipeViews.category("fundamentum:night_events");
        e.title(Component.translatable("jei.fundamentum.night_events")).icon(() -> new ItemStack(Items.CLOCK)).size(200, 14 + LINE * MAX_LINES);
        e.recipes(() -> new ArrayList<>(NightEvents.all()))
            .key(x -> x.id().replace(':', '/'))
            .fill((x, v) -> {
                v.text(Component.literal(x.id()), 2, 1);
                int y = 12;
                for (Component line : eventLines(x)) {
                    v.text(line, 2, y);
                    y += LINE;
                }
            });

        RecipeViews.infoPages(MoonViews::infos);
    }

    private static List<RecipeViews.Info> infos() {
        List<RecipeViews.Info> out = new ArrayList<>();
        for (Moon m : Moons.all()) {
            ItemStack s = stack(m.summonItem());
            if (s.isEmpty()) continue;
            List<Component> lines = new ArrayList<>();
            lines.add(Component.translatable("jei.fundamentum.moons.summons", m.id()));
            lines.add(Component.translatable("jei.fundamentum.moons.use"));
            out.add(new RecipeViews.Info(() -> List.of(s), () -> lines));
        }
        return out;
    }

    private static ItemStack stack(String id) {
        FId f = id.isEmpty() ? null : FId.tryOf(id);
        if (f == null) return ItemStack.EMPTY;
        Item i = BuiltInRegistries.ITEM.getOptional(f.vanilla()).orElse(null);
        return i == null ? ItemStack.EMPTY : new ItemStack(i);
    }

    private static List<Component> moonLines(Moon m) {
        List<Component> out = new ArrayList<>();
        out.add(chance(m.chance()));
        if (!m.dimension().isEmpty()) out.add(Component.translatable("jei.fundamentum.moons.dimension", m.dimension()));
        if (!m.requires().isEmpty()) out.add(Component.translatable("jei.fundamentum.moons.requires", String.join(", ", m.requires())));
        if (m.fullMoon() == Moon.FullMoon.ONLY) out.add(Component.translatable("jei.fundamentum.moons.full_only"));
        else if (m.fullMoon() == Moon.FullMoon.NEVER) out.add(Component.translatable("jei.fundamentum.moons.full_never"));
        if (!m.moonPhases().isEmpty()) out.add(Component.translatable("jei.fundamentum.moons.phases", m.moonPhases().toString()));
        if (!m.effects().isEmpty()) {
            List<String> names = new ArrayList<>();
            for (Moon.Effect f : m.effects()) names.add(f.effect() + " " + (f.amplifier() + 1));
            out.add(Component.translatable("jei.fundamentum.moons.effects", String.join(", ", names)));
        }
        if (!m.spawns().isEmpty()) {
            List<String> names = new ArrayList<>();
            for (Moon.Spawn s : m.spawns()) names.add(s.entity());
            out.add(Component.translatable("jei.fundamentum.moons.spawns", String.join(", ", names)));
        }
        if (!m.bonusLoot().isEmpty()) out.add(Component.translatable("jei.fundamentum.moons.loot", m.bonusLoot()));
        return cap(out);
    }

    private static List<Component> eventLines(NightEvent n) {
        List<Component> out = new ArrayList<>();
        out.add(chance(n.chance()));
        if (!n.dimension().isEmpty()) out.add(Component.translatable("jei.fundamentum.moons.dimension", n.dimension()));
        if (n.minDay() > 0) out.add(Component.translatable("jei.fundamentum.moons.min_day", n.minDay()));
        if (!n.requires().isEmpty()) out.add(Component.translatable("jei.fundamentum.moons.requires", String.join(", ", n.requires())));
        if (!n.excludes().isEmpty()) out.add(Component.translatable("jei.fundamentum.moons.excludes", String.join(", ", n.excludes())));
        if (!n.moons().isEmpty()) out.add(Component.translatable("jei.fundamentum.moons.only_moons", String.join(", ", n.moons())));
        if (!n.notMoons().isEmpty()) out.add(Component.translatable("jei.fundamentum.moons.not_moons", String.join(", ", n.notMoons())));
        out.add(n.duration() > 0 ? Component.translatable("jei.fundamentum.moons.lasts", n.duration() / 20) : Component.translatable("jei.fundamentum.moons.lasts_night"));
        return cap(out);
    }

    private static Component chance(double c) {
        if (c <= 0) return Component.translatable("jei.fundamentum.moons.chance_none");
        double pct = c * 100.0;
        return Component.translatable("jei.fundamentum.moons.chance", pct < 1 ? "<1" : Long.toString(Math.round(pct)));
    }

    private static List<Component> cap(List<Component> lines) {
        return lines.size() <= MAX_LINES ? lines : lines.subList(0, MAX_LINES);
    }
}
