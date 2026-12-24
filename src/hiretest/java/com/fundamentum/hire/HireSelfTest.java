package com.fundamentum.hire;

import com.fundamentum.event.FEvents;
import com.fundamentum.faction.Factions;
import com.fundamentum.link.Readouts;
import com.fundamentum.port.FId;
import com.fundamentum.port.FLife;
import com.fundamentum.port.FNet;
import com.fundamentum.port.FVanilla;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The hiring test, only in {@code gradlew runServer -Phiretest} (world under run-hiretest). Loads test factions, offers,
 * faction routes and tools, then checks mod gates, locks, costs with rank prices, spawning, orders, targets, loyalty,
 * the four upkeep models, term end, saving and the commands. Writes hiretest-result.txt and stops the server. Log lines
 * start with HIRETEST.
 */
public final class HireSelfTest {
    private HireSelfTest() { }

    private static final Logger LOG = LoggerFactory.getLogger("Fundamentum");
    private static final List<String> LINES = new ArrayList<>();
    private static final BlockPos AT = new BlockPos(8, 200, 8);
    private static final FId GUILD = FId.of("hiretest", "guild");
    private static final FId GUARDS = FId.of("hiretest", "guards");
    private static final FId UPKEEP_INV = FId.of("hiretest", "upkeep_inventory");
    private static final FId UPKEEP_CHEST = FId.of("hiretest", "upkeep_chest");
    private static final FId FADING = FId.of("hiretest", "fading");
    private static boolean failed;
    private static boolean hide;
    private static int ticks;

    public static void init() {
        if (System.getProperty("fundamentum.hiretest") == null) return;
        FLife.serverTick(HireSelfTest::tick);
        FEvents.listen(HireEvents.HireOffered.class, (e, call) -> {
            if (hide) call.cancel();
        });
    }

    static void check(boolean ok, String what) {
        String line = (ok ? "PASS " : "FAIL ") + what;
        if (!ok) failed = true;
        LINES.add(line);
        if (ok) LOG.info("HIRETEST {}", line);
        else LOG.error("HIRETEST {}", line);
    }

    private static void tick(MinecraftServer server) {
        ticks++;
        if (ticks == 5) server.overworld().setChunkForced(0, 0, true);
        if (ticks != 40) return;
        try {
            run(server);
        } catch (Throwable t) {
            LOG.error("HIRETEST threw", t);
            check(false, "threw " + t);
        }
        LINES.add(failed ? "RESULT FAIL" : "RESULT PASS");
        LOG.info("HIRETEST RESULT {}", failed ? "FAIL" : "PASS");
        try {
            Files.write(Path.of("hiretest-result.txt"), LINES);
        } catch (IOException e) {
            LOG.error("HIRETEST could not write the result file", e);
        }
        server.halt(false);
    }

    private static int count(Container c, net.minecraft.world.item.Item item) {
        int n = 0;
        for (int i = 0; i < c.getContainerSize(); i++) {
            if (c.getItem(i).is(item)) n += c.getItem(i).getCount();
        }
        return n;
    }

    private static HireOffersMsg.Entry entry(HireOffersMsg msg, FId id) {
        return msg.offers().stream().filter(x -> x.id().equals(id.toString())).findFirst().orElse(null);
    }

    private static void clearInv(ServerPlayer p) {
        p.getInventory().clearContent();
    }

