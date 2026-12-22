package com.fundamentum.attribute;

import com.fundamentum.port.FId;
import com.fundamentum.port.FLife;
import com.fundamentum.port.FVanilla;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.registries.RegistryObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The defence stats test, only in {@code gradlew runServer -Pdefencetest} (world under run-defencetest). Sets each
 * defence stat on a husk, lands a hit or adds an effect, and checks the result against a husk at base values: magic and
 * fall resistance, thorns and thorns reflection, debuff resistance, protection pierce and shred, and shield block power.
 * Writes defencetest-result.txt and stops the server. Log lines start with DEFENCETEST.
 */
public final class DefenceSelfTest {
    private DefenceSelfTest() { }

    private static final Logger LOG = LoggerFactory.getLogger("Fundamentum");
    private static final BlockPos BASE = new BlockPos(0, 240, 0);
    private static final List<String> LINES = new ArrayList<>();
    private static final double EPS = 1.0E-3;
    private static boolean failed;
    private static int start = -1;
    private static boolean forcedEarly;
    private static LivingEntity blocker, blockerControl, blockAttacker, blockAttackerControl, drawer, drawerControl;

    public static void init() {
        if (System.getProperty("fundamentum.defencetest") == null) return;
        FLife.serverTick(DefenceSelfTest::tick);
    }

    private static void check(boolean ok, String what) {
        String line = (ok ? "PASS " : "FAIL ") + what;
        if (!ok) failed = true;
        LINES.add(line);
        if (ok) LOG.info("DEFENCETEST {}", line);
        else LOG.error("DEFENCETEST {}", line);
    }

