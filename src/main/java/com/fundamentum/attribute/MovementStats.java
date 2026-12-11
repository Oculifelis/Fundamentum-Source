package com.fundamentum.attribute;

import com.fundamentum.port.FId;
import java.util.UUID;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

/**
 * Applies the movement stats. climb_speed scales the speed of climbing up ladders, vines and scaffolding, and sprint_speed
 * scales the extra speed sprinting gives (vanilla adds 30%). Swim speed is NeoForge's own stat, so this class leaves it alone.
 */
public final class MovementStats {
    private MovementStats() { }

    /** The modifier sprint_speed puts on movement speed while sprinting. */
    public static final UUID SPRINT = AttributeBonus.uuid(FId.of("fundamentum", "sprint_speed").vanilla());
    /** The movement speed bonus vanilla gives a sprinting creature. */
    private static final double VANILLA_SPRINT = 0.3;

    /** The upward climbing speed {@code up} times the creature's climb_speed. */
    public static double climb(LivingEntity entity, double up) {
        AttributeInstance a = entity.getAttribute(StatAttributes.CLIMB_SPEED.get());
        return a == null ? up : up * a.getValue();
    }

    /** Sets or clears the sprint_speed modifier when a creature starts or stops sprinting. */
    public static void sprint(LivingEntity entity, boolean sprinting) {
        AttributeInstance speed = entity.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed == null) return;
        speed.removeModifier(SPRINT);
        AttributeInstance a = entity.getAttribute(StatAttributes.SPRINT_SPEED.get());
        if (!sprinting || a == null || a.getValue() == 1) return;
        double extra = (1 + VANILLA_SPRINT * a.getValue()) / (1 + VANILLA_SPRINT) - 1;
        speed.addTransientModifier(new AttributeModifier(SPRINT, "fundamentum sprint_speed", extra, AttributeModifier.Operation.MULTIPLY_TOTAL));
    }
}
