package com.fundamentum.quest;

import static com.fundamentum.losstest.LossSelfTest.AT;
import static com.fundamentum.losstest.LossSelfTest.check;
import static com.fundamentum.losstest.LossSelfTest.count;

import com.fundamentum.port.FId;
import com.fundamentum.port.FVanilla;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Collect quests take the items they ask for, once each. Part of {@code -Plosstest}. */
public final class QuestLossChecks {
    private QuestLossChecks() { }

    private static final FId FIRST = FId.of("losstest", "gems_a");
    private static final FId SECOND = FId.of("losstest", "gems_b");
    private static final FId LOGS = FId.of("losstest", "logs");
    private static final FId SHOW = FId.of("losstest", "show");

    public static void run(ServerLevel level) {
        ServerPlayer p = FVanilla.fakePlayer(level, "lossquest");
        p.setPos(AT.getX() + 0.5, AT.getY(), AT.getZ() + 0.5);
        Mob villager = EntityTypes.VILLAGER.create(level, EntitySpawnReason.COMMAND);
        villager.setPos(AT.getX() + 1.5, AT.getY(), AT.getZ() + 0.5);

        // ready by the last look, then the items are put away
        check(Quests.accept(p, FIRST) == null, "taking a collect quest");
        p.getInventory().add(new ItemStack(Items.DIAMOND, 10));
        Quests.update(p, Quests.get(FIRST));
        check(Quests.ready(p, FIRST), "ten diamonds make it ready");
        p.getInventory().clearContent();
        Quests.talk(p, villager);
        check(Quests.active(p, FIRST) && !Quests.done(p, FIRST), "a quest is not handed in once its items are gone");
        p.getInventory().add(new ItemStack(Items.DIAMOND, 4));
        check(!Quests.complete(p, FIRST) && count(p, Items.DIAMOND) == 4, "too few items complete nothing and stay with the player");
        p.getInventory().clearContent();

        // one stack for two quests
        check(Quests.accept(p, SECOND) == null, "taking a second quest for the same item");
        p.getInventory().add(new ItemStack(Items.DIAMOND, 10));
        Quests.update(p, Quests.get(FIRST));
        Quests.update(p, Quests.get(SECOND));
        Quests.talk(p, villager);
        check(Quests.done(p, FIRST) != Quests.done(p, SECOND) && count(p, Items.DIAMOND) == 0,
            "ten diamonds pay for one of two quests (first " + Quests.done(p, FIRST) + ", second " + Quests.done(p, SECOND) + ")");
        p.getInventory().add(new ItemStack(Items.DIAMOND, 12));
        Quests.talk(p, villager);
        check(Quests.done(p, FIRST) && Quests.done(p, SECOND) && count(p, Items.DIAMOND) == 2, "ten more pay for the other");

        // two objectives of one quest that both take oak logs
        p.getInventory().clearContent();
        check(Quests.accept(p, LOGS) == null, "taking a quest with overlapping objectives");
        p.getInventory().add(new ItemStack(Items.OAK_LOG, 10));
        Quests.update(p, Quests.get(LOGS));
        Quests.talk(p, villager);
        check(!Quests.done(p, LOGS) && count(p, Items.OAK_LOG) == 10, "ten oak logs do not count for both objectives");
        p.getInventory().add(new ItemStack(Items.BIRCH_LOG, 10));
        Quests.update(p, Quests.get(LOGS));
        check(Quests.ready(p, LOGS), "ten birch logs besides fill the any-log objective (" + Quests.progress(p, LOGS) + ")");
        Quests.talk(p, villager);
        check(Quests.done(p, LOGS) && count(p, Items.OAK_LOG) == 0 && count(p, Items.BIRCH_LOG) == 0, "and both kinds are taken");

        // nothing is taken when the quest says so, and the quest completes by itself
        p.getInventory().add(new ItemStack(Items.EMERALD, 3));
        check(Quests.accept(p, SHOW) == null && Quests.done(p, SHOW) && count(p, Items.EMERALD) == 3, "a consume false objective takes nothing");
        p.getInventory().clearContent();
    }
}
