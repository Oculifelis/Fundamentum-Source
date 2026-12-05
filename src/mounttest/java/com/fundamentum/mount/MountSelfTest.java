package com.fundamentum.mount;

import com.fundamentum.attribute.StatAttributes;
import com.fundamentum.event.Events;
import com.fundamentum.event.FEvents;
import com.fundamentum.port.FId;
import com.fundamentum.port.FLife;
import com.fundamentum.port.FNet;
import com.fundamentum.port.FVanilla;
import com.fundamentum.slots.Slots;
import com.fundamentum.summon.Summons;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The mount and summon additions of 2.1.0, only in {@code gradlew runServer -Pmounttest} (world under run-mounttest):
 * death cooldown, walk_on and climbs data, the summon and dismiss events, mount hits counting as summons, the
 * summon_count attribute, and the two new packets. Writes mounttest-result.txt and stops the server. Log lines start
 * with MOUNTTEST.
 */
public final class MountSelfTest {
    private MountSelfTest() { }

    private static final Logger LOG = LoggerFactory.getLogger("Fundamentum");
    private static final List<String> LINES = new ArrayList<>();
    private static final BlockPos AT = new BlockPos(8, 200, 8);
    private static final List<Events.MountSummon> SUMMONED = new ArrayList<>();
    private static final List<Events.MountDismiss> DISMISSED = new ArrayList<>();
    private static final List<Events.SummonCreated> CREATED = new ArrayList<>();
    private static boolean failed;
    private static boolean cancelNext;
    private static int ticks;

    public static void init() {
        if (System.getProperty("fundamentum.mounttest") == null) return;
        FLife.serverTick(MountSelfTest::tick);
        FEvents.listen(Events.MountSummon.class, (FEvents.Listener<Events.MountSummon>) (e, call) -> {
            SUMMONED.add(e);
            if (cancelNext) {
                call.cancel();
            }
        });
        FEvents.listen(Events.MountDismiss.class, (java.util.function.Consumer<Events.MountDismiss>) DISMISSED::add);
        FEvents.listen(Events.SummonCreated.class, (java.util.function.Consumer<Events.SummonCreated>) CREATED::add);
    }

    private static void check(boolean ok, String what) {
        String line = (ok ? "PASS " : "FAIL ") + what;
        if (!ok) failed = true;
        LINES.add(line);
        if (ok) LOG.info("MOUNTTEST {}", line);
        else LOG.error("MOUNTTEST {}", line);
    }

    private static void tick(MinecraftServer server) {
        ticks++;
        if (ticks == 5) server.overworld().setChunkForced(0, 0, true);
        try {
            if (ticks == 40) run(server);
        } catch (Throwable t) {
            LOG.error("MOUNTTEST threw", t);
            check(false, "threw " + t);
        }
        if (ticks != 60) return;
        LINES.add(failed ? "RESULT FAIL" : "RESULT PASS");
        LOG.info("MOUNTTEST RESULT {}", failed ? "FAIL" : "PASS");
        try {
            Files.write(Path.of("mounttest-result.txt"), LINES);
        } catch (IOException e) {
            LOG.error("MOUNTTEST could not write the result file", e);
        }
        server.halt(false);
    }

    /** A fake player never joins the level or ticks, so Curios has not laid out its slots; this does what joining would. */
    private static void settle(ServerPlayer p) {
        top.theillusivec4.curios.api.CuriosApi.getCuriosInventory(p).ifPresent(inv -> {
            if (inv.getCurios().isEmpty()) inv.reset();
        });
        NeoForge.EVENT_BUS.post(new EntityTickEvent.Post(p));
    }

