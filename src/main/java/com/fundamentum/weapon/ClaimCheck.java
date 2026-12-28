package com.fundamentum.weapon;

import com.fundamentum.port.FVanilla;
import com.fundamentum.whip.WhipTargets;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.BlockAttachedEntity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import org.jspecify.annotations.Nullable;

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

        Pending(DamageSource source, Entity target, Runnable accepted) {
            this.source = source;
            this.target = target;
            this.accepted = accepted;
        }

        void answer(LivingIncomingDamageEvent event) {
            if (!reached && event.getSource() == source && event.getEntity() == target) {
                reached = true;
                accepted.run();
            }
        }
    }

    private ClaimCheck() { }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, LivingIncomingDamageEvent.class, ClaimCheck::incoming);
    }

    /** Last in line and never called for a cancelled event, so every claim mod has had its say. */
    private static void incoming(LivingIncomingDamageEvent event) {
        Pending striking = STRIKING.get();
        if (striking != null) {
            striking.answer(event);
        }
        Pending waiting = WAITING.get();
        if (waiting != null && event.getSource() == waiting.source) {
            WAITING.remove();
            waiting.answer(event);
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
            accepted.run();
        }
        Pending outer = STRIKING.get();
        STRIKING.set(hit);
        boolean hurt;
        try {
            hurt = FVanilla.hurt(target, source, amount);
        } finally {
            if (outer == null) {
                STRIKING.remove();
            } else {
                STRIKING.set(outer);
            }
        }
        return hurt ? Answer.HURT : hit.reached ? Answer.ALLOWED : Answer.REFUSED;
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
    public static void whenAccepted(LivingIncomingDamageEvent event, Runnable accepted) {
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
            || target instanceof BlockAttachedEntity hanging && !target.level().mayInteract(player, hanging.getPos())) {
            return false;
        }
        boolean before = ASKING.get();
        ASKING.set(true);
        try {
            return !NeoForge.EVENT_BUS.post(new AttackEntityEvent(player, target)).isCanceled();
        } finally {
            ASKING.set(before);
        }
    }
}
