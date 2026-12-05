package com.fundamentum.mobgoal;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;

/**
 * Who a mob counts as friend or foe, for {@code fundamentum:faction_target}, {@code call_allies} and
 * {@code follow_leader}. Hooks stack: mods add one with {@link MobGoals#addFactions}, the newest is asked first, and
 * the first hook with an opinion ({@link Answer#YES} or {@link Answer#NO}) decides. Fundamentum's data factions sit
 * below every added hook. When nobody has an opinion, nobody is hostile and only the same entity type is allied.
 *
 * <p>A hook written for the old single-hook API that only overrides {@link #hostile} or {@link #allied} still works:
 * a true answer counts as YES and a false one as no opinion, so it can add foes and friends but never hides the hooks
 * below it.
 */
public interface FactionHook {
    FactionHook DEFAULT = new FactionHook() { };

    /** A hook's answer. PASS hands the question to the next hook down. */
    enum Answer {
        YES, NO, PASS;

        public static Answer of(boolean b) {
            return b ? YES : NO;
        }
    }

    /** True when {@code self} should pick {@code other} as a target. */
    default boolean hostile(Mob self, LivingEntity other) {
        return false;
    }

    /** True when {@code other} is on {@code self}'s side (answers calls for help, can lead a pack). */
    default boolean allied(Mob self, LivingEntity other) {
        return other != self && other.getType() == self.getType();
    }

    /** This hook's answer to "is other hostile to self"; override to answer NO or PASS. */
    default Answer hostility(Mob self, LivingEntity other) {
        return hostile(self, other) ? Answer.YES : Answer.PASS;
    }

    /** This hook's answer to "is other allied to self"; override to answer NO or PASS. */
    default Answer alliance(Mob self, LivingEntity other) {
        return allied(self, other) ? Answer.YES : Answer.PASS;
    }
}
