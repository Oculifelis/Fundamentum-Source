package com.fundamentum.damage;

import com.fundamentum.attribute.StatAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * Elements shared by every mod: fire, ice, water, electric, earth, air, poison, holy, shadow, arcane and prismatic. A hit is of an
 * element when its damage type is in the damage type tag {@code #fundamentum:element/<e>}, or the weapon that dealt it
 * (the held item, or the bow or gun that fired the projectile) is in the item tag {@code #fundamentum:element/<e>}; one
 * hit can be of several. Each element has two attributes on every creature: {@code fundamentum:<e>_damage} (base 1)
 * multiplies that element's hits the creature deals, and {@code fundamentum:<e>_resistance} (base 0, -1 to 1) cuts that
 * element's hits it takes by that fraction (1 is immune, -0.5 takes 1.5 times). Fundamentum applies both; mods only tag
 * their damage types and weapons. Vanilla fire, lava and fireballs are fire, freezing is ice, lightning is electric, wind charges are air and
 * wither is shadow. Mods add elements of their own with {@link #add} while they construct, and datapacks with
 * {@code data/<ns>/fundamentum/elements/<name>.json} ({@link DataElements}, 1.26.0).
 */
public final class Elements {
    /**
     * One element. {@code damage} and {@code resistance} are never null for an element added in code; an element from a
     * datapack has them only when its file names attributes, and without one that side is simply 1 (or 0).
     */
    public record Element(ResourceLocation id, TagKey<DamageType> damageTypes, TagKey<Item> weapons, @Nullable Supplier<Attribute> damage,
                          @Nullable Supplier<Attribute> resistance) {
        public boolean matches(DamageSource source) {
            if (matchesOwn(source)) {
                return true;
            }
            // a variant's hits are this element's too (soul fire is fire)
            for (Element element : ELEMENTS) {
                if (element.parent() == this && element.matches(source)) {
                    return true;
                }
            }
            return false;
        }

        /** The element this one is a variant of (soul fire's is fire), or null. */
        public @Nullable Element parent() {
            return PARENTS.get(this.id);
        }

        /** Whether this element is {@code other} or a variant of it, at any depth. */
        public boolean isA(Element other) {
            for (Element e = this; e != null; e = e.parent()) {
                if (e.id.equals(other.id)) {
                    return true;
                }
            }
            return false;
        }

        /** Whether this element came from a datapack (1.26.0); those are replaced on every reload. */
        public boolean fromData() {
            return DATA.contains(this);
        }

        /** The lang key of its name: {@code element.<ns>.element.<path>}, unless its data file names another. */
        public String nameKey() {
            return NAMES.getOrDefault(this.id, "element." + this.id.getNamespace() + ".element." + this.id.getPath().replace('/', '.'));
        }

        /** Its colour as 0xRRGGBB, from its data file, or -1 for none. */
        public int color() {
            return COLORS.getOrDefault(this.id, -1);
        }

        /** Its name for chat and tooltips, in its colour when it has one. */
        public MutableComponent displayName() {
            MutableComponent name = Component.translatableWithFallback(nameKey(), this.id.toString());
            int color = color();
            return color < 0 ? name : name.withStyle(style -> style.withColor(color));
        }

        private boolean matchesOwn(DamageSource source) {
            if (source.is(this.damageTypes)) {
                return true;
            }
            ItemStack weapon = weapon(source);
            if (weapon != null && weapon.is(this.weapons)) {
                return true;
            }
            for (Classifier classifier : CLASSIFIERS) {
                if (classifier.matches(this, source)) {
                    return true;
                }
            }
            return false;
        }
    }

    /**
     * Code that makes more hits count as an element than the tags can (1.15.0), e.g. every hit with a Fire Aspect weapon
     * as fire. Register while the mod is constructed; it is asked for every element of every hit, so keep it cheap.
     */
    @FunctionalInterface
    public interface Classifier {
        boolean matches(Element element, DamageSource source);
    }

    private static final List<Classifier> CLASSIFIERS = new CopyOnWriteArrayList<>();

    /** Adds a classifier; this calls on the elements system ({@link com.fundamentum.system.Systems#ELEMENTS}). */
    public static void registerClassifier(Classifier classifier) {
        com.fundamentum.system.Systems.use(com.fundamentum.system.Systems.ELEMENTS);
        CLASSIFIERS.add(classifier);
    }

    private static final List<Element> ELEMENTS = new CopyOnWriteArrayList<>();
    private static final Map<ResourceLocation, Element> PARENTS = new ConcurrentHashMap<>();
    private static final List<Element> DATA = new CopyOnWriteArrayList<>();
    private static final Map<ResourceLocation, String> NAMES = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, Integer> COLORS = new ConcurrentHashMap<>();

    public static final Element FIRE = builtIn("fire");
    public static final Element ICE = builtIn("ice");
    public static final Element WATER = builtIn("water");
    public static final Element ELECTRIC = builtIn("electric");
    public static final Element EARTH = builtIn("earth");
    public static final Element AIR = builtIn("air");
    public static final Element POISON = builtIn("poison");
    public static final Element HOLY = builtIn("holy");
    public static final Element SHADOW = builtIn("shadow");
    public static final Element ARCANE = builtIn("arcane");
    public static final Element PRISMATIC = builtIn("prismatic");
    /**
     * Soul fire (1.25.6): a variant of {@link #FIRE}. Every soul fire hit is a fire hit too (fire resistance, fire-immune
     * creatures, water putting it out and every fire reaction apply unchanged); soul fire only adds on top: the blue
     * soul burning ({@link com.fundamentum.api.SoulFire}) and the soul-only reactions and affinities in data.
     */
    public static final Element SOUL_FIRE = variant(new ResourceLocation("fundamentum", "soul_fire"), FIRE,
        StatAttributes.add("soul_fire_damage", 1, 0, 1024), StatAttributes.add("soul_fire_resistance", 0, -1, 1));

    private static Element builtIn(String name) {
        return add(new ResourceLocation("fundamentum", name), StatAttributes.add(name + "_damage", 1, 0, 1024),
            StatAttributes.add(name + "_resistance", 0, -1, 1));
    }

    /** Adds an element: its tags are {@code #<namespace>:element/<path>}; the two attributes are the mod's own. */
    public static Element add(ResourceLocation id, Supplier<Attribute> damage, Supplier<Attribute> resistance) {
        ResourceLocation tag = new ResourceLocation(id.getNamespace(), "element/" + id.getPath());
        Element element = new Element(id, TagKey.create(Registries.DAMAGE_TYPE, tag), TagKey.create(Registries.ITEM, tag), damage, resistance);
        ELEMENTS.add(element);
        // another mod's element calls on the elements system
        if (!id.getNamespace().equals("fundamentum")) com.fundamentum.system.Systems.use(com.fundamentum.system.Systems.ELEMENTS);
        return element;
    }

    /**
     * Adds a variant of another element (1.25.6): its own tags and attributes, and every hit of it counts as {@code parent}
     * too ({@link Element#matches}), so whatever checks the parent covers the variant. In data, also put the variant's
     * tags inside the parent's ({@code #<ns>:element/<path>} in {@code #fundamentum:element/fire}) so tag lookups agree.
     */
    public static Element variant(ResourceLocation id, Element parent, Supplier<Attribute> damage, Supplier<Attribute> resistance) {
        PARENTS.put(id, parent);
        return add(id, damage, resistance);
    }

    /**
     * Replaces the datapack elements with these (1.26.0, {@link DataElements} on every load, server and client). A file
     * whose id an element from code already has is skipped, and so is one whose parent is neither loaded nor in the set.
     */
    static synchronized void replaceData(List<DataElements.Definition> definitions) {
        for (Element old : DATA) {
            ELEMENTS.remove(old);
            PARENTS.remove(old.id());
            NAMES.remove(old.id());
            COLORS.remove(old.id());
        }
        DATA.clear();
        List<DataElements.Definition> left = new ArrayList<>();
        for (DataElements.Definition d : definitions) {
            if (get(d.id()) != null) {
                DataElements.LOG.warn("Fundamentum: data element {} is skipped, an element with that id is already added in code", d.id());
            } else {
                left.add(d);
            }
        }
        // parents first: each pass adds the files whose parent is now loaded, until a pass adds none
        boolean added = true;
        while (added && !left.isEmpty()) {
            added = false;
            for (DataElements.Definition d : List.copyOf(left)) {
                Element parent = d.parent() == null ? null : get(d.parent());
                if (d.parent() != null && parent == null) {
                    continue;
                }
                Element element = new Element(d.id(), d.damageTypes(), d.weapons(), d.damage(), d.resistance());
                if (parent != null) {
                    PARENTS.put(d.id(), parent);
                }
                if (d.name() != null) {
                    NAMES.put(d.id(), d.name());
                }
                if (d.color() >= 0) {
                    COLORS.put(d.id(), d.color());
                }
                ELEMENTS.add(element);
                DATA.add(element);
                left.remove(d);
                added = true;
            }
        }
        for (DataElements.Definition d : left) {
            DataElements.LOG.warn("Fundamentum: data element {} is skipped, its parent {} is not an element (or the parents loop)", d.id(), d.parent());
        }
    }

    public static List<Element> all() {
        return List.copyOf(ELEMENTS);
    }

    public static @Nullable Element get(ResourceLocation id) {
        for (Element element : ELEMENTS) {
            if (element.id().equals(id)) {
                return element;
            }
        }
        return null;
    }

    /** The elements of a hit (empty for a plain one). */
    public static List<Element> of(DamageSource source) {
        List<Element> out = new ArrayList<>();
        for (Element element : ELEMENTS) {
            if (element.matches(source)) {
                out.add(element);
            }
        }
        return out;
    }

    /** What the elements of this hit multiply it by: the attacker's element damage times the target's resistances. */
    public static double multiplier(@Nullable LivingEntity attacker, LivingEntity target, DamageSource source) {
        double m = 1;
        for (Element element : ELEMENTS) {
            if (element.matches(source)) {
                if (attacker != null && element.damage() != null) {
                    m *= DamageClasses.value(attacker, element.damage());
                }
                if (element.resistance() != null) {
                    m *= 1 - DamageClasses.value(target, element.resistance());
                }
            }
        }
        return m;
    }

    public static void init() {
        MinecraftForge.EVENT_BUS.addListener(Elements::onDamage);
    }

    /**
     * The weapon behind a hit, standing in for 1.21's {@code DamageSource.getWeaponItem()}: the attacker's main hand item.
     * 1.20.1 projectiles don't remember the weapon that fired them, so for those it is what the shooter holds now; a
     * thrown weapon or thrown spear is its own weapon (it has left the hand), as {@code getWeaponItem} gives on 1.21.
     */
    public static @Nullable ItemStack weapon(DamageSource source) {
        if (source.getDirectEntity() instanceof com.fundamentum.thrown.ThrownWeapon thrown) {
            return thrown.getItem();
        }
        if (source.getDirectEntity() instanceof com.fundamentum.spear.ThrownSpear spear) {
            return spear.getItem();
        }
        if (source.getDirectEntity() instanceof LivingEntity direct) {
            return direct.getMainHandItem();
        }
        return source.getEntity() instanceof LivingEntity shooter ? shooter.getMainHandItem() : null;
    }

    private static void onDamage(LivingHurtEvent event) {
        LivingEntity attacker = event.getSource().getEntity() instanceof LivingEntity living ? living : null;
        double m = multiplier(attacker, event.getEntity(), event.getSource());
        if (m != 1) {
            event.setAmount((float) Math.max(0, event.getAmount() * m));
        }
    }

    private Elements() {}
}
