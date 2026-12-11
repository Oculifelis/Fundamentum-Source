package com.fundamentum.bossbag;

import com.fundamentum.port.FId;
import com.fundamentum.port.FTags;
import com.fundamentum.recipeview.RecipeViews;
import com.fundamentum.recipeview.ViewCategory;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Boss bags in the recipe viewers (JEI, EMI, REI): a page for each bag with everything it can give and about how often, found
 * from the loot tables the bags roll ({@link BagPreview}); the bag as its own entry per boss; and an information page for the
 * generic bag and for each boss's bag saying where it comes from. Every page follows the bag data, so a datapack that changes
 * a bag changes its page.
 */
public final class BagViews {
    private static final int COLUMNS = 9;
    private static final int ROWS = 3;
    private static final int PER_PAGE = COLUMNS * ROWS;
    private static final int PITCH = 27;
    private static final int TOP = 22;

    /** One viewer page: one boss's bag, or one screenful of it. */
    record Shown(BagPreview.Page page, int index, int count, List<BagLoot.Drop> drops) { }

    private BagViews() { }

    public static void init() {
        ViewCategory<Shown> c = RecipeViews.category("fundamentum:boss_bag");
        c.title(Component.translatable("jei.fundamentum.boss_bag"))
            .icon(() -> new ItemStack(BossBags.ITEM.get()))
            .size(18 * COLUMNS + 6, TOP + PITCH * ROWS - 6);
        int in = c.input(3, 0);
        int[] out = new int[PER_PAGE];
        for (int i = 0; i < PER_PAGE; i++) out[i] = c.output(3 + (i % COLUMNS) * 18, TOP + (i / COLUMNS) * PITCH);
        c.recipes(BagViews::shown)
            .key(s -> s.page().boss().replace(':', '/') + "/" + s.index())
            .fill((s, r) -> {
                r.item(in, bag(s.page()));
                for (int i = 0; i < s.drops().size(); i++) {
                    BagLoot.Drop d = s.drops().get(i);
                    r.items(out[i], stacks(d));
                    String label = label(d);
                    int x = 3 + (i % COLUMNS) * 18 + 9 - Labels.width(label) / 2;
                    r.text(Component.literal(label), x, TOP + (i / COLUMNS) * PITCH + 19);
                }
                r.text(boss(s.page().boss()), 25, 1);
                r.text(Component.translatable("jei.fundamentum.boss_bag.open"), 25, 11);
                if (s.count() > 1) r.text(Component.translatable("jei.fundamentum.boss_bag.page", s.index() + 1, s.count()), 140, 11);
            });
        RecipeViews.subtypes(BossBags.ITEM::get, st -> BossBags.BOSS.has(st) ? BossBags.BOSS.get(st).toString() : "");
        RecipeViews.infoPages(BagViews::infos);
        BagPreview.onClient(RecipeViews::refresh);
    }

    private static List<Shown> shown() {
        List<Shown> out = new ArrayList<>();
        for (BagPreview.Page p : BagPreview.pages()) {
            List<BagLoot.Drop> drops = p.drops();
            if (drops.isEmpty()) continue;
            int pages = (drops.size() + PER_PAGE - 1) / PER_PAGE;
            for (int i = 0; i < pages; i++) {
                out.add(new Shown(p, i, pages, drops.subList(i * PER_PAGE, Math.min(drops.size(), (i + 1) * PER_PAGE))));
            }
        }
        return out;
    }

    private static List<RecipeViews.Info> infos() {
        List<RecipeViews.Info> out = new ArrayList<>();
        List<Component> generic = new ArrayList<>();
        generic.add(Component.translatable("jei.fundamentum.boss_bag.generic"));
        generic.add(Component.translatable("jei.fundamentum.boss_bag.generic_open"));
        List<BagPreview.Page> pages = BagPreview.pages();
        if (!pages.isEmpty()) {
            List<Component> names = new ArrayList<>();
            for (BagPreview.Page p : pages) names.add(boss(p.boss()));
            Component all = Component.empty();
            for (int i = 0; i < names.size(); i++) all = ((net.minecraft.network.chat.MutableComponent) all).append(i == 0 ? names.get(i) : Component.literal(", ").append(names.get(i)));
            generic.add(Component.translatable("jei.fundamentum.boss_bag.generic_bosses", all));
        }
        out.add(new RecipeViews.Info(() -> List.of(new ItemStack(BossBags.ITEM.get())), () -> generic));
        for (BagPreview.Page p : pages) {
            List<Component> lines = List.of(Component.translatable("jei.fundamentum.boss_bag.source", boss(p.boss())),
                Component.translatable("jei.fundamentum.boss_bag.source_open"));
            out.add(new RecipeViews.Info(() -> List.of(bag(p)), () -> lines));
        }
        return out;
    }

    private static ItemStack bag(BagPreview.Page page) {
        FId boss = FId.tryOf(page.boss());
        EntityType<?> t = boss == null ? null : BuiltInRegistries.ENTITY_TYPE.getOptional(boss.vanilla()).orElse(null);
        if (t != null) return BossBags.bag(t, 0);
        ItemStack s = new ItemStack(BossBags.ITEM.get());
        if (boss != null) BossBags.BOSS.set(s, boss);
        return s;
    }

    private static Component boss(String id) {
        FId f = FId.tryOf(id);
        EntityType<?> t = f == null ? null : BuiltInRegistries.ENTITY_TYPE.getOptional(f.vanilla()).orElse(null);
        return t != null ? t.getDescription() : Component.literal(id);
    }

    private static List<ItemStack> stacks(BagLoot.Drop d) {
        List<ItemStack> out = new ArrayList<>();
        FId id = FId.tryOf(d.id());
        if (id == null) return out;
        int n = Math.max(1, d.max());
        if (d.tag()) {
            int shown = 0;
            for (Holder<Item> h : BuiltInRegistries.ITEM.getTagOrEmpty(FTags.item(id))) {
                if (shown++ >= 12) break;
                out.add(new ItemStack(h.value(), n));
            }
        } else {
            BuiltInRegistries.ITEM.getOptional(id.vanilla()).ifPresent(i -> out.add(new ItemStack(i, n)));
        }
        return out;
    }

    /** "25%", "100%", "<1%"; a star after a drop that also depends on something else (who killed the boss, say). */
    public static String label(BagLoot.Drop d) {
        float p = d.chance() * 100F;
        String s = p >= 99.5F ? "100%" : p < 1F ? "<1%" : Math.round(p) + "%";
        return d.conditional() ? s + "*" : s;
    }

    /** Text width, kept where it can only be reached on a client. */
    /** Text width, client only. */
    public static int width(String s) { return Labels.width(s); }

    private static final class Labels {
        static int width(String s) {
            return net.minecraft.client.Minecraft.getInstance().font.width(s);
        }
    }

}
