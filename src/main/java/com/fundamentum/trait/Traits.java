package com.fundamentum.trait;

import com.fundamentum.data.DataTable;
import com.fundamentum.data.DataTables;
import com.fundamentum.item.ItemStats;
import com.fundamentum.port.FVanilla;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.projectile.ItemSupplier;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddPackFindersEvent;
import net.neoforged.neoforge.event.ItemAttributeModifierEvent;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent;
import net.neoforged.neoforge.event.entity.player.CriticalHitEvent;
import net.neoforged.neoforge.event.entity.player.SweepAttackEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Data-driven weapon traits. Three synced tables: traits (what a trait does per tier), weapon types (a type tag with
 * traits and base stats) and trait assignments (traits added to or taken from items). An item's profile is resolved
 * once and cached until the tables or tags reload: weapon types first, then assignments, each by priority and file id.
 * Any item in a weapon type's tag gets the full profile, whatever its class; stats go through the item attribute event.
 * A projectile or thrown hit runs the traits of the item that fired or threw it.
 */
public final class Traits {
    private Traits() { }

    private static final Logger LOG = LoggerFactory.getLogger("fundamentum");
    private static final ResourceLocation BASE_DAMAGE = ResourceLocation.withDefaultNamespace("base_attack_damage");
    private static final ResourceLocation BASE_SPEED = ResourceLocation.withDefaultNamespace("base_attack_speed");
    private static final Set<String> SPARTAN = Set.of("spartanweaponry", "spartan_weaponry_unofficial");

    private static final DeferredRegister<MobEffect> EFFECTS = DeferredRegister.create(Registries.MOB_EFFECT, "fundamentum");
    public static final Holder<MobEffect> BLEED = EFFECTS.register("bleed", BleedEffect::new);

    public static final DataTable<Trait> TRAITS = DataTables
        .register(ResourceLocation.fromNamespaceAndPath("fundamentum", "traits"), "fundamentum/traits", Trait::fromJson)
        .synced().onLoad(t -> clearCache());
    public static final DataTable<TraitAssign> ASSIGN = DataTables
        .register(ResourceLocation.fromNamespaceAndPath("fundamentum", "trait_assign"), "fundamentum/trait_assign", TraitAssign::fromJson)
        .synced().onLoad(t -> clearCache());
    public static final DataTable<WeaponType> TYPES = DataTables
        .register(ResourceLocation.fromNamespaceAndPath("fundamentum", "weapon_types"), "fundamentum/weapon_types", WeaponType::fromJson)
        .synced().onLoad(t -> clearCache());

    /** One trait on an item, at its tier. {@code instance} is "" for the plain trait, else the name after {@code #}. */
    public record Active(ResourceLocation id, Trait trait, int tier, String instance) {
        public Active(ResourceLocation id, Trait trait, int tier) {
            this(id, trait, tier, "");
        }

        public TraitKey key() {
            return new TraitKey(this.id, this.instance);
        }

        public Trait.Tier effects() {
            return this.trait.tier(this.tier);
        }
    }

    public record Modifier(ResourceLocation id, WeaponType.Extra extra) { }

    /** Everything traits give one item. {@code hideTooltip} is set by a weapon type or assignment. */
    public record Profile(List<Active> traits, List<ResourceLocation> types, @Nullable Double damage, @Nullable Double speed, List<Modifier> modifiers,
                          boolean hideTooltip) {
        public static final Profile EMPTY = new Profile(List.of(), List.of(), null, null, List.of(), false);

        public Profile(List<Active> traits, List<ResourceLocation> types, @Nullable Double damage, @Nullable Double speed, List<Modifier> modifiers) {
            this(traits, types, damage, speed, modifiers, false);
        }

        public boolean isEmpty() {
            return this.traits.isEmpty() && this.types.isEmpty();
        }
    }

    private static final Map<Item, Profile> CACHE = new ConcurrentHashMap<>();
    private static final Set<ResourceLocation> WARNED = ConcurrentHashMap.newKeySet();
    /** Per attacking player: the entity id hit by the last crit and the game time of it. */
    private static final Map<UUID, long[]> CRITS = new ConcurrentHashMap<>();

