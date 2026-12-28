package com.fundamentum.claimtest;

import com.fundamentum.attribute.StatAttributes;
import com.fundamentum.dodge.Dodges;
import com.fundamentum.flail.Flails;
import com.fundamentum.gauntlet.Gauntlets;
import com.fundamentum.port.FLife;
import com.fundamentum.scythe.ScytheSpec;
import com.fundamentum.scythe.Scythes;
import com.fundamentum.shield.ShieldStats;
import com.fundamentum.shield.Shields;
import com.fundamentum.spear.Spears;
import com.fundamentum.thrown.ThrownStats;
import com.fundamentum.thrown.ThrownWeapon;
import com.fundamentum.thrown.ThrownWeapons;
import com.fundamentum.weapon.ClaimCheck;
import com.fundamentum.whip.WhipClaimStep;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.decoration.Painting;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Whips, throws and sweeps ask land claims before they touch things that are not alive, only in {@code gradlew runServer
 * -Pclaimtest} (world under run-claimtest). A listener stands in for a claims mod: it cancels the attack event a left click
 * posts. Each weapon is used on each target twice, claimed (must be asked about and left alone) and free (must be hit). The
 * last case swings a whip with a painting behind the player, which must stay up. Creatures are refused in the damage event,
 * or in the attack event when a weapon only asks: a claimed one must take no damage, push,
 * fire or effect. Writes claimtest-result.txt and stops the
 * server. Log lines start with CLAIMTEST.
 */
public final class ClaimSelfTest {
    private static final Logger LOG = LoggerFactory.getLogger("Fundamentum");
    private static final BlockPos AT = new BlockPos(8, 200, 8);
    private static final int CASE_TICKS = 60;
    private static final List<String> LINES = new ArrayList<>();
    private static final List<Case> CASES = new ArrayList<>();

    /** Uses the weapon at this tick of its case (1 to {@link #CASE_TICKS}). */
    private interface Use {
        void at(ServerLevel level, ServerPlayer player, int tick);
    }

    private record Case(String weapon, String target, int ahead, boolean claimed, @Nullable String want, ItemStack held, Use use) { }

    private static @Nullable ServerPlayer player;
    private static @Nullable Entity target;
    private static boolean claimed, asked, late, failed;
    /** What has happened to the target so far: hit, hurt, moved, fire, effect. */
    private static final Set<String> SEEN = new TreeSet<>();
    private static Vec3 stood = Vec3.ZERO;
    private static int wait, index, tick;

    private ClaimSelfTest() { }

