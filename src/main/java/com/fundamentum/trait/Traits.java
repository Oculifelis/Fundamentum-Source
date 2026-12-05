package com.fundamentum.trait;

import com.fundamentum.data.DataTable;
import com.fundamentum.data.DataTables;
import com.fundamentum.item.ItemStats;
import com.fundamentum.port.FVanilla;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.ItemSupplier;
import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.AddPackFindersEvent;
import net.minecraftforge.event.ItemAttributeModifierEvent;
import net.minecraftforge.event.TagsUpdatedEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.living.ShieldBlockEvent;
import net.minecraftforge.event.entity.player.CriticalHitEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Data-driven weapon traits. Three synced tables: traits (what a trait does per tier), weapon types (a type tag with
 * traits and base stats) and trait assignments (traits added to or taken from items). An item's profile is resolved
 * once and cached until the tables or tags reload: weapon types first, then assignments, each by priority and file id.
 * A projectile or thrown hit runs the traits of the item that fired or threw it.
 * Any item in a weapon type's tag gets the full profile, whatever its class; stats go through the item attribute event.
 */
public final class Traits {
    private Traits() { }

    private static final Logger LOG = LoggerFactory.getLogger("fundamentum");
    /** Vanilla's own base attack modifier ids, so a type's stats replace an item's own. */
    private static final UUID BASE_DAMAGE = UUID.fromString("CB3F55D3-645C-4F38-A497-9C13A33DB5CF");
    private static final UUID BASE_SPEED = UUID.fromString("FA233E1C-4180-4865-B01B-BCCE9785ACA3");
    private static final Set<String> SPARTAN = Set.of("spartanweaponry", "spartan_weaponry_unofficial");

    private static final DeferredRegister<MobEffect> EFFECTS = DeferredRegister.create(Registries.MOB_EFFECT, "fundamentum");
    public static final RegistryObject<MobEffect> BLEED = EFFECTS.register("bleed", BleedEffect::new);

    public static final DataTable<Trait> TRAITS = DataTables
        .register(new ResourceLocation("fundamentum", "traits"), "fundamentum/traits", Trait::fromJson)
        .synced().onLoad(t -> clearCache());
    public static final DataTable<TraitAssign> ASSIGN = DataTables
        .register(new ResourceLocation("fundamentum", "trait_assign"), "fundamentum/trait_assign", TraitAssign::fromJson)
        .synced().onLoad(t -> clearCache());
    public static final DataTable<WeaponType> TYPES = DataTables
        .register(new ResourceLocation("fundamentum", "weapon_types"), "fundamentum/weapon_types", WeaponType::fromJson)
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

    public record Modifier(UUID id, WeaponType.Extra extra) { }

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
    /** Per projectile: the item that fired it (1.20.1 projectiles do not remember it themselves). */
    private static final Map<Entity, ItemStack> FIRED = Collections.synchronizedMap(new WeakHashMap<>());

