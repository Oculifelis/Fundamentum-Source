package com.fundamentum.faction;

import com.fundamentum.condition.Conditions;
import com.fundamentum.event.Events;
import com.fundamentum.event.FEvents;
import com.fundamentum.mobgoal.MobGoals;
import com.fundamentum.mobgoal.goal.FactionTargetGoal;
import com.fundamentum.port.FId;
import com.fundamentum.port.FLife;
import com.fundamentum.port.FVanilla;
import com.fundamentum.unlock.Unlocks;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.block.Blocks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The faction test, only in {@code gradlew runServer -Pfactiontest} (world under run-factiontest). Loads two test
 * factions and an alignment axis, then checks rep, spill, clamping, ranks with their unlocks and one-time rewards,
 * cancelling, member mobs and villagers, attitudes, faction wars, villager prices, kill/break/custom acts, membership
 * with groups and min rank, alignment, conditions, drift and saving. Writes factiontest-result.txt and stops the server.
 * Log lines start with FACTIONTEST.
 */
public final class FactionSelfTest {
    private FactionSelfTest() { }

    private static final Logger LOG = LoggerFactory.getLogger("Fundamentum");
    private static final List<String> LINES = new ArrayList<>();
    private static final BlockPos AT = new BlockPos(8, 200, 8);
    private static final FId LANTERN = FId.of("factiontest", "lantern");
    private static final FId RAIDERS = FId.of("factiontest", "raiders");
    private static final FId ORDER = FId.of("factiontest", "order");
    private static boolean failed;
    private static boolean block;
    private static int rankEvents;
    private static int ticks;
    private static int ranAt;
    private static boolean finished;
    private static java.util.concurrent.CompletableFuture<Void> reload;
    /** pack.mcmeta for the second test pack, the same format as this tree's own packs. */
    private static final String PACK_META = "{\"pack\": {\"description\": \"factiontest extra\", \"min_format\": [121, 0], \"max_format\": [121, 0]}}";
    private static final FId SHARED = FId.of("factiontest", "shared");
    private static final FId WIPED = FId.of("factiontest", "wiped");
    private static final FId SQUIRE = FId.of("factiontest", "squire");
    private static final FId BOSS = FId.of("factiontest", "boss/lantern");
    private static final FId RIVALS = FId.of("factiontest", "rivals");
    private static final FId LOOP_A = FId.of("factiontest", "loop_a");
    private static final FId LOOP_B = FId.of("factiontest", "loop_b");
    private static final FId ORPHAN = FId.of("factiontest", "orphan");
    /** Keys the factiontest:switch condition reads; registered only after the data loaded. */
    private static final java.util.Set<String> SWITCHES = new java.util.HashSet<>();
    private static boolean switchSawPlayer;

    public static void init() {
        if (System.getProperty("fundamentum.factiontest") == null) return;
        FLife.serverTick(FactionSelfTest::tick);
        FEvents.listen(Events.RankChanged.class, e -> rankEvents++);
        FEvents.listen(Events.RepChanged.class, (e, call) -> {
            if (block) call.cancel();
        });
    }

    static void check(boolean ok, String what) {
        String line = (ok ? "PASS " : "FAIL ") + what;
        if (!ok) failed = true;
        LINES.add(line);
        if (ok) LOG.info("FACTIONTEST {}", line);
        else LOG.error("FACTIONTEST {}", line);
    }

