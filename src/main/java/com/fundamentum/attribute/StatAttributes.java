package com.fundamentum.attribute;

import com.fundamentum.port.FId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import net.minecraftforge.event.entity.EntityAttributeModificationEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.ForgeRegistry;
import net.minecraftforge.registries.RegisterEvent;
import net.minecraftforge.registries.RegistryObject;

/**
 * Combat stats every mod can share, so gear, armour and effects from any of them stack. Every living entity has them.
 * Fundamentum only holds the values: the mod that fires, reloads or explodes reads the final value and applies it.
 * Multipliers default to 1, chances and fractions to 0. Startup stat files ({@link StartupStats}) add more attributes,
 * under their own namespaces, while the game starts. With Apothic Attributes loaded, the stats it shares with us
 * (crit chance and damage, armour pierce, projectile speed, protection pierce and shred, and the stats ExtraStats applies)
 * are its own, and our ids are aliases.
 */
public final class StatAttributes {
    private static final DeferredRegister<Attribute> ATTRIBUTES = DeferredRegister.create(ForgeRegistries.ATTRIBUTES, "fundamentum");

    /** Apothic Attributes' mod id on this version. When it is loaded, the stats it also has are its own and ours are aliases of them. */
    public static final String APOTHIC = "attributeslib";
    private static final boolean APOTHIC_LOADED = ModList.get() != null && ModList.get().isLoaded(APOTHIC);
    /** Our name to Apothic's, for every stat that was folded into Apothic's. */
    private static final Map<String, String> FOLDED_IDS = new LinkedHashMap<>();
    private static final List<RegistryObject<Attribute>> FOLDED = new ArrayList<>();
    /** Fundamentum names for Forge's own stats, always aliases (not counted as folded into Apothic). */
    private static final Map<String, net.minecraft.resources.ResourceLocation> ALIASES = new LinkedHashMap<>();

