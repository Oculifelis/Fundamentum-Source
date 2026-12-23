package com.fundamentum.element;

import net.minecraftforge.eventbus.api.IEventBus;

/**
 * Elemental interactions (1.25.0), built on {@link com.fundamentum.damage.Elements}: an element is a damage type or a
 * damage type tag, nothing more. Hits leave auras ({@link ElementAuras}), hits on an aura of another element react
 * ({@link ElementReactions}), creatures and gear resist ({@link ElementAffinities}), mods hook it all through
 * {@link ElementEvents}, and {@code /fundamentum element} inspects it ({@link ElementCommand}). All of it is data; the
 * vanilla set (fire, ice, water, electric, arcane magic, shadow wither, explosions) ships as the built-in datapack
 * "Fundamentum: vanilla elements" ({@code mod/fundamentum:datapacks/elements_default}). The pack is offered only while the
 * elements system is on ({@link com.fundamentum.system.Systems#ELEMENTS}: the config switch, or a mod that calls on it);
 * {@link com.fundamentum.system.SystemPacks} adds it. The schema is in {@code docs/ELEMENTS.md}.
 */
public final class ElementInteractions {
    public static void init(IEventBus modBus) {
        ElementAuras.init(modBus);
        ElementAffinities.init(modBus);
        com.fundamentum.compat.discount.AspectDiscounts.init(modBus);
        ElementReactions.init();
        ElementCommand.init();
        ElementSelfTest.init();
    }

    private ElementInteractions() {}
}