    private static void run(MinecraftServer server) {
        ServerLevel level = server.overworld();
        for (int x = -6; x <= 6; x++) {
            for (int z = -6; z <= 6; z++) {
                level.setBlockAndUpdate(AT.offset(x, -1, z), Blocks.STONE.defaultBlockState());
                for (int y = 0; y < 4; y++) level.setBlockAndUpdate(AT.offset(x, y, z), Blocks.AIR.defaultBlockState());
            }
        }
        ServerPlayer p = FVanilla.fakePlayer(level, "mounttest");
        p.setPos(AT.getX() + 0.5, AT.getY(), AT.getZ() + 0.5);
        settle(p);
        ItemStack lead = new ItemStack(FVanilla.item(FId.of("minecraft:lead")));

        // data and packets
        Mounts.Def def = Mounts.def(lead);
        check(def != null, "the test mount file loads");
        if (def == null) return;
        check(def.deathCooldown() != null && def.deathCooldown() == 100 && def.deathCooldownTicks() == 100,
            "death_cooldown is read (" + def.deathCooldown() + ")");
        check(def.walkOn() != null && def.walkOn().toString().equals("minecraft:lava"), "walk_on is read without its # (" + def.walkOn() + ")");
        check(def.climbs(), "climbs is read");
        check(Mounts.cooldownConfig() == 2400, "the default death cooldown is 2400 ticks (" + Mounts.cooldownConfig() + ")");
        check(FNet.registered(Mounts.TRAITS) && FNet.registered(Mounts.RIDER_ACTION), "both new packets are registered");
        Mounts.Traits traits = FNet.roundTrip(new Mounts.Traits(7, "minecraft:lava", true), server.registryAccess());
        check(new Mounts.Traits(7, "minecraft:lava", true).equals(traits), "the traits packet survives its codec (" + traits + ")");
        Mounts.RiderAction action = FNet.roundTrip(new Mounts.RiderAction(1, 33), server.registryAccess());
        check(new Mounts.RiderAction(1, 33).equals(action), "the rider action packet survives its codec (" + action + ")");

        check(Slots.set(p, Slots.MOUNT, 0, lead.copy()), "the mount item goes in the mount slot");
        settle(p);

        // a canceled summon event refuses the mount
        cancelNext = true;
        boolean out = Mounts.summon(p);
        cancelNext = false;
        check(!out && Mounts.active(p) == null && SUMMONED.size() == 1, "a canceled MountSummon refuses the mount (" + SUMMONED.size() + " events)");
        check(!SUMMONED.isEmpty() && SUMMONED.get(0).stack().is(lead.getItem()) && SUMMONED.get(0).player() == p,
            "MountSummon carries the player and the mount item");

        // a real summon
        out = Mounts.summon(p);
        Entity mount = Mounts.active(p);
        check(out && mount != null && mount.isAlive(), "the mount comes out");
        if (mount == null) return;
        check(Mounts.isSummoned(mount) && p.getUUID().equals(Mounts.ownerId(mount)) && Mounts.owner(mount) == p, "the mount knows its rider");
        check(Mounts.walksOn(mount, Fluids.LAVA.defaultFluidState()) && !Mounts.walksOn(mount, Fluids.WATER.defaultFluidState()),
            "the mount stands on lava and not water");
        check(mount instanceof LivingEntity living && living.canStandOnFluid(Fluids.LAVA.defaultFluidState()),
            "the walk_on mixin makes the horse stand on lava");
        check(Mounts.climbs(mount), "the mount climbs");

        // a mount hit counts as a summon: summon_damage scales it and the rider gets the credit
        p.getAttribute(StatAttributes.SUMMON_DAMAGE).setBaseValue(2.0);
        Zombie zombie = net.minecraft.world.entity.EntityTypes.ZOMBIE.create(level, net.minecraft.world.entity.EntitySpawnReason.MOB_SUMMONED);
        zombie.snapTo(AT.getX() + 3.5, AT.getY(), AT.getZ() + 0.5);
        zombie.setNoAi(true);
        level.addFreshEntity(zombie);
        float before = zombie.getHealth();
        zombie.hurtServer(level, Mounts.damageSource(mount, p), 3.0F);
        float dealt = before - zombie.getHealth();
        check(Math.abs(dealt - 6.0F) < 0.6F, "a mount hit takes summon_damage (3 -> " + dealt + ")");
        check(zombie.getLastHurtByMob() == p || zombie.getKillCredit() == p, "the rider is credited for the mount's hit");
        zombie.discard();
        p.getAttribute(StatAttributes.SUMMON_DAMAGE).setBaseValue(1.0);

        // the mount dies: dismissed with "died" and the item goes on cooldown
        DISMISSED.clear();
        mount.kill(level);
        check(!DISMISSED.isEmpty() && "died".equals(DISMISSED.get(0).reason()) && DISMISSED.get(0).stack().is(lead.getItem()),
            "a dead mount fires MountDismiss with reason died (" + (DISMISSED.isEmpty() ? "none" : DISMISSED.get(0).reason()) + ")");
        int left = Mounts.cooldownLeft(p, lead.getItem());
        check(left > 90 && left <= 100, "its item goes on the death cooldown (" + left + " ticks)");
        check(Mounts.active(p) == null && !Mounts.summon(p), "the mount is refused during the cooldown");
        Mounts.startCooldown(p, lead.getItem(), 0);
        check(Mounts.cooldownLeft(p, lead.getItem()) == 0 && Mounts.summon(p), "once the cooldown is over it comes back");
        DISMISSED.clear();
        Mounts.toggle(p);
        check(!DISMISSED.isEmpty() && "key".equals(DISMISSED.get(0).reason()), "the hotkey dismisses with reason key");
        edgeCases(p, lead);
        Slots.set(p, Slots.MOUNT, 0, ItemStack.EMPTY);

        // summon_count adds minions per summon item, and SummonCreated carries the item
        ItemStack stick = new ItemStack(FVanilla.item(FId.of("minecraft:stick")));
        check(Slots.set(p, Slots.SUMMON, 0, stick.copy()), "the summon item goes in the summon slot");
        settle(p);
        CREATED.clear();
        Summons.update(p);
        int one = Summons.minions(p).size();
        p.getAttribute(StatAttributes.SUMMON_COUNT).setBaseValue(1);
        Summons.update(p);
        List<Mob> minions = new ArrayList<>(Summons.minions(p));
        check(one == 1 && minions.size() == 2, "summon_count 1 adds a minion (" + one + " -> " + minions.size() + ")");
        check(!CREATED.isEmpty() && CREATED.stream().allMatch(e -> e.stack().is(stick.getItem())), "SummonCreated carries the summon item");
        Summons.dismiss(p);
        Slots.set(p, Slots.SUMMON, 0, ItemStack.EMPTY);
    }