    private static void tick(MinecraftServer server) {
        ServerLevel level = server.overworld();
        int now = server.getTickCount();
        if (start < 0) {
            // the test chunks are forced first and the test waits until the bow husks' chunks tick,
            // since a husk in a chunk that has not started ticking never counts up its bow draw
            if (!forcedEarly) {
                force(level, true);
                forcedEarly = true;
            }
            if (now < 40) return;
            if (now < 1200 && !(level.isPositionEntityTicking(BASE) && level.isPositionEntityTicking(BASE.offset(23, 0, 30))
                && level.isPositionEntityTicking(BASE.offset(33, 0, 52)))) return;
            start = now;
        }
        int t = now - start;
        try {
            if (t == 0) {
                force(level, true);
                blocker = husk(level, 0, 30, -90);
                blockAttacker = husk(level, 2, 30, 90);
                blockerControl = husk(level, 8, 30, -90);
                blockAttackerControl = husk(level, 10, 30, 90);
                blocker.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.SHIELD));
                blockerControl.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.SHIELD));
                set(blocker, StatAttributes.SHIELD_BLOCK_POWER, 0.5);
                drawer = husk(level, 20, 30, 0);
                drawerControl = husk(level, 23, 30, 0);
                drawer.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
                drawerControl.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
                set(drawer, StatAttributes.DRAW_SPEED, 2);
            } else if (t == 1) {
                blocker.startUsingItem(InteractionHand.MAIN_HAND);
                blockerControl.startUsingItem(InteractionHand.MAIN_HAND);
                drawer.startUsingItem(InteractionHand.MAIN_HAND);
                drawerControl.startUsingItem(InteractionHand.MAIN_HAND);
            } else if (t == 20) {
                run(level);
            } else if (t == 21) {
                finish(server, level);
            }
        } catch (Throwable e) {
            LOG.error("DEFENCETEST threw", e);
            check(false, "threw " + e);
            finish(server, level);
        }
    }

    private static void finish(MinecraftServer server, ServerLevel level) {
        LINES.add(failed ? "RESULT FAIL" : "RESULT PASS");
        LOG.info("DEFENCETEST RESULT {}", failed ? "FAIL" : "PASS");
        try {
            Files.write(Path.of("defencetest-result.txt"), LINES);
        } catch (IOException e) {
            LOG.error("DEFENCETEST could not write the result file", e);
        }
        force(level, false);
        server.halt(false);
    }

    private static void run(ServerLevel level) {
        Map<String, RegistryObject<Attribute>> stats = new java.util.LinkedHashMap<>();
        stats.put("magic_resistance", StatAttributes.MAGIC_RESISTANCE);
        stats.put("thorns", StatAttributes.THORNS);
        stats.put("thorns_reflect", StatAttributes.THORNS_REFLECT);
        stats.put("fall_resistance", StatAttributes.FALL_RESISTANCE);
        stats.put("debuff_resistance", StatAttributes.DEBUFF_RESISTANCE);
        stats.put("shield_block_power", StatAttributes.SHIELD_BLOCK_POWER);
        stats.put("prot_pierce", StatAttributes.PROT_PIERCE);
        stats.put("prot_shred", StatAttributes.PROT_SHRED);
        for (Map.Entry<String, RegistryObject<Attribute>> e : stats.entrySet()) {
            boolean ok = e.getValue().isPresent() && FVanilla.attribute(blockerControl, FId.of("fundamentum", e.getKey())) != null
                && DefaultAttributes.getSupplier(EntityType.ZOMBIE).hasAttribute(e.getValue().get());
            check(ok, "fundamentum:" + e.getKey() + " is registered and every creature carries it");
        }

        // magic and fall resistance: half and a quarter cut, measured against a husk at base values
        LivingEntity magic = husk(level, 0, 0, 0), magicControl = husk(level, 3, 0, 0);
        set(magic, StatAttributes.MAGIC_RESISTANCE, 0.5);
        magic.hurt(level.damageSources().magic(), 8);
        magicControl.hurt(level.damageSources().magic(), 8);
        check(near(loss(magic), loss(magicControl) * 0.5F), "magic_resistance 0.5 halves magic damage: " + loss(magic) + " of " + loss(magicControl));
        LivingEntity generic = husk(level, 6, 0, 0);
        set(generic, StatAttributes.MAGIC_RESISTANCE, 0.5);
        generic.hurt(level.damageSources().generic(), 4);
        LivingEntity genericControl = husk(level, 9, 0, 0);
        genericControl.hurt(level.damageSources().generic(), 4);
        check(near(loss(generic), loss(genericControl)), "magic_resistance leaves other damage alone: " + loss(generic));

        LivingEntity fall = husk(level, 0, 3, 0), fallControl = husk(level, 3, 3, 0);
        set(fall, StatAttributes.FALL_RESISTANCE, 0.25);
        fall.hurt(level.damageSources().fall(), 8);
        fallControl.hurt(level.damageSources().fall(), 8);
        check(near(loss(fall), loss(fallControl) * 0.75F), "fall_resistance 0.25 cuts a quarter of fall damage: " + loss(fall) + " of " + loss(fallControl));

        // thorns: flat back, a share back, and nothing at base values; each compared with a plain thorns hit
        LivingEntity thorny = husk(level, 0, 6, 0), thornsAttacker = husk(level, 2, 6, 0), thornsControl = husk(level, 4, 6, 0);
        set(thorny, StatAttributes.THORNS, 3);
        thorny.hurt(level.damageSources().mobAttack(thornsAttacker), 4);
        thornsControl.hurt(level.damageSources().thorns(thorny), 3);
        check(loss(thornsAttacker) > 0 && near(loss(thornsAttacker), loss(thornsControl)), "thorns 3 hits the attacker for 3: " + loss(thornsAttacker) + " vs " + loss(thornsControl));

        LivingEntity reflector = husk(level, 8, 6, 0), reflectAttacker = husk(level, 10, 6, 0), reflectControl = husk(level, 12, 6, 0);
        set(reflector, StatAttributes.THORNS_REFLECT, 0.5);
        reflector.hurt(level.damageSources().mobAttack(reflectAttacker), 8);
        reflectControl.hurt(level.damageSources().thorns(reflector), loss(reflector) * 0.5F);
        check(loss(reflectAttacker) > 0 && near(loss(reflectAttacker), loss(reflectControl)),
            "thorns_reflect 0.5 sends half the damage taken back: " + loss(reflectAttacker) + " vs " + loss(reflectControl));

        LivingEntity plain = husk(level, 16, 6, 0), plainAttacker = husk(level, 18, 6, 0);
        plain.hurt(level.damageSources().mobAttack(plainAttacker), 4);
        check(loss(plain) > 0 && loss(plainAttacker) == 0, "at base values a hit sends nothing back");

        LivingEntity ranged = husk(level, 22, 6, 0), shooter = husk(level, 24, 6, 0);
        set(ranged, StatAttributes.THORNS, 3);
        ranged.hurt(level.damageSources().thrown(husk(level, 26, 6, 0), shooter), 4);
        check(loss(ranged) > 0 && loss(shooter) == 0, "thorns ignores hits from a distance");

        // debuff resistance: harmful effects shortened, kept off at 1, helpful ones untouched
        LivingEntity half = husk(level, 0, 9, 0), immune = husk(level, 3, 9, 0), base = husk(level, 6, 9, 0);
        set(half, StatAttributes.DEBUFF_RESISTANCE, 0.5);
        set(immune, StatAttributes.DEBUFF_RESISTANCE, 1);
        for (LivingEntity e : List.of(half, immune, base)) {
            FVanilla.addEffect(e, slowness(), 200, 0);
            FVanilla.addEffect(e, speed(), 200, 0);
        }
        check(duration(half, slowness()) == 100, "debuff_resistance 0.5 halves Slowness: " + duration(half, slowness()));
        check(duration(half, speed()) == 200, "debuff_resistance leaves Speed alone: " + duration(half, speed()));
        check(duration(immune, slowness()) == -1, "debuff_resistance 1 keeps Slowness off: " + duration(immune, slowness()));
        check(duration(base, slowness()) == 200, "at base values Slowness lasts its full time: " + duration(base, slowness()));

        // protection pierce and shred: the attacker's stats, against Protection IV boots
        LivingEntity plainBoots = husk(level, 0, 12, 0), prot = husk(level, 3, 12, 0), pierced = husk(level, 6, 12, 0), shredded = husk(level, 9, 12, 0);
        plainBoots.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.LEATHER_BOOTS));
        for (LivingEntity e : List.of(prot, pierced, shredded)) {
            ItemStack boots = new ItemStack(Items.LEATHER_BOOTS);
            FVanilla.enchant(level, boots, FId.of("minecraft", "protection"), 4);
            e.setItemSlot(EquipmentSlot.FEET, boots);
        }
        LivingEntity plainHitter = husk(level, 0, 15, 0), protHitter = husk(level, 3, 15, 0), piercer = husk(level, 6, 15, 0), shredder = husk(level, 9, 15, 0);
        set(piercer, StatAttributes.PROT_PIERCE, 34);
        set(shredder, StatAttributes.PROT_SHRED, 0.5);
        plainBoots.hurt(level.damageSources().mobAttack(plainHitter), 10);
        prot.hurt(level.damageSources().mobAttack(protHitter), 10);
        pierced.hurt(level.damageSources().mobAttack(piercer), 10);
        shredded.hurt(level.damageSources().mobAttack(shredder), 10);
        check(loss(prot) < loss(plainBoots), "Protection IV cuts the hit at base values: " + loss(prot) + " of " + loss(plainBoots));
        check(near(loss(pierced), loss(plainBoots)), "prot_pierce 34 ignores all the protection: " + loss(pierced) + " vs " + loss(plainBoots));
        check(near(loss(shredded) - loss(prot), (loss(plainBoots) - loss(prot)) / 2),
            "prot_shred 0.5 ignores half the protection: " + loss(shredded) + " between " + loss(prot) + " and " + loss(plainBoots));

        // shield block power: a vanilla shield at 0.5 stops half the hit, at base values all of it
        LivingEntity shieldControl = husk(level, 14, 30, 0);
        check(blocker.isBlocking() && blockerControl.isBlocking(), "both shield husks are blocking");
        blocker.hurt(level.damageSources().mobAttack(blockAttacker), 6);
        blockerControl.hurt(level.damageSources().mobAttack(blockAttackerControl), 6);
        shieldControl.hurt(level.damageSources().mobAttack(husk(level, 16, 30, 0)), 3);
        check(loss(blockerControl) == 0, "at base values a shield stops the whole hit: " + loss(blockerControl));
        check(loss(blocker) > 0 && near(loss(blocker), loss(shieldControl)), "shield_block_power 0.5 lets half the hit through: " + loss(blocker) + " vs " + loss(shieldControl));
        extras(level);
    }

    private static void extras(ServerLevel level) {
        Map<String, RegistryObject<Attribute>> stats = new java.util.LinkedHashMap<>();
        stats.put("dodge_chance", StatAttributes.DODGE_CHANCE);
        stats.put("life_steal", StatAttributes.LIFE_STEAL);
        stats.put("overheal", StatAttributes.OVERHEAL);
        stats.put("ghost_health", StatAttributes.GHOST_HEALTH);
        stats.put("healing_received", StatAttributes.HEALING_RECEIVED);
        stats.put("current_hp_damage", StatAttributes.CURRENT_HP_DAMAGE);
        stats.put("flat_armor_pierce", StatAttributes.FLAT_ARMOR_PIERCE);
        stats.put("draw_speed", StatAttributes.DRAW_SPEED);
        stats.put("cold_damage", StatAttributes.COLD_DAMAGE);
        stats.put("flat_fire_damage", StatAttributes.FLAT_FIRE_DAMAGE);
        stats.put("experience_gained", StatAttributes.EXPERIENCE_GAINED);
        stats.put("mining_speed", StatAttributes.MINING_SPEED);
        stats.put("elytra_flight", StatAttributes.ELYTRA_FLIGHT);
        stats.put("creative_flight", StatAttributes.CREATIVE_FLIGHT);
        for (Map.Entry<String, RegistryObject<Attribute>> e : stats.entrySet()) {
            boolean ok = e.getValue().isPresent() && FVanilla.attribute(blockerControl, FId.of("fundamentum", e.getKey())) != null
                && DefaultAttributes.getSupplier(EntityType.ZOMBIE).hasAttribute(e.getValue().get());
            check(ok, "fundamentum:" + e.getKey() + " is registered and every creature carries it");
        }

        // dodge chance: 1 dodges every hit from a creature, 0 dodges none
        LivingEntity dodger = husk(level, 0, 40, 0), dodgeControl = husk(level, 3, 40, 0);
        set(dodger, StatAttributes.DODGE_CHANCE, 1);
        dodger.hurt(level.damageSources().mobAttack(husk(level, 6, 40, 0)), 4);
        dodgeControl.hurt(level.damageSources().mobAttack(husk(level, 9, 40, 0)), 4);
        check(loss(dodger) == 0 && loss(dodgeControl) > 0, "dodge_chance 1 dodges a hit: " + loss(dodger) + " vs " + loss(dodgeControl));
        LivingEntity dodgeFall = husk(level, 12, 40, 0);
        set(dodgeFall, StatAttributes.DODGE_CHANCE, 1);
        dodgeFall.hurt(level.damageSources().fall(), 4);
        check(loss(dodgeFall) > 0, "dodge_chance leaves damage with no attacker alone: " + loss(dodgeFall));

        // life steal and overheal: the attacker's stats, measured on what the target lost
        LivingEntity stealer = husk(level, 0, 43, 0), stolen = husk(level, 3, 43, 0);
        set(stealer, StatAttributes.LIFE_STEAL, 0.5);
        stealer.setHealth(stealer.getMaxHealth() - 10);
        stolen.hurt(level.damageSources().mobAttack(stealer), 6);
        check(loss(stolen) > 0 && near(10 - loss(stealer), loss(stolen) * 0.5F), "life_steal 0.5 heals half the damage dealt: " + (10 - loss(stealer)) + " of " + loss(stolen));
        LivingEntity plainHitter = husk(level, 6, 43, 0), plainTarget = husk(level, 9, 43, 0);
        plainHitter.setHealth(plainHitter.getMaxHealth() - 10);
        plainTarget.hurt(level.damageSources().mobAttack(plainHitter), 6);
        check(loss(plainHitter) == 10 && plainHitter.getAbsorptionAmount() == 0, "at base values a hit heals nothing and gives no shield");

        LivingEntity healer = husk(level, 12, 43, 0), healed = husk(level, 15, 43, 0);
        set(healer, StatAttributes.OVERHEAL, 0.5);
        healed.hurt(level.damageSources().mobAttack(healer), 6);
        float shield = healer.getAbsorptionAmount();
        check(shield > 0 && near(shield, loss(healed) * 0.5F), "overheal 0.5 turns half the damage dealt into a shield: " + shield + " of " + loss(healed));
        LivingEntity capped = husk(level, 18, 43, 0), bigHit = husk(level, 21, 43, 0);
        set(capped, StatAttributes.OVERHEAL, 10);
        bigHit.hurt(level.damageSources().mobAttack(capped), 18);
        check(near(capped.getAbsorptionAmount(), capped.getMaxHealth() * 0.5F), "overheal stops at half max health: " + capped.getAbsorptionAmount());
        float before = capped.getAbsorptionAmount();
        capped.invulnerableTime = 0;
        capped.hurt(level.damageSources().magic(), 2);
        check(near(capped.getAbsorptionAmount(), before - 2) && loss(capped) == 0, "the overheal shield takes hits like absorption: " + capped.getAbsorptionAmount());

        // healing received: halved at 0.5, none at 0
        LivingEntity slowHeal = husk(level, 0, 46, 0), noHeal = husk(level, 3, 46, 0), plainHeal = husk(level, 6, 46, 0);
        set(slowHeal, StatAttributes.HEALING_RECEIVED, 0.5);
        set(noHeal, StatAttributes.HEALING_RECEIVED, 0);
        for (LivingEntity e : List.of(slowHeal, noHeal, plainHeal)) {
            e.setHealth(e.getMaxHealth() - 10);
            e.heal(4);
        }
        check(loss(slowHeal) == 8 && loss(noHeal) == 10 && loss(plainHeal) == 6,
            "healing_received 0.5 halves healing and 0 stops it: " + loss(slowHeal) + ", " + loss(noHeal) + ", " + loss(plainHeal));

        // current health, fire and cold damage: added to the hit, compared with a plain hit of the same size
        LivingEntity hpTarget = husk(level, 0, 49, 0), hpHitter = husk(level, 3, 49, 0), hpControl = husk(level, 6, 49, 0);
        set(hpHitter, StatAttributes.CURRENT_HP_DAMAGE, 0.25F);
        hpTarget.hurt(level.damageSources().mobAttack(hpHitter), 4);
        hpControl.hurt(level.damageSources().mobAttack(husk(level, 9, 49, 0)), 4 + hpControl.getMaxHealth() * 0.25F);
        check(near(loss(hpTarget), loss(hpControl)), "current_hp_damage 0.25 adds a quarter of the target's health: " + loss(hpTarget) + " vs " + loss(hpControl));

        LivingEntity fireTarget = husk(level, 12, 49, 0), fireHitter = husk(level, 15, 49, 0), fireControl = husk(level, 18, 49, 0);
        set(fireHitter, StatAttributes.FLAT_FIRE_DAMAGE, 3);
        fireTarget.hurt(level.damageSources().mobAttack(fireHitter), 4);
        fireControl.hurt(level.damageSources().mobAttack(husk(level, 21, 49, 0)), 7);
        check(near(loss(fireTarget), loss(fireControl)) && fireTarget.getRemainingFireTicks() > 0,
            "flat_fire_damage 3 adds 3 and sets the target alight: " + loss(fireTarget) + " vs " + loss(fireControl) + ", fire " + fireTarget.getRemainingFireTicks());

        LivingEntity coldTarget = husk(level, 24, 49, 0), coldHitter = husk(level, 27, 49, 0), coldControl = husk(level, 30, 49, 0);
        set(coldHitter, StatAttributes.COLD_DAMAGE, 3);
        coldTarget.hurt(level.damageSources().mobAttack(coldHitter), 4);
        coldControl.hurt(level.damageSources().mobAttack(husk(level, 33, 49, 0)), 7);
        check(near(loss(coldTarget), loss(coldControl)) && duration(coldTarget, slowness()) == 45,
            "cold_damage 3 adds 3 and slows the target: " + loss(coldTarget) + " vs " + loss(coldControl) + ", slowness " + duration(coldTarget, slowness()));

        // flat armour pierce: 1000 ignores all armour, so an armoured husk loses what a bare one does
        LivingEntity armoured = husk(level, 0, 52, 0), bare = husk(level, 3, 52, 0), armouredControl = husk(level, 6, 52, 0);
        armoured.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
        armouredControl.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
        set(bare, Attributes.ARMOR, 0);
        LivingEntity armourPiercer = husk(level, 9, 52, 0);
        set(armourPiercer, StatAttributes.FLAT_ARMOR_PIERCE, 1000);
        armoured.hurt(level.damageSources().mobAttack(armourPiercer), 10);
        bare.hurt(level.damageSources().mobAttack(husk(level, 12, 52, 0)), 10);
        armouredControl.hurt(level.damageSources().mobAttack(husk(level, 15, 52, 0)), 10);
        check(near(loss(armoured), loss(bare)) && loss(armouredControl) < loss(bare),
            "flat_armor_pierce ignores armour: " + loss(armoured) + " vs bare " + loss(bare) + " and armoured " + loss(armouredControl));

        // draw speed: twice as fast while drawing a bow
        int fast = drawer.getTicksUsingItem(), slow = drawerControl.getTicksUsingItem();
        check(drawer.isUsingItem() && slow > 5 && Math.abs(fast - 2 * slow) <= 2, "draw_speed 2 draws a bow twice as fast: " + fast + " vs " + slow);
        int sum = 0;
        for (int i = 0; i < 20; i++) sum += ExtraStats.drawStep(1.25, i);
        check(sum == 5, "draw_speed 1.25 adds a quarter tick each tick: " + sum);

        // experience, mining speed and elytra flight on a player
        ServerPlayer player = FVanilla.fakePlayer(level, "fundamentum_extratest");
        boolean grounded = player.getAbilities().mayfly;
        set(player, StatAttributes.CREATIVE_FLIGHT, 1);
        ExtraStats.updateFlight(player);
        boolean mayfly = player.getAbilities().mayfly;
        set(player, StatAttributes.CREATIVE_FLIGHT, 0);
        ExtraStats.updateFlight(player);
        check(!grounded && mayfly && !player.getAbilities().mayfly, "creative_flight lets a player fly and takes it back at 0");
        int mobXp = net.minecraftforge.event.ForgeEventFactory.getExperienceDrop(husk(level, 18, 52, 0), player, 5);
        set(player, StatAttributes.EXPERIENCE_GAINED, 2);
        int doubled = net.minecraftforge.event.ForgeEventFactory.getExperienceDrop(husk(level, 21, 52, 0), player, 5);
        set(player, StatAttributes.EXPERIENCE_GAINED, 1);
        check(mobXp == 5 && doubled == 10, "experience_gained 2 doubles mob experience: " + doubled + " of " + mobXp);

        BlockState stone = Blocks.STONE.defaultBlockState();
        float dig = player.getDigSpeed(stone, BASE);
        set(player, StatAttributes.MINING_SPEED, 2);
        float fastDig = player.getDigSpeed(stone, BASE);
        set(player, StatAttributes.MINING_SPEED, 1);
        check(dig > 0 && near(fastDig, dig * 2), "mining_speed 2 mines twice as fast: " + fastDig + " of " + dig);

        player.setOnGround(false);
        boolean wingless = player.tryToStartFallFlying();
        set(player, StatAttributes.ELYTRA_FLIGHT, 1);
        boolean flies = player.tryToStartFallFlying();
        flightTick(player);
        check(player.isFallFlying(), "wingless flight continues through the flight tick");
        player.stopFallFlying();
        set(player, StatAttributes.ELYTRA_FLIGHT, 0);
        check(!wingless && flies, "elytra_flight lets a player glide with no elytra");

        player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.ELYTRA));
        player.setOnGround(false);
        boolean equipped = player.tryToStartFallFlying();
        flightTick(player);
        check(equipped && player.isFallFlying(), "equipped elytra still starts and ticks without the stat");
        player.stopFallFlying();
        player.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
    }

    // Isolate the check from fake-player movement, which can land the player during aiStep.
    private static void flightTick(ServerPlayer player) {
        try {
            var update = LivingEntity.class.getDeclaredMethod("updateFallFlying");
            update.setAccessible(true);
            update.invoke(player);
        } catch (ReflectiveOperationException ex) {
            throw new AssertionError(ex);
        }
    }

    private static MobEffect slowness() {
        return MobEffects.MOVEMENT_SLOWDOWN;
    }

    private static MobEffect speed() {
        return MobEffects.MOVEMENT_SPEED;
    }

    private static int duration(LivingEntity e, MobEffect effect) {
        MobEffectInstance i = e.getEffect(effect);
        return i == null ? -1 : i.getDuration();
    }

    private static boolean near(float a, float b) {
        return Math.abs(a - b) < EPS;
    }

    private static float loss(LivingEntity e) {
        return e.getMaxHealth() - e.getHealth();
    }

    private static void set(LivingEntity e, RegistryObject<Attribute> stat, double value) {
        set(e, stat.get(), value);
    }

    private static void set(LivingEntity e, Attribute stat, double value) {
        e.getAttribute(stat).setBaseValue(value);
    }

    private static LivingEntity husk(ServerLevel level, int x, int z, float yaw) {
        LivingEntity e = FVanilla.create(EntityType.HUSK, level);
        e.moveTo(BASE.getX() + x + 0.5, BASE.getY(), BASE.getZ() + z + 0.5, yaw, 0.0F);
        e.setYHeadRot(yaw);
        e.setNoGravity(true);
        e.setSilent(true);
        if (e instanceof Mob mob) {
            mob.setNoAi(true);
            mob.setPersistenceRequired();
        }
        e.setHealth(e.getMaxHealth());
        level.addFreshEntity(e);
        return e;
    }

    private static void force(ServerLevel level, boolean on) {
        for (int cx = -1; cx <= 3; cx++) {
            for (int cz = -1; cz <= 3; cz++) {
                level.setChunkForced(cx, cz, on);
            }
        }
    }
}
