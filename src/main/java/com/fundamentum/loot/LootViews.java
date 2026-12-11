package com.fundamentum.loot;

import com.fundamentum.Fundamentum;
import com.fundamentum.bossbag.BagLoot;
import com.fundamentum.bossbag.BagPreview;
import com.fundamentum.port.FId;
import com.fundamentum.port.FLife;
import com.fundamentum.port.FNet;
import com.fundamentum.port.FStreamCodec;
import com.fundamentum.recipeview.RecipeViews;
import com.fundamentum.recipeview.ViewCategory;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Loot additions and loot pools in the recipe viewers: one page for each loot addition (and for each pool no addition
 * names), listing what it can add and about how often, and which loot tables it reaches. Worked out on the server, which
 * is the only side with the pools and loot tables, and sent to clients on login and after every reload.
 */
public final class LootViews {
    private static final int COLUMNS = 9;
    private static final int ROWS = 3;
    private static final int PER_PAGE = COLUMNS * ROWS;
    private static final int PITCH = 27;
    private static final int TOP = 40;
    private static final FId ID = FId.of(Fundamentum.MODID, "loot_view");

    /** One addition or pool: its id, the table patterns it targets (empty for a bare pool), its chance and what it adds. */
    public record Page(String id, List<String> targets, float chance, boolean replace, List<BagLoot.Drop> drops) { }

    public record Sync(List<Page> pages) {
        static final FStreamCodec<Sync> CODEC = FStreamCodec.of((buf, s) -> {
            buf.writeVarInt(s.pages.size());
            for (Page p : s.pages) {
                buf.writeUtf(p.id);
                buf.writeVarInt(p.targets.size());
                for (String t : p.targets) buf.writeUtf(t);
                buf.writeFloat(p.chance);
                buf.writeBoolean(p.replace);
                BagPreview.writeDrops(buf, p.drops);
            }
        }, buf -> {
            List<Page> pages = new ArrayList<>();
            for (int i = buf.readVarInt(); i > 0; i--) {
                String id = buf.readUtf();
                List<String> targets = new ArrayList<>();
                for (int j = buf.readVarInt(); j > 0; j--) targets.add(buf.readUtf());
                float chance = buf.readFloat();
                boolean replace = buf.readBoolean();
                pages.add(new Page(id, targets, chance, replace, BagPreview.readDrops(buf)));
            }
            return new Sync(pages);
        });
    }

    /** One screenful of one page. */
    record Shown(Page page, int index, int count, List<BagLoot.Drop> drops) { }

    private static volatile List<Page> client = List.of();
    private static boolean initialised;

    private LootViews() { }

    public static synchronized void init() {
        if (initialised) return;
        initialised = true;
        FNet.register(ID, Sync.class, Sync.CODEC, FNet.Side.TO_CLIENT, (msg, ctx) -> {
            client = List.copyOf(msg.pages());
            RecipeViews.refresh();
        });
        FLife.playerLoggedIn(p -> FNet.toPlayer(p, build(p.level().getServer())));
        FLife.dataReloaded(server -> {
            Sync sync = build(server);
            for (ServerPlayer p : server.getPlayerList().getPlayers()) FNet.toPlayer(p, sync);
        });

        ViewCategory<Shown> c = RecipeViews.category("fundamentum:loot_additions");
        c.title(Component.translatable("jei.fundamentum.loot_additions"))
            .icon(() -> new ItemStack(Items.CHEST))
            .size(18 * COLUMNS + 6, TOP + PITCH * ROWS - 6);
        int in = c.input(3, 0);
        int[] out = new int[PER_PAGE];
        for (int i = 0; i < PER_PAGE; i++) out[i] = c.output(3 + (i % COLUMNS) * 18, TOP + (i / COLUMNS) * PITCH);
        c.recipes(LootViews::shown)
            .key(s -> s.page().id().replace(':', '/') + "/" + s.index())
            .fill((s, r) -> {
                r.item(in, new ItemStack(Items.CHEST));
                for (int i = 0; i < s.drops().size(); i++) {
                    BagLoot.Drop d = s.drops().get(i);
                    r.items(out[i], stacks(d));
                    String label = com.fundamentum.bossbag.BagViews.label(d);
                    r.text(Component.literal(label), 3 + (i % COLUMNS) * 18 + 9 - com.fundamentum.bossbag.BagViews.width(label) / 2, TOP + (i / COLUMNS) * PITCH + 19);
                }
                r.text(Component.literal(s.page().id()), 25, 1);
                Page p = s.page();
                if (!p.targets().isEmpty()) {
                    r.text(Component.translatable("jei.fundamentum.loot_additions.targets", String.join(", ", p.targets())), 25, 11);
                    int pct = Math.round(p.chance() * 100F);
                    r.text(Component.translatable(p.replace() ? "jei.fundamentum.loot_additions.replace" : "jei.fundamentum.loot_additions.chance", pct), 25, 21);
                } else {
                    r.text(Component.translatable("jei.fundamentum.loot_additions.pool"), 25, 11);
                }
                if (s.count() > 1) r.text(Component.translatable("jei.fundamentum.boss_bag.page", s.index() + 1, s.count()), 25, 30);
            });
    }