    /** Chance (0 to 1) that a hit is critical. */
    public static final RegistryObject<Attribute> CRIT_CHANCE = shared("crit_chance", "crit_chance", 0, 0, 1);
    /** Damage multiplier of a critical hit. */
    public static final RegistryObject<Attribute> CRIT_DAMAGE = shared("crit_damage", "crit_damage", 1.5, 1, 100);
    /** Multiplier on ranged and projectile damage. */
    public static final RegistryObject<Attribute> RANGED_DAMAGE = shared("ranged_damage", null, 1, 0, 1024);
    /** Multiplier on shots per second. */
    public static final RegistryObject<Attribute> FIRE_RATE = add("fire_rate", 1, 0.05, 20);
    /** Multiplier on reload speed (2 reloads in half the time). */
    public static final RegistryObject<Attribute> RELOAD_SPEED = add("reload_speed", 1, 0.05, 20);
    /** Chance (0 to 1) that a shot uses no ammo. */
    public static final RegistryObject<Attribute> AMMO_CONSERVATION = add("ammo_conservation", 0, 0, 1);
    /** Fraction (0 to 1) of the target's armour ignored. */
    public static final RegistryObject<Attribute> ARMOR_PIERCE = shared("armor_pierce", "armor_shred", 0, 0, 1);
    /** Multiplier on explosion radius. */
    public static final RegistryObject<Attribute> BLAST_RADIUS = add("blast_radius", 1, 0, 16);
    /** Multiplier on damage taken from one's own explosions (0 = none). */
    public static final RegistryObject<Attribute> BLAST_SELF_DAMAGE = add("blast_self_damage", 1, 0, 16);
    /** Multiplier on projectile speed. */
    public static final RegistryObject<Attribute> PROJECTILE_SPEED = shared("projectile_speed", "arrow_velocity", 1, 0.05, 20);
    /** Multiplier on spread (0 = perfectly accurate). */
    public static final RegistryObject<Attribute> SPREAD = add("spread", 1, 0, 16);
    /** Multiplier on how long use sickness lasts (see com.fundamentum.sickness.Sickness). */
    public static final RegistryObject<Attribute> SICKNESS_DURATION = add("sickness_duration", 1, 0, 16);
    /** Multiplier on the damage a player's minions deal (see com.fundamentum.summon.Summons). */
    public static final RegistryObject<Attribute> SUMMON_DAMAGE = add("summon_damage", 1, 0, 1024);
    /** Multiplier on wing flight time (see com.fundamentum.wings.Wings). */
    /** Extra minions each worn summon item calls, on top of its own "count" (2.1.0). */
    public static final RegistryObject<Attribute> SUMMON_COUNT = add("summon_count", 0, 0, 64);
    public static final RegistryObject<Attribute> WING_FLIGHT_TIME = add("wing_flight_time", 1, 0, 16);
    /** Dodge charges a player holds; 0 means no dodge at all (see com.fundamentum.dodge.Dodges). */
    public static final RegistryObject<Attribute> DODGE_CHARGES = add("dodge_charges", 0, 0, 20);
    /** Multiplier on how fast spent dodge charges come back. */
    public static final RegistryObject<Attribute> DODGE_RECHARGE = add("dodge_recharge", 1, 0, 20);
    /** Multiplier on how far a dodge carries. */
    public static final RegistryObject<Attribute> DODGE_DISTANCE = add("dodge_distance", 1, 0, 10);
    /** Multiplier on dodge speed; the same distance is covered in fewer ticks. */
    public static final RegistryObject<Attribute> DODGE_SPEED = add("dodge_speed", 1, 0.1, 10);
    /** Multiplier on how long a dodge ignores hits. */
    public static final RegistryObject<Attribute> DODGE_IFRAMES = add("dodge_iframes", 1, 0, 10);
    /** Multiplier on the wait before the next dodge can start. */
    public static final RegistryObject<Attribute> DODGE_CHAIN_DELAY = add("dodge_chain_delay", 1, 0, 10);
    /** Multiplier on the hunger a dodge costs. */
    public static final RegistryObject<Attribute> DODGE_COST = add("dodge_cost", 1, 0, 10);
    /** Extra dodges allowed in one jump, on top of the style's own. */
    public static final RegistryObject<Attribute> DODGE_AIR = add("dodge_air", 0, 0, 20);
    /** Multiplier on how long a player cannot attack after a dodge. */
    public static final RegistryObject<Attribute> DODGE_RECOVERY = add("dodge_recovery", 1, 0, 10);
    /** Damage dealt to each mob a dodge passes through. */
    public static final RegistryObject<Attribute> DODGE_POWER = add("dodge_power", 0, 0, 1024);
    /** Knockback given to each mob a dodge passes through. */
    public static final RegistryObject<Attribute> DODGE_KNOCKBACK = add("dodge_knockback", 0, 0, 10);
    /** Chance (0 to 1) that a dodged hit gives the charge back. */
    public static final RegistryObject<Attribute> DODGE_REFUND = add("dodge_refund", 0, 0, 1);
    /** Poise damage a creature takes before it staggers; 0 means hits never stagger it (see com.fundamentum.poise.Poise). */
    public static final RegistryObject<Attribute> POISE = add("poise", 0, 0, 100000);
    /** Multiplier on the poise damage a creature's hits deal. */
    public static final RegistryObject<Attribute> POISE_DAMAGE = add("poise_damage", 1, 0, 1024);
    /** Total item weight a player carries before overload slows them (see com.fundamentum.weight.Weights). */
    public static final RegistryObject<Attribute> CARRY_CAPACITY = add("carry_capacity", 400, 0, 100000);
    /** Worn and held weight a player bears before their dodge counts as a medium or heavy load. */
    public static final RegistryObject<Attribute> LOAD_CAPACITY = add("load_capacity", 40, 0, 100000);
    // ---- defence (applied by DefenceStats; every one changes nothing at its base value) ----
    /** Fraction (0 to 1) cut from damage of the types in {@code #fundamentum:magic_resistance}. */
    public static final RegistryObject<Attribute> MAGIC_RESISTANCE = add("magic_resistance", 0, 0, 1);
    /** Flat damage dealt back to a creature that hits this one up close. */
    public static final RegistryObject<Attribute> THORNS = add("thorns", 0, 0, 1024);
    /** Fraction of the damage taken from a close hit that goes back to the attacker (1 = all of it). */
    public static final RegistryObject<Attribute> THORNS_REFLECT = add("thorns_reflect", 0, 0, 10);
    /** Fraction (0 to 1) cut from damage of the types in {@code #fundamentum:fall_resistance}. */
    public static final RegistryObject<Attribute> FALL_RESISTANCE = add("fall_resistance", 0, 0, 1);
    /** Fraction (0 to 1) cut from the time harmful effects last; 1 keeps them off entirely. */
    public static final RegistryObject<Attribute> DEBUFF_RESISTANCE = add("debuff_resistance", 0, 0, 1);
    /** Multiplier on the damage a shield block stops, never more than the whole hit. */
    public static final RegistryObject<Attribute> SHIELD_BLOCK_POWER = add("shield_block_power", 1, 0, 16);
    /** Protection points of the target's enchantments this creature's hits ignore. */
    public static final RegistryObject<Attribute> PROT_PIERCE = shared("prot_pierce", "prot_pierce", 0, 0, 34);
    /** Fraction of the target's enchantment protection this creature's hits ignore. */
    public static final RegistryObject<Attribute> PROT_SHRED = shared("prot_shred", "prot_shred", 0, 0, 1);
    // ---- Apothic-style stats (applied by ExtraStats unless Apothic Attributes owns them) ----

