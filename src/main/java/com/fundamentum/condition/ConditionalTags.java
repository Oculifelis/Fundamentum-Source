package com.fundamentum.condition;

import com.fundamentum.data.DataTable;
import com.fundamentum.data.DataTables;
import com.fundamentum.port.FId;
import com.fundamentum.port.FTags;
import com.fundamentum.port.FVanilla;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Conditional tags: datapack files that put items or entity types into a tag only while Fundamentum conditions hold, such
 * as a sword that counts as a soul fire weapon only in the Nether, or only at night.
 * <pre>
 * data/&lt;ns&gt;/fundamentum/conditional_tags/&lt;name&gt;.json
 * {"registry": "item", "tag": "fundamentum:soul_fire_weapons", "values": ["minecraft:iron_sword", "#minecraft:axes"],
 *  "conditions": [{"type": "dimension", "id": "minecraft:the_nether"}, {"type": "time", "period": "night"}]}
 * </pre>
 * A vanilla tag is the same everywhere, so these entries are not in the tag itself: code asks through {@link #is} with
 * the holder (the entity carrying, swinging or firing the item), and the conditions are checked against that holder and
 * its level at that moment. Fundamentum's own soul fire weapon and projectile tags and its damage class weapon tags ask
 * this way; any mod can do the same for its own tags. Server side (the files are not sent to clients). The same source
 * on every version.
 */
public final class ConditionalTags {
    private ConditionalTags() { }

    private static final Logger LOG = LoggerFactory.getLogger("Fundamentum");

    /** One loaded file: its id, what it says, and its {@code #tag} values as item or entity type tags. */
    public record Entry(FId file, ConditionalTagSpec spec, List<TagKey<Item>> itemTags, List<TagKey<EntityType<?>>> entityTags) {}

    public static final DataTable<JsonObject> TABLE = DataTables.registerJson(FId.of("fundamentum", "conditional_tags").vanilla(),
        "fundamentum/conditional_tags");

    private static volatile Map<FId, List<Entry>> items = Map.of();
    private static volatile Map<FId, List<Entry>> entities = Map.of();

    public static void init() {
        TABLE.onLoad(t -> {
            Map<FId, JsonObject> files = new HashMap<>();
            t.rawEntries().forEach((k, v) -> files.put(FId.of(k.toString()), v));
            rebuild(files);
        });
    }

    /** Replaces the loaded files (the table's reload calls this; tests may too). */
    public static void rebuild(Map<FId, JsonObject> files) {
        Map<FId, List<Entry>> newItems = new HashMap<>();
        Map<FId, List<Entry>> newEntities = new HashMap<>();
        files.forEach((file, json) -> {
            ConditionalTagSpec spec;
            try {
                spec = ConditionalTagSpec.parse(json);
            } catch (RuntimeException e) {
                LOG.warn("Conditional tag {} skipped: {}", file, e.getMessage());
                return;
            }
            boolean item = spec.registry().equals(ConditionalTagSpec.ITEM);
            List<TagKey<Item>> itemTags = new ArrayList<>();
            List<TagKey<EntityType<?>>> entityTags = new ArrayList<>();
            for (String t : spec.tags()) {
                if (item) {
                    itemTags.add(FTags.item(FId.of(t)));
                } else {
                    entityTags.add(FTags.entity(FId.of(t)));
                }
            }
            Entry entry = new Entry(file, spec, List.copyOf(itemTags), List.copyOf(entityTags));
            (item ? newItems : newEntities).computeIfAbsent(FId.of(spec.tag()), k -> new ArrayList<>()).add(entry);
        });
        items = Map.copyOf(newItems);
        entities = Map.copyOf(newEntities);
        if (!files.isEmpty()) {
            LOG.info("Conditional tags: {} file(s) for {} item tag(s) and {} entity type tag(s)", files.size(), items.size(), entities.size());
        }
    }

    /** Every loaded file for a tag of the item or entity type registry, for tools and tooltips. */
    public static List<Entry> entries(TagKey<?> tag) {
        Map<FId, List<Entry>> map = tag.registry().equals(Registries.ITEM) ? items : entities;
        return map.getOrDefault(FTags.id(tag), List.of());
    }

    /**
     * Whether the stack is in the tag: in the tag itself, or named by a conditional tag file whose conditions hold for
     * the holder now. With no holder only the tag itself counts (conditions need someone and somewhere).
     */
    public static boolean is(ItemStack stack, TagKey<Item> tag, @Nullable Entity holder) {
        if (stack.is(tag)) {
            return true;
        }
        if (holder == null || stack.isEmpty() || items.isEmpty()) {
            return false;
        }
        List<Entry> list = items.get(FTags.id(tag));
        if (list == null) {
            return false;
        }
        String id = FVanilla.idOf(stack.getItem()).toString();
        Conditions.Context context = context(holder, stack);
        for (Entry e : list) {
            if (named(e.spec().ids().contains(id), e.itemTags(), stack::is) && Conditions.all(e.spec().conditions(), context)) {
                return true;
            }
        }
        return false;
    }

    /** Whether the entity's type is in the tag, or named by a conditional tag file whose conditions hold for it now. */
    public static boolean is(Entity entity, TagKey<EntityType<?>> tag) {
        if (FTags.is(entity.getType(), tag)) {
            return true;
        }
        if (entities.isEmpty()) {
            return false;
        }
        List<Entry> list = entities.get(FTags.id(tag));
        if (list == null) {
            return false;
        }
        String id = FVanilla.idOf(entity.getType()).toString();
        Conditions.Context context = context(entity, ItemStack.EMPTY);
        for (Entry e : list) {
            if (named(e.spec().ids().contains(id), e.entityTags(), t -> FTags.is(entity.getType(), t))
                && Conditions.all(e.spec().conditions(), context)) {
                return true;
            }
        }
        return false;
    }

    private static <T> boolean named(boolean byId, List<T> tags, Predicate<T> in) {
        if (byId) {
            return true;
        }
        for (T t : tags) {
            if (in.test(t)) {
                return true;
            }
        }
        return false;
    }

    /** The holder as a living entity (a projectile's living owner), checked in the holder's own level. */
    private static Conditions.Context context(Entity holder, ItemStack stack) {
        LivingEntity living = holder instanceof LivingEntity l ? l
            : holder instanceof Projectile p && p.getOwner() instanceof LivingEntity owner ? owner : null;
        return new Conditions.Context(living, stack, holder.level());
    }
}
