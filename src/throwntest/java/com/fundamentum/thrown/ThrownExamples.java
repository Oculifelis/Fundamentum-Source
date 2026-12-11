package com.fundamentum.thrown;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * The example boomerang and throwing knife of the thrown weapon test (-Pthrowntest only; this folder never goes into a
 * jar). Fundamentum itself registers no items: a mod registers its own and gives them stats with
 * {@link ThrownWeapons#register} or data.
 */
public final class ThrownExamples {
    private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, "fundamentum");
    private static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, "fundamentum");
    /** A subclass with its own entity type (the test's seeker), drawn as its item. */
    public static final RegistryObject<EntityType<ThrownSelfTest.Seeker>> EXAMPLE_SEEKER = ENTITIES.register("example_seeker",
        () -> ThrownWeapons.typeBuilder(ThrownSelfTest.Seeker::new).build("example_seeker"));

    /** Called by {@link ThrownWeapons#init} when this class is on the class path. */
    public static void init(IEventBus modBus) {
        ThrownWeapons.EXAMPLE_BOOMERANG = ITEMS.register("example_boomerang", () -> new ThrownWeaponItem(new Item.Properties().stacksTo(1).durability(250)));
        ThrownWeapons.EXAMPLE_KNIFE = ITEMS.register("example_knife", () -> new ThrownWeaponItem(new Item.Properties().stacksTo(16)));
        ITEMS.register(modBus);
        ENTITIES.register(modBus);
        ThrownWeapons.drawAsItem(EXAMPLE_SEEKER);
        ThrownWeapons.register(ThrownWeapons.EXAMPLE_BOOMERANG.getId(), ThrownStats.BOOMERANG);
        ThrownWeapons.register(ThrownWeapons.EXAMPLE_KNIFE.getId(), new ThrownStats(1.6, 0.03, 0, 3, 1, true, false, true, 200, null));
    }

    private ThrownExamples() {}
}