    public static void init(IEventBus modBus) {
        EFFECTS.register(modBus);
        modBus.addListener(Traits::packs);
        NeoForge.EVENT_BUS.addListener((TagsUpdatedEvent e) -> clearCache());
        NeoForge.EVENT_BUS.addListener(Traits::attributes);
        NeoForge.EVENT_BUS.addListener(Traits::crit);
        NeoForge.EVENT_BUS.addListener(Traits::sweep);
        NeoForge.EVENT_BUS.addListener(Traits::incoming);
        NeoForge.EVENT_BUS.addListener(Traits::shield);
        NeoForge.EVENT_BUS.addListener(Traits::post);
    }

    /** True when a Spartan Weaponry mod is loaded, which turns on the built-in spartan_traits pack. */
    public static boolean spartanLoaded() {
        for (String id : SPARTAN) {
            if (FVanilla.modLoaded(id)) return true;
        }
        return false;
    }

    private static void packs(AddPackFindersEvent event) {
        if (spartanLoaded()) {
            event.addPackFinders(ResourceLocation.fromNamespaceAndPath("fundamentum", "packs/spartan_traits"), PackType.SERVER_DATA,
                Component.translatable("pack.fundamentum.spartan_traits"), PackSource.BUILT_IN, false, Pack.Position.TOP);
        }
    }

    public static void clearCache() {
        CACHE.clear();
    }

    public static Profile profile(ItemStack stack) {
        return stack.isEmpty() ? Profile.EMPTY : profile(stack.getItem());
    }

    public static Profile profile(Item item) {
        return CACHE.computeIfAbsent(item, Traits::resolve);
    }

    /** The traits an item has, by id, with their tiers. A trait given twice shows its first instance. */
    public static Map<ResourceLocation, Integer> traits(ItemStack stack) {
        Map<ResourceLocation, Integer> out = new LinkedHashMap<>();
        for (Active a : profile(stack).traits()) out.putIfAbsent(a.id(), a.tier());
        return out;
    }

    /** The tier of a trait on an item (its first instance), or 0. */
    public static int tier(ItemStack stack, ResourceLocation trait) {
        for (Active a : profile(stack).traits()) {
            if (a.id().equals(trait)) return a.tier();
        }
        return 0;
    }

    /** The traits an item has, with their tiers and every pack override applied. */
    public static List<Active> active(ItemStack stack) {
        return profile(stack).traits();
    }

    /** One trait on an item as resolved (its first instance), or null when the item does not have it. */
    public static @Nullable Active active(ItemStack stack, ResourceLocation trait) {
        for (Active a : profile(stack).traits()) {
            if (a.id().equals(trait)) return a;
        }
        return null;
    }

    /** Every effect of one type in the item's resolved tiers, in trait order. */
    public static List<Trait.Effect> effects(ItemStack stack, ResourceLocation type) {
        List<Trait.Effect> out = new ArrayList<>();
        for (Active a : profile(stack).traits()) {
            for (Trait.Effect e : a.effects().effects()) {
                if (type.equals(e.type())) out.add(e);
            }
        }
        return out;
    }

    /** The effects of one type on the hit's weapon whose conditions hold for that hit. */
    public static List<Trait.Effect> holding(Hit hit, ResourceLocation type) {
        List<Trait.Effect> out = new ArrayList<>();
        for (Trait.Effect e : effects(hit.weapon, type)) {
            if (e.test(hit)) out.add(e);
        }
        return out;
    }