    public static void init(IEventBus modBus) {
        EFFECTS.register(modBus);
        modBus.addListener(Traits::packs);
        MinecraftForge.EVENT_BUS.addListener((TagsUpdatedEvent e) -> clearCache());
        MinecraftForge.EVENT_BUS.addListener(Traits::attributes);
        MinecraftForge.EVENT_BUS.addListener(Traits::crit);
        MinecraftForge.EVENT_BUS.addListener(Traits::incoming);
        MinecraftForge.EVENT_BUS.addListener(Traits::shield);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, Traits::post);
        MinecraftForge.EVENT_BUS.addListener(Traits::fired);
    }

    /** True when a Spartan Weaponry mod is loaded, which turns on the built-in spartan_traits pack. */
    public static boolean spartanLoaded() {
        for (String id : SPARTAN) {
            if (FVanilla.modLoaded(id)) return true;
        }
        return false;
    }

    private static void packs(AddPackFindersEvent event) {
        if (event.getPackType() != PackType.SERVER_DATA || !spartanLoaded()) return;
        var path = ModList.get().getModFileById("fundamentum").getFile().findResource("packs/spartan_traits");
        Pack pack = Pack.readMetaAndCreate("mod/fundamentum:packs/spartan_traits", Component.translatable("pack.fundamentum.spartan_traits"),
            false, name -> new PathPackResources(name, path, true), PackType.SERVER_DATA, Pack.Position.TOP, PackSource.BUILT_IN);
        if (pack != null) event.addRepositorySource(add -> add.accept(pack));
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

    /**
     * Records the item a projectile was fired from, so its hits run that item's traits. Arrows that join the level
     * with a living owner are recorded by themselves; a mod that fires its own projectile can call this.
     */
    public static void firedFrom(Entity projectile, ItemStack weapon) {
        FIRED.put(projectile, weapon.copy());
    }

    private static void fired(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || event.loadedFromDisk()) return;
        if (!(event.getEntity() instanceof AbstractArrow arrow) || arrow instanceof ThrownTrident || FIRED.containsKey(arrow)) return;
        if (!(arrow.getOwner() instanceof LivingEntity owner)) return;
        ItemStack w = owner.getUseItem();
        if (!(w.getItem() instanceof ProjectileWeaponItem)) w = owner.getMainHandItem();
        if (!(w.getItem() instanceof ProjectileWeaponItem)) w = owner.getOffhandItem();
        if (w.getItem() instanceof ProjectileWeaponItem) firedFrom(arrow, w);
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
                mods.add(new Modifier(uuid("fundamentum:weapon_type/" + e.getKey().getNamespace() + "/" + e.getKey().getPath() + "/" + i++), x));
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

    /** The modifier UUID for an id string ({@code fundamentum:trait/<ns>/<path>/<n>} and the like). */
    public static UUID uuid(String id) {
        return UUID.nameUUIDFromBytes(id.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    // ---- events ----

    private static void attributes(ItemAttributeModifierEvent event) {
        ItemStack stack = event.getItemStack();
        Profile p = profile(stack);
        if (p.isEmpty()) return;
        EquipmentSlot slot = event.getSlotType();
        if (slot == EquipmentSlot.MAINHAND && !ItemStats.has(stack.getItem())) {
            if (p.damage() != null) {
                replace(event, Attributes.ATTACK_DAMAGE, new AttributeModifier(BASE_DAMAGE, "Weapon modifier", p.damage() - 1.0,
                    AttributeModifier.Operation.ADDITION));
            }
            if (p.speed() != null) {
                replace(event, Attributes.ATTACK_SPEED, new AttributeModifier(BASE_SPEED, "Weapon modifier", p.speed() - 4.0,
                    AttributeModifier.Operation.ADDITION));
            }
        }
        for (Modifier m : p.modifiers()) {
            WeaponType.Extra x = m.extra();
            if (x.slot().contains(slot)) {
                replace(event, x.attribute().value(), new AttributeModifier(m.id(), "Weapon type", x.amount(), x.op()));
            }
        }
        for (Active a : p.traits()) {
            int[] n = {0};
            String base = "fundamentum:trait/" + a.id().getNamespace() + "/" + a.id().getPath() + "/" + (a.instance().isEmpty() ? "" : a.instance() + "/");
            for (Trait.Effect e : a.effects().effects()) {
                safe(a, () -> e.bound().attributes((attr, amount, op, slots) -> {
                    String id = base + n[0]++;
                    if (slots.contains(slot)) replace(event, attr, new AttributeModifier(uuid(id), id, amount, op));
                }));
            }
        }
    }

    private static void replace(ItemAttributeModifierEvent event, Attribute attribute, AttributeModifier modifier) {
        for (AttributeModifier old : List.copyOf(event.getModifiers().get(attribute))) {
            if (old.getId().equals(modifier.getId())) event.removeModifier(attribute, old);
        }
        event.addModifier(attribute, modifier);
    }

    /** The living attacker of a hit, whether it struck itself or with a projectile or thrown weapon. */
    private static @Nullable LivingEntity attacker(DamageSource source) {
        return source.getEntity() instanceof LivingEntity a && source.getDirectEntity() != null ? a : null;
    }

    /**
     * The item whose traits a hit runs: the main hand for a melee hit, else the item that fired or threw the projectile,
     * or the item the projectile is. Empty when a projectile names no item.
     */
    private static ItemStack weapon(DamageSource source, LivingEntity attacker) {
        Entity direct = source.getDirectEntity();
        if (direct == null || direct == attacker) return attacker.getMainHandItem();
        ItemStack fired = FIRED.get(direct);
        if (fired != null) return fired;
        if (direct instanceof com.fundamentum.thrown.ThrownWeapon thrown) return thrown.getItem();
        if (direct instanceof com.fundamentum.spear.ThrownSpear spear) return spear.getItem();
        if (direct instanceof ThrownTrident trident) return ((com.fundamentum.mixin.ThrownTridentAccessor) trident).fundamentum$tridentItem();
        return direct instanceof ItemSupplier s ? s.getItem() : ItemStack.EMPTY;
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
            Hit roll = new Hit(player, target, stack, null, TraitEffects.isCrit(event), 0, null);
            each(p, roll, b -> b.critRoll(roll, event));
            if (TraitEffects.isCrit(event)) {
                Hit crit = new Hit(player, target, stack, null, true, 0, null);
                each(p, crit, b -> b.critDamage(crit, event));
            }
        }
        if (TraitEffects.isCrit(event)) {
            CRITS.put(player.getUUID(), new long[] {target.getId(), player.level().getGameTime()});
        } else {
            CRITS.remove(player.getUUID());
        }
    }

    /**
     * Called from the Player.attack mixin where vanilla asks whether the held item can sweep; vanilla asks only on a
     * full-strength, grounded, non-sprinting, non-crit swing. True when vanilla already sweeps or a trait's sweep
     * effect whose conditions hold says so.
     */
    public static boolean sweeps(Player player, @Nullable net.minecraft.world.entity.Entity target, ItemStack stack, boolean original) {
        if (original) return true;
        Profile p = profile(stack);
        if (p.traits().isEmpty() || !(target instanceof LivingEntity living)) return false;
        Hit hit = new Hit(player, living, stack, null, false, 0, null);
        boolean[] out = {false};
        each(p, hit, b -> {
            if (b.sweep(hit)) out[0] = true;
        });
        return out[0];
    }

    /** The sweeping damage ratio the held item's traits add (1.20.1 has no attribute for it). */
    public static float sweepRatio(ItemStack stack) {
        Profile p = profile(stack);
        float[] sum = {0};
        for (Active a : p.traits()) {
            for (Trait.Effect e : a.effects().effects()) {
                safe(a, () -> sum[0] += e.bound().sweepRatio());
            }
        }
        return sum[0];
    }

    private static void incoming(LivingHurtEvent event) {
        LivingEntity victim = event.getEntity();
        DamageSource source = event.getSource();
        LivingEntity attacker = attacker(source);
        if (attacker == null || attacker == victim) return;
        ItemStack stack = weapon(source, attacker);
        Profile p = profile(stack);
        if (!p.traits().isEmpty()) {
            Hit hit = new Hit(attacker, victim, stack, source, isCrit(source, attacker, victim), event.getAmount(), event);
            each(p, hit, b -> b.damage(hit));
            float amount = hit.getDamage();
            if (!hit.armour.isEmpty() && !source.is(DamageTypeTags.BYPASSES_ARMOR)) amount = pierce(victim, amount, hit.armour);
            if (amount != hit.base) event.setAmount(amount);
            if (hit.iframes >= 0) victim.invulnerableTime = hit.iframes;
        }
        if (source.getDirectEntity() != attacker) return;
        ItemStack held = victim.getMainHandItem();
        Profile d = profile(held);
        if (!d.traits().isEmpty()) {
            Hit hit = new Hit(victim, attacker, held, source, false, event.getAmount(), event);
            each(d, hit, b -> b.defend(hit));
            if (hit.getDamage() != hit.base) event.setAmount(hit.getDamage());
        }
    }

    /**
     * 1.20.1 has no armour reduction hook, so the incoming amount is raised until vanilla's armour leaves what the
     * changed reduction would have left.
     */
    static float pierce(LivingEntity victim, float damage, List<Hit.ArmourFn> fns) {
        float armor = victim.getArmorValue();
        float tough = (float) victim.getAttributeValue(Attributes.ARMOR_TOUGHNESS);
        if (damage <= 0 || armor <= 0) return damage;
        float reduction = damage - CombatRules.getDamageAfterAbsorb(damage, armor, tough);
        for (Hit.ArmourFn fn : fns) reduction = fn.modify(damage, reduction);
        float want = Math.max(0, Math.min(damage, damage - reduction));
        float lo = want;
        float hi = want * 5 + 1;
        for (int i = 0; i < 40; i++) {
            float mid = (lo + hi) / 2;
            if (CombatRules.getDamageAfterAbsorb(mid, armor, tough) < want) lo = mid;
            else hi = mid;
        }
        return hi;
    }

    private static void shield(ShieldBlockEvent event) {
        if (event.isCanceled()) return;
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

    private static void post(LivingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        DamageSource source = event.getSource();
        LivingEntity attacker = attacker(source);
        if (attacker == null || attacker == victim || event.getAmount() <= 0) return;
        ItemStack stack = weapon(source, attacker);
        Profile p = profile(stack);
        if (p.traits().isEmpty()) return;
        Hit hit = new Hit(attacker, victim, stack, source, isCrit(source, attacker, victim), event.getAmount(), null);
        each(p, hit, b -> b.post(hit));
    }
}
