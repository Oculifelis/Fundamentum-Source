package com.fundamentum.covtest;

import com.fundamentum.enchant.FEnchantments;
import com.fundamentum.enchant.WeaponHook;
import com.fundamentum.port.FVanilla;
import com.fundamentum.scythe.Scythes;
import com.fundamentum.spear.ThrownSpear;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;

/** Checks for faults fixed in play: what a whirl, a heal and a thrown spear keep to. */
final class CovFixes {
    /** The creature a claim refuses, while one does. */
    private static Object refused;

    private CovFixes() { }

    private static void check(boolean ok, String what) {
        CovSelfTest.check(ok, what);
    }

    /** Changing the item in hand during a whirl starts the whirl's cooldown, as letting go does. */
    static void whirl(ServerPlayer p) {
        double walk = p.getAttributeValue(Attributes.MOVEMENT_SPEED);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.GOLDEN_HOE));
        Scythes.use(p, true, false);
        Scythes.tick(p);
        check(p.getAttributeValue(Attributes.MOVEMENT_SPEED) < walk - 1.0E-6, "scythe: the whirl starts and slows the player");
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STONE));
        Scythes.tick(p);
        check(Math.abs(p.getAttributeValue(Attributes.MOVEMENT_SPEED) - walk) < 1.0E-6, "scythe: another item in hand stops the whirl");
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.GOLDEN_HOE));
        Scythes.use(p, true, false);
        check(Math.abs(p.getAttributeValue(Attributes.MOVEMENT_SPEED) - walk) < 1.0E-6, "scythe: the whirl is on cooldown after the change of item");
        Scythes.use(p, false, false);
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
    }

    /** An enchantment's heal on a target asks claims first, and waits for the hit when there is one. */
    static void heal(ServerLevel level, ServerPlayer p, LivingEntity target) {
        ItemStack stack = new ItemStack(Items.STICK);
        stack.enchant(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(
            ResourceKey.create(Registries.ENCHANTMENT, Identifier.fromNamespaceAndPath("covtest", "mend_target"))), 1);
        target.setHealth(5.0F);
        NeoForge.EVENT_BUS.addListener((AttackEntityEvent e) -> {
            if (e.getTarget() == refused) e.setCanceled(true);
        });
        refused = target;
        FEnchantments.fire(new WeaponHook("covtest_heal", level, p, stack, target));
        check(target.getHealth() == 5.0F, "enchantment: no heal on a target a claim refuses (" + target.getHealth() + ")");
        refused = null;
        FEnchantments.fire(new WeaponHook("covtest_heal", level, p, stack, target));
        check(target.getHealth() == 8.0F, "enchantment: the heal reaches an allowed target (" + target.getHealth() + ")");
        WeaponHook hit = FEnchantments.fireHit(new WeaponHook("covtest_heal", level, p, stack, target));
        check(target.getHealth() == 8.0F, "enchantment: the heal waits for the hit (" + target.getHealth() + ")");
        hit.landed();
        check(target.getHealth() == 11.0F, "enchantment: the heal comes with the hit (" + target.getHealth() + ")");
        target.discard();
    }

    /** A spear that already struck stays spent after a save and load. */
    static void spear(ServerLevel level, ServerPlayer p) {
        ThrownSpear spear = new ThrownSpear(level, p, new ItemStack(Items.TRIDENT));
        CompoundTag tag = FVanilla.saveData(spear);
        check(!tag.getBooleanOr("dealt_damage", false), "spear: a fresh throw saves as not spent");
        tag.putBoolean("dealt_damage", true);
        FVanilla.loadInto(spear, tag);
        tag = FVanilla.saveData(spear);
        check(tag.getBooleanOr("dealt_damage", false), "spear: a spent throw loads and saves as spent");
    }
}