    public static void init() {
        if (System.getProperty("fundamentum.claimtest") == null) return;
        WhipClaimStep.register(Items.LEAD);
        Shields.register(BuiltInRegistries.ITEM.getKey(Items.SHIELD), ShieldStats.DEFAULT);
        MinecraftForge.EVENT_BUS.addListener(ClaimSelfTest::attack);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOW, false, LivingAttackEvent.class, ClaimSelfTest::hurt);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOW, false, LivingHurtEvent.class, ClaimSelfTest::hurtLate);
        Gauntlets.register(Items.LEATHER, gauntlet(0));
        Gauntlets.register(Items.RABBIT_HIDE, gauntlet(0.5));
        FLife.serverTick(ClaimSelfTest::tick);
    }

    /** The claims mod: refuses every attack on the target while it is claimed. */
    private static void attack(AttackEntityEvent event) {
        // A left click on a creature goes through here and is refused in the damage event, the harder case.
        if (event.getEntity() == player && event.getTarget() == target && (!(target instanceof Pig) || ClaimCheck.asking())) {
            asked = true;
            if (claimed) event.setCanceled(true);
        }
    }

    private static void hurt(LivingAttackEvent event) {
        if (event.getEntity() == target && event.getSource().getEntity() == player) {
            asked = true;
            if (claimed && !late) event.setCanceled(true);
        }
    }

    /** A claims mod that only refuses the second of the two damage events. */
    private static void hurtLate(LivingHurtEvent event) {
        if (event.getEntity() == target && event.getSource().getEntity() == player && claimed && late) event.setCanceled(true);
    }

    /** Every punch is a finisher that sets everything near its target on fire, for {@code share} of the damage. */
    private static Gauntlets.GauntletDefinition gauntlet(double share) {
        return new Gauntlets.GauntletDefinition(1, 20, 0, Gauntlets.Finisher.fromJson(JsonParser.parseString(
            "{\"ignite_seconds\":5,\"area_radius\":4,\"area_effects\":true,\"area_damage_fraction\":" + share + "}").getAsJsonObject()), false);
    }

    private static void cases() {
        String[] all = {"armor stand", "boat", "minecart", "painting", "item frame"};
        ItemStack trident = new ItemStack(Items.TRIDENT), stick = new ItemStack(Items.STICK);
        for (boolean claim : new boolean[] {true, false}) {
            for (String t : all) {
                add("whip", t, 3, claim, new ItemStack(Items.LEAD), (level, p, n) -> {
                    if (n % 15 == 5) WhipClaimStep.swing(p);
                    WhipClaimStep.tick(p);
                });
                add("thrown spear", t, 3, claim, trident, (level, p, n) -> {
                    if (n == 5 || n == 25) Spears.throwSpear(p, trident.copy(), new Spears.SpearThrow(8, 2.5, 10, false), 10);
                });
                // The thrown damage type never breaks armor stands, so only the question can be seen there.
                if (claim || !t.equals("armor stand")) {
                    add("thrown weapon", t, 3, claim, stick, (level, p, n) -> {
                        if (n != 5 && n != 25) return;
                        ThrownWeapon thrown = new ThrownWeapon(ThrownWeapons.THROWN_WEAPON.get(), level);
                        thrown.launch(p, stick.copy(), ThrownStats.DEFAULT, ThrownWeapons.NO_SLOT);
                        level.addFreshEntity(thrown);
                    });
                }
            }
            ScytheSpec scythe = ScytheSpec.parse(JsonParser.parseString(
                "{\"item\":\"minecraft:iron_hoe\",\"damage\":7,\"reach\":3.5,\"moves\":{\"backswing\":{}}}").getAsJsonObject());
            add("scythe backswing", "armor stand", 2, claim, new ItemStack(Items.IRON_HOE), (level, p, n) -> {
                if (n == 5) Scythes.backswing(p, p.getMainHandItem(), scythe);
            });
            add("shield bash", "armor stand", 2, claim, new ItemStack(Items.SHIELD), (level, p, n) -> {
                if (n == 5) Shields.bash(p, InteractionHand.MAIN_HAND);
            });
            // Its stats are data/claimtest/fundamentum/flails/links.json
            add("flail", "armor stand", 2, claim, new ItemStack(Items.BLAZE_ROD), (level, p, n) -> {
                if (n % 20 == 5) Flails.swing(p);
                Flails.tick(p);
            });
            creatures(claim, scythe, "pig");
            if (claim) creatures(true, scythe, "late pig");
        }
        // Sent off in the Nether by a player who is back in the overworld at once: it must not cut anything here.
        add("crescent wave from another dimension", "pig", 3, false, null, new ItemStack(Items.IRON_HOE), (level, p, n) -> {
            if (n != 5) return;
            p.setServerLevel(level.getServer().getLevel(Level.NETHER));
            Scythes.use(p, true, true);
            p.setServerLevel(level);
        });
        for (boolean dead : new boolean[] {true, false}) {
            String who = dead ? "a dead player's " : "a spectator's ";
            add(who + "scythe", "pig", 3, false, null, new ItemStack(Items.IRON_HOE), (level, p, n) -> {
                out(p, dead, n);
                if (n == 5) Scythes.use(p, true, false);
            });
            add(who + "flail", "pig", 2, false, null, new ItemStack(Items.BLAZE_ROD), (level, p, n) -> {
                out(p, dead, n);
                if (n == 5) Flails.swing(p);
                if (n == 25 || n == 45) Flails.use(p, n == 25);
                Flails.tick(p);
            });
        }
        // Begun alive with nothing in reach; the pig only comes near once the player is out. The living one must hit it.
        for (Boolean dead : new Boolean[] {null, true, false}) {
            String mid = dead == null ? "a living player's " : dead ? "a player's who dies during the " : "a player's who turns spectator during the ";
            String want = dead == null ? "hurt" : null;
            add(mid + "scythe whirl", "pig", 5, false, want, new ItemStack(Items.DIAMOND_HOE), (level, p, n) -> {
                if (n == 2) Scythes.use(p, true, false);
                midway(p, dead, n, 0);
                Scythes.tick(p);
            });
            add(mid + "flail spin", "pig", 5, false, want, new ItemStack(Items.BLAZE_ROD), (level, p, n) -> {
                if (n == 2) Flails.use(p, true);
                midway(p, dead, n, 1.4); // the heads circle above the player's own head
                Flails.tick(p);
            });
        }
        add("whip swung the other way", "painting", -2, false, new ItemStack(Items.LEAD), (level, p, n) -> {
            if (n % 15 == 5) WhipClaimStep.swing(p);
            WhipClaimStep.tick(p);
        });
    }

    /** Dead or spectating from the first tick of a case until its last. */
    private static void out(ServerPlayer p, boolean dead, int n) {
        if (n != 1 && n != CASE_TICKS) return;
        if (dead) p.setHealth(n == 1 ? 0 : p.getMaxHealth());
        else p.setGameMode(n == 1 ? GameType.SPECTATOR : GameType.SURVIVAL);
    }

    /** At tick 20 the player dies or turns spectator ({@code dead} null: stays alive), and the pig comes into reach. */
    private static void midway(ServerPlayer p, @Nullable Boolean dead, int n, double up) {
        if (n == 20) {
            check(SEEN.isEmpty(), "nothing is in reach before the pig comes near (got " + SEEN + ")");
            if (dead != null) out(p, dead, 1);
            stood = new Vec3(AT.getX() + 0.5, AT.getY() + up, AT.getZ() + 2.0);
            target.setPos(stood);
        }
        if (n == CASE_TICKS) {
            if (dead != null) out(p, dead, n);
            // An empty hand ends the whirl or spin before the next case.
            p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        }
    }

    /** What a weapon does to a creature besides the damage. The scythes are data/claimtest/fundamentum/scythes. */
    private static void creatures(boolean claim, ScytheSpec scythe, String pig) {
        for (Item hoe : new Item[] {Items.IRON_HOE, Items.GOLDEN_HOE}) {
            add("reap pull" + (hoe == Items.GOLDEN_HOE ? " without damage" : ""), pig, 3, claim, "moved", new ItemStack(hoe), (level, p, n) -> {
                if (n == 5) Scythes.use(p, true, false);
            });
        }
        add("shield bash", pig, 2, claim, "moved", new ItemStack(Items.SHIELD), (level, p, n) -> {
            if (n == 5) Shields.bash(p, InteractionHand.MAIN_HAND);
        });
        for (Item glove : new Item[] {Items.LEATHER, Items.RABBIT_HIDE}) {
            add("gauntlet burst" + (glove == Items.LEATHER ? " without damage" : ""), pig, 3, claim, "fire", new ItemStack(glove), (level, p, n) -> {
                if (n == 5) p.attack(pig(level, 1.5));
            });
        }
        for (double power : new double[] {0, 2}) {
            add("dodge into it" + (power == 0 ? " without damage" : ""), pig, 2, claim, "moved", ItemStack.EMPTY, (level, p, n) -> {
                if (n == 5) {
                    p.getAttribute(StatAttributes.DODGE_CHARGES.get()).setBaseValue(1);
                    p.getAttribute(StatAttributes.DODGE_POWER.get()).setBaseValue(power);
                    p.getAttribute(StatAttributes.DODGE_KNOCKBACK.get()).setBaseValue(1);
                    p.setOnGround(true);
                    Dodges.refill(p, 1);
                    Dodges.tryDodge(p, 1, 0, false);
                }
                if (n == CASE_TICKS) p.getAttribute(StatAttributes.DODGE_CHARGES.get()).setBaseValue(0);
            });
        }
        // Unbreaking sets the target on fire at every hit hook here (data/minecraft/enchantment/unbreaking.json).
        add("branded scythe", pig, 2, claim, "fire", new ItemStack(Items.IRON_HOE), (level, p, n) -> {
            if (n == 5) Scythes.backswing(p, brand(level, p.getMainHandItem()), scythe);
        });
        add("branded crescent wave", pig, 3, claim, "fire", new ItemStack(Items.IRON_HOE), (level, p, n) -> {
            brand(level, p.getMainHandItem());
            if (n == 5) Scythes.use(p, true, true);
        });
        add("branded shield bash", pig, 2, claim, "fire", new ItemStack(Items.SHIELD), (level, p, n) -> {
            if (n == 5) {
                brand(level, p.getMainHandItem());
                Shields.bash(p, InteractionHand.MAIN_HAND);
            }
        });
        add("branded flail", pig, 2, claim, "fire", new ItemStack(Items.BLAZE_ROD), (level, p, n) -> {
            brand(level, p.getMainHandItem());
            if (n % 20 == 5) Flails.swing(p);
            Flails.tick(p);
        });
        add("branded thrown spear", pig, 3, claim, "fire", new ItemStack(Items.TRIDENT), (level, p, n) -> {
            if (n == 5) Spears.throwSpear(p, brand(level, new ItemStack(Items.TRIDENT)), new Spears.SpearThrow(8, 2.5, 10, false), 10);
        });
        add("branded thrown weapon", pig, 3, claim, "fire", new ItemStack(Items.STICK), (level, p, n) -> {
            if (n != 5) return;
            ThrownWeapon thrown = new ThrownWeapon(ThrownWeapons.THROWN_WEAPON.get(), level);
            thrown.launch(p, brand(level, new ItemStack(Items.STICK)), ThrownStats.DEFAULT, ThrownWeapons.NO_SLOT);
            level.addFreshEntity(thrown);
        });
        add("branded gauntlet", pig, 2, claim, "fire", new ItemStack(Items.LEATHER), (level, p, n) -> {
            if (n == 5) {
                brand(level, p.getMainHandItem());
                p.attack(target);
            }
        });
    }

    private static ItemStack brand(ServerLevel level, ItemStack stack) {
        if (!stack.isEnchanted()) {
            stack.enchant(Enchantments.UNBREAKING, 1);
        }
        return stack;
    }

    /** A pig that stands still and can take a beating. */
    private static Pig pig(ServerLevel level, double ahead) {
        Pig pig = EntityType.PIG.create(level);
        pig.setNoAi(true);
        pig.getAttribute(Attributes.MAX_HEALTH).setBaseValue(500);
        pig.setHealth(500);
        pig.moveTo(AT.getX() + 0.5, AT.getY(), AT.getZ() + 0.5 + ahead, 180.0F, 0.0F);
        level.addFreshEntity(pig);
        return pig;
    }

    private static void add(String weapon, String target, int ahead, boolean claim, ItemStack held, Use use) {
        add(weapon, target, ahead, claim, ahead < 0 ? null : "hit", held, use);
    }

    /** {@code want}: what a free target must get, or null when it must be left alone. */
    private static void add(String weapon, String target, int ahead, boolean claim, @Nullable String want, ItemStack held, Use use) {
        // The game itself still knocks a creature back when only the second event is refused.
        if (target.equals("late pig") && !"fire".equals(want)) return;
        CASES.add(new Case(weapon, target, ahead, claim, want, held, use));
    }

    private static void tick(MinecraftServer server) {
        ServerLevel level = server.overworld();
        wait++;
        if (wait == 5) level.setChunkForced(0, 0, true);
        if (wait < 40) return;
        try {
            if (wait == 40) {
                cases();
                player = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("0c7d5b1e-52a6-4f0e-9d38-6b1f7a2e4c90"), "claimtest"));
                // It never ticks, so every punch has to count as charged.
                player.getAttribute(Attributes.ATTACK_SPEED).setBaseValue(1000);
            }
            if (index < CASES.size()) {
                step(level, player, CASES.get(index));
                return;
            }
        } catch (Throwable t) {
            LOG.error("CLAIMTEST threw", t);
            check(false, "case " + index + " threw " + t);
        }
        finish(server);
    }

    private static void step(ServerLevel level, ServerPlayer p, Case c) {
        tick++;
        if (tick == 1) {
            arena(level, c);
            target = spawn(level, c);
            claimed = c.claimed;
            asked = false;
            late = c.target.equals("late pig");
            SEEN.clear();
            stood = target.position();
            p.setItemInHand(InteractionHand.MAIN_HAND, c.held.copy());
            Vec3 eye = new Vec3(AT.getX() + 0.5, AT.getY() + p.getEyeHeight(), AT.getZ() + 0.5);
            Vec3 to = target.getBoundingBox().getCenter().subtract(eye);
            // Looks at the target, but straight ahead when the target stands behind the player.
            float pitch = c.ahead < 0 ? 0 : (float) -Math.toDegrees(Math.atan2(to.y, to.horizontalDistance()));
            p.moveTo(AT.getX() + 0.5, AT.getY(), AT.getZ() + 0.5, 0.0F, pitch);
            p.setYHeadRot(0.0F);
        }
        p.getCooldowns().tick();
        c.use.at(level, p, tick);
        look(target);
        if (tick < CASE_TICKS) return;
        String what = c.weapon + ", " + (c.claimed ? "claimed " : "free ") + c.target;
        String detail = " (asked " + asked + ", got " + SEEN + ")";
        if (c.want == null) {
            check(SEEN.isEmpty(), what + (c.ahead < 0 ? " behind the player stays up" : " is left alone") + detail);
        } else if (c.claimed) {
            check(asked && (late ? !SEEN.contains("fire") : SEEN.isEmpty()), what + " is asked about and left alone" + detail);
        } else {
            check(SEEN.contains(c.want), what + " is " + (c.want.equals("fire") ? "set on fire" : c.want) + detail);
        }
        tick = 0;
        index++;
    }

    /** A clean stone floor, and the block a painting or item frame hangs on. */
    private static void arena(ServerLevel level, Case c) {
        for (Entity e : level.getEntities(player, new AABB(AT).inflate(12))) e.discard();
        for (int x = -6; x <= 6; x++) {
            for (int z = -6; z <= 6; z++) {
                level.setBlockAndUpdate(AT.offset(x, -1, z), Blocks.STONE.defaultBlockState());
                for (int y = 0; y < 4; y++) level.setBlockAndUpdate(AT.offset(x, y, z), Blocks.AIR.defaultBlockState());
            }
        }
        if (hangs(c)) level.setBlockAndUpdate(AT.offset(0, 1, c.ahead + (c.ahead > 0 ? 1 : -1)), Blocks.STONE.defaultBlockState());
    }

    private static boolean hangs(Case c) {
        return c.target.equals("painting") || c.target.equals("item frame");
    }

    private static Entity spawn(ServerLevel level, Case c) {
        if (c.target.endsWith("pig")) return pig(level, c.ahead);
        Entity e;
        if (hangs(c)) {
            BlockPos pos = AT.offset(0, 1, c.ahead);
            Direction out = c.ahead > 0 ? Direction.NORTH : Direction.SOUTH;
            if (c.target.equals("painting")) {
                e = Painting.create(level, pos, out).orElseThrow();
            } else {
                ItemFrame frame = new ItemFrame(level, pos, out);
                frame.setItem(new ItemStack(Items.DIAMOND));
                e = frame;
            }
        } else {
            e = (switch (c.target) {
                case "armor stand" -> EntityType.ARMOR_STAND;
                case "boat" -> EntityType.BOAT;
                default -> EntityType.MINECART;
            }).create(level);
            e.moveTo(AT.getX() + 0.5, AT.getY(), AT.getZ() + 0.5 + c.ahead, 180.0F, 0.0F);
        }
        level.addFreshEntity(e);
        return e;
    }

    /** Notes what has been done to it: broken, emptied or shaking from a hit, or a creature hurt, moved, burning or under an effect. */
    private static void look(Entity e) {
        if (e.isRemoved() || e instanceof ArmorStand stand && stand.lastHit != 0 || e instanceof ItemFrame frame && frame.getItem().isEmpty()
            || e instanceof Boat boat && boat.getDamage() > 0 || e instanceof AbstractMinecart cart && cart.getDamage() > 0) SEEN.add("hit");
        if (!(e instanceof Pig pig)) return;
        if (pig.getHealth() < pig.getMaxHealth()) SEEN.add("hurt");
        if (pig.getDeltaMovement().horizontalDistanceSqr() > 1.0E-4 || pig.position().distanceToSqr(stood) > 1.0E-4) SEEN.add("moved");
        if (pig.getRemainingFireTicks() > 0) SEEN.add("fire");
        if (!pig.getActiveEffects().isEmpty()) SEEN.add("effect");
    }

    private static void check(boolean ok, String what) {
        String line = (ok ? "PASS " : "FAIL ") + what;
        if (!ok) failed = true;
        LINES.add(line);
        if (ok) LOG.info("CLAIMTEST {}", line);
        else LOG.error("CLAIMTEST {}", line);
    }

    private static void finish(MinecraftServer server) {
        index = CASES.size();
        wait = Integer.MIN_VALUE;
        LINES.add(failed ? "RESULT FAIL" : "RESULT PASS");
        LOG.info("CLAIMTEST RESULT {}", failed ? "FAIL" : "PASS");
        try {
            Files.write(Path.of("claimtest-result.txt"), LINES);
        } catch (IOException e) {
            LOG.error("CLAIMTEST could not write the result file", e);
        }
        server.halt(false);
    }
}
