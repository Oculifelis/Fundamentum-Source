package com.fundamentum.weapon;

import com.fundamentum.whip.WhipTargets;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * May a weapon's own hit (a cord, a throw, a sweep) touch this entity? A left click asks land claims through
 * {@link AttackEntityEvent}; these hits never go through a left click, so they ask the same question here. Only for what
 * the living damage events do not cover: armor stands, boats, minecarts, paintings, item frames and the like. Creatures
 * and players are left to those events, so a sweep through a crowd does not count as a left click on each of them.
 *
 * <p>Those events only guard the damage. Whatever else a weapon does to a creature (a pull, a stagger, fire, an effect) goes
 * through {@link #strike} when it comes with damage and {@link #touch} when it does not.
 */
public final class ClaimCheck {
    private static final ThreadLocal<Boolean> ASKING = ThreadLocal.withInitial(() -> false);

    private static final ThreadLocal<Pending> STRIKING = new ThreadLocal<>();
    private static final ThreadLocal<Pending> WAITING = new ThreadLocal<>();

    /** A refused hit still leaves the short immunity behind: the entity, and the tick its last hit was refused. Server thread only. */
    private static final Map<Entity, Long> REFUSED_AT = new WeakHashMap<>();
    private static final int IMMUNE_TICKS = 10;

    /** How a {@link #strike} or {@link #touch} ended. ALLOWED: nothing refused it, but no damage was dealt. */
    public enum Answer {
        REFUSED, ALLOWED, HURT;

        public boolean allowed() {
            return this != REFUSED;
        }
    }

    /** A hit whose damage event is still to come, and what to do once nothing has cancelled it. */
    private static final class Pending {
        final DamageSource source;
        final Entity target;
        final Runnable accepted;
        boolean reached;
        boolean refused;
        private boolean done;

        Pending(DamageSource source, Entity target, Runnable accepted) {
            this.source = source;
            this.target = target;
            this.accepted = accepted;
        }

        boolean is(DamageSource source, Entity target) {
            return this.source == source && this.target == target;
        }

        void run() {
            if (!done && !refused) {
                done = true;
                accepted.run();
            }
        }
    }

    private ClaimCheck() { }

    public static void init() {
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, LivingAttackEvent.class, ClaimCheck::attacked);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, true, LivingHurtEvent.class, ClaimCheck::hurting);
    }

    /** Last in line and never called for a cancelled event. A shield or the short immunity may still swallow the hit. */
    private static void attacked(LivingAttackEvent event) {
        Pending striking = STRIKING.get();
        if (striking != null && striking.is(event.getSource(), event.getEntity())) {
            striking.reached = true;
        }
    }

    /** The second event a claim mod may cancel. Also called when cancelled, because the hit still counts as landed then. */
    private static void hurting(LivingHurtEvent event) {
        if (!event.getEntity().level().isClientSide) {
            if (event.isCanceled()) {
                REFUSED_AT.put(event.getEntity(), event.getEntity().level().getGameTime());
            } else {
                REFUSED_AT.remove(event.getEntity());
            }
        }
        Pending striking = STRIKING.get();
        if (striking != null && striking.is(event.getSource(), event.getEntity())) {
            striking.refused |= event.isCanceled();
            striking.run();
        }
        Pending waiting = WAITING.get();
        if (waiting != null && waiting.is(event.getSource(), event.getEntity())) {
            WAITING.remove();
            waiting.refused = event.isCanceled();
            waiting.run();
        }
    }

    /**
     * Hurts {@code target} and runs {@code accepted} (fire, effects) just before the damage lands, only if nothing cancels
     * it. A hit that a shield or the short immunity after another hit swallows is still {@link Answer#ALLOWED}. Ask
     * {@link #mayHit} first, as for any hit.
     */
    public static Answer strike(Entity target, DamageSource source, float amount, Runnable accepted) {
        Entity whole = WhipTargets.whole(target);
        Pending hit = new Pending(source, whole, accepted);
        if (!(whole instanceof LivingEntity) || whole instanceof ArmorStand) {
            hit.reached = true; // no damage event for these: mayHit was the question
            hit.run();
        }
        Pending outer = STRIKING.get();
        STRIKING.set(hit);
        boolean hurt;
        try {
            hurt = target.hurt(source, amount);
        } finally {
            if (outer == null) {
                STRIKING.remove();
            } else {
                STRIKING.set(outer);
            }
        }
        if (!hit.reached || hit.refused) {
            return Answer.REFUSED;
        }
        if (!hit.done && swallowedByRefusal(whole)) {
            return Answer.REFUSED; // the second event never got to ask, and its last answer was no
        }
        hit.run(); // let through, but swallowed before the second event
        return hurt ? Answer.HURT : Answer.ALLOWED;
    }

    private static boolean swallowedByRefusal(Entity target) {
        Long at = REFUSED_AT.get(target);
        return at != null && target.level().getGameTime() - at <= IMMUNE_TICKS;
    }

    /** The same for something done to {@code target} without damage: asks as a left click would, creatures included. */
    public static Answer touch(@Nullable Entity attacker, Entity target, Runnable accepted) {
        if (!mayTouch(attacker, target)) {
            return Answer.REFUSED;
        }
        accepted.run();
        return Answer.ALLOWED;
    }

    /** From inside a damage event: runs {@code accepted} once every listener has let that damage through. */
    public static void whenAccepted(LivingHurtEvent event, Runnable accepted) {
        WAITING.set(new Pending(event.getSource(), event.getEntity(), accepted));
    }

    /** True while the attack event on the bus is only this question, so weapons that act on a left click must ignore it. */
    public static boolean asking() {
        return ASKING.get();
    }

    /**
     * False when a claim, spawn protection or the world border keeps {@code attacker} off {@code target}. The rules are the
     * left click's: spawn protection covers only what hangs on a block. Always true for anyone but a player.
     */
    public static boolean mayHit(@Nullable Entity attacker, Entity target) {
        if (!(attacker instanceof ServerPlayer player)) {
            return true;
        }
        Entity whole = WhipTargets.whole(target);
        if (whole instanceof LivingEntity && !(whole instanceof ArmorStand)) {
            return true;
        }
        return ask(player, target);
    }

    /** {@link #mayHit} for what no damage event will ask about, so creatures and players are asked about too. */
    public static boolean mayTouch(@Nullable Entity attacker, Entity target) {
        return !(attacker instanceof ServerPlayer player) || attacker == target || ask(player, target);
    }

    private static boolean ask(ServerPlayer player, Entity target) {
        if (!target.level().getWorldBorder().isWithinBounds(target.blockPosition())
            || target instanceof HangingEntity hanging && !target.level().mayInteract(player, hanging.getPos())) {
            return false;
        }
        boolean before = ASKING.get();
        ASKING.set(true);
        try {
            return !MinecraftForge.EVENT_BUS.post(new AttackEntityEvent(player, target));
        } finally {
            ASKING.set(before);
        }
    }
}