    private static Profile resolve(Item item) {
        ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(item);
        Map<TraitKey, Integer> picked = new LinkedHashMap<>();
        boolean hide = false;
        List<ResourceLocation> types = new ArrayList<>();
        List<Modifier> mods = new ArrayList<>();
        Double damage = null;
        Double speed = null;
        List<Map.Entry<ResourceLocation, WeaponType>> typeList = new ArrayList<>(TYPES.entries().entrySet());
        typeList.sort(Comparator.<Map.Entry<ResourceLocation, WeaponType>>comparingInt(e -> e.getValue().priority()).thenComparing(Map.Entry::getKey));
        for (var e : typeList) {
            WeaponType t = e.getValue();
            if (!t.active() || t.skips(itemId, item) || !t.matches(item)) continue;
            types.add(e.getKey());
            picked.putAll(t.traits());
            if (t.hideTooltip() != null) hide = t.hideTooltip();
            if (t.damage() != null) damage = t.damage();
            if (t.speed() != null) speed = t.speed();
            int i = 0;
            for (WeaponType.Extra x : t.attributes()) {
                mods.add(new Modifier(ResourceLocation.fromNamespaceAndPath("fundamentum",
                    "weapon_type/" + e.getKey().getNamespace() + "/" + e.getKey().getPath() + "/" + i++), x));
            }
        }
        List<Map.Entry<ResourceLocation, TraitAssign>> assigns = new ArrayList<>(ASSIGN.entries().entrySet());
        assigns.sort(Comparator.<Map.Entry<ResourceLocation, TraitAssign>>comparingInt(e -> e.getValue().priority()).thenComparing(Map.Entry::getKey));
        for (var e : assigns) {
            TraitAssign a = e.getValue();
            if (!a.active() || !a.matches(item)) continue;
            if (a.replace()) picked.clear();
            a.remove().forEach(k -> TraitAssign.removeFrom(picked, k));
            picked.putAll(a.traits());
            if (a.hideTooltip() != null) hide = a.hideTooltip();
        }
        List<Active> active = new ArrayList<>();
        for (var e : picked.entrySet()) {
            ResourceLocation id = e.getKey().id();
            Trait trait = TRAITS.get(id);
            if (trait == null) {
                if (WARNED.add(id)) LOG.warn("trait {} on {} is not defined", id, itemId);
                continue;
            }
            if (trait.active()) active.add(new Active(id, trait, e.getValue(), e.getKey().instance()));
        }
        if (active.isEmpty() && types.isEmpty()) return Profile.EMPTY;
        return new Profile(List.copyOf(active), List.copyOf(types), damage, speed, List.copyOf(mods), hide);
    }

    // ---- events ----

