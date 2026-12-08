package com.fundamentum.system;

import com.fundamentum.config.ConfigValue;
import com.fundamentum.config.FConfig;
import com.fundamentum.port.FId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Which of Fundamentum's optional systems are active. Every one of them is off on a plain install, so Fundamentum alone
 * changes nothing in the game. A system turns on when:
 * <ul>
 * <li>its switch in {@code config/fundamentum/fundamentum/systems.json5} is on, or</li>
 * <li>a mod calls on it: through {@link #use}, through the system's own API (named in each constant), or by shipping data
 * for it in its jar (also named in each constant). Only mods that list Fundamentum as a dependency count.</li>
 * </ul>
 * Systems that only act on what mods register (whips, mounts, quests, seasons and the rest) need no switch: with nothing
 * registered they do nothing. The same file on every version; {@link SystemPacks} is the loader side.
 */
public final class Systems {
    private Systems() { }

    private static final Logger LOG = LoggerFactory.getLogger("fundamentum/systems");

    /** Material unification. Also on when a mod ships {@code data/<ns>/fundamentum/unify/priority.json}. */
    public static final String UNIFY = "unify";
    /** The vanilla elements pack (reactions, vanilla mob affinities, damage type auras). Also on through the
     * {@code Elements} registration API with a non-Fundamentum id, or a mod's {@code fundamentum:element/<element>} tags. */
    public static final String ELEMENTS = "elements";
    /** Vanilla soul fire and soul campfires as soul fire sources (blue flames, soul burn damage). Mods' own sources in
     * {@code #fundamentum:soul_fire_sources} always work. Also on when a mod ships that tag or the soul fire weapon and
     * projectile tags. */
    public static final String SOUL_FIRE = "soul_fire";
    /** The max health ceiling raised from 1024 to 1,000,000. Read at startup. Also on through {@code HealthCap.lift()}. */
    public static final String HEALTH_CAP = "health_cap";
    /** Vanilla arrows drawn as small 3D models (client, read at startup). */
    public static final String ARROWS_3D = "arrows_3d";
    /** Grey description lines from {@code <item>.desc} lang keys for every item. Without it only items of mods that
     * depend on Fundamentum get them (client). */
    public static final String ITEM_DESCRIPTIONS = "item_descriptions";
    /** Fundamentum's hotkeys bound to keys by default (client, read at startup). Also on when any mod that depends on
     * Fundamentum is installed. */
    public static final String DEFAULT_KEYS = "default_keys";
    /** The cosmetic armour button in the inventory (client). */
    public static final String COSMETIC_ARMOR = "cosmetic_armor";
    /** The bestiary recipe (book and bone). Also on when a mod ships a guide ({@code assets/<modid>/fundamentum/guide/chapters.json}). */
    public static final String BESTIARY = "bestiary";

    /** The weapon families with their own enchantments. */
    public static final List<String> WEAPON_FAMILIES = List.of("whips", "flails", "scythes", "shields", "gauntlets", "boomerangs", "thrown");
    /** The accessory slots added to players. */
    public static final List<String> SLOTS = List.of("wings", "mount", "hook", "summon", "quiver");

    /** The system id of a weapon family's enchantments: on the enchanting table, in loot and trades. Also on when a mod
     * fills the family's tag ({@code fundamentum:<family>}) or registers a weapon of it through its API. */
    public static String enchantments(String family) {
        return "enchantments_" + family;
    }

    /** The system id of an accessory slot on players. Also on when a mod fills {@code curios:<slot>} or adds a
     * {@code Slots.validator} for it. */
    public static String slot(String slot) {
        return "slot_" + slot;
    }

    private static final FConfig CFG = FConfig.create(FId.of("fundamentum", "systems"));
    private static final Map<String, ConfigValue<Boolean>> SWITCHES = new LinkedHashMap<>();
    private static final Set<String> USED = ConcurrentHashMap.newKeySet();
    private static final Map<String, Boolean> SHIPPED = new ConcurrentHashMap<>();
    private static final Set<String> LOGGED = ConcurrentHashMap.newKeySet();
    /** Whether a mod that depends on Fundamentum ships a resource at this path; set by the loader side. */
    private static volatile Predicate<String> shipped = path -> false;
    /** The ids of the mods that depend on Fundamentum; set by the loader side. */
    private static volatile Supplier<List<String>> dependents = List::of;

    static {
        // unify keeps its own master switch in unify.json5
        bool(ELEMENTS, FConfig.Side.SERVER);
        bool(SOUL_FIRE, FConfig.Side.SERVER);
        bool(HEALTH_CAP, FConfig.Side.STARTUP);
        bool(ARROWS_3D, FConfig.Side.CLIENT);
        bool(ITEM_DESCRIPTIONS, FConfig.Side.CLIENT);
        bool(DEFAULT_KEYS, FConfig.Side.CLIENT);
        bool(COSMETIC_ARMOR, FConfig.Side.CLIENT);
        bool(BESTIARY, FConfig.Side.SERVER);
        for (String f : WEAPON_FAMILIES) bool(enchantments(f), FConfig.Side.SERVER);
        for (String s : SLOTS) bool(slot(s), FConfig.Side.SERVER);
    }

    private static void bool(String key, FConfig.Side side) {
        SWITCHES.put(key, CFG.bool(key, false).side(side).category(side == FConfig.Side.CLIENT ? "client" : "systems"));
    }

    /** Loads the class (and declares the config) while Fundamentum is constructed. */
    public static void init() { }

    /** Called by the loader side with what it can see of the installed mods. */
    public static void loader(Predicate<String> shippedByDependent, Supplier<List<String>> dependentMods) {
        shipped = shippedByDependent;
        dependents = dependentMods;
        SHIPPED.clear();
    }

    /**
     * A mod calls on a system: it turns on whatever the config says. Call while your mod loads (its constructor or
     * common setup), before a world is loaded, so packs and registrations see it. Unknown names are kept as given.
     */
    public static void use(String system) {
        if (USED.add(system)) LOG.info("System {} called on", system);
    }

    /**
     * Systems forced on by the JVM: {@code -Dfundamentum.systems=all} or a comma list of ids. Fundamentum's own dev test
     * runs ({@code -Dfundamentum.<name>test}) turn every system on, except the plain-install test.
     */
    private static final Set<String> FORCED = forced();

    private static Set<String> forced() {
        Set<String> out = new java.util.HashSet<>();
        String list = System.getProperty("fundamentum.systems");
        if (list != null) {
            for (String s : list.split(",")) if (!s.isBlank()) out.add(s.trim());
        }
        if (System.getProperty("fundamentum.plaintest") == null) {
            for (String key : System.getProperties().stringPropertyNames()) {
                if (key.startsWith("fundamentum.") && key.endsWith("test")) out.add("all");
            }
        }
        if (!out.isEmpty()) LOG.info("Systems forced on by the JVM: {}", out);
        return Set.copyOf(out);
    }

    /** Whether a system is active: switched on in the config, called on by a mod, or used by a mod's data. */
    public static boolean on(String system) {
        if (FORCED.contains("all") || FORCED.contains(system) || USED.contains(system)) return true;
        ConfigValue<Boolean> sw = SWITCHES.get(system);
        if (sw != null && Boolean.TRUE.equals(sw.getOr(false))) return true;
        if (detected(system)) {
            if (LOGGED.add(system)) LOG.info("System {} is on: a mod ships data for it", system);
            return true;
        }
        return false;
    }

    /** Whether the config switch alone is on (for tests and the docs). */
    public static boolean switchedOn(String system) {
        ConfigValue<Boolean> sw = SWITCHES.get(system);
        return sw != null && Boolean.TRUE.equals(sw.getOr(false));
    }

    /** The config switch of a system, or null for unify (its switch is in unify.json5) and unknown names. */
    public static ConfigValue<Boolean> configSwitch(String system) {
        return SWITCHES.get(system);
    }

    /** Whether any installed mod lists Fundamentum as a dependency. */
    public static boolean dependentsPresent() {
        return !dependents.get().isEmpty();
    }

    /** The ids of installed mods that list Fundamentum as a dependency. */
    public static List<String> dependents() {
        return dependents.get();
    }

    /** Whether items of this namespace get {@code .desc} tooltip lines: Fundamentum's and its dependents' always, every
     * other mod's only with {@link #ITEM_DESCRIPTIONS} on. */
    public static boolean descriptions(String namespace) {
        return namespace.equals("fundamentum") || dependents().contains(namespace) || on(ITEM_DESCRIPTIONS);
    }

    /** Every system id, for listings. */
    public static List<String> all() {
        List<String> out = new ArrayList<>();
        out.add(UNIFY);
        out.addAll(SWITCHES.keySet());
        return out;
    }

    // ---- data a dependent mod ships

    private static boolean detected(String system) {
        return SHIPPED.computeIfAbsent(system, s -> {
            for (String path : paths(s)) {
                if (shipped.test(path)) return true;
            }
            return false;
        });
    }

    private static final String[] ITEM_TAGS = {"data/fundamentum/tags/item/", "data/fundamentum/tags/items/"};
    private static final String[] ELEMENT_NAMES = {"fire", "ice", "water", "electric", "earth", "air", "poison", "holy",
        "shadow", "arcane", "prismatic", "soul_fire"};

    /** The resource paths in a dependent's jar that call on a system. Mod-specific paths use {@code <modid>}. */
    static List<String> paths(String system) {
        List<String> out = new ArrayList<>();
        if (system.equals(ELEMENTS)) {
            for (String e : ELEMENT_NAMES) {
                for (String folder : new String[] {"item", "items", "entity_type", "entity_types", "damage_type"}) {
                    out.add("data/fundamentum/tags/" + folder + "/element/" + e + ".json");
                }
            }
        } else if (system.equals(SOUL_FIRE)) {
            for (String folder : new String[] {"block", "blocks"}) out.add("data/fundamentum/tags/" + folder + "/soul_fire_sources.json");
            for (String folder : new String[] {"item", "items"}) out.add("data/fundamentum/tags/" + folder + "/soul_fire_weapons.json");
            for (String folder : new String[] {"entity_type", "entity_types"}) out.add("data/fundamentum/tags/" + folder + "/soul_fire_projectiles.json");
        } else if (system.equals(BESTIARY)) {
            out.add("assets/<modid>/fundamentum/guide/chapters.json");
        } else if (system.startsWith("enchantments_")) {
            String family = system.substring("enchantments_".length());
            for (String folder : ITEM_TAGS) {
                out.add(folder + family + ".json");
                // a boomerang is also a thrown weapon
                if (family.equals("thrown")) out.add(folder + "boomerangs.json");
            }
        } else if (system.startsWith("slot_")) {
            String slot = system.substring("slot_".length());
            out.add("data/curios/tags/item/" + slot + ".json");
            out.add("data/curios/tags/items/" + slot + ".json");
        }
        return out;
    }
}
