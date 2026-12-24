package com.fundamentum.trait;

import com.fundamentum.port.FLife;
import com.fundamentum.port.FVanilla;
import com.fundamentum.script.FScript;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.entity.projectile.arrow.ThrownTrident;
import net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent;
import net.neoforged.neoforge.event.entity.player.CriticalHitEvent;
import net.neoforged.neoforge.event.entity.player.SweepAttackEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The trait test, only in {@code gradlew runServer -Ptraittest} (world under run-traittest). Loads the test traits,
 * assignments and weapon types from src/traittest/resources, then checks loading, tiers, assignment by item and tag,
 * remove/replace/priority, a vanilla item in a test weapon type, every effect, every condition, bad files, the Spartan
 * preset files and a reload that patches a trait. Writes traittest-result.txt and stops the server. Log lines start
 * with TRAITTEST.
 */
public final class TraitSelfTest {
    private TraitSelfTest() { }

    private static final Logger LOG = LoggerFactory.getLogger("Fundamentum");
    private static final List<String> LINES = new ArrayList<>();
    private static final List<Entity> SPAWNED = new ArrayList<>();
    private static final BlockPos AT = new BlockPos(8, 200, 8);
    private static final String PACK_META = "{\"pack\": {\"description\": \"traittest extra\", \"min_format\": [121, 0], \"max_format\": [121, 0]}}";
    private static final float EPS = 0.01F;
    private static boolean failed;
    private static int ticks;
    private static int phase1At;
    private static int phase2At;
    private static int lane;
    private static int lateRuns;
    private static ServerLevel level;
    private static CompletableFuture<Void> reload;

    public static void init() {
        if (System.getProperty("fundamentum.traittest") == null) return;
        FLife.serverTick(TraitSelfTest::tick);
        // a script effect type, the way a KubeJS script registers one
        FScript.traitEffect("traittest:script_fx", (hit, params) -> hit.setDamage(hit.getDamage() + (float) params.number("add", 0)));
        // a Java effect type, the way another mod registers one
        TraitEffects.register(tt("java_fx"), json -> {
            float amount = GsonHelper.getAsFloat(json, "amount");
            return new TraitEffects.Bound() {
                @Override public void damage(Hit hit) { hit.setDamage(hit.getDamage() + amount); }
            };
        });
        // a marker type that does nothing itself: its mod finds it with Traits.holding and runs its own code
        TraitEffects.register(tt("marker"), json -> new TraitEffects.Bound() { });
    }

    private static void check(boolean ok, String what) {
        String line = (ok ? "PASS " : "FAIL ") + what;
        if (!ok) failed = true;
        LINES.add(line);
        if (ok) LOG.info("TRAITTEST {}", line);
        else LOG.error("TRAITTEST {}", line);
    }

    private static boolean near(float a, float b) {
        return Math.abs(a - b) < EPS;
    }

    private static void tick(MinecraftServer server) {
        ticks++;
        if (ticks == 5) server.overworld().setChunkForced(0, 0, true);
        try {
            if (ticks == 30) {
                phase1At = ticks;
                level = server.overworld();
                phase1(server);
                reload = TwoPacks.start(server, PACK_META);
            }
            if (phase1At > 0 && phase2At == 0 && reload != null && reload.isDone()) {
                phase2At = ticks;
                check(!reload.isCompletedExceptionally(), "the second test pack reloads");
                level = server.overworld();
                phase2();
            }
            if (phase1At > 0 && phase2At == 0 && ticks >= 600) {
                phase2At = ticks;
                check(false, "the second test pack never finished reloading");
            }
        } catch (Throwable t) {
            LOG.error("TRAITTEST threw", t);
            check(false, "threw " + t);
            if (phase2At == 0) phase2At = ticks;
        }
        if (phase2At == 0 || ticks != phase2At + 20) return;
        LINES.add(failed ? "RESULT FAIL" : "RESULT PASS");
        LOG.info("TRAITTEST RESULT {}", failed ? "FAIL" : "PASS");
        try {
            Files.write(Path.of("traittest-result.txt"), LINES);
        } catch (IOException e) {
            LOG.error("TRAITTEST could not write the result file", e);
        }
        server.halt(false);
    }

    // ---- helpers ----

    private static Identifier id(String ns, String path) {
        return Identifier.fromNamespaceAndPath(ns, path);
    }

    private static Identifier tt(String path) {
        return id("traittest", path);
    }

