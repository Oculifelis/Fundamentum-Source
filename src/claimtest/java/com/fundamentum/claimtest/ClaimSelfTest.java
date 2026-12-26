package com.fundamentum.claimtest;

import com.fundamentum.flail.Flails;
import com.fundamentum.port.FLife;
import com.fundamentum.scythe.ScytheSpec;
import com.fundamentum.scythe.Scythes;
import com.fundamentum.shield.ShieldStats;
import com.fundamentum.shield.Shields;
import com.fundamentum.spear.Spears;
import com.fundamentum.thrown.ThrownStats;
import com.fundamentum.thrown.ThrownWeapon;
import com.fundamentum.thrown.ThrownWeapons;
import com.fundamentum.whip.WhipClaimStep;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.decoration.painting.Painting;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Whips, throws and sweeps ask land claims before they touch things that are not alive, only in {@code gradlew runServer
 * -Pclaimtest} (world under run-claimtest). A listener stands in for a claims mod: it cancels the attack event a left click
 * posts. Each weapon is used on each target twice, claimed (must be asked about and left alone) and free (must be hit). The
 * last case swings a whip with a painting behind the player, which must stay up. Writes claimtest-result.txt and stops the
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

    private record Case(String weapon, String target, int ahead, boolean claimed, ItemStack held, Use use) { }

    private static @Nullable ServerPlayer player;
    private static @Nullable Entity target;
    private static boolean claimed, asked, touched, failed;
    private static int wait, index, tick;

    private ClaimSelfTest() { }

    public static void init() {
        if (System.getProperty("fundamentum.claimtest") == null) return;
        WhipClaimStep.register(Items.LEAD);
        Shields.register(BuiltInRegistries.ITEM.getKey(Items.SHIELD), ShieldStats.DEFAULT);
        NeoForge.EVENT_BUS.addListener(ClaimSelfTest::attack);
        FLife.serverTick(ClaimSelfTest::tick);
    }

    /** The claims mod: refuses every attack on the target while it is claimed. */
    private static void attack(AttackEntityEvent event) {
        if (event.getEntity() == player && event.getTarget() == target) {
            asked = true;
            if (claimed) event.setCanceled(true);
        }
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
        }
        add("whip swung the other way", "painting", -2, false, new ItemStack(Items.LEAD), (level, p, n) -> {
            if (n % 15 == 5) WhipClaimStep.swing(p);
            WhipClaimStep.tick(p);
        });
    }

    private static void add(String weapon, String target, int ahead, boolean claim, ItemStack held, Use use) {
        CASES.add(new Case(weapon, target, ahead, claim, held, use));
    }

    private static void tick(MinecraftServer server) {
        ServerLevel level = server.overworld();
        wait++;
        // An empty server stops ticking after a minute, and the player here is not a real one.
        if (wait == 1 && server instanceof DedicatedServer dedicated) dedicated.setPauseWhenEmptySeconds(0);
        if (wait == 5) level.setChunkForced(0, 0, true);
        if (wait < 40) return;
        try {
            if (wait == 40) {
                cases();
                player = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("0c7d5b1e-52a6-4f0e-9d38-6b1f7a2e4c90"), "claimtest"));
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
            touched = false;
            p.setItemInHand(InteractionHand.MAIN_HAND, c.held.copy());
            Vec3 eye = new Vec3(AT.getX() + 0.5, AT.getY() + p.getEyeHeight(), AT.getZ() + 0.5);
            Vec3 to = target.getBoundingBox().getCenter().subtract(eye);
            // Looks at the target, but straight ahead when the target stands behind the player.
            float pitch = c.ahead < 0 ? 0 : (float) -Math.toDegrees(Math.atan2(to.y, to.horizontalDistance()));
            p.snapTo(AT.getX() + 0.5, AT.getY(), AT.getZ() + 0.5, 0.0F, pitch);
            p.setYHeadRot(0.0F);
        }
        p.getCooldowns().tick();
        c.use.at(level, p, tick);
        touched |= touched(target);
        if (tick < CASE_TICKS) return;
        String what = c.weapon + ", " + (c.claimed ? "claimed " : "free ") + c.target;
        String detail = " (asked " + asked + ", touched " + touched + ")";
        if (c.ahead < 0) {
            check(!touched, what + " behind the player stays up" + detail);
        } else if (c.claimed) {
            check(asked && !touched, what + " is asked about and left alone" + detail);
        } else {
            check(touched, what + " is hit" + detail);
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
                case "armor stand" -> EntityTypes.ARMOR_STAND;
                case "boat" -> EntityTypes.OAK_BOAT;
                default -> EntityTypes.MINECART;
            }).create(level, EntitySpawnReason.COMMAND);
            e.snapTo(AT.getX() + 0.5, AT.getY(), AT.getZ() + 0.5 + c.ahead, 180.0F, 0.0F);
        }
        level.addFreshEntity(e);
        return e;
    }

    /** Broken, emptied, or shaking from a hit. */
    private static boolean touched(Entity e) {
        return e.isRemoved() || e instanceof ArmorStand stand && stand.lastHit != 0 || e instanceof ItemFrame frame && frame.getItem().isEmpty()
            || e instanceof VehicleEntity vehicle && vehicle.getDamage() > 0;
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