    private static void tick(MinecraftServer server) {
        ticks++;
        if (ticks == 5) server.overworld().setChunkForced(0, 0, true);
        try {
            if (ticks == 20) reload = TwoPacks.start(server, PACK_META);
            if (ranAt == 0 && ticks >= 40 && reload != null && reload.isDone()) {
                ranAt = ticks;
                check(!reload.isCompletedExceptionally(), "the second test pack reloads");
                run(server);
                ProvokeSelfTest.begin(server.overworld(), AT, ticks, FactionSelfTest::check);
            }
            ProvokeSelfTest.tick(ticks);
            if (ranAt == 0 && ticks >= 400) {
                ranAt = ticks;
                check(false, "the second test pack never finished reloading");
            }
        } catch (Throwable t) {
            LOG.error("FACTIONTEST threw", t);
            check(false, "threw " + t);
        }
        if (ranAt == 0 || finished || ticks < ranAt + 20 || !(ProvokeSelfTest.done() || ticks > ranAt + 500)) return;
        finished = true;
        if (!ProvokeSelfTest.done()) check(false, "the provoke test never finished");
        LINES.add(failed ? "RESULT FAIL" : "RESULT PASS");
        LOG.info("FACTIONTEST RESULT {}", failed ? "FAIL" : "PASS");
        try {
            Files.write(Path.of("factiontest-result.txt"), LINES);
        } catch (IOException e) {
            LOG.error("FACTIONTEST could not write the result file", e);
        }
        server.halt(false);
    }