    /** Chance (0 to 1) to dodge a hit from a creature or its projectile. Separate from the dodge roll and its DODGE_* stats. */
    public static final RegistryObject<Attribute> DODGE_CHANCE = shared("dodge_chance", "dodge_chance", 0, 0, 1);
    /** Share of the damage a close hit deals that heals the attacker. */
    public static final RegistryObject<Attribute> LIFE_STEAL = shared("life_steal", "life_steal", 0, 0, 10);
    /** Share of the damage a close hit deals that the attacker gains as a shield, up to half its max health. */
    public static final RegistryObject<Attribute> OVERHEAL = shared("overheal", "overheal", 0, 0, 10);
    /** Extra health for mods to read; Fundamentum applies nothing for it. */
    public static final RegistryObject<Attribute> GHOST_HEALTH = shared("ghost_health", "ghost_health", 0, 0, 1000);
    /** Multiplier on all healing this creature receives. */
    public static final RegistryObject<Attribute> HEALING_RECEIVED = shared("healing_received", "healing_received", 1, 0, 1000);
    /** Share of the target's current health added to each close hit. */
    public static final RegistryObject<Attribute> CURRENT_HP_DAMAGE = shared("current_hp_damage", "current_hp_damage", 0, 0, 1);
    /** Points of the target's armour each hit ignores. */
    public static final RegistryObject<Attribute> FLAT_ARMOR_PIERCE = shared("flat_armor_pierce", "armor_pierce", 0, 0, 1000);
    /** Multiplier on how fast bows, crossbows and tagged items draw. */
    public static final RegistryObject<Attribute> DRAW_SPEED = shared("draw_speed", "draw_speed", 1, 0, 4);
    /** Flat cold damage added to each close hit, which also slows the target. */
    public static final RegistryObject<Attribute> COLD_DAMAGE = shared("cold_damage", "cold_damage", 0, 0, 1000);
    /** Flat fire damage added to each close hit, which also sets the target alight. Not the Fire Affinity element stat. */
    public static final RegistryObject<Attribute> FLAT_FIRE_DAMAGE = shared("flat_fire_damage", "fire_damage", 0, 0, 1000);
    /** Multiplier on experience from creatures this player kills and blocks it breaks. */
    public static final RegistryObject<Attribute> EXPERIENCE_GAINED = shared("experience_gained", "experience_gained", 1, 0, 1000);
    /** Multiplier on mining speed. */
    public static final RegistryObject<Attribute> MINING_SPEED = shared("mining_speed", "mining_speed", 1, 0, 10);
    /** Above 0, the creature can glide with no elytra. */
    public static final RegistryObject<Attribute> ELYTRA_FLIGHT = shared("elytra_flight", "elytra_flight", 0, 0, 1);
    /** Above 0, the player can fly as in creative mode. Fundamentum turns flight on and off itself unless Apothic does. */
    public static final RegistryObject<Attribute> CREATIVE_FLIGHT = shared("creative_flight", "creative_flight", 0, 0, 1);
    // ---- Offence stats (applied by OffenceStats, ExtraStats and Parry) ----
    /** Multiplier on the knockback this creature's hits deal. */
    public static final RegistryObject<Attribute> KNOCKBACK_DEALT = add("knockback_dealt", 1, 0, 16);
    /** Chance (0 to 1) that a close hit makes the target bleed for 5 seconds. */
    public static final RegistryObject<Attribute> BLEED_CHANCE = add("bleed_chance", 0, 0, 1);
    /** Chance (0 to 1) that a close hit staggers the target for a second. */
    public static final RegistryObject<Attribute> STUN_CHANCE = add("stun_chance", 0, 0, 1);
    /** Most health one hit's life steal can heal; 0 means no limit. */
    public static final RegistryObject<Attribute> LIFESTEAL_CAP = add("lifesteal_cap", 0, 0, 1024);
    /** Multiplier on how long the parry windows this creature opens stay open. */
    public static final RegistryObject<Attribute> PARRY_WINDOW = add("parry_window", 1, 0, 16);
    // ---- Magic stats (applied by MagicStats, Mana and Summons; cast_speed and max_mana are read by spell mods) ----
    /** Multiplier on the magic damage this creature deals (damage types in #fundamentum:magic_resistance). */
    public static final RegistryObject<Attribute> MAGIC_DAMAGE = add("magic_damage", 1, 0, 16);
    /** Multiplier on the mana this creature's spells cost, through the Fundamentum mana bridge. */
    public static final RegistryObject<Attribute> SPELL_COST = add("spell_cost", 1, 0, 16);
    /** Multiplier on how fast this creature casts; spell mods read it through MagicStats.castTicks. */
    public static final RegistryObject<Attribute> CAST_SPEED = add("cast_speed", 1, 0, 16);
    /** Extra mana; mana pools read it through MagicStats.bonusMana and add it to their own max. */
    public static final RegistryObject<Attribute> MAX_MANA = add("max_mana", 0, 0, 4096);
    /** Multiplier on how long helpful effects last on this creature. */
    public static final RegistryObject<Attribute> POTION_DURATION = add("potion_duration", 1, 0, 16);
    /** Multiplier on the max health of a player's summons. */
    public static final RegistryObject<Attribute> SUMMON_HEALTH = add("summon_health", 1, 0, 16);
    /** Multiplier on how long a player's timed summons and sentries last. */
    public static final RegistryObject<Attribute> MINION_DURATION = add("minion_duration", 1, 0, 16);

