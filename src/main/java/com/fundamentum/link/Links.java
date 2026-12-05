package com.fundamentum.link;

import com.fundamentum.element.ElementAuras;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;

/** Starts the signal bus and the readouts Fundamentum answers itself. */
public final class Links {
    private Links() { }

    private static boolean initialised;

    /** Called once while Fundamentum loads, after the event types are registered. */
    public static synchronized void init() {
        if (initialised) return;
        initialised = true;
        Signals.wire();
        Readouts.register(LinkIds.AURA, Links::auras);
    }

    /**
     * Aura readout. Value is the strongest aura strength (0 when none). Text {@code keys} lists the aura keys, and a
     * number named after each key gives its strength. The entity is the query entity, or the nearest living entity
     * within a block of the query position.
     */
    private static Readouts.Reading auras(Readouts.Query q) {
        LivingEntity target = q.entity() instanceof LivingEntity l ? l : null;
        if (target == null && q.level() != null) {
            List<LivingEntity> near = q.level().getEntitiesOfClass(LivingEntity.class, new AABB(q.pos()).inflate(1));
            if (!near.isEmpty()) target = near.get(0);
        }
        if (target == null) return null;
        double top = 0;
        Map<String, Double> numbers = new LinkedHashMap<>();
        StringBuilder keys = new StringBuilder();
        for (ElementAuras.Aura a : ElementAuras.get(target)) {
            top = Math.max(top, a.strength());
            numbers.put(a.key(), (double) a.strength());
            if (keys.length() > 0) keys.append(',');
            keys.append(a.key());
        }
        return new Readouts.Reading(top, numbers, Map.of("keys", keys.toString()));
    }
}