    private static int emeralds(ServerPlayer p) {
        int n = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (s.is(Items.EMERALD)) n += s.getCount();
        }
        return n;
    }

    static <T extends Mob> T spawn(ServerLevel level, EntityType<T> type, int dx) {
        T m = type.create(level, EntitySpawnReason.COMMAND);
        m.setPos(AT.getX() + dx + 0.5, AT.getY(), AT.getZ() + 3.5);
        m.setNoAi(false);
        level.addFreshEntity(m);
        return m;
    }

    private static void subfactions(ServerLevel level, ServerPlayer p) {
        Conditions.register("factiontest:switch", (j, c) -> {
            if (c.player() != null) switchSawPlayer = true;
            return SWITCHES.contains(j.get("key").getAsString());
        });
        FactionDef squire = Factions.get(SQUIRE);
        FactionDef boss = Factions.get(BOSS);
        check(squire != null && LANTERN.equals(squire.parent()) && boss != null && boss.requires() != null
            && Factions.get(RIVALS) != null && Factions.get(RIVALS).relation(LANTERN).requires() != null, "parent and requires parse");
        check(Factions.line(BOSS).stream().map(FactionDef::id).toList().equals(List.of(BOSS, SQUIRE, LANTERN)), "a faction's line runs up through its parents");
        check(Factions.line(LOOP_A).size() == 2 && Factions.line(LOOP_B).size() == 2, "a parent loop is cut");
        check(Factions.line(ORPHAN).size() == 1, "a missing parent ends the line");

        Mob vindicator = spawn(level, EntityTypes.VINDICATOR, -3);
        Mob pillager = spawn(level, EntityTypes.PILLAGER, 3);
        Mob husk = spawn(level, EntityTypes.HUSK, -5);
        Mob stray = spawn(level, EntityTypes.STRAY, 5);
        Mob drowned = spawn(level, EntityTypes.DROWNED, -1);
        Mob mule = spawn(level, EntityTypes.MULE, 1);
        Mob donkey = spawn(level, EntityTypes.DONKEY, 2);
        check(Factions.isMember(husk, SQUIRE) && Factions.isMember(husk, LANTERN) && !Factions.isMember(vindicator, SQUIRE),
            "a subfaction's mob counts as a member of the parent, not the other way");
        check(MobGoals.factions().allied(husk, vindicator) && MobGoals.factions().allied(vindicator, husk), "a subfaction's mob is allied with the parent's mobs");
        check(MobGoals.factions().hostile(husk, pillager) && MobGoals.factions().hostile(pillager, husk), "a subfaction's mob shares the parent's enemies");
        check(Factions.attitude(husk, p).equals(Factions.attitude(vindicator, p)), "a subfaction's mob treats the player by the parent's rank");
        check(Factions.isMember(mule, LOOP_A) && Factions.isMember(mule, LOOP_B), "a parent loop still loads");
        check(Factions.isMember(donkey, ORPHAN), "a faction with a missing parent still has its members");

        SWITCHES.clear();
        check(Factions.of(stray).isEmpty() && !Factions.isMember(stray, BOSS) && !Factions.isMember(stray, LANTERN),
            "a faction whose requires fails has no members and passes none to its parents");
        check(stray.targetSelector.getAvailableGoals().stream().anyMatch(g -> g.getGoal() instanceof FactionTargetGoal),
            "a mob of a switched-off faction still gets the target goal");
        check(!MobGoals.factions().allied(stray, vindicator), "a switched-off faction's mob is not allied with the parent's mobs");
        SWITCHES.add("boss");
        check(Factions.isMember(stray, BOSS) && Factions.isMember(stray, SQUIRE) && Factions.isMember(stray, LANTERN),
            "a condition registered after the data loaded turns the faction on, with its parents");
        check(MobGoals.factions().allied(stray, vindicator), "then its mob is allied with the parent's mobs");

        check(!MobGoals.factions().hostile(drowned, vindicator), "a relation whose requires fails counts as absent");
        SWITCHES.add("war");
        check(MobGoals.factions().hostile(drowned, vindicator) && MobGoals.factions().hostile(drowned, husk),
            "the relation counts once its requires holds, also against subfaction mobs");
        check(!switchSawPlayer, "faction and relation conditions are checked with no player");

        check(Factions.join(p, SQUIRE) == null, "the player joins a subfaction");
        check(Factions.member(p, SQUIRE) && Factions.member(p, LANTERN) && !Factions.joined(p, LANTERN)
            && Factions.memberships(p).equals(List.of(SQUIRE)), "a subfaction member counts as a member of the parent");
        check(cond("{\"type\":\"faction_member\",\"faction\":\"factiontest:lantern\"}", p), "faction_member sees the parent");
        check(!MobGoals.factions().hostile(drowned, pillager), "a relation that needs a player never holds between mobs");
        check(!Factions.leave(p, LANTERN) && Factions.leave(p, SQUIRE) && !Factions.member(p, LANTERN), "only the joined faction is left");
        SWITCHES.clear();
        for (Mob m : List.of(vindicator, pillager, husk, stray, drowned, mule, donkey)) m.discard();
    }

    private static boolean cond(String json, ServerPlayer p) {
        return Conditions.test(JsonParser.parseString(json), p);
    }

    private static void run(MinecraftServer server) {
        ServerLevel level = server.overworld();
        // mobs an earlier run left saved in the forced chunk would join this run's fights
        for (Mob m : level.getEntitiesOfClass(Mob.class, new net.minecraft.world.phys.AABB(AT.getX() - 48, AT.getY() - 48, AT.getZ() - 48,
            AT.getX() + 48, AT.getY() + 48, AT.getZ() + 48))) m.discard();
        for (int x = -6; x <= 6; x++) {
            for (int z = -6; z <= 6; z++) {
                level.setBlockAndUpdate(AT.offset(x, -1, z), Blocks.STONE.defaultBlockState());
                for (int y = 0; y < 4; y++) level.setBlockAndUpdate(AT.offset(x, y, z), Blocks.AIR.defaultBlockState());
            }
        }
        ServerPlayer p = FVanilla.fakePlayer(level, "factiontest");
        p.setPos(AT.getX() + 0.5, AT.getY(), AT.getZ() + 0.5);

        // data
        FactionDef lantern = Factions.get(LANTERN);
        check(lantern != null && Factions.get(RAIDERS) != null, "both test factions load (" + Factions.all().keySet() + ")");
        check(Factions.axes().containsKey(ORDER), "the alignment axis loads");
        check(lantern != null && lantern.ranks().size() == 4 && lantern.color() == 0xE0B040, "ranks and colour parse");
        check(Factions.PLAYER.saved() && Factions.PLAYER.copiesOnDeath(), "faction state is saved and kept through death");
        check(com.fundamentum.command.ServerCommands.root(server).getChild("fundamentum").getChild("faction") != null, "the faction command is registered");

        // two packs, one faction id
        FactionDef shared = Factions.get(SHARED);
        check(shared != null && shared.members().contains("minecraft:witch") && shared.members().contains("minecraft:evoker"),
            "members from both packs add up (" + (shared == null ? null : shared.members()) + ")");
        check(shared != null && shared.relations().containsKey(RAIDERS) && shared.relations().containsKey(LANTERN),
            "relations from both packs add up");
        check(shared != null && shared.color() == 0x222222 && "Shared Base".equals(shared.name()),
            "the top pack wins the colour, the lower pack's name stays");
        check(shared != null && shared.ranks().size() == 3 && shared.ranks().stream().anyMatch(r -> "b".equals(r.id()) && r.price() == 0.5),
            "ranks merge by id and the top pack's rank wins");
        FactionDef wiped = Factions.get(WIPED);
        check(wiped != null && wiped.members().equals(List.of("minecraft:ravager")) && !"Wiped Base".equals(wiped.name()),
            "\"replace\": true drops the lower copy");

        // rep, ranks, spill, rewards
        check(Factions.rep(p, LANTERN) == 0 && "neutral".equals(Factions.rank(p, LANTERN).id()), "rep starts at 0 (neutral)");
        int events = rankEvents;
        Factions.addRep(p, LANTERN, 150);
        check(Factions.rep(p, LANTERN) == 150 && "friendly".equals(Factions.rank(p, LANTERN).id()), "+150 reaches friendly");
        check(rankEvents == events + 1, "the rank change is posted");
        check(Factions.rep(p, RAIDERS) == -75, "half the change spills, negated, to the enemy faction (" + Factions.rep(p, RAIDERS) + ")");
        check(Unlocks.has(p, lantern.rankUnlock("friendly")) && !Unlocks.has(p, lantern.rankUnlock("neutral")), "the rank unlock follows the rank");
        check(emeralds(p) == 3 && Unlocks.has(p, FId.of("factiontest", "lantern_reward")), "the rank rewards are given (" + emeralds(p) + " emeralds)");
        Factions.setRep(p, LANTERN, 0);
        check(!Unlocks.has(p, lantern.rankUnlock("friendly")) && Unlocks.has(p, lantern.rankUnlock("neutral")), "falling a rank swaps the unlock back");
        Factions.setRep(p, LANTERN, 150);
        check(emeralds(p) == 3, "rank rewards are given only once");
        Factions.setRep(p, LANTERN, 5000);
        check(Factions.rep(p, LANTERN) == 1000 && "honoured".equals(Factions.rank(p, LANTERN).id()), "rep is clamped to max");
        block = true;
        boolean changed = Factions.setRep(p, LANTERN, 150);
        block = false;
        check(!changed && Factions.rep(p, LANTERN) == 1000, "a cancelled rep change keeps the old value");
        Factions.setRep(p, LANTERN, 150);

        // members and attitudes
        Mob vindicator = spawn(level, EntityTypes.VINDICATOR, -3);
        Mob pillager = spawn(level, EntityTypes.PILLAGER, 3);
        Villager cleric = spawn(level, EntityTypes.VILLAGER, 0);
        cleric.setVillagerData(cleric.getVillagerData().withProfession(level.registryAccess(), VillagerProfession.CLERIC));
        check(Factions.isMember(vindicator, LANTERN) && Factions.isMember(pillager, RAIDERS), "mobs belong by entity type");
        check(Factions.isMember(cleric, LANTERN), "a cleric villager belongs by profession");
        check(vindicator.targetSelector.getAvailableGoals().stream().anyMatch(g -> g.getGoal() instanceof FactionTargetGoal), "member mobs get the faction target goal");
        check(FactionDef.FRIENDLY.equals(Factions.attitude(vindicator, p)), "a friendly-rank member is friendly");
        check(!MobGoals.factions().hostile(vindicator, p) && MobGoals.factions().allied(vindicator, p), "the hook treats the player as an ally at friendly");
        vindicator.setTarget(p);
        check(vindicator.getTarget() == null, "a friendly member will not target the player");
        check(MobGoals.factions().hostile(vindicator, pillager) && MobGoals.factions().hostile(pillager, vindicator), "enemy factions' mobs are hostile to each other");
        check(MobGoals.factions().allied(vindicator, vindicator), "members of one faction are allies");
        Mob cowA = spawn(level, EntityTypes.COW, 6);
        Mob cowB = spawn(level, EntityTypes.COW, 7);
        check(MobGoals.factions().allied(cowA, cowB) && !MobGoals.factions().hostile(cowA, cowB),
            "two mobs of one type with no faction stay allies, as before factions");
        check(!MobGoals.factions().allied(cowA, vindicator) && !MobGoals.factions().allied(vindicator, cowA),
            "a faction member and a mob with no faction are not allies");
        cowA.discard();
        cowB.discard();
        // hooks stack over the data factions
        com.fundamentum.mobgoal.FactionHook peace = new com.fundamentum.mobgoal.FactionHook() {
            @Override
            public Answer hostility(Mob self, net.minecraft.world.entity.LivingEntity other) {
                return self.getType() == EntityTypes.VINDICATOR && other.getType() == EntityTypes.PILLAGER ? Answer.NO : Answer.PASS;
            }
        };
        Mob cowC = spawn(level, EntityTypes.COW, 5);
        com.fundamentum.mobgoal.FactionHook oldStyle = new com.fundamentum.mobgoal.FactionHook() {
            @Override
            public boolean hostile(Mob self, net.minecraft.world.entity.LivingEntity other) {
                return other == cowC;
            }
        };
        MobGoals.addFactions(peace);
        MobGoals.setFactions(oldStyle);
        check(!MobGoals.factions().hostile(vindicator, pillager) && MobGoals.factions().hostile(pillager, vindicator),
            "an added hook's NO beats the data factions, and its PASS leaves them");
        check(MobGoals.factions().hostile(vindicator, cowC), "an old-style hook still adds foes");
        check(MobGoals.factions().allied(vindicator, vindicator), "an old-style hook's false does not hide the hooks below");
        MobGoals.removeFactions(peace);
        MobGoals.setFactions(null);
        check(MobGoals.factions().hostile(vindicator, pillager) && !MobGoals.factions().hostile(vindicator, cowC),
            "removing the hooks leaves the data factions as they were");
        cowC.discard();
        Factions.setRep(p, LANTERN, -500);
        check(MobGoals.factions().hostile(vindicator, p), "at hated, members are hostile to the player");
        Factions.setRep(p, LANTERN, 150);

        // prices
        List<MerchantOffer> offers = cleric.getOffers();
        double k = Factions.priceFactor(cleric, p);
        int[] before = offers.stream().mapToInt(MerchantOffer::getSpecialPriceDiff).toArray();
        Factions.applyPrices(cleric, p);
        boolean scaled = !offers.isEmpty() && k < 1;
        for (int i = 0; i < offers.size() && scaled; i++) {
            MerchantOffer o = offers.get(i);
            scaled = o.getSpecialPriceDiff() - before[i] == (int) Math.round(o.getBaseCostA().getCount() * (k - 1));
        }
        check(scaled, "friendly rank lowers a member villager's prices (factor " + k + ", " + offers.size() + " offers)");

        // acts
        vindicator.die(p.damageSources().playerAttack(p));
        vindicator.discard(); // die() alone leaves the mob in the world, flagged dead, for later tests to hit
        check(Factions.rep(p, LANTERN) == 100, "killing a member costs 50 rep (" + Factions.rep(p, LANTERN) + ")");
        check(Factions.alignment(p, ORDER) == -2, "and pushes alignment (" + Factions.alignment(p, ORDER) + ")");
        pillager.die(p.damageSources().playerAttack(p));
        pillager.discard();
        check(Factions.rep(p, LANTERN) == 110, "killing an enemy member earns 10 rep (" + Factions.rep(p, LANTERN) + ")");
        check(Factions.act(p, "quest_done") == 1 && Factions.rep(p, LANTERN) == 140, "a custom act applies (" + Factions.rep(p, LANTERN) + ")");
        level.setBlockAndUpdate(AT.offset(0, 0, -3), Blocks.GOLD_BLOCK.defaultBlockState());
        p.gameMode.destroyBlock(AT.offset(0, 0, -3));
        check(Factions.rep(p, LANTERN) == 115, "breaking a listed block costs 25 rep (" + Factions.rep(p, LANTERN) + ")");

        // membership
        check(Factions.join(p, LANTERN) == null && Factions.member(p, LANTERN), "the player joins");
        check(Unlocks.has(p, lantern.memberUnlock()), "joining grants the member unlock");
        String why = Factions.join(p, RAIDERS);
        check(why != null && why.startsWith("already in"), "factions in one group exclude each other (" + why + ")");
        check(Factions.leave(p, LANTERN) && !Factions.member(p, LANTERN) && !Unlocks.has(p, lantern.memberUnlock()), "the player leaves");
        check(Factions.rep(p, LANTERN) == 15, "leaving costs the leave rep (" + Factions.rep(p, LANTERN) + ")");
        Factions.setRep(p, LANTERN, -500);
        check("rank too low".equals(Factions.join(p, LANTERN)), "joining needs the min rank");
        check(Factions.cannotJoin(p, FId.of("factiontest", "nope")) != null, "an unknown faction cannot be joined");

        // alignment and conditions
        Factions.setAlignment(p, ORDER, 50);
        check(Factions.alignment(p, ORDER) == 10, "alignment is clamped to the axis");
        Factions.addAlignment(p, ORDER, -30);
        check(Factions.alignment(p, ORDER) == -10, "alignment adds and clamps");
        Factions.setRep(p, LANTERN, 0);
        check(cond("{\"type\":\"faction_rep\",\"faction\":\"factiontest:lantern\",\"min\":0}", p), "faction_rep condition");
        check(cond("{\"type\":\"faction_rank\",\"faction\":\"factiontest:lantern\",\"rank\":\"neutral\"}", p)
            && !cond("{\"type\":\"faction_rank\",\"faction\":\"factiontest:lantern\",\"rank\":\"friendly\",\"at_least\":true}", p), "faction_rank condition");
        check(!cond("{\"type\":\"faction_member\",\"faction\":\"factiontest:lantern\"}", p), "faction_member condition");
        check(cond("{\"type\":\"alignment\",\"axis\":\"factiontest:order\",\"max\":-5}", p), "alignment condition");

        // drift
        Factions.setRep(p, LANTERN, 300);
        Factions.drift(p);
        check(Factions.rep(p, LANTERN) == 200, "rep drifts toward its rest value (" + Factions.rep(p, LANTERN) + ")");
        Factions.setRep(p, LANTERN, -50);
        Factions.drift(p);
        check(Factions.rep(p, LANTERN) == 0, "drift stops at the rest value (" + Factions.rep(p, LANTERN) + ")");

        // subfactions and conditions on factions and relations
        subfactions(level, p);

        // saving
        Factions.State s = Factions.PLAYER.get(p);
        Factions.State back = Factions.State.CODEC.parse(JsonOps.INSTANCE, Factions.State.CODEC.encodeStart(JsonOps.INSTANCE, s).getOrThrow()).getOrThrow();
        check(back.equals(s), "faction state survives its codec");
        cleric.discard();
    }
}
