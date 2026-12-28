package com.fundamentum.gauntlet;

import com.fundamentum.enchant.FEnchantments;
import com.fundamentum.enchant.WeaponHook;

import com.fundamentum.config.Timers;
import com.fundamentum.port.FLife;
import com.fundamentum.compat.BetterCombat;
import com.fundamentum.compat.MeleeDriver;
import com.fundamentum.data.DataTable;
import com.fundamentum.data.DataTables;
import com.fundamentum.damage.DamageClasses;
import com.fundamentum.pose.Poses;
import com.fundamentum.weapon.ClaimCheck;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Gauntlets: a melee weapon type that punches in combos. Each landed, charged punch (attack strength at least 80%)
 * moves the combo one step; a pause longer than the combo window starts it over, and the last punch of the combo is the
 * finisher, which deals extra damage and can add effects, fire, an area hit, a colored burst, knockback, pull, lift and
 * code. A gauntlet sets the player's attack speed to its punch rate while held. With "dual_wield" and a gauntlet in each
 * hand, the punches alternate hands, and a finisher thrown by the off hand uses the off-hand gauntlet's finisher.
 * <p>
 * Gauntlets go in {@code #fundamentum:gauntlets}. A gauntlet also in a damage class item tag, say
 * {@code #fundamentum:class/mage} for a magic gauntlet, punches as that class instead of melee. Stats are data, in
 * {@code data/<namespace>/fundamentum/gauntlets/<name>.json}, keyed by "item" (default: the file id); every field is
 * listed in docs/GAUNTLETS.md:
 * <pre>{"item": "mymod:iron_knuckles", "combo_length": 3, "combo_window": 20, "punch_rate": 2.5, "dual_wield": false,
 *  "finisher": {"damage_multiplier": 2.0, "bonus_damage": 1, "knockback": 0.8,
 *    "effects": [{"id": "minecraft:slowness", "duration": 60, "amplifier": 0}], "burst_color": "29F3FF"}}</pre>
 * Code registers with {@code Gauntlets.register(item or item id, GauntletDefinition)}, which can carry a
 * {@link FinisherHook}, a {@link StepHook} and a {@link PunchVeto}; a data file for the same item overrides the stats and
 * keeps the code. Named finisher actions ({@link #registerAction}) let data call a mod's own statuses. Each punch sends
 * the pose cue {@code gauntlet_combo_<n>} and the finisher {@code gauntlet_finisher} (see Poses).
 * <p>
 * With Better Combat loaded (see {@link BetterCombat}), Better Combat owns the left click: the combo, its timing, the
 * off-hand punches and the animations come from the {@code fundamentum:gauntlet} weapon attributes (an item file
 * {@code data/<namespace>/weapon_attributes/<item>.json} with {@code {"parent": "fundamentum:gauntlet"}}, or its own
 * attacks list), and this class only keeps the punch rate and the damage class. The finisher is then the last attack
 * of the preset (its "damage_multiplier"); the rest of the finisher and the hooks apply only without Better Combat.
 */
public final class Gauntlets {
    public static final TagKey<Item> GAUNTLETS = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("fundamentum", "gauntlets"));

    /** Runs when a finisher lands, after its damage. */
    @FunctionalInterface
    public interface FinisherHook {
        void finish(Player puncher, LivingEntity target, ItemStack gauntlet, GauntletDefinition def);
    }

    /** Runs for every counted punch, as it is thrown: {@code step} is its place in the combo (the finisher is the last). */
    @FunctionalInterface
    public interface StepHook {
        void step(int step, Player puncher, ItemStack gauntlet, LivingEntity target);
    }

    /**
     * Asked before a punch is counted, with the step it would reach. False lets the punch land as a plain hit: the combo
     * does not move, and no step hook, cue or finisher runs for it.
     */
    @FunctionalInterface
    public interface PunchVeto {
        boolean allow(int step, Player puncher, ItemStack gauntlet, LivingEntity target);
    }

    /** A named finisher action a data file can call (its "actions" list), for statuses that are not mob effects. */
    @FunctionalInterface
    public interface FinisherAction {
        void run(Player puncher, LivingEntity target, ItemStack gauntlet, JsonObject params);
    }

    /** How a finisher treats a punch a mod marked as charged ({@link #markCharged}). */
    public enum ChargedRule {
        /** Everything applies, the finisher multiplier on top of the charge. */
        FULL,
        /** No finisher multiplier or bonus damage; effects and the rest still apply. */
        NO_BONUS,
        /** The punch is no finisher at all; the combo still starts over after it. */
        SKIP;

        static ChargedRule parse(String s) {
            return switch (s.toLowerCase(Locale.ROOT)) {
                case "no_bonus" -> NO_BONUS;
                case "skip" -> SKIP;
                default -> FULL;
            };
        }
    }

    /**
     * One effect a finisher gives. With "stack", a target that already has the effect goes up by amplifier + 1 levels
     * (to "max_amplifier") and keeps the longer duration, instead of being set to this level.
     */
    public record EffectSpec(ResourceLocation id, int duration, int amplifier, boolean stack, int maxAmplifier) {
        static @Nullable EffectSpec fromJson(JsonElement json) {
            if (json.isJsonPrimitive()) {
                return new EffectSpec(ResourceLocation.parse(json.getAsString()), 60, 0, false, 9);
            }
            JsonObject o = json.getAsJsonObject();
            String id = o.has("id") ? o.get("id").getAsString() : o.has("effect") ? o.get("effect").getAsString() : null;
            if (id == null) {
                return null;
            }
            return new EffectSpec(ResourceLocation.parse(id),
                o.has("duration") ? Math.max(1, o.get("duration").getAsInt()) : 60,
                o.has("amplifier") ? Math.max(0, o.get("amplifier").getAsInt()) : 0,
                o.has("stack") && o.get("stack").getAsBoolean(),
                o.has("max_amplifier") ? Math.max(0, o.get("max_amplifier").getAsInt()) : 9);
        }

        static List<EffectSpec> list(JsonObject json, String field) {
            List<EffectSpec> out = new ArrayList<>();
            if (json.has(field)) {
                for (JsonElement e : json.getAsJsonArray(field)) {
                    EffectSpec s = fromJson(e);
                    if (s != null) {
                        out.add(s);
                    }
                }
            }
            return List.copyOf(out);
        }
    }

    /** A named action and the JSON object it was written in (its own fields are the action's to read). */
    public record ActionSpec(ResourceLocation id, JsonObject params) {
        static List<ActionSpec> list(JsonObject json) {
            List<ActionSpec> out = new ArrayList<>();
            if (json.has("actions")) {
                for (JsonElement e : json.getAsJsonArray("actions")) {
                    if (e.isJsonPrimitive()) {
                        out.add(new ActionSpec(ResourceLocation.parse(e.getAsString()), new JsonObject()));
                    } else if (e.getAsJsonObject().has("id")) {
                        out.add(new ActionSpec(ResourceLocation.parse(e.getAsJsonObject().get("id").getAsString()), e.getAsJsonObject()));
                    }
                }
            }
            return List.copyOf(out);
        }
    }

    /**
     * What the last punch of a combo adds. "effect" with its duration and amplifier is the older single-effect form; it
     * joins "effects". {@code burstColor} is an RGB color, or -1 for no burst.
     */
    public record Finisher(double damageMultiplier, @Nullable ResourceLocation effect, int effectDuration, int effectAmplifier, double knockback,
                           double bonusDamage, List<EffectSpec> effects, List<EffectSpec> selfEffects, List<ActionSpec> actions,
                           double igniteSeconds, double lift, double pull, double areaRadius, double areaDamageFraction,
                           boolean areaEffects, int burstColor, int burstCount, ChargedRule charged) {
        public static final Finisher DEFAULT = new Finisher(1.5, null, 0, 0, 0.5);

        public Finisher(double damageMultiplier, @Nullable ResourceLocation effect, int effectDuration, int effectAmplifier, double knockback) {
            this(damageMultiplier, effect, effectDuration, effectAmplifier, knockback, 0, List.of(), List.of(), List.of(), 0, 0, 0, 0, 0,
                false, -1, 0, ChargedRule.FULL);
        }

        /** The single "effect" (if any) followed by "effects". */
        public List<EffectSpec> allEffects() {
            if (effect == null) {
                return effects;
            }
            List<EffectSpec> all = new ArrayList<>(effects.size() + 1);
            all.add(new EffectSpec(effect, Math.max(1, effectDuration), Math.max(0, effectAmplifier), false, 9));
            all.addAll(effects);
            return all;
        }

        public static Finisher fromJson(JsonObject json) {
            return new Finisher(json.has("damage_multiplier") ? json.get("damage_multiplier").getAsDouble() : DEFAULT.damageMultiplier,
                json.has("effect") ? ResourceLocation.parse(json.get("effect").getAsString()) : null,
                json.has("effect_duration") ? json.get("effect_duration").getAsInt() : 60,
                json.has("effect_amplifier") ? json.get("effect_amplifier").getAsInt() : 0,
                json.has("knockback") ? json.get("knockback").getAsDouble() : DEFAULT.knockback,
                json.has("bonus_damage") ? json.get("bonus_damage").getAsDouble() : 0,
                EffectSpec.list(json, "effects"), EffectSpec.list(json, "self_effects"), ActionSpec.list(json),
                json.has("ignite_seconds") ? Math.max(0, json.get("ignite_seconds").getAsDouble()) : 0,
                json.has("lift") ? Math.max(0, json.get("lift").getAsDouble()) : 0,
                json.has("pull") ? Math.max(0, json.get("pull").getAsDouble()) : 0,
                json.has("area_radius") ? Math.max(0, Math.min(16, json.get("area_radius").getAsDouble())) : 0,
                json.has("area_damage_fraction") ? Math.max(0, json.get("area_damage_fraction").getAsDouble()) : 0.5,
                json.has("area_effects") && json.get("area_effects").getAsBoolean(),
                json.has("burst_color") ? color(json.get("burst_color")) : -1,
                json.has("burst_count") ? Math.max(0, Math.min(200, json.get("burst_count").getAsInt())) : 16,
                json.has("charged") ? ChargedRule.parse(json.get("charged").getAsString()) : ChargedRule.FULL);
        }

        private static int color(JsonElement e) {
            if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber()) {
                return e.getAsInt() & 0xFFFFFF;
            }
            String s = e.getAsString().trim();
            if (s.startsWith("#")) {
                s = s.substring(1);
            } else if (s.startsWith("0x") || s.startsWith("0X")) {
                s = s.substring(2);
            }
            return Integer.parseInt(s, 16) & 0xFFFFFF;
        }
    }

    /** One gauntlet's definition. */
    public record GauntletDefinition(int comboLength, int comboWindow, double punchRate, Finisher finisher, boolean dualWield,
                                     @Nullable FinisherHook hook, @Nullable StepHook stepHook, @Nullable PunchVeto veto) {
        public GauntletDefinition(int comboLength, int comboWindow, double punchRate, Finisher finisher, boolean dualWield) {
            this(comboLength, comboWindow, punchRate, finisher, dualWield, null, null, null);
        }

        public GauntletDefinition(int comboLength, int comboWindow, double punchRate, Finisher finisher, boolean dualWield,
                                  @Nullable FinisherHook hook) {
            this(comboLength, comboWindow, punchRate, finisher, dualWield, hook, null, null);
        }

        public GauntletDefinition withHook(@Nullable FinisherHook h) {
            return new GauntletDefinition(comboLength, comboWindow, punchRate, finisher, dualWield, h, stepHook, veto);
        }

        public GauntletDefinition withStepHook(@Nullable StepHook h) {
            return new GauntletDefinition(comboLength, comboWindow, punchRate, finisher, dualWield, hook, h, veto);
        }

        public GauntletDefinition withVeto(@Nullable PunchVeto v) {
            return new GauntletDefinition(comboLength, comboWindow, punchRate, finisher, dualWield, hook, stepHook, v);
        }

        /** This definition with the code of {@code code} wherever it has none of its own. */
        GauntletDefinition withCodeOf(GauntletDefinition code) {
            return new GauntletDefinition(comboLength, comboWindow, punchRate, finisher, dualWield,
                hook != null ? hook : code.hook, stepHook != null ? stepHook : code.stepHook, veto != null ? veto : code.veto);
        }

        static GauntletDefinition fromJson(JsonObject json) {
            return new GauntletDefinition(json.has("combo_length") ? Math.max(1, json.get("combo_length").getAsInt()) : 3,
                json.has("combo_window") ? Math.max(1, json.get("combo_window").getAsInt()) : 20,
                json.has("punch_rate") ? Math.max(0, json.get("punch_rate").getAsDouble()) : 0,
                json.has("finisher") ? Finisher.fromJson(json.getAsJsonObject("finisher")) : Finisher.DEFAULT,
                json.has("dual_wield") && json.get("dual_wield").getAsBoolean());
        }
    }

    public static final DataTable<GauntletDefinition> GAUNTLET_DATA = DataTables
        .register(ResourceLocation.fromNamespaceAndPath("fundamentum", "gauntlets"), "fundamentum/gauntlets", GauntletDefinition::fromJson)
        .keyField("item");

    private static final Map<Item, GauntletDefinition> CODE = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, GauntletDefinition> CODE_BY_ID = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, FinisherAction> ACTIONS = new ConcurrentHashMap<>();
    private static final Map<UUID, Puncher> PUNCHERS = new ConcurrentHashMap<>();
    private static final Queue<Motion> MOTIONS = new ConcurrentLinkedQueue<>();
    private static final ResourceLocation PUNCH_RATE = ResourceLocation.fromNamespaceAndPath("fundamentum", "gauntlet_punch_rate");

    /** One player's combo and the punch now landing. */
    private static final class Puncher {
        final ComboCounter combo = new ComboCounter();
        @Nullable Item item;
        @Nullable LivingEntity target;
        boolean finisher;
        boolean charged;
        long chargedAt = Long.MIN_VALUE;
        float amount;
        InteractionHand hand = InteractionHand.MAIN_HAND;
    }

    /** A pull or lift, applied at the end of the tick so the hit's own knockback does not undo it. */
    private record Motion(LivingEntity target, Player puncher, double lift, double pull) {}

    public static void register(Item item, GauntletDefinition def) {
        com.fundamentum.system.Systems.use(com.fundamentum.system.Systems.enchantments("gauntlets"));
        CODE.put(item, def);
    }

    /** Makes the item with this id a gauntlet (usable before items are registered, e.g. during mod construction). */
    public static void register(ResourceLocation item, GauntletDefinition def) {
        com.fundamentum.system.Systems.use(com.fundamentum.system.Systems.enchantments("gauntlets"));
        CODE_BY_ID.put(item, def);
    }

    /** Names a finisher action for data files ("actions": [{"id": "<id>", ...}]). */
    public static void registerAction(ResourceLocation id, FinisherAction action) {
        ACTIONS.put(id, action);
    }

    /** The finisher action registered under {@code id}, or empty. */
    public static java.util.Optional<FinisherAction> action(ResourceLocation id) {
        return ActionLookup.find(ACTIONS, id);
    }

    /** Every registered finisher action by id: a live, read-only view. */
    public static Map<ResourceLocation, FinisherAction> actions() {
        return ActionLookup.view(ACTIONS);
    }

    /**
     * Marks the punch now being thrown by {@code player} as a charged punch, so the finisher's "charged" rule applies to
     * it. Call it in the same tick, before the punch's damage is worked out (from a {@link StepHook}, or an attack event).
     */
    public static void markCharged(Player player) {
        PUNCHERS.computeIfAbsent(player.getUUID(), k -> new Puncher()).chargedAt = player.level().getGameTime();
    }

    /** The definition for a gauntlet, or null. */
    public static @Nullable GauntletDefinition def(ItemStack stack) {
        if (stack.isEmpty()) {
            return null;
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        GauntletDefinition code = CODE.get(stack.getItem());
        if (code == null) {
            code = CODE_BY_ID.get(id);
        }
        GauntletDefinition data = GAUNTLET_DATA.get(id);
        if (data == null) {
            return code != null ? code : stack.is(GAUNTLETS) ? new GauntletDefinition(3, 20, 0, Finisher.DEFAULT, false) : null;
        }
        return code != null ? data.withCodeOf(code) : data;
    }

    /** The step a player's combo stands at (0 before a punch). */
    public static int step(Player player) {
        Puncher p = PUNCHERS.get(player.getUUID());
        return p == null ? 0 : p.combo.step();
    }

    /** The gauntlet type as Better Combat sees it: Better Combat plays the left click when loaded. */
    public static final BetterCombat.WeaponType BETTER_COMBAT = BetterCombat.register("gauntlet", GAUNTLETS,
        ResourceLocation.fromNamespaceAndPath("fundamentum", "gauntlet"), BetterCombat.LeftClick.BETTER_COMBAT);

    static {
        // A data file or register() makes any item a gauntlet, in the tag or not.
        BetterCombat.members(BETTER_COMBAT, stack -> def(stack) != null);
    }

    // ------------------------------------------------------------------------------------------------ punches
    private static void attack(AttackEntityEvent e) {
        if (ClaimCheck.asking()) {
            return;
        }
        Player player = e.getEntity();
        if (player.level().isClientSide() || !(e.getTarget() instanceof LivingEntity target)) {
            return;
        }
        ItemStack main = player.getMainHandItem();
        GauntletDefinition def = def(main);
        Puncher p = PUNCHERS.computeIfAbsent(player.getUUID(), k -> new Puncher());
        if (def == null || !MeleeDriver.fallback(main)) {
            // Not a gauntlet, or Better Combat plays the combo from the weapon attributes: count nothing here.
            p.combo.reset();
            p.target = null;
            return;
        }
        if (p.item != main.getItem() || player.getAttackStrengthScale(0.5F) < 0.8F) {
            p.combo.reset();
            p.item = main.getItem();
            p.target = null;
            if (player.getAttackStrengthScale(0.5F) < 0.8F) {
                return;
            }
        }
        long now = player.level().getGameTime();
        if (def.veto() != null && !def.veto().allow(p.combo.peek(now, def.comboWindow(), def.comboLength()), player, main, target)) {
            p.target = null;
            p.finisher = false;
            return;
        }
        int step = p.combo.punch(now, def.comboWindow(), def.comboLength());
        boolean offHand = def.dualWield() && def(player.getOffhandItem()) != null && step % 2 == 0;
        p.hand = offHand ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        p.target = target;
        p.finisher = p.combo.finisher(def.comboLength());
        if (offHand) {
            player.swing(InteractionHand.OFF_HAND, true);
        }
        if (def.stepHook() != null) {
            def.stepHook().step(step, player, gauntlet(player, p), target);
        }
        Poses.cue(player, p.finisher ? "gauntlet_finisher" : "gauntlet_combo_" + step);
    }

    private static @Nullable Puncher landing(DamageSource source, LivingEntity victim) {
        if (!(source.getEntity() instanceof Player player) || !source.isDirect()) {
            return null;
        }
        Puncher p = PUNCHERS.get(player.getUUID());
        return p != null && p.target == victim ? p : null;
    }

    private static ItemStack gauntlet(Player player, Puncher p) {
        return p.hand == InteractionHand.OFF_HAND ? player.getOffhandItem() : player.getMainHandItem();
    }

    private static void incoming(LivingIncomingDamageEvent e) {
        if (!(e.getSource().getEntity() instanceof Player player) || !e.getSource().isDirect()) {
            return;
        }
        // Any direct punch gets the damage class (also Better Combat's); only our own combo has a finisher to add.
        Puncher p = landing(e.getSource(), e.getEntity());
        ItemStack stack = p != null ? gauntlet(player, p) : player.getMainHandItem();
        GauntletDefinition def = def(stack);
        if (def == null) {
            return;
        }
        float amount = e.getAmount();
        // A gauntlet in a damage class item tag punches as that class: swap the damage type's class stats for its.
        double tagged = 1;
        boolean any = false;
        for (DamageClasses.DamageClass c : DamageClasses.all()) {
            if (stack.is(c.weapons()) && c != DamageClasses.MELEE) {
                tagged *= player.getAttributeValue(c.damage());
                any = true;
            }
        }
        if (any) {
            double current = DamageClasses.multiplier(player, e.getSource());
            amount = (float) (amount * tagged / (current == 0 ? 1 : current));
        }
        if (p != null && p.finisher) {
            Finisher f = def.finisher();
            p.charged = p.chargedAt == player.level().getGameTime();
            if (p.charged && f.charged() == ChargedRule.SKIP) {
                p.finisher = false;
            } else if (!p.charged || f.charged() == ChargedRule.FULL) {
                amount = (float) (amount * f.damageMultiplier() + f.bonusDamage());
            }
        }
        if (p != null && player.level() instanceof ServerLevel level) {
            WeaponHook hook = FEnchantments.fireHit(new WeaponHook("on_combo", level, player, stack, e.getEntity()).damage(amount)
                .count(p.combo.step()));
            amount = hook.damage;
            ClaimCheck.whenAccepted(e, hook::landed);
        }
        if (p != null) {
            p.amount = amount;
        }
        e.setAmount(amount);
    }

    private static void landed(LivingDamageEvent.Post e) {
        Puncher p = landing(e.getSource(), e.getEntity());
        if (p == null) {
            return;
        }
        Player player = (Player) e.getSource().getEntity();
        boolean finisher = p.finisher;
        p.target = null;
        p.finisher = false;
        p.charged = false;
        p.chargedAt = Long.MIN_VALUE;
        if (!finisher) {
            return;
        }
        ItemStack stack = gauntlet(player, p);
        GauntletDefinition def = def(stack);
        if (def == null) {
            return;
        }
        LivingEntity target = e.getEntity();
        Finisher f = def.finisher();
        if (target.isAlive()) {
            strike(player, target, stack, f);
        }
        for (EffectSpec s : f.selfEffects()) {
            give(player, s, player);
        }
        if (f.knockback() > 0 && f.pull() <= 0) {
            target.knockback(f.knockback(), Math.sin(player.getYRot() * Math.PI / 180.0), -Math.cos(player.getYRot() * Math.PI / 180.0));
        }
        if (f.lift() > 0 || f.pull() > 0) {
            MOTIONS.add(new Motion(target, player, f.lift(), f.pull()));
        }
        if (f.areaRadius() > 0 && player.level() instanceof ServerLevel level) {
            area(level, player, target, stack, f, p.amount);
        }
        if (f.burstColor() >= 0 && f.burstCount() > 0 && player.level() instanceof ServerLevel level) {
            level.sendParticles(new DustParticleOptions(Vec3.fromRGB24(f.burstColor()).toVector3f(), 1.2F), target.getX(), target.getY() + target.getBbHeight() * 0.5,
                target.getZ(), f.burstCount(), 0.35, 0.35, 0.35, 0.05);
        }
        if (def.hook() != null) {
            def.hook().finish(player, target, stack, def);
        }
    }

    /** The finisher's effects, fire and actions on one target. */
    private static void strike(Player player, LivingEntity target, ItemStack stack, Finisher f) {
        for (EffectSpec s : f.allEffects()) {
            give(target, s, player);
        }
        if (f.igniteSeconds() > 0) {
            target.igniteForSeconds((float) f.igniteSeconds());
        }
        for (ActionSpec a : f.actions()) {
            FinisherAction action = ACTIONS.get(a.id());
            if (action != null && target.isAlive()) {
                action.run(player, target, stack, a.params());
            }
        }
    }

    private static void area(ServerLevel level, Player player, LivingEntity target, ItemStack stack, Finisher f, float dealt) {
        double r = f.areaRadius();
        float amount = (float) (dealt * f.areaDamageFraction());
        for (LivingEntity other : level.getEntitiesOfClass(LivingEntity.class, target.getBoundingBox().inflate(r))) {
            if (other == player || other == target || !other.isAlive() || other.distanceToSqr(target) > r * r
                || other.isAlliedTo(player) || other instanceof OwnableEntity o && o.getOwner() == player
                || other instanceof Player op && !player.canHarmPlayer(op) || !ClaimCheck.mayHit(player, other)) {
                continue;
            }
            if (amount <= 0 && !f.areaEffects()) {
                continue;
            }
            ClaimCheck.Answer answer = amount > 0 ? ClaimCheck.strike(other, player.damageSources().playerAttack(player), amount, () -> { })
                : ClaimCheck.touch(player, other, () -> { });
            if (answer.allowed() && f.areaEffects() && other.isAlive()) {
                strike(player, other, stack, f);
            }
        }
    }

    /** Gives one effect; a stacking effect adds levels on top of what the entity already has. */
    private static void give(LivingEntity who, EffectSpec s, @Nullable Player source) {
        Holder<MobEffect> effect = BuiltInRegistries.MOB_EFFECT.getHolder(s.id()).orElse(null);
        if (effect == null) {
            return;
        }
        int amplifier = s.amplifier();
        int duration = s.duration();
        MobEffectInstance had = who.getEffect(effect);
        if (s.stack() && had != null) {
            amplifier = Math.min(s.maxAmplifier(), had.getAmplifier() + 1 + s.amplifier());
            duration = Math.max(duration, had.getDuration());
            who.removeEffect(effect);
        }
        who.addEffect(new MobEffectInstance(effect, duration, amplifier), source);
    }

    private static void moveAll() {
        Motion m;
        while ((m = MOTIONS.poll()) != null) {
            LivingEntity t = m.target();
            if (!t.isAlive()) {
                continue;
            }
            double keep = 1.0 - Math.max(0, Math.min(1, t.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE)));
            Vec3 v = t.getDeltaMovement();
            double vx = v.x, vy = v.y, vz = v.z;
            if (m.pull() > 0) {
                double dx = m.puncher().getX() - t.getX(), dz = m.puncher().getZ() - t.getZ();
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d > 1.0E-4) {
                    vx = dx / d * m.pull() * keep;
                    vz = dz / d * m.pull() * keep;
                }
            }
            if (m.lift() > 0) {
                vy = Math.max(vy, m.lift() * keep);
            }
            t.setDeltaMovement(vx, vy, vz);
            t.hurtMarked = true;
        }
    }

    /**
     * Keeps the attack speed at the held gauntlet's punch rate. Runs when the player's held items change, with a slow
     * safety net ({@code gauntlets_recheck_seconds} in the {@code fundamentum:performance} config).
     */
    private static void apply(ServerPlayer player) {
        AttributeInstance speed = player.getAttribute(Attributes.ATTACK_SPEED);
        if (speed == null) {
            return;
        }
        GauntletDefinition def = def(player.getMainHandItem());
        boolean had = speed.getModifier(PUNCH_RATE) != null;
        double before = had ? speed.getModifier(PUNCH_RATE).amount() : 0;
        if (had) {
            speed.removeModifier(PUNCH_RATE);
        }
        if (def != null && def.punchRate() > 0) {
            double delta = def.punchRate() - speed.getValue();
            if (Math.abs(delta) > 1.0E-4) {
                speed.addTransientModifier(new AttributeModifier(PUNCH_RATE, delta, AttributeModifier.Operation.ADD_VALUE));
            }
        } else if (had && before != 0) {
            Puncher p = PUNCHERS.get(player.getUUID());
            if (p != null) {
                p.combo.reset();
            }
        }
    }

    public static void init(IEventBus modBus) {
        NeoForge.EVENT_BUS.addListener(Gauntlets::attack);
        NeoForge.EVENT_BUS.addListener(Gauntlets::incoming);
        NeoForge.EVENT_BUS.addListener(Gauntlets::landed);
        FLife.handsChanged(Gauntlets::apply);
        FLife.serverTick(s -> moveAll());
        Timers.perPlayer("gauntlets_recheck_seconds", 30, Gauntlets::apply);
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> PUNCHERS.remove(e.getEntity().getUUID()));
    }

    private Gauntlets() {}
}
