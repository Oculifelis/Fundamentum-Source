package com.fundamentum.faction;

import com.fundamentum.mobgoal.MobGoals;
import com.fundamentum.port.FId;
import com.fundamentum.port.FVanilla;
import java.util.List;
import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The provoke part of the faction test, run over game ticks after the rest: a friendly-rank goal mob (vindicator,
 * factiontest:lantern) and a brain mob (piglin, factiontest:cult, the player in gold) turn on the provoking player, a
 * mob in no faction (zombified piglin) does not, members keep the target through the linger and let go after it, and
 * a data entry (a held torch) provokes while held. Entries switched off in data are not loaded.
 */
final class ProvokeSelfTest {
    private ProvokeSelfTest() { }

    private static final FId LANTERN = FId.of("factiontest", "lantern");
    private static final FId CULT = FId.of("factiontest", "cult");
    private static final FId SOURCE = FId.of("factiontest", "api");
    private static final int LINGER = 20;

    private static BiConsumer<Boolean, String> check;
    private static ServerPlayer p;
    private static Mob vindicator;
    private static Piglin piglin;
    private static Mob outsider;
    private static int start = -1;
    private static boolean done;
    private static boolean outsiderTargeted;
    private static boolean guarded;

    static void begin(ServerLevel level, BlockPos pos, int tick, BiConsumer<Boolean, String> check) {
        ProvokeSelfTest.check = check;
        start = tick;
        level.getServer().setDifficulty(Difficulty.NORMAL, true);
        p = FVanilla.fakePlayer(level, "provoketest");
        // fake players can be made invulnerable, and mobs never attack an invulnerable player, so provoke would draw no one
        p.setPermanentlyInvulnerable(false);
        // but it must not die: its hits are cancelled before they land
        if (!guarded) {
            guarded = true;
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent e) -> {
                if (e.getEntity() == p) e.setCanceled(true);
            });
        }
        p.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        p.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.GOLDEN_HELMET));
        Factions.setRep(p, LANTERN, 150);
        vindicator = FactionSelfTest.spawn(level, EntityTypes.VINDICATOR, -3);
        piglin = FactionSelfTest.spawn(level, EntityTypes.PIGLIN, 0);
        piglin.setImmuneToZombification(true);
        outsider = FactionSelfTest.spawn(level, EntityTypes.ZOMBIFIED_PIGLIN, 3);

        check.accept(Provoke.entries().containsKey(FId.of("factiontest", "torch")), "a provoke data entry loads (" + Provoke.entries().keySet() + ")");
        check.accept(!Provoke.entries().containsKey(FId.of("factiontest", "off")), "an entry with \"enabled\": false is not loaded");
        check.accept(Factions.isMember(vindicator, LANTERN) && Factions.isMember(piglin, CULT) && Factions.of(outsider).isEmpty(),
            "provoke test mobs: two members, one outsider");
        vindicator.setTarget(p);
        check.accept(vindicator.getTarget() == null, "before the provoke a friendly-rank member will not target the player");
        check.accept(!Provoke.start(p, FId.of("factiontest", "nope"), SOURCE), "an unknown faction cannot be provoked");
        check.accept(Provoke.start(p, LANTERN, SOURCE, 16, LINGER) && Provoke.start(p, CULT, SOURCE, 16, LINGER)
            && Provoke.isProvoking(p, LANTERN), "the API provoke starts");
    }

    static boolean done() {
        return done;
    }

    private static LivingEntity brainTarget(Mob m) {
        return m.getBrain().getMemory(MemoryModuleType.ATTACK_TARGET).orElse(null);
    }

    static void tick(int tick) {
        if (start < 0 || done) return;
        int t = tick - start;
        if (outsider.getTarget() == p || Provoke.provokedBy(outsider) != null) outsiderTargeted = true;
        if (t == 25) {
            check.accept(vindicator.getTarget() == p && Provoke.provokedBy(vindicator) == p,
                "a provoked friendly-rank goal mob targets the player (" + vindicator.getTarget() + ")");
            check.accept(MobGoals.factions().hostile(vindicator, p) && !MobGoals.factions().allied(vindicator, p),
                "the faction hook calls the provoking player hostile, not allied");
            check.accept(brainTarget(piglin) == p && Provoke.provokedBy(piglin) == p,
                "a provoked brain mob gets the player as its attack target (" + brainTarget(piglin) + ")");
            check.accept(!outsiderTargeted, "a mob in no faction is not provoked");
            Provoke.stop(p, LANTERN, SOURCE);
            Provoke.stop(p, CULT, SOURCE);
        }
        if (t == 25 + LINGER / 2) {
            check.accept(vindicator.getTarget() == p && Provoke.isProvoking(p, LANTERN), "members keep the target during the linger");
        }
        if (t == 25 + LINGER + 5) {
            check.accept(vindicator.getTarget() != p && Provoke.provokedBy(vindicator) == null && !Provoke.isProvoking(p, LANTERN),
                "after the linger the member lets go (" + vindicator.getTarget() + ")");
            check.accept(brainTarget(piglin) != p && Provoke.provokedBy(piglin) == null, "after the linger the brain mob lets go");
            check.accept(!MobGoals.factions().hostile(vindicator, p), "the friendly rank decides again");
            vindicator.setTarget(p);
            check.accept(vindicator.getTarget() != p, "the released friendly member refuses the player again (" + vindicator.getTarget() + ")");
            // data route: a held torch
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.TORCH));
            Provoke.poll(p);
            check.accept(Provoke.isProvoking(p, LANTERN) && !Provoke.isProvoking(p, CULT), "holding the data entry's item provokes its faction");
        }
        if (t == 25 + LINGER + 30) {
            check.accept(vindicator.getTarget() == p, "the data provoke draws the member in (" + vindicator.getTarget() + ")");
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            Provoke.poll(p);
            check.accept(Provoke.isProvoking(p, LANTERN), "putting the item away starts the entry's linger");
        }
        if (t == 25 + LINGER + 30 + 20) {
            check.accept(!Provoke.isProvoking(p, LANTERN) && vindicator.getTarget() != p, "after the entry's 0.5 s linger the member lets go");
            Provoke.start(p, LANTERN, SOURCE);
        }
        if (t == 25 + LINGER + 30 + 40) {
            boolean drawn = vindicator.getTarget() == p;
            Provoke.end(p);
            check.accept(drawn && !Provoke.isProvoking(p, LANTERN) && Provoke.provokedBy(vindicator) == null && vindicator.getTarget() != p,
                "start with defaults draws in, and end releases at once with no linger");
            check.accept(!outsiderTargeted, "the outsider was never provoked");
            for (Mob m : List.of(vindicator, piglin, outsider)) m.discard();
            done = true;
        }
        if (t > 400) {
            check.accept(false, "the provoke test never finished");
            done = true;
        }
    }
}