    // ---- Survival stats (applied by SurvivalStats; thirst and temperature through meter rules that name them) ----
    /** Divides the hunger the player uses; 2 means half. */
    public static final RegistryObject<Attribute> HUNGER_EFFICIENCY = add("hunger_efficiency", 1, 0.1, 16);
    /** Divides the drain of meter rules that name it, such as thirst; 2 means half. */
    public static final RegistryObject<Attribute> THIRST_EFFICIENCY = add("thirst_efficiency", 1, 0.1, 16);
    /** Slows how fast climate rules that name it move a meter, such as body temperature; 1 stops them. */
    public static final RegistryObject<Attribute> TEMPERATURE_RESISTANCE = add("temperature_resistance", 0, 0, 1);

    // ---- Movement stats (applied by MovementStats) ----
    /** Another name for Forge's swim speed stat. */
    public static final RegistryObject<Attribute> SWIM_SPEED = forge("swim_speed", net.minecraftforge.common.ForgeMod.SWIM_SPEED);
    /** Multiplier on how fast a creature climbs up ladders, vines and scaffolding. */
    public static final RegistryObject<Attribute> CLIMB_SPEED = add("climb_speed", 1, 0, 8);
    /** Multiplier on the extra speed sprinting gives; 2 doubles it. */
    public static final RegistryObject<Attribute> SPRINT_SPEED = add("sprint_speed", 1, 0, 8);

    // ---- Utility stats (applied by UtilityStats) ----
    /** Added to a player's luck, which loot tables read. */
    public static final RegistryObject<Attribute> LUCK_LOOT = add("luck_loot", 0, -1024, 1024);
    /** Added to the luck of a player's fishing catches. */
    public static final RegistryObject<Attribute> FISHING_LUCK = add("fishing_luck", 0, -1024, 1024);
    /** Fortune levels added to the tool when blocks drop more with Fortune. */
    public static final RegistryObject<Attribute> FORTUNE_BONUS = add("fortune_bonus", 0, 0, 16);
    /** Share of anvil and enchanting table level costs a player does not pay. */
    public static final RegistryObject<Attribute> XP_COST_REDUCTION = add("xp_cost_reduction", 0, 0, 1);
    /** Chance each point of wear on an item is skipped. */
    public static final RegistryObject<Attribute> DURABILITY_SAVING = add("durability_saving", 0, 0, 1);

