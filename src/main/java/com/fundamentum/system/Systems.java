package com.fundamentum.system;

import com.fundamentum.config.ConfigValue;
import com.fundamentum.config.FConfig;
import com.fundamentum.port.FId;
import com.fundamentum.port.FLife;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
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
 * Systems a pack fills with data (quests, hiring, gods, dodges) also turn on in a world whose datapacks have some, and
 * systems with something saved (parties, hire contracts) stay on in that world. Systems that only act on what mods
 * register (whips, mounts, seasons and the rest) need no switch: with nothing registered they do nothing.
 *
 * <p>The server decides. A client connected to one uses the server's list for every shared system, sent along with this
 * config's values, so its keys and HUD match what the server runs. The same file on every version; {@link SystemPacks} is
 * the loader side.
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
    /** Every one of Fundamentum's hotkeys bound to its default key, used or not (client). Without it each key is bound
     * only while its own system is on. */
    public static final String DEFAULT_KEYS = "default_keys";
    /** The cosmetic armour button in the inventory (client). */
    public static final String COSMETIC_ARMOR = "cosmetic_armor";
    /** The bestiary recipe (book and bone). Also on when a mod ships a guide ({@code assets/<modid>/fundamentum/guide/chapters.json}). */
    public static final String BESTIARY = "bestiary";

    /** Player parties: {@code /party}, the party tracker and its key. Also on when {@code enabled} is set to true in
     * {@code party.json5}, or in a world with saved parties. {@code enabled: false} there keeps parties off. */
    public static final String PARTIES = "parties";
    /** Quests: {@code /quests}, the journal and the quest tracker. Also on when a mod or datapack has quests or
     * quest-givers, or a mod adds an objective type. */
    public static final String QUESTS = "quests";
    /** Hirelings: {@code /hire}, the order wheel and its key. Also on when a mod or datapack has hire offers, a mod adds a
     * cost, order or route, {@code enabled} is set to true in {@code hiring.json5}, or a world has contracts. */
    public static final String HIRING = "hiring";
    /** Gods: {@code /gods}. Also on when a mod or datapack has deities, pantheons, shrines or rituals. */
    public static final String RELIGION = "religion";
    /** The dodge key. Also on when a mod or datapack adds a dodge style or dodge gear, {@code base_charges} is above 0, or a
     * player gets a dodge charge from anything. */
    public static final String DODGE = "dodge";
    /** The Toggle Summons key. Also on with the summon slot, or when a mod adds a summon or sentry or reads
     * {@code SummonToggle.enabled}. */
    public static final String SUMMONS = "summons";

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
        for (String s : List.of(PARTIES, QUESTS, HIRING, RELIGION, DODGE, SUMMONS)) bool(s, FConfig.Side.SERVER);
        for (String f : WEAPON_FAMILIES) bool(enchantments(f), FConfig.Side.SERVER);
        for (String s : SLOTS) bool(slot(s), FConfig.Side.SERVER);
    }

    private static void bool(String key, FConfig.Side side) {
        SWITCHES.put(key, CFG.bool(key, false).side(side).category(side == FConfig.Side.CLIENT ? "client" : "systems"));
    }

    /** Systems every server before 2.8.0.2 ran whatever was installed. */
    private static final Set<String> ALWAYS_ON_BEFORE = Set.of(PARTIES, QUESTS, HIRING, RELIGION, DODGE, SUMMONS);

    /** Systems the running world itself uses: saved parties, contracts, a player with dodge charges. */
    private static final Set<String> WORLD = ConcurrentHashMap.newKeySet();
    private static final Map<String, BooleanSupplier> CONTENT = new ConcurrentHashMap<>();
    private static final Map<String, OwnSwitch> OWN = new ConcurrentHashMap<>();

    /** A system's older switch in its own config file. */
    private record OwnSwitch(ConfigValue<Boolean> value, boolean closes) { }

    /** On a client connected to a server: the shared systems that server has on, or null. */
    private static volatile Set<String> remote;
    /** On a client connected to a server from before 2.8.0.2, which sends no list. */
    private static volatile boolean oldServer;
    private static Set<String> sent;
    private static boolean initialised;

    /** Declares the config and starts watching for changes. Called while Fundamentum is constructed. */
    public static synchronized void init() {
        if (initialised) return;
        initialised = true;
        FConfig.note(CFG.id(), new FConfig.Note() {
            @Override
            public String write() {
                return String.join(",", active());
            }

            @Override
            public void read(String text) {
                if (FConfig.serverRunning()) return;
                oldServer = text == null;
                remote = text == null ? null : text.isEmpty() ? Set.of() : Set.of(text.split(","));
            }

            @Override
            public void clear() {
                remote = null;
                oldServer = false;
            }
        });
        FLife.serverStarted(s -> sent = active());
        FLife.serverStopped(s -> {
            WORLD.clear();
            sent = null;
        });
        FLife.serverTick(s -> {
            if (s.getTickCount() % 20 == 0) refresh(s);
        });
    }

    /** Tells every player when the set of systems changed: their client's list and the commands they can use. */
    static void refresh(MinecraftServer server) {
        Set<String> now = active();
        if (sent == null || now.equals(sent)) return;
        sent = now;
        LOG.info("Systems on: {}", now);
        CFG.syncToAll();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) server.getCommands().sendCommands(p);
    }

    /** The shared systems that are on here now, sorted. */
    public static Set<String> active() {
        Set<String> out = new TreeSet<>();
        for (String s : SWITCHES.keySet()) if (shared(s) && on(s)) out.add(s);
        return out;
    }

    /** Whether the server decides this system for its players (the client's own switches are not shared). */
    private static boolean shared(String system) {
        ConfigValue<Boolean> sw = SWITCHES.get(system);
        return sw != null && sw.entry().side() == FConfig.Side.SERVER;
    }

    /**
     * Ties a system to the switch it already had in its own config file. Set to true there, the system is on. The written
     * default does not count: a config file keeps values nobody set as comments, so a value in the file was put there by
     * someone. With {@code closes}, false there keeps the system off whatever else asks for it.
     */
    public static void ownSwitch(String system, ConfigValue<Boolean> value, boolean closes) {
        OWN.put(system, new OwnSwitch(value, closes));
    }

    /** Turns the system on while {@code content} says the running world's data has something for it. */
    public static void content(String system, BooleanSupplier content) {
        CONTENT.put(system, content);
    }

    /** The running world uses a system (it has something saved for it, say): on until the server stops. */
    public static void useInWorld(String system) {
        if (FConfig.serverRunning() && WORLD.add(system)) LOG.info("System {} is in use in this world", system);
    }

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
        Set<String> server = remote;
        if (server != null && !FConfig.serverRunning() && shared(system)) return server.contains(system);
        OwnSwitch own = OWN.get(system);
        if (own != null && own.value().present()) {
            boolean value = own.value().get();
            if (!value && own.closes()) return false;
            if (value && own.value().entry().chosen()) return true;
        }
        if (oldServer && !FConfig.serverRunning() && ALWAYS_ON_BEFORE.contains(system)) return true;
        if (FORCED.contains("all") || FORCED.contains(system) || USED.contains(system) || WORLD.contains(system)) return true;
        ConfigValue<Boolean> sw = SWITCHES.get(system);
        if (sw != null && Boolean.TRUE.equals(sw.getOr(false))) return true;
        if (detected(system)) {
            if (LOGGED.add(system)) LOG.info("System {} is on: a mod ships data for it", system);
            return true;
        }
        if (system.equals(SUMMONS) && on(slot("summon"))) return true;
        BooleanSupplier content = CONTENT.get(system);
        return content != null && FConfig.serverRunning() && content.getAsBoolean();
    }

    /** Test hooks: drop what the world, or a mod's call, turned on. */
    static void forgetWorld() {
        WORLD.clear();
    }

    static void forget(String system) {
        USED.remove(system);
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

    /** The start of a path that names a kind of Fundamentum data in any namespace. */
    static final String ANY = "data/*/fundamentum/";

    private static void kinds(List<String> out, String... kinds) {
        for (String k : kinds) out.add(ANY + k + "/");
    }

    private static final String[] ITEM_TAGS = {"data/fundamentum/tags/item/", "data/fundamentum/tags/items/"};
    private static final String[] ELEMENT_NAMES = {"fire", "ice", "water", "electric", "earth", "air", "poison", "holy",
        "shadow", "arcane", "prismatic", "soul_fire"};

    /** The resource paths in a dependent's jar that call on a system. Mod-specific paths use {@code <modid>}; a path that
     * starts with {@link #ANY} and ends in a slash stands for any file of that kind. */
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
        } else if (system.equals(QUESTS)) {
            kinds(out, "quests", "npcs");
        } else if (system.equals(HIRING)) {
            kinds(out, "hire", "hire_factions", "hire_tools");
        } else if (system.equals(RELIGION)) {
            kinds(out, "pantheons", "shrines", "rituals");
        } else if (system.equals(DODGE)) {
            kinds(out, "dodge_style", "dodge_gear");
        } else if (system.equals(SUMMONS)) {
            kinds(out, "summons", "sentries");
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