    private static <T extends LivingEntity> T mob(EntityType<T> type, double x, double z) {
        T m = type.create(level, EntitySpawnReason.COMMAND);
        if (m instanceof Mob mob) mob.setNoAi(true);
        m.setPos(AT.getX() + x + 0.5, AT.getY(), AT.getZ() + z + 0.5);
        m.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);
        m.setHealth(1000);
        m.getAttribute(Attributes.ARMOR).setBaseValue(0);
        m.setYRot(0);
        m.setYBodyRot(0);
        level.addFreshEntity(m);
        SPAWNED.add(m);
        return m;
    }

    /** A new lane: an attacker holding the item at z 0, facing +z. */
    private static LivingEntity holder(ItemStack stack) {
        lane += 3;
        LivingEntity v = mob(EntityTypes.VINDICATOR, lane, 0);
        v.setItemInHand(InteractionHand.MAIN_HAND, stack);
        return v;
    }

    /** A target in the current lane, 3 blocks in front of the attacker. */
    private static <T extends LivingEntity> T target(EntityType<T> type) {
        return mob(type, lane, 3);
    }

    private static DamageSource source(LivingEntity attacker) {
        return attacker instanceof Player p ? p.damageSources().playerAttack(p) : attacker.damageSources().mobAttack(attacker);
    }

    private static float hit(LivingEntity attacker, LivingEntity target, float amount) {
        target.setInvulnerableTime(0);
        target.damageCooldownTime = 0;
        float before = target.getHealth();
        target.hurtServer(level, source(attacker), amount);
        return before - target.getHealth();
    }

    /** Damage dealt by a 10 hit from a mob holding the item on a fresh pig. */
    private static float strike(Item item) {
        LivingEntity a = holder(new ItemStack(item));
        return hit(a, target(EntityTypes.PIG), 10);
    }

    /** Damage dealt by a projectile from the owner hitting the target. */
    private static float shot(LivingEntity owner, Entity projectile, LivingEntity target, float amount) {
        target.setInvulnerableTime(0);
        target.damageCooldownTime = 0;
        float before = target.getHealth();
        target.hurtServer(level, projSource(owner, projectile), amount);
        return before - target.getHealth();
    }

    private static DamageSource projSource(LivingEntity owner, Entity projectile) {
        if (projectile instanceof ThrownTrident t) return level.damageSources().trident(t, owner);
        if (projectile instanceof AbstractArrow a) return level.damageSources().arrow(a, owner);
        return level.damageSources().thrown(projectile, owner);
    }

    /** An arrow from the owner, fired from the item (or from nothing when null), flying along x and z. */
    private static Arrow arrow(LivingEntity owner, Item from, double vx, double vz) {
        Arrow arrow = new Arrow(level, owner, new ItemStack(Items.ARROW), from == null ? null : new ItemStack(from));
        arrow.setDeltaMovement(vx, 0, vz);
        return arrow;
    }

    private static Map<Identifier, Integer> traitsOf(Item item) {
        return Traits.traits(new ItemStack(item));
    }

    private static ItemAttributeModifiers.Entry modifier(ItemStack stack, Identifier id) {
        for (ItemAttributeModifiers.Entry e : stack.getAttributeModifiers().modifiers()) {
            if (e.modifier().id().equals(id)) return e;
        }
        return null;
    }

    private static boolean modifierIs(ItemStack stack, Identifier id, Holder<Attribute> attr, double amount) {
        ItemAttributeModifiers.Entry e = modifier(stack, id);
        return e != null && e.attribute().equals(attr) && Math.abs(e.modifier().amount() - amount) < 1e-6;
    }

    private static ServerPlayer player(String name, Item item) {
        lane += 3;
        ServerPlayer p = FVanilla.fakePlayer(level, name);
        p.setPos(AT.getX() + lane + 0.5, AT.getY(), AT.getZ() + 0.5);
        p.setYRot(0);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item));
        p.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        p.setSprinting(false);
        p.setOnGround(true);
        p.setInvulnerableTime(0);
        p.damageCooldownTime = 0;
        fullSwing(p);
        return p;
    }

    private static void fullSwing(Player p) {
        try {
            Field f = LivingEntity.class.getDeclaredField("attackStrengthTicker");
            f.setAccessible(true);
            f.setInt(p, 1000);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void clear() {
        for (Entity e : SPAWNED) {
            if (e.isAlive()) e.discard();
        }
        SPAWNED.clear();
        lane = 0;
    }

    // ---- phase 1: everything on the loaded data ----

    private static void phase1(MinecraftServer server) {
        for (int x = -2; x <= 120; x++) {
            for (int z = -2; z <= 6; z++) {
                level.setBlockAndUpdate(AT.offset(x, -1, z), Blocks.STONE.defaultBlockState());
            }
        }
        loading();
        assignment();
        weaponType();
        effects();
        conditions();
        clear();
        ranged();
        unarmouredSlots();
        clear();
        customTypes();
        clear();
        matching();
        clear();
        lookup();
        bleed();
        spartan();
        clear();
    }

    private static final String[][] STARTER = {
        {"armour_piercing", "2"}, {"piercing", "2"}, {"short", "2"}, {"reach", "4"}, {"sweeping", "3"},
        {"two_handed", "2"}, {"weight", "3"}, {"duelist", "2"}, {"backstab", "2"}, {"shield_breaker", "3"},
        {"concussive", "2"}, {"undead_bane", "2"}, {"mounted_charge", "2"}, {"parry", "2"}, {"bleed", "3"},
    };

    private static void loading() {
        int ok = 0;
        StringBuilder bad = new StringBuilder();
        for (String[] s : STARTER) {
            Trait t = Traits.TRAITS.get(id("fundamentum", s[0]));
            if (t != null && t.tiers().size() == Integer.parseInt(s[1]) && t.colour() != null) ok++;
            else bad.append(' ').append(s[0]);
        }
        check(ok == STARTER.length, "the 15 starter traits load with their tiers and colours (" + ok + " ok" + bad + ")");
        check(Traits.TRAITS.get(tt("t_pierce")) != null && Traits.TRAITS.get(tt("c_sprint")) != null, "the test traits load");
        check(Traits.TRAITS.get(tt("t_late")) != null, "a trait whose effect type is not registered yet still loads");
        check(Traits.TRAITS.get(tt("bad_type")) == null, "a trait with an unknown fundamentum effect type is skipped");
        check(Traits.TRAITS.get(tt("bad_param")) == null, "a trait with an out-of-range value is skipped");
        check(Traits.TRAITS.get(tt("bad_cond")) == null, "a trait with an unknown condition is skipped");
        check(Traits.TRAITS.get(tt("bad_empty")) == null, "a trait with no tiers is skipped");
        check(Traits.ASSIGN.get(tt("bad_tier")) == null, "an assignment with tier 0 is skipped");
        check(Traits.TYPES.get(tt("bad_stat")) == null, "a weapon type with a stat in its attributes is skipped");
        check(Traits.ASSIGN.get(tt("item_iron_sword")) != null && Traits.TYPES.get(tt("test_blade")) != null,
            "assignments and weapon types load");
        check(BuiltInRegistries.MOB_EFFECT.containsKey(id("fundamentum", "bleed")), "fundamentum:bleed is registered");
    }

    private static void assignment() {
        check(Traits.traits(new ItemStack(Items.IRON_SWORD)).equals(Map.of(tt("t_pierce"), 1)), "an assignment by item id gives the trait");
        check(traitsOf(Items.APPLE).equals(Map.of(tt("t_tagged"), 1)), "an assignment by item tag gives the trait");
        check(Traits.tier(new ItemStack(Items.GOLDEN_SWORD), tt("t_bonus")) == 2, "the tier is read");
        check(Traits.tier(new ItemStack(Items.WOODEN_SWORD), tt("t_bonus")) == 5
            && Traits.TRAITS.get(tt("t_bonus")).tier(5) == Traits.TRAITS.get(tt("t_bonus")).tier(2),
            "a tier past the last one uses the last tier");
        Map<Identifier, Integer> emerald = traitsOf(Items.EMERALD);
        check(emerald.equals(Map.of(tt("t_bonus"), 2, tt("t_kb"), 1)),
            "priority order: a later file raises a tier and removes a trait (" + emerald + ")");
        check(!emerald.containsKey(tt("t_iframe")), "an assignment whose needs_mod is missing does nothing");
        check(traitsOf(Items.LAPIS_LAZULI).equals(Map.of(tt("t_ignite"), 1)), "replace drops every trait given before it");
        check(Traits.profile(new ItemStack(Items.GLASS_BOTTLE)).isEmpty(), "an assignment naming an undefined trait gives nothing");
        check(Traits.profile(new ItemStack(Items.DIRT)).isEmpty(), "an item with no assignment has no traits");
        check(Traits.profile(ItemStack.EMPTY).isEmpty(), "an empty stack has no traits");
    }

    private static void weaponType() {
        ItemStack hoe = new ItemStack(Items.IRON_HOE);
        Traits.Profile p = Traits.profile(hoe);
        check(p.types().equals(List.of(tt("test_blade"))), "a vanilla item in a test type tag gets that weapon type, and only that one (" + p.types() + ")");
        check(Traits.traits(hoe).equals(Map.of(tt("t_pierce"), 1)), "the weapon type gives its traits; skip_namespaces and skip_classes keep the others out");
        check(modifierIs(hoe, id("minecraft", "base_attack_damage"), Attributes.ATTACK_DAMAGE, 8), "the weapon type sets attack damage (9 total)");
        check(modifierIs(hoe, id("minecraft", "base_attack_speed"), Attributes.ATTACK_SPEED, -2), "the weapon type sets attack speed (2 total)");
        check(modifierIs(hoe, id("fundamentum", "weapon_type/traittest/test_blade/0"), Attributes.ENTITY_INTERACTION_RANGE, 1),
            "the weapon type adds its extra attribute");
        check(modifierIs(new ItemStack(Items.STICK), id("fundamentum", "trait/traittest/t_attr/0"), Attributes.MOVEMENT_SPEED, 0.1),
            "attribute: the trait adds its modifier");
        check(modifierIs(new ItemStack(Items.GOLDEN_AXE), id("fundamentum", "trait/traittest/t_sweep/0"), Attributes.SWEEPING_DAMAGE_RATIO, 0.5),
            "sweep: the trait adds sweeping damage ratio");
    }

    private static void effects() {
        float base = strike(Items.DIRT);
        check(near(base, 10), "a plain 10 hit deals 10 (" + base + ")");

        // armour_pierce: 10 into 20 armour leaves 4, half the armour leaves 7
        LivingEntity a = holder(ItemStack.EMPTY);
        LivingEntity t = target(EntityTypes.PIG);
        t.getAttribute(Attributes.ARMOR).setBaseValue(20);
        float armoured = hit(a, t, 10);
        a = holder(new ItemStack(Items.IRON_SWORD));
        t = target(EntityTypes.PIG);
        t.getAttribute(Attributes.ARMOR).setBaseValue(20);
        float pierced = hit(a, t, 10);
        check(near(armoured, 4) && near(pierced, 7), "armour_pierce: half the armour reduction is ignored (" + armoured + " -> " + pierced + ")");

        // bonus_damage and tiers
        float t1 = strike(Items.STONE_SWORD);
        float t2 = strike(Items.GOLDEN_SWORD);
        float t5 = strike(Items.WOODEN_SWORD);
        check(near(t1, base + 2) && near(t2, base + 4) && near(t5, base + 4), "bonus_damage by tier: +2, +4, tier 5 clamps to +4 (" + t1 + ", " + t2 + ", " + t5 + ")");
        float tagged = strike(Items.APPLE);
        check(near(tagged, base + 1), "the tag-assigned trait works in a hit (" + tagged + ")");
        float emerald = strike(Items.EMERALD);
        check(near(emerald, base + 4), "the priority-raised tier works in a hit (" + emerald + ")");

        // crit_chance and crit_damage, through the crit event a player's attack fires
        ServerPlayer p = player("traittest", Items.DIAMOND_SWORD);
        LivingEntity pig = target(EntityTypes.PIG);
        CriticalHitEvent roll = CommonHooks.fireCriticalHit(p, pig, false, 1.0F);
        check(roll.isCriticalHit() && roll.getDamageMultiplier() >= 1.5F, "crit_chance: a full swing becomes a crit (" + roll.getDamageMultiplier() + ")");
        p = player("traittest", Items.STONE);
        CriticalHitEvent plain = CommonHooks.fireCriticalHit(p, target(EntityTypes.PIG), false, 1.0F);
        check(!plain.isCriticalHit(), "an item without crit_chance does not crit");
        p = player("traittest", Items.NETHERITE_SWORD);
        CriticalHitEvent crit = CommonHooks.fireCriticalHit(p, target(EntityTypes.PIG), true, 1.5F);
        check(near(crit.getDamageMultiplier(), 2.0F), "crit_damage: +0.5 on the crit multiplier (" + crit.getDamageMultiplier() + ")");

        // knockback
        a = holder(ItemStack.EMPTY);
        t = target(EntityTypes.PIG);
        hit(a, t, 1);
        double plainKb = t.getDeltaMovement().horizontalDistance();
        a = holder(new ItemStack(Items.IRON_AXE));
        t = target(EntityTypes.PIG);
        hit(a, t, 1);
        double kb = t.getDeltaMovement().horizontalDistance();
        check(kb > plainKb + 0.5, "knockback: the target is pushed much harder (" + plainKb + " -> " + kb + ")");

        // apply_effect on the target and on self
        a = holder(new ItemStack(Items.BONE));
        t = target(EntityTypes.PIG);
        hit(a, t, 1);
        check(t.hasEffect(MobEffects.SLOWNESS), "apply_effect: the target gets its effect");
        check(a.hasEffect(MobEffects.REGENERATION), "apply_effect with \"to\": \"self\": the attacker gets its effect");

        // sweep, through the sweep event a player's attack fires
        p = player("traittest", Items.GOLDEN_AXE);
        SweepAttackEvent sweep = CommonHooks.fireSweepAttack(p, target(EntityTypes.PIG), false);
        check(sweep.isSweeping(), "sweep: a full grounded swing sweeps with any item that has it");
        p = player("traittest", Items.STONE);
        check(!CommonHooks.fireSweepAttack(p, target(EntityTypes.PIG), false).isSweeping(), "an item without sweep does not sweep");

        // shield_disable
        ServerPlayer blocker = FVanilla.fakePlayer(level, "traittest_blocker");
        blocker.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        ItemStack shield = new ItemStack(Items.SHIELD);
        blocker.setItemInHand(InteractionHand.OFF_HAND, shield);
        blocker.startUsingItem(InteractionHand.OFF_HAND);
        boolean using = blocker.isUsingItem();
        a = holder(new ItemStack(Items.STONE_AXE));
        DamageSource src = source(a);
        NeoForge.EVENT_BUS.post(new LivingShieldBlockEvent(blocker, new DamageContainer(src, 10), java.util.Optional.of(10.0F), true));
        check(using && blocker.getCooldowns().isOnCooldown(blocker.getOffhandItem()) && !blocker.isUsingItem(),
            "shield_disable: a blocking shield goes on cooldown");
        blocker.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);

        // damage_absorb: the holder is the one hit
        a = holder(ItemStack.EMPTY);
        LivingEntity parrier = target(EntityTypes.VINDICATOR);
        ItemStack shovel = new ItemStack(Items.IRON_SHOVEL);
        parrier.setItemInHand(InteractionHand.MAIN_HAND, shovel);
        float absorbed = hit(a, parrier, 10);
        check(near(absorbed, base - 5) && parrier.getMainHandItem().getDamageValue() == 5,
            "damage_absorb: half the hit goes into durability (" + absorbed + " taken, " + parrier.getMainHandItem().getDamageValue() + " durability)");

        // offhand_penalty
        float free = strike(Items.BLAZE_ROD);
        a = holder(new ItemStack(Items.BLAZE_ROD));
        a.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.STICK));
        float burdened = hit(a, target(EntityTypes.PIG), 10);
        check(near(free, base) && near(burdened, base * 0.5F), "offhand_penalty: half damage with the off hand full (" + free + " -> " + burdened + ")");

        // ignite
        a = holder(new ItemStack(Items.FLINT));
        t = target(EntityTypes.PIG);
        hit(a, t, 1);
        check(t.getRemainingFireTicks() == 80, "ignite: the target burns for 4 seconds (" + t.getRemainingFireTicks() + " ticks)");

        // heal_on_hit
        a = holder(new ItemStack(Items.FEATHER));
        a.setHealth(5);
        hit(a, target(EntityTypes.PIG), 1);
        check(near(a.getHealth(), 8), "heal_on_hit: the attacker heals 3 (" + a.getHealth() + ")");

        // iframe_cut
        a = holder(ItemStack.EMPTY);
        t = target(EntityTypes.PIG);
        hit(a, t, 1);
        int plainFrames = t.damageCooldownTime;
        a = holder(new ItemStack(Items.STRING));
        t = target(EntityTypes.PIG);
        hit(a, t, 1);
        check(t.damageCooldownTime == 5 && plainFrames != 5, "iframe_cut: the target can be hit again after 5 ticks (" + plainFrames + " -> " + t.damageCooldownTime + ")");

        // run_function
        a = holder(new ItemStack(Items.PAPER));
        t = target(EntityTypes.PIG);
        hit(a, t, 1);
        check(t.entityTags().contains("traittest_marked"), "run_function: the function runs as the target");

        // script effect types
        float scripted = strike(Items.CLAY_BALL);
        check(near(scripted, base + 3), "a script effect type in the damage phase changes the hit (" + scripted + ")");
        TraitScript.register("traittest:late_fx", (hit, params) -> lateRuns++);
        strike(Items.BRICK);
        check(lateRuns == 1, "an effect type registered after the data loaded runs at the next hit (" + lateRuns + ")");
        check(TraitEffects.types().contains("fundamentum:armour_pierce") && TraitEffects.types().size() >= 17, "the effect types are listed (" + TraitEffects.types().size() + ")");
    }

    private static void conditions() {
        float base = strike(Items.DIRT);

        // crit, marked by the crit event in the same tick
        ServerPlayer p = player("traittest", Items.CARROT);
        LivingEntity pig = target(EntityTypes.PIG);
        CommonHooks.fireCriticalHit(p, pig, true, 1.5F);
        float onCrit = hit(p, pig, 10);
        p = player("traittest", Items.CARROT);
        pig = target(EntityTypes.PIG);
        CommonHooks.fireCriticalHit(p, pig, false, 1.0F);
        float noCrit = hit(p, pig, 10);
        check(near(onCrit, noCrit + 5), "crit: the bonus applies only on a crit (" + noCrit + " -> " + onCrit + ")");

        // target_tag
        LivingEntity a = holder(new ItemStack(Items.WOODEN_AXE));
        float undead = hit(a, target(EntityTypes.ZOMBIE), 10);
        float living = strike(Items.WOODEN_AXE);
        check(near(undead, living + 5) && near(living, base), "target_tag: the bonus applies only to #minecraft:undead (" + living + " -> " + undead + ")");

        // target_unarmoured
        float bare = strike(Items.WOODEN_SHOVEL);
        a = holder(ItemStack.EMPTY);
        LivingEntity t = target(EntityTypes.PIG);
        t.getAttribute(Attributes.ARMOR).setBaseValue(2);
        float plainArmoured = hit(a, t, 10);
        a = holder(new ItemStack(Items.WOODEN_SHOVEL));
        t = target(EntityTypes.PIG);
        t.getAttribute(Attributes.ARMOR).setBaseValue(2);
        float shovelArmoured = hit(a, t, 10);
        check(near(bare, base + 5) && near(shovelArmoured, plainArmoured), "target_unarmoured: the bonus applies only with no armour (" + bare + ", " + shovelArmoured + ")");

        // from_behind: the target faces +z, away from the attacker; then it turns around
        a = holder(new ItemStack(Items.WOODEN_HOE));
        t = target(EntityTypes.PIG);
        float behind = hit(a, t, 10);
        a = holder(new ItemStack(Items.WOODEN_HOE));
        t = target(EntityTypes.PIG);
        t.setYRot(180);
        t.setYBodyRot(180);
        float front = hit(a, t, 10);
        check(near(behind, base + 5) && near(front, base), "from_behind: the bonus applies only from behind (" + front + " -> " + behind + ")");

        // mounted
        a = holder(new ItemStack(Items.STONE_HOE));
        LivingEntity horse = mob(EntityTypes.PIG, lane, -3);
        boolean rode = a.startRiding(horse, true, false);
        float mounted = hit(a, target(EntityTypes.PIG), 10);
        a.stopRiding();
        float walking = hit(a, target(EntityTypes.PIG), 10);
        check(rode && near(mounted, base + 5) && near(walking, base), "mounted: the bonus applies only while riding (" + walking + " -> " + mounted + ")");

        // sprinting
        p = player("traittest", Items.STONE_SHOVEL);
        p.setSprinting(true);
        float sprint = hit(p, target(EntityTypes.PIG), 10);
        p.setSprinting(false);
        float still = hit(p, target(EntityTypes.PIG), 10);
        check(near(sprint, still + 5), "sprinting: the bonus applies only while sprinting (" + still + " -> " + sprint + ")");

        // chance
        float never = strike(Items.GOLDEN_HOE);
        float always = strike(Items.GOLDEN_SHOVEL);
        check(near(never, base) && near(always, base + 5), "chance: 0 never applies, 1 always does (" + never + ", " + always + ")");
    }

    private static void ranged() {
        float base = strike(Items.DIRT);

        // the item that fired or threw the projectile gives the traits, never the item in hand
        LivingEntity a = holder(ItemStack.EMPTY);
        float fromBow = shot(a, arrow(a, Items.BOW, 0, 1), target(EntityTypes.PIG), 10);
        a = holder(new ItemStack(Items.BOW));
        float noWeapon = shot(a, arrow(a, null, 0, 1), target(EntityTypes.PIG), 10);
        check(near(fromBow, base + 5) && near(noWeapon, base),
            "a projectile hit runs the traits of the item that fired it, and none when it names no item (" + fromBow + ", " + noWeapon + ")");
        a = holder(ItemStack.EMPTY);
        float snowball = shot(a, new Snowball(level, a, new ItemStack(Items.SNOWBALL)), target(EntityTypes.PIG), 10);
        check(near(snowball, base + 5), "a thrown item runs its own traits (" + snowball + ")");

        // ranged, and not ranged
        a = holder(new ItemStack(Items.CROSSBOW));
        float crossMelee = hit(a, target(EntityTypes.PIG), 10);
        float crossShot = shot(a, arrow(a, Items.CROSSBOW, 0, 1), target(EntityTypes.PIG), 10);
        check(near(crossMelee, base) && near(crossShot, base + 5), "ranged: the bonus applies only to a projectile hit (" + crossMelee + " -> " + crossShot + ")");
        a = holder(new ItemStack(Items.TRIDENT));
        float stab = hit(a, target(EntityTypes.PIG), 10);
        float thrown = shot(a, new ThrownTrident(level, a, new ItemStack(Items.TRIDENT)), target(EntityTypes.PIG), 10);
        check(near(stab, base + 5) && near(thrown, base), "not ranged: a thrown trident skips a melee-only bonus (" + stab + " -> " + thrown + ")");

        // crit on a fully drawn arrow
        a = holder(ItemStack.EMPTY);
        Arrow critArrow = arrow(a, Items.CARROT, 0, 1);
        critArrow.setCritArrow(true);
        float critShot = shot(a, critArrow, target(EntityTypes.PIG), 10);
        float weakShot = shot(a, arrow(a, Items.CARROT, 0, 1), target(EntityTypes.PIG), 10);
        check(near(critShot, base + 5) && near(weakShot, base), "crit: a fully drawn arrow counts as a crit (" + weakShot + " -> " + critShot + ")");

        // damage_absorb stays melee only
        a = holder(ItemStack.EMPTY);
        LivingEntity parrier = target(EntityTypes.VINDICATOR);
        parrier.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_SHOVEL));
        float arrowed = shot(a, arrow(a, Items.DIRT, 0, 1), parrier, 10);
        check(near(arrowed, base) && parrier.getMainHandItem().getDamageValue() == 0,
            "damage_absorb does not take projectile hits (" + arrowed + ")");

        // knockback follows the projectile, not the way the shooter faces (+z)
        a = holder(ItemStack.EMPTY);
        LivingEntity t = target(EntityTypes.PIG);
        shot(a, arrow(a, Items.DIRT, 1, 0), t, 1);
        double plainX = t.getDeltaMovement().x;
        a = holder(ItemStack.EMPTY);
        t = target(EntityTypes.PIG);
        shot(a, arrow(a, Items.IRON_AXE, 1, 0), t, 1);
        double kbX = t.getDeltaMovement().x;
        check(kbX > plainX + 0.5, "knockback on a projectile hit pushes along its flight (" + plainX + " -> " + kbX + ")");

        // from_behind on a projectile: judged by its flight, while the shooter stands behind the target both times
        a = holder(ItemStack.EMPTY);
        t = target(EntityTypes.PIG);
        Arrow back = arrow(a, Items.WOODEN_HOE, 0, 1);
        back.setPos(t.getX(), t.getY() + 0.5, t.getZ() - 1);
        float fromBack = shot(a, back, t, 10);
        a = holder(ItemStack.EMPTY);
        t = target(EntityTypes.PIG);
        Arrow face = arrow(a, Items.WOODEN_HOE, 0, -1);
        face.setPos(t.getX(), t.getY() + 0.5, t.getZ() + 1);
        float fromFront = shot(a, face, t, 10);
        check(near(fromBack, base + 5) && near(fromFront, base), "from_behind on a projectile hit uses its flight (" + fromFront + " -> " + fromBack + ")");
    }

    private static void unarmouredSlots() {
        float base = strike(Items.DIRT);

        // slot "head": only the head counts
        LivingEntity a = holder(new ItemStack(Items.SHEARS));
        LivingEntity z = target(EntityTypes.ZOMBIE);
        z.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.STICK));
        float bareHead = hit(a, z, 10);
        a = holder(new ItemStack(Items.SHEARS));
        z = target(EntityTypes.ZOMBIE);
        z.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.CARVED_PUMPKIN));
        float hatted = hit(a, z, 10);
        check(near(bareHead, base + 5) && near(hatted, base), "target_unarmoured with a slot: the bonus applies only when that slot is empty (" + hatted + " -> " + bareHead + ")");
        a = holder(ItemStack.EMPTY);
        z = target(EntityTypes.ZOMBIE);
        z.getAttribute(Attributes.ARMOR).setBaseValue(10);
        float plainArmoured = hit(a, z, 10);
        a = holder(new ItemStack(Items.SHEARS));
        z = target(EntityTypes.ZOMBIE);
        z.getAttribute(Attributes.ARMOR).setBaseValue(10);
        float shearsArmoured = hit(a, z, 10);
        check(shearsArmoured > plainArmoured + 1, "target_unarmoured with a slot and no max ignores total armour (" + plainArmoured + " -> " + shearsArmoured + ")");

        // a list of slots, with max
        a = holder(new ItemStack(Items.COMPASS));
        float bare = hit(a, target(EntityTypes.ZOMBIE), 10);
        a = holder(new ItemStack(Items.COMPASS));
        z = target(EntityTypes.ZOMBIE);
        z.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.CARVED_PUMPKIN));
        float otherSlot = hit(a, z, 10);
        a = holder(new ItemStack(Items.COMPASS));
        z = target(EntityTypes.ZOMBIE);
        z.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.STICK));
        float legs = hit(a, z, 10);
        a = holder(ItemStack.EMPTY);
        z = target(EntityTypes.ZOMBIE);
        z.getAttribute(Attributes.ARMOR).setBaseValue(2);
        float plain2 = hit(a, z, 10);
        a = holder(new ItemStack(Items.COMPASS));
        z = target(EntityTypes.ZOMBIE);
        z.getAttribute(Attributes.ARMOR).setBaseValue(2);
        float compass2 = hit(a, z, 10);
        check(near(bare, base + 5) && near(otherSlot, base + 5) && near(legs, base) && near(compass2, plain2),
            "target_unarmoured with a slot list and max: every listed slot empty and armour at most max (" + bare + ", " + otherSlot + ", " + legs + ", " + compass2 + ")");
    }

    private static void customTypes() {
        float base = strike(Items.DIRT);

        LivingEntity a = holder(new ItemStack(Items.SUGAR));
        float scriptPig = hit(a, target(EntityTypes.PIG), 10);
        float scriptZombie = hit(a, target(EntityTypes.ZOMBIE), 10);
        check(near(scriptPig, base) && near(scriptZombie, base + 3), "conditions apply to a script effect type (" + scriptPig + " -> " + scriptZombie + ")");

        a = holder(new ItemStack(Items.GUNPOWDER));
        float javaBehind = hit(a, target(EntityTypes.PIG), 10);
        a = holder(new ItemStack(Items.GUNPOWDER));
        LivingEntity t = target(EntityTypes.PIG);
        t.setYRot(180);
        t.setYBodyRot(180);
        float javaFront = hit(a, t, 10);
        check(near(javaFront, base) && near(javaBehind, base + 4), "conditions apply to an effect type a mod registers (" + javaFront + " -> " + javaBehind + ")");

        // a mod that runs its own code checks the conditions through Traits.holding
        ItemStack bowl = new ItemStack(Items.BOWL);
        a = holder(bowl);
        LivingEntity zombie = target(EntityTypes.ZOMBIE);
        LivingEntity pig = target(EntityTypes.PIG);
        List<Trait.Effect> onZombie = Traits.holding(Hit.of(a, zombie, bowl, source(a), false, 10), tt("marker"));
        List<Trait.Effect> onPig = Traits.holding(Hit.of(a, pig, bowl, source(a), false, 10), tt("marker"));
        check(onZombie.size() == 1 && onZombie.get(0).json().get("amount").getAsInt() == 6 && onPig.isEmpty(),
            "Traits.holding returns a marker effect only when its conditions hold (" + onZombie.size() + ", " + onPig.size() + ")");
        Arrow arrow = arrow(a, Items.BOWL, 0, 1);
        Hit shotHit = Hit.of(a, pig, bowl, projSource(a, arrow), false, 10);
        Hit meleeHit = Hit.of(a, pig, bowl, source(a), false, 10);
        check(shotHit.isRanged() && shotHit.getProjectile() == arrow && !meleeHit.isRanged(), "Hit.of tells a projectile hit from a melee one");
    }

    private static void matching() {
        float base = strike(Items.DIRT);
        check(Traits.TRAITS.get(tt("bad_kind")) == null, "a trait with an unknown weapon_kind is skipped");

        // classes on an assignment and on a weapon type
        check(traitsOf(Items.CROSSBOW).containsKey(tt("k_ranged")) && traitsOf(Items.BOW).containsKey(tt("k_ranged"))
            && !traitsOf(Items.DIRT).containsKey(tt("k_ranged")), "an assignment by classes gives its trait to every item of that class");
        Traits.Profile rod = Traits.profile(new ItemStack(Items.FISHING_ROD));
        check(rod.types().equals(List.of(tt("class_rod"))) && rod.traits().size() == 1 && rod.traits().get(0).id().equals(tt("t_nonum")),
            "a weapon type by classes gives its traits (" + rod.types() + ")");

        // the kind of a hit
        ItemStack cross = new ItemStack(Items.CROSSBOW);
        LivingEntity a = holder(cross);
        LivingEntity pig = target(EntityTypes.PIG);
        Arrow arrow = arrow(a, Items.CROSSBOW, 0, 1);
        Hit shotHit = Hit.of(a, pig, cross, projSource(a, arrow), false, 10);
        Hit meleeHit = Hit.of(a, pig, cross, source(a), false, 10);
        ItemStack quartz = new ItemStack(Items.QUARTZ);
        Hit thrownHit = Hit.of(a, pig, quartz, projSource(a, new Snowball(level, a, quartz)), false, 10);
        check(shotHit.kind() == TraitRules.RANGED && meleeHit.kind() == TraitRules.MELEE && thrownHit.kind() == TraitRules.THROWN
            && "thrown".equals(thrownHit.getWeaponKind()), "a hit is melee, ranged from a launcher, or thrown");

        // weapon_kind on a whole trait, found through Traits.holding
        int onShot = Traits.holding(shotHit, tt("marker")).size();
        int onMelee = Traits.holding(meleeHit, tt("marker")).size();
        check(onShot == 1 && onMelee == 0, "weapon_kind ranged on a trait: Traits.holding finds it only on a ranged hit (" + onShot + ", " + onMelee + ")");

        // weapon_kind on an effect type a mod registers, and on a script effect type
        float javaMelee = strike(Items.QUARTZ);
        a = holder(ItemStack.EMPTY);
        float javaThrown = shot(a, new Snowball(level, a, new ItemStack(Items.QUARTZ)), target(EntityTypes.PIG), 10);
        check(near(javaMelee, base + 4) && near(javaThrown, base),
            "weapon_kind melee on a mod's effect type: it runs on a melee hit, not on a thrown one (" + javaMelee + ", " + javaThrown + ")");
        float scriptMelee = strike(Items.AMETHYST_SHARD);
        a = holder(ItemStack.EMPTY);
        float scriptThrown = shot(a, new Snowball(level, a, new ItemStack(Items.AMETHYST_SHARD)), target(EntityTypes.PIG), 10);
        check(near(scriptMelee, base) && near(scriptThrown, base + 3),
            "weapon_kind thrown on a trait with a script effect type: only a thrown hit runs it (" + scriptMelee + ", " + scriptThrown + ")");
        float condMelee = strike(Items.PRISMARINE_SHARD);
        a = holder(ItemStack.EMPTY);
        float condThrown = shot(a, new Snowball(level, a, new ItemStack(Items.PRISMARINE_SHARD)), target(EntityTypes.PIG), 10);
        check(near(condMelee, base) && near(condThrown, base + 5), "the weapon_kind condition (" + condMelee + " -> " + condThrown + ")");

        // the same trait twice
        ItemStack coal = new ItemStack(Items.COAL);
        List<Traits.Active> dup = Traits.active(coal);
        check(dup.size() == 2 && dup.get(0).instance().isEmpty() && dup.get(0).tier() == 1 && dup.get(1).instance().equals("second")
            && dup.get(1).tier() == 2 && traitsOf(Items.COAL).equals(Map.of(tt("t_dup"), 1)),
            "a trait with an #instance key is on the item twice, each at its own tier");
        float twice = strike(Items.COAL);
        check(near(twice, base + 3), "both instances run in a hit (" + twice + ")");
        check(modifierIs(coal, id("fundamentum", "trait/traittest/t_dup/0"), Attributes.MOVEMENT_SPEED, 0.1)
            && modifierIs(coal, id("fundamentum", "trait/traittest/t_dup/second/0"), Attributes.MOVEMENT_SPEED, 0.2),
            "each instance adds its own attribute modifier");
        float one = strike(Items.CHARCOAL);
        check(Traits.active(new ItemStack(Items.CHARCOAL)).size() == 1 && near(one, base + 1), "remove with an #instance key removes only that instance (" + one + ")");
        check(Traits.active(new ItemStack(Items.SLIME_BALL)).isEmpty(), "remove with the plain id removes every instance");

        // tooltip settings
        Traits.Active args1 = Traits.active(new ItemStack(Items.NAME_TAG), tt("t_args"));
        Traits.Active args2 = Traits.active(new ItemStack(Items.EGG), tt("t_args"));
        check(args1 != null && args1.effects().args().equals(List.of("0.25", "25")), "args fill the description from the tier's effect fields ("
            + (args1 == null ? null : args1.effects().args()) + ")");
        check(args2 != null && args2.effects().args().equals(List.of("1.5", "?")), "a tier's own args replace the trait's ("
            + (args2 == null ? null : args2.effects().args()) + ")");
        check(!Traits.TRAITS.get(tt("t_nonum")).showNumeral() && Traits.TRAITS.get(tt("t_bonus")).showNumeral(), "show_numeral is read, default true");
        check(Traits.profile(new ItemStack(Items.NAME_TAG)).hideTooltip() && !Traits.profile(new ItemStack(Items.EGG)).hideTooltip(),
            "hide_tooltip on an assignment marks its items");
    }

    private static void lookup() {
        Traits.Active gold = Traits.active(new ItemStack(Items.GOLDEN_SWORD), tt("t_bonus"));
        boolean read = gold != null && gold.tier() == 2 && gold.effects().effects().size() == 1;
        Trait.Effect e = read ? gold.effects().effects().get(0) : null;
        check(e != null && id("fundamentum", "bonus_damage").equals(e.type()) && e.json().get("amount").getAsFloat() == 4,
            "Traits.active gives an item's resolved trait, tier and effect numbers");
        check(Traits.active(new ItemStack(Items.DIRT)).isEmpty() && Traits.active(new ItemStack(Items.GOLDEN_SWORD), tt("t_pierce")) == null
            && Traits.active(new ItemStack(Items.EMERALD)).size() == 2, "Traits.active is empty or null where the item lacks the trait");
        check(Traits.effects(new ItemStack(Items.WOODEN_SWORD), id("fundamentum", "bonus_damage")).size() == 1
            && Traits.effects(new ItemStack(Items.WOODEN_SWORD), id("fundamentum", "knockback")).isEmpty(), "Traits.effects lists an item's effects of one type");
        if (e != null) {
            e.json().addProperty("amount", 99);
            check(e.json().get("amount").getAsFloat() == 4, "an effect's JSON cannot be changed through the lookup");
        }
    }

    private static void bleed() {
        BleedEffect b = (BleedEffect) Traits.BLEED.value();
        boolean timing = b.shouldApplyEffectTickThisTick(40, 0) && !b.shouldApplyEffectTickThisTick(20, 0)
            && b.shouldApplyEffectTickThisTick(20, 1) && !b.shouldApplyEffectTickThisTick(30, 1) && b.shouldApplyEffectTickThisTick(10, 2);
        check(timing, "bleed ticks every 2 seconds, twice as often per level");
        lane += 3;
        LivingEntity pig = mob(EntityTypes.PIG, lane, 3);
        pig.getAttribute(Attributes.ARMOR).setBaseValue(20);
        float before = pig.getHealth();
        b.applyEffectTick(level, pig, 0);
        check(near(before - pig.getHealth(), 1), "bleed deals 1 damage through armour (" + (before - pig.getHealth()) + ")");
    }

    private static final String[] SPARTAN_TYPES = {
        "dagger", "parrying_dagger", "longsword", "katana", "saber", "rapier", "greatsword", "club", "cestus", "battle_hammer",
        "warhammer", "spear", "halberd", "pike", "lance", "throwing_knife", "tomahawk", "javelin", "boomerang", "battleaxe",
        "flanged_mace", "glaive", "quarterstaff", "scythe",
    };

    private static void spartan() {
        check(!Traits.spartanLoaded(), "no Spartan mod is loaded in this test");
        boolean none = Traits.TYPES.entries().keySet().stream().noneMatch(k -> k.getPath().startsWith("spartan_"));
        check(none, "the Spartan preset pack stays off without Spartan");
        int ok = 0;
        StringBuilder bad = new StringBuilder();
        for (String t : SPARTAN_TYPES) {
            String path = "/datapacks/spartan_traits/data/fundamentum/fundamentum/weapon_types/spartan_" + t + ".json";
            try (InputStream in = TraitSelfTest.class.getResourceAsStream(path)) {
                if (in == null) {
                    bad.append(' ').append(t).append("(missing)");
                    continue;
                }
                JsonObject json = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
                WeaponType w = WeaponType.fromJson(json);
                boolean traitsKnown = !w.traits().isEmpty() && w.traits().keySet().stream().allMatch(k -> Traits.TRAITS.get(k.id()) != null);
                if (!w.active() && w.skipClasses().size() == 2 && w.speed() != null && traitsKnown) ok++;
                else bad.append(' ').append(t);
            } catch (Exception e) {
                bad.append(' ').append(t).append('(').append(e.getMessage()).append(')');
            }
        }
        check(ok == SPARTAN_TYPES.length, "the 24 Spartan weapon types decode, name known traits and skip Spartan's own classes (" + ok + " ok" + bad + ")");
    }

    // ---- phase 2: after the second pack patched t_bonus ----

    private static void phase2() {
        Trait bonus = Traits.TRAITS.get(tt("t_bonus"));
        check(bonus != null && bonus.tiers().size() == 1, "the second pack's copy of t_bonus replaces its tiers");
        float base = strike(Items.DIRT);
        float patched = strike(Items.STONE_SWORD);
        check(near(patched, base + 7), "after the reload the patched trait deals +7 (" + patched + ")");
        check(Traits.traits(new ItemStack(Items.IRON_SWORD)).equals(Map.of(tt("t_pierce"), 1)), "other traits are unchanged by the reload");
        Traits.Active patchedActive = Traits.active(new ItemStack(Items.STONE_SWORD), tt("t_bonus"));
        check(patchedActive != null && patchedActive.effects().effects().get(0).json().get("amount").getAsFloat() == 7,
            "Traits.active shows the second pack's numbers");
        clear();
    }
}
