package com.fundamentum.mixin;

import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Reads a thrown trident's item, so its hits run that item's traits. */
@Mixin(ThrownTrident.class)
public interface ThrownTridentAccessor {
    @Accessor("tridentItem")
    ItemStack fundamentum$tridentItem();
}