    private static void run(MinecraftServer server) {
        ServerLevel level = server.overworld();
        for (Mob m : level.getEntitiesOfClass(Mob.class, new net.minecraft.world.phys.AABB(AT).inflate(48))) m.discard();
        for (int x = -6; x <= 6; x++) {
            for (int z = -6; z <= 6; z++) {
                level.setBlockAndUpdate(AT.offset(x, -1, z), Blocks.STONE.defaultBlockState());
                for (int y = 0; y < 4; y++) level.setBlockAndUpdate(AT.offset(x, y, z), Blocks.AIR.defaultBlockState());
            }
        }
        HireStore st = Hiring.store();
        check(st != null, "the contract store exists");
        if (st == null) return;
        st.contracts.clear();
        ServerPlayer p = FVanilla.fakePlayer(level, "hiretest");
        p.setPos(AT.getX() + 0.5, AT.getY(), AT.getZ() + 0.5);
        Hiring.bindOwner(p);

        // data and gates
        check(Hiring.offer(GUARDS) != null && Hiring.offer(UPKEEP_INV) != null && Hiring.offer(UPKEEP_CHEST) != null
            && Hiring.offer(FADING) != null, "offers load (" + Hiring.offers().keySet() + ")");
        check(Hiring.offer(FId.of("hiretest", "gated")) == null, "needs_mods with a missing mod drops the offer");
        check(Hiring.offer(FId.of("hiretest", "unless")) == null, "unless_mods with a present mod drops the offer");
        check(Hiring.offer(FId.of("hiretest", "switched_off")) == null, "enabled false drops the offer");
        check(Hiring.offer(GUARDS).loyaltyStart() == 50 && Hiring.offer(GUARDS).loss("upkeep_missed") == 20, "an offer merges over its faction's defaults");
        check(!Hiring.routeOn(GUILD, Hiring.ROUTE_BANNER) && Hiring.routeOn(GUILD, Hiring.ROUTE_RECRUITER)
            && Hiring.routeOn(GUILD, Hiring.ROUTE_CONTRACT_ITEM), "faction routes switch per route");
        check(Hiring.tool(FId.of("minecraft", "paper")) != null && Hiring.tool(FId.of("minecraft", "stick")) != null, "hire tools load");
        check(com.fundamentum.command.ServerCommands.root(server).getChild("hire") != null
            && com.fundamentum.command.ServerCommands.root(server).getChild("fundamentum").getChild("hire") != null, "the hire commands are registered");

        // locks
        Factions.setRep(p, GUILD, -50);
        Offer guards = Hiring.offer(GUARDS);
        check(String.valueOf(Hiring.locked(p, guards, null, null)).startsWith("needs rank"), "a rank below min_rank locks the offer");
        Factions.setRep(p, GUILD, 30);
        check(Hiring.locked(p, guards, null, null) == null, "the right rank unlocks it");
        hide = true;
        check(Hiring.offers(p, null, null).stream().noneMatch(v -> v.offer().id().equals(GUARDS)), "a cancelled HireOffered hides the offer");
        hide = false;
        Mob villager = (Mob) EntityTypes.VILLAGER.create(level, EntitySpawnReason.COMMAND);
        Mob zombie = (Mob) EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
        check(Hiring.offeredBy(guards, villager, null, p) && !Hiring.offeredBy(guards, zombie, null, p), "only listed recruiters offer it");

        // the offer list packet
        Factions.setRep(p, GUILD, -50);
        HireOffersMsg.Entry lockedEntry = entry(HireOffersMsg.of(p, Hiring.offers(p, null, null)), GUARDS);
        check(lockedEntry != null && lockedEntry.locked().startsWith("needs rank") && "neutral".equals(lockedEntry.rank()),
            "the offer list carries the rank lock and its reason (" + (lockedEntry == null ? "missing" : lockedEntry.locked()) + ")");
        Factions.setRep(p, GUILD, 30);
        HireOffersMsg sent = HireOffersMsg.of(p, Hiring.offers(p, null, null));
        HireOffersMsg.Entry open = entry(sent, GUARDS);
        check(open != null && open.locked().isEmpty() && "Guild guards".equals(open.name()) && open.termTicks() == Offer.DAY
            && open.units().equals(List.of(new HireOffersMsg.Unit("minecraft:vindicator", 2, 2))),
            "the offer list holds the open offer's name, units and term (" + open + ")");
        check(open != null && open.costs().size() == 2
            && open.costs().get(0).parts().equals(List.of(new HireOffersMsg.Part("item", "minecraft:emerald", 2)))
            && open.costs().get(1).parts().equals(List.of(new HireOffersMsg.Part("xp", "", 1))),
            "the offer list holds every cost bundle at the rank price (" + (open == null ? "missing" : open.costs()) + ")");
        check(sent.offers().stream().noneMatch(x -> x.id().equals("hiretest:gated")), "the offer list leaves out dropped offers");
        check(FNet.roundTrip(sent, server.registryAccess()).equals(sent), "the offer list survives the network codec");

        // costs
        clearInv(p);
        Hiring.HireResult broke = Hiring.hire(p, GUARDS, null, 0);
        check(!broke.ok() && broke.refused().startsWith("needs"), "no emeralds, no hire (" + broke.refused() + ")");
        p.getInventory().add(new ItemStack(Items.EMERALD, 10));
        int repBefore = Factions.rep(p, GUILD);
        Hiring.HireResult r = Hiring.hire(p, GUARDS, null, 0);
        check(r.ok(), "hiring with emeralds works (" + r.refused() + ")");
        if (!r.ok()) return;
        Contract c = r.contract();
        check(count(p.getInventory(), Items.EMERALD) == 8, "the friendly rank price halves the cost (" + count(p.getInventory(), Items.EMERALD) + " left)");
        check(Factions.rep(p, GUILD) == repBefore + 5, "the hire act raises standing");
        check(c.units.size() == 2 && c.loyalty == 50 && c.termEnd == Offer.DAY, "the contract has two units, start loyalty and a term");
        List<Mob> units = Hiring.units(c);
        check(units.size() == 2 && units.stream().allMatch(m -> Hiring.ownedBy(m, p) && m.isPersistenceRequired()), "the units are tagged and persistent");
        check(units.stream().allMatch(m -> m.getItemBySlot(EquipmentSlot.MAINHAND).is(Items.IRON_AXE)), "the units carry their equipment");
        p.giveExperienceLevels(5);
        Hiring.HireResult alt = Hiring.hire(p, GUARDS, null, 1);
        check(alt.ok() && p.experienceLevel == 4, "an alternative cost bundle pays in levels");
        if (alt.ok()) Hiring.dismiss(alt.contract(), false);

        // orders and targets
        Mob unit = units.get(0);
        check(Hiring.order(p, c, Hiring.Order.stay(AT.east(3))) && Hiring.STAY.equals(c.order) && AT.east(3).equals(c.orderPos()), "stay holds a point");
        check(Hiring.order(p, c, Hiring.Order.guard(AT, 6)) && Hiring.GUARD.equals(c.order) && c.orderRadius == 6, "guard holds an area");
        Mob pillager = (Mob) EntityTypes.PILLAGER.create(level, EntitySpawnReason.COMMAND);
        pillager.setPos(AT.getX() + 2.5, AT.getY(), AT.getZ() + 0.5);
        level.addFreshEntity(pillager);
        check(HireRuntime.wanted(unit, c, guards, pillager), "a faction enemy is a target");
        check(!HireRuntime.wanted(unit, c, guards, p) && !HireRuntime.wanted(unit, c, guards, units.get(1)), "the owner and the squad are never targets");
        Hiring.order(p, c, Hiring.Order.of(Hiring.PASSIVE));
        check(!HireRuntime.wanted(unit, c, guards, pillager), "a passive squad picks no fights");
        Hiring.order(p, c, Hiring.Order.of(Hiring.AGGRESSIVE));
        Hiring.addLoyalty(c, -40);
        check(!Hiring.order(p, c, Hiring.Order.attack(pillager)), "low loyalty refuses an attack order");
        Hiring.addLoyalty(c, 40);
        check(Hiring.order(p, c, Hiring.Order.attack(pillager)), "loyal units take an attack order");
        pillager.discard();
        check(HireOrderMsg.apply(p, new HireOrderMsg(Hiring.STAY, AT, -1)) >= 1 && Hiring.STAY.equals(c.order) && AT.equals(c.orderPos()),
            "an order wheel pick reaches the contracts");
        check(HireOrderMsg.apply(p, new HireOrderMsg("dance", AT, -1)) == 0, "the order wheel refuses unknown orders");
        check(Hiring.order(p, c, Hiring.Order.follow()) && Hiring.FOLLOW.equals(c.order), "follow");

        // loyalty
        Hiring.addLoyalty(c, 500);
        check(c.loyalty == 100, "loyalty stops at its max");
        check(guards.gift(FId.of("minecraft", "bread")) == 5, "gifts read from data");

        // upkeep model B: inventory
        clearInv(p);
        p.getInventory().add(new ItemStack(Items.EMERALD, 2));
        Contract inv = Hiring.hire(p, UPKEEP_INV, null, 0).contract();
        check(inv != null && count(p.getInventory(), Items.EMERALD) == 1, "the inventory-upkeep squad is hired");
        if (inv != null) {
            Hiring.advance(inv, Offer.MINUTE);
            check(count(p.getInventory(), Items.EMERALD) == 0 && inv.loyalty == 50, "upkeep is paid from the inventory");
            Hiring.advance(inv, Offer.MINUTE);
            check(inv.loyalty == 30, "a missed upkeep costs loyalty (" + inv.loyalty + ")");
            Hiring.dismiss(inv, false);
        }

        // upkeep model C: pay chest
        clearInv(p);
        p.getInventory().add(new ItemStack(Items.EMERALD, 1));
        Contract chest = Hiring.hire(p, UPKEEP_CHEST, null, 0).contract();
        BlockPos box = AT.west(4);
        level.setBlockAndUpdate(box, Blocks.CHEST.defaultBlockState());
        if (chest != null && level.getBlockEntity(box) instanceof Container cont) {
            cont.setItem(0, new ItemStack(Items.EMERALD, 2));
            check(Hiring.setPayChest(p, box) == 1, "the pay chest is marked");
            Hiring.advance(chest, Offer.MINUTE);
            check(count(cont, Items.EMERALD) == 1 && chest.loyalty == 50, "upkeep is paid from the pay chest");
            Hiring.dismiss(chest, false);
        } else {
            check(false, "the pay-chest squad and chest exist");
        }

        // model D: no upkeep, loyalty fades
        clearInv(p);
        p.getInventory().add(new ItemStack(Items.EMERALD, 1));
        Contract fade = Hiring.hire(p, FADING, null, 0).contract();
        check(fade != null && fade.loyalty == 10, "the fading squad starts at its own loyalty");
        if (fade != null) {
            List<Mob> fu = Hiring.units(fade);
            Hiring.advance(fade, Offer.MINUTE / 2);
            check(Hiring.contract(fade.id) != null && fade.loyalty < 10, "loyalty fades without upkeep (" + fade.loyalty + ")");
            Hiring.advance(fade, 10 * Offer.MINUTE);
            check(Hiring.contract(fade.id) == null && fu.stream().allMatch(Mob::isRemoved), "faded loyalty deserts and vanishes");
        }

        // conditions and readouts
        check(com.fundamentum.condition.Conditions.test(JsonParser.parseString("{\"type\":\"hirelings\",\"min\":2}"), p),
            "the hirelings condition counts units");
        Readouts.Reading reading = Readouts.read(Hiring.READOUT, Readouts.Query.of(p)).orElse(null);
        check(reading != null && reading.value() == 2, "the hirelings readout counts units");

        // saving
        String saved = HireStore.write(st);
        HireStore back = HireStore.read(saved);
        Contract again = back.contracts.get(c.id);
        check(again != null && again.units.equals(c.units) && again.loyalty == c.loyalty && again.order.equals(c.order)
            && again.paid.equals(c.paid) && again.termEnd == c.termEnd, "contracts save and load");

        // model A: fee per term, then the term ends
        Hiring.advance(c, Offer.DAY + Offer.MINUTE);
        check(Hiring.contract(c.id) == null, "the contract ends with its term");
        check(units.stream().allMatch(m -> m.getPersistentData().getLongOr(HireRuntime.LEAVE_TAG, 0) > 0 && Hiring.contractOf(m) == null),
            "units leave when the term ends");
        for (Mob m : units) m.discard();
        Hiring.unbindOwner(p);
    }
}