    private static void attributes(ItemAttributeModifierEvent event) {
        ItemStack stack = event.getItemStack();
        Profile p = profile(stack);
        if (p.isEmpty()) return;
        if (!ItemStats.has(stack.getItem())) {
            if (p.damage() != null) {
                event.replaceModifier(Attributes.ATTACK_DAMAGE, new AttributeModifier(BASE_DAMAGE, p.damage() - 1.0,
                    AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND);
            }
            if (p.speed() != null) {
                event.replaceModifier(Attributes.ATTACK_SPEED, new AttributeModifier(BASE_SPEED, p.speed() - 4.0,
                    AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND);
            }
        }
        for (Modifier m : p.modifiers()) {
            WeaponType.Extra x = m.extra();
            event.replaceModifier(x.attribute(), new AttributeModifier(m.id(), x.amount(), x.op()), x.slot());
        }
        for (Active a : p.traits()) {
            int[] n = {0};
            String base = "trait/" + a.id().getNamespace() + "/" + a.id().getPath() + "/" + (a.instance().isEmpty() ? "" : a.instance() + "/");
            for (Trait.Effect e : a.effects().effects()) {
                safe(a, () -> e.bound().attributes((attr, amount, op, slot) -> event.replaceModifier(attr,
                    new AttributeModifier(ResourceLocation.fromNamespaceAndPath("fundamentum", base + n[0]++), amount, op), slot)));
            }
        }
    }

    /** The living attacker of a hit, whether it struck itself or with a projectile or thrown weapon. */
    private static @Nullable LivingEntity attacker(DamageSource source) {
        return source.getEntity() instanceof LivingEntity a && source.getDirectEntity() != null ? a : null;
    }

    /**
     * The item whose traits a hit runs: the weapon in hand for a melee hit, else the item that fired or threw the
     * projectile, or the item the projectile is. Empty when a projectile names no item.
     */
    private static ItemStack weapon(DamageSource source, LivingEntity attacker) {
        ItemStack w = source.getWeaponItem();
        Entity direct = source.getDirectEntity();
        if (direct != null && direct != attacker) {
            if (w != null && !w.isEmpty()) return w;
            return direct instanceof ItemSupplier s ? s.getItem() : ItemStack.EMPTY;
        }
        return w != null && !w.isEmpty() ? w : attacker.getMainHandItem();
    }

    /** A crit for a melee hit is the one the crit event marked; for an arrow it is a full draw. */
    private static boolean isCrit(DamageSource source, LivingEntity attacker, LivingEntity target) {
        Entity direct = source.getDirectEntity();
        if (direct != null && direct != attacker) {
            return direct instanceof AbstractArrow arrow && arrow.isCritArrow();
        }
        return critMarked(attacker, target);
    }

    private static boolean critMarked(LivingEntity attacker, LivingEntity target) {
        long[] mark = CRITS.get(attacker.getUUID());
        return mark != null && mark[0] == target.getId() && mark[1] == attacker.level().getGameTime();
    }

    /** Runs each effect whose conditions hold. */
    private static void each(Profile p, Hit hit, Consumer<TraitEffects.Bound> phase) {
        for (Active a : p.traits()) {
            for (Trait.Effect e : a.effects().effects()) {
                safe(a, () -> {
                    if (e.condition().test(hit)) phase.accept(e.bound());
                });
            }
        }
    }

    private static void safe(Active a, Runnable r) {
        try {
            r.run();
        } catch (RuntimeException ex) {
            if (WARNED.add(a.id())) LOG.warn("trait {} failed: {}", a.id(), ex.toString());
        }
    }

    private static void crit(CriticalHitEvent event) {
        if (!(event.getTarget() instanceof LivingEntity target)) return;
        LivingEntity player = event.getEntity();
        ItemStack stack = player.getMainHandItem();
        Profile p = profile(stack);
        if (!p.traits().isEmpty()) {
            Hit roll = new Hit(player, target, stack, null, event.isCriticalHit(), 0, null);
            each(p, roll, b -> b.critRoll(roll, event));
            if (event.isCriticalHit()) {
                Hit crit = new Hit(player, target, stack, null, true, 0, null);
                each(p, crit, b -> b.critDamage(crit, event));
            }
        }
        if (event.isCriticalHit()) {
            CRITS.put(player.getUUID(), new long[] {target.getId(), player.level().getGameTime()});
        } else {
            CRITS.remove(player.getUUID());
        }
    }

    private static void sweep(SweepAttackEvent event) {
        if (!(event.getTarget() instanceof LivingEntity target)) return;
        LivingEntity player = event.getEntity();
        ItemStack stack = player.getMainHandItem();
        Profile p = profile(stack);
        if (p.traits().isEmpty()) return;
        Hit hit = new Hit(player, target, stack, null, critMarked(player, target), 0, null);
        each(p, hit, b -> b.sweep(hit, event));
    }

    private static void incoming(LivingIncomingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        DamageSource source = event.getSource();
        LivingEntity attacker = attacker(source);
        if (attacker != null && attacker != victim) {
            ItemStack stack = weapon(source, attacker);
            Profile p = profile(stack);
            if (!p.traits().isEmpty()) {
                Hit hit = new Hit(attacker, victim, stack, source, isCrit(source, attacker, victim), event.getAmount(), event);
                each(p, hit, b -> b.damage(hit));
                if (hit.getDamage() != hit.base) event.setAmount(hit.getDamage());
            }
        }
        if (attacker != null && attacker != victim && source.getDirectEntity() == attacker) {
            ItemStack held = victim.getMainHandItem();
            Profile p = profile(held);
            if (!p.traits().isEmpty()) {
                Hit hit = new Hit(victim, attacker, held, source, false, event.getAmount(), event);
                each(p, hit, b -> b.defend(hit));
                if (hit.getDamage() != hit.base) event.setAmount(hit.getDamage());
            }
        }
    }

    private static void shield(LivingShieldBlockEvent event) {
        if (!event.getBlocked()) return;
        LivingEntity blocker = event.getEntity();
        DamageSource source = event.getDamageSource();
        LivingEntity attacker = attacker(source);
        if (attacker == null || attacker == blocker) return;
        ItemStack stack = weapon(source, attacker);
        Profile p = profile(stack);
        if (p.traits().isEmpty()) return;
        Hit hit = new Hit(attacker, blocker, stack, source, isCrit(source, attacker, blocker), event.getBlockedDamage(), null);
        each(p, hit, b -> b.shieldBlocked(hit));
    }

    private static void post(LivingDamageEvent.Post event) {
        LivingEntity victim = event.getEntity();
        DamageSource source = event.getSource();
        LivingEntity attacker = attacker(source);
        if (attacker == null || attacker == victim || event.getNewDamage() <= 0) return;
        ItemStack stack = weapon(source, attacker);
        Profile p = profile(stack);
        if (p.traits().isEmpty()) return;
        Hit hit = new Hit(attacker, victim, stack, source, isCrit(source, attacker, victim), event.getNewDamage(), null);
        each(p, hit, b -> b.post(hit));
    }
}