    private static List<Shown> shown() {
        List<Shown> out = new ArrayList<>();
        for (Page p : client) {
            if (p.drops().isEmpty()) continue;
            int pages = (p.drops().size() + PER_PAGE - 1) / PER_PAGE;
            for (int i = 0; i < pages; i++) {
                out.add(new Shown(p, i, pages, p.drops().subList(i * PER_PAGE, Math.min(p.drops().size(), (i + 1) * PER_PAGE))));
            }
        }
        return out;
    }

    private static List<ItemStack> stacks(BagLoot.Drop d) {
        List<ItemStack> out = new ArrayList<>();
        FId id = FId.tryOf(d.id());
        if (id == null) return out;
        int n = Math.max(1, d.max());
        if (d.tag()) {
            int shown = 0;
            for (Holder<Item> h : BuiltInRegistries.ITEM.getTagOrEmpty(com.fundamentum.port.FTags.item(id))) {
                if (shown++ >= 12) break;
                out.add(new ItemStack(h.value(), n));
            }
        } else {
            BuiltInRegistries.ITEM.getOptional(id.vanilla()).ifPresent(i -> out.add(new ItemStack(i, n)));
        }
        return out;
    }

    /** Works out every page on the server: each addition, then each pool no addition rolls by id. */
    public static Sync build(MinecraftServer server) {
        ResourceManager resources = server.getResourceManager();
        List<Page> pages = new ArrayList<>();
        java.util.Set<String> used = new java.util.HashSet<>();
        for (Map.Entry<?, LootAdditions.Addition> e : new LinkedHashMap<>(LootAdditions.all()).entrySet()) {
            LootAdditions.Addition a = e.getValue();
            try {
                List<BagLoot.Drop> drops = new ArrayList<>();
                boolean cond = a.conditionsJson != null;
                if (a.pool != null) pool(resources, a.pool, 1F, cond, drops, 0);
                else if (a.poolId != null) {
                    used.add(FId.from(a.poolId).toString());
                    var p = LootPools.get(a.poolId);
                    if (p != null) pool(resources, p, 1F, cond, drops, 0);
                } else if (a.table != null) table(resources, FId.from(a.table).toString(), 1F, cond, drops);
                for (int i = 0; i < drops.size(); i++) drops.set(i, scale(drops.get(i), a.chance));
                pages.add(new Page(e.getKey().toString(), List.copyOf(a.targets), a.chance, a.replace, drops));
            } catch (RuntimeException ex) {
                org.slf4j.LoggerFactory.getLogger("fundamentum").warn("loot view: {} skipped: {}", e.getKey(), ex.toString());
            }
        }
        for (Map.Entry<?, LootPools.Pool> e : LootPools.TABLE.entries().entrySet()) {
            if (used.contains(e.getKey().toString())) continue;
            List<BagLoot.Drop> drops = new ArrayList<>();
            pool(resources, e.getValue(), 1F, false, drops, 0);
            pages.add(new Page(e.getKey().toString(), List.of(), 1F, false, drops));
        }
        return new Sync(pages);
    }

    private static BagLoot.Drop scale(BagLoot.Drop d, float by) {
        return new BagLoot.Drop(d.id(), d.tag(), d.min(), d.max(), d.chance() * by, d.conditional());
    }

    private static void pool(ResourceManager resources, LootPools.Pool pool, float scale, boolean cond, List<BagLoot.Drop> out, int depth) {
        if (depth > 4) return;
        int total = pool.totalWeight();
        if (total <= 0) return;
        for (LootPools.Entry e : pool.entries()) {
            if (e.weight() <= 0 || e.empty()) continue;
            float per = (float) e.weight() / total;
            float chance = 1F - (float) Math.pow(1F - per, Math.max(1, pool.maxRolls()));
            float s = scale * chance;
            if (e.pool() != null) {
                var sub = LootPools.get(e.pool());
                if (sub != null) pool(resources, sub, s, cond, out, depth + 1);
            } else if (e.table() != null) {
                table(resources, FId.from(e.table()).toString(), s, cond, out);
            } else {
                out.add(new BagLoot.Drop(FId.from(e.item()).toString(), false, e.minCount(), e.maxCount(), s, cond));
            }
        }
    }

    private static void table(ResourceManager resources, String id, float scale, boolean cond, List<BagLoot.Drop> out) {
        var json = BagPreview.table(resources, id);
        if (json == null) return;
        for (BagLoot.Drop d : BagLoot.flatten(json, t -> BagPreview.table(resources, t))) {
            out.add(new BagLoot.Drop(d.id(), d.tag(), d.min(), d.max(), d.chance() * scale, d.conditional() || cond));
        }
    }
}