    /**
     * A stat Apothic Attributes also has. With Apothic loaded this is Apothic's own attribute, and {@code fundamentum:<ours>}
     * becomes an alias of it, so gear, commands and saves using either name change the same value. Without Apothic it is ours.
     */
    private static RegistryObject<Attribute> shared(String ours, String theirs, double base, double min, double max) {
        if (!APOTHIC_LOADED || theirs == null) return add(ours, base, min, max);
        FOLDED_IDS.put(ours, theirs);
        RegistryObject<Attribute> h = RegistryObject.create(FId.of(APOTHIC, theirs).vanilla(), ForgeRegistries.ATTRIBUTES);
        FOLDED.add(h);
        return h;
    }

    /**
     * True when this stat is Apothic Attributes' own (Apothic is loaded and has the same stat). Apothic then applies its
     * effect to vanilla attacks and arrows itself; a mod should still apply it to its own weapons and projectiles.
     */
    public static boolean apothicOwns(RegistryObject<Attribute> stat) {
        return FOLDED.contains(stat);
    }

    /** Our stat names that are aliases of Apothic's while Apothic is loaded, with the Apothic name each points to. */
    public static Map<String, String> foldedIds() {
        return java.util.Collections.unmodifiableMap(FOLDED_IDS);
    }

    /** A stat Forge itself has; {@code fundamentum:<ours>} is another name for it. */
    private static RegistryObject<Attribute> forge(String ours, RegistryObject<Attribute> theirs) {
        ALIASES.put(ours, theirs.getId());
        return theirs;
    }

    private static void alias(RegisterEvent event) {
        if (!event.getRegistryKey().equals(ForgeRegistries.Keys.ATTRIBUTES)) return;
        ForgeRegistry<Attribute> registry = (ForgeRegistry<Attribute>) ForgeRegistries.ATTRIBUTES;
        FOLDED_IDS.forEach((ours, theirs) -> registry.addAlias(FId.of("fundamentum", ours).vanilla(), FId.of(APOTHIC, theirs).vanilla()));
        ALIASES.forEach((ours, theirs) -> registry.addAlias(FId.of("fundamentum", ours).vanilla(), theirs));
    }

    /** Registers one more Fundamentum attribute (the element and class ones); call it while mods construct. */
    public static RegistryObject<Attribute> add(String name, double base, double min, double max) {
        return ATTRIBUTES.register(name, () -> new RangedAttribute("attribute.name.fundamentum." + name, base, min, max).setSyncable(true));
    }

    /** Registers for startup stats in other namespaces, by namespace. */
    private static final java.util.Map<String, DeferredRegister<Attribute>> STARTUP = new java.util.LinkedHashMap<>();

    public static void init(IEventBus modBus) {
        registerStartup(StartupStats.init(com.fundamentum.port.FVanilla.configDir()).values());
        ATTRIBUTES.register(modBus);
        STARTUP.values().forEach(r -> r.register(modBus));
        modBus.addListener(StatAttributes::alias);
        modBus.addListener(StatAttributes::attach);
    }

    private static void registerStartup(java.util.Collection<StartupStats.Entry> entries) {
        for (StartupStats.Entry e : entries) {
            String ns = e.id().namespace();
            String path = e.id().path();
            DeferredRegister<Attribute> reg = "fundamentum".equals(ns) ? ATTRIBUTES
                : STARTUP.computeIfAbsent(ns, n -> DeferredRegister.create(ForgeRegistries.ATTRIBUTES, n));
            if (reg.getEntries().stream().anyMatch(h -> h.getId().getPath().equals(path))) {
                org.slf4j.LoggerFactory.getLogger("Fundamentum").error("Startup stat {} is already an attribute; skipped", e.id());
                continue;
            }
            reg.register(path, () -> new RangedAttribute(e.name(), e.base(), e.min(), e.max()).setSyncable(true));
        }
    }

    private static void attach(EntityAttributeModificationEvent event) {
        java.util.List<DeferredRegister<Attribute>> regs = new java.util.ArrayList<>();
        regs.add(ATTRIBUTES);
        regs.addAll(STARTUP.values());
        for (var type : event.getTypes()) {
            for (RegistryObject<Attribute> attribute : java.util.stream.Stream.concat(regs.stream().flatMap(r -> r.getEntries().stream()), FOLDED.stream()).toList()) {
                if (!attribute.isPresent()) continue;
                if (!event.has(type, attribute.get())) {
                    event.add(type, attribute.get());
                }
            }
        }
    }

    private StatAttributes() {}
}