    /** NeoForge's FakePlayer refuses to ride, so seat it the way startRiding would; a real player rides normally. */
    private static void ride(ServerPlayer p, Entity m) {
        if (p.getVehicle() == m) return;
        try {
            java.lang.reflect.Field vehicle = Entity.class.getDeclaredField("vehicle");
            java.lang.reflect.Field passengers = Entity.class.getDeclaredField("passengers");
            vehicle.setAccessible(true);
            passengers.setAccessible(true);
            vehicle.set(p, m);
            passengers.set(m, com.google.common.collect.ImmutableList.of(p));
        } catch (ReflectiveOperationException e) {
            check(false, "the test can seat the fake player (" + e + ")");
        }
    }

    /** Every other way a mount is put away, a second summon while one is out, and an empty mount slot. */
    private static void edgeCases(ServerPlayer p, ItemStack lead) {
        for (String reason : new String[] {"rider_off", "item_gone", "rider_died", "dimension", "logout"}) {
            Slots.set(p, Slots.MOUNT, 0, lead.copy());
            settle(p);
            boolean up = Mounts.summon(p);
            Entity m = Mounts.active(p);
            if (!up || m == null) {
                check(false, "the mount comes out before " + reason);
                continue;
            }
            ride(p, m);
            check(p.getVehicle() == m, "the rider sits on the mount before " + reason);
            DISMISSED.clear();
            p.tickCount = 0;
            switch (reason) {
                case "rider_off" -> {
                    p.stopRiding();
                    NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(p));
                }
                case "item_gone" -> {
                    Slots.set(p, Slots.MOUNT, 0, ItemStack.EMPTY);
                    NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(p));
                }
                case "rider_died" -> NeoForge.EVENT_BUS.post(new LivingDeathEvent(p, p.damageSources().generic()));
                case "dimension" -> NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerChangedDimensionEvent(p, Level.OVERWORLD, Level.NETHER));
                default -> NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedOutEvent(p));
            }
            String got = DISMISSED.isEmpty() ? "none" : DISMISSED.get(0).reason();
            check(DISMISSED.size() == 1 && reason.equals(got) && m.isRemoved() && Mounts.active(p) == null,
                "the mount is put away with reason " + reason + " (" + got + ", " + DISMISSED.size() + " events)");
            check(Mounts.cooldownLeft(p, lead.getItem()) == 0, "only a mount's death starts the cooldown, not " + reason);
        }
        Slots.set(p, Slots.MOUNT, 0, lead.copy());
        settle(p);
        Mounts.summon(p);
        Entity first = Mounts.active(p);
        DISMISSED.clear();
        Mounts.summon(p);
        Entity second = Mounts.active(p);
        check(first != null && second != null && first != second && first.isRemoved() && !second.isRemoved()
            && DISMISSED.size() == 1 && "other".equals(DISMISSED.get(0).reason()), "a second summon replaces the first mount");
        Mounts.dismiss(p);
        Slots.set(p, Slots.MOUNT, 0, ItemStack.EMPTY);
        int before = SUMMONED.size();
        check(!Mounts.summon(p) && Mounts.active(p) == null && SUMMONED.size() == before, "an empty mount slot summons nothing and posts no event");
    }
}
