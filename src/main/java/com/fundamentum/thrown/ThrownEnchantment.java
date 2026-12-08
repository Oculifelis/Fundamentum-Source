package com.fundamentum.thrown;

import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentCategory;

/**
 * Hurling, Farflight and Ricochet: enchantments with the costs, weight and levels of their 1.21 data files. 1.20.1
 * enchantments are code, so these are classes; what they do is attribute modifiers on the held item, added by
 * {@link ThrownWeapons} through Forge's item attribute event (1.21 writes the same modifiers in the enchantment file).
 */
public class ThrownEnchantment extends Enchantment {
    private final int maxLevel;
    private final int minBase;
    private final int minPerLevel;
    private final int maxBase;
    private final int maxPerLevel;
    /** The weapon family whose system switches this enchantment on (see {@link com.fundamentum.system.Systems#enchantments}), or null for always. */
    private final String family;

    public ThrownEnchantment(Rarity rarity, EnchantmentCategory category, int maxLevel, int minBase, int minPerLevel, int maxBase, int maxPerLevel) {
        this(null, rarity, category, maxLevel, minBase, minPerLevel, maxBase, maxPerLevel);
    }

    /** An enchantment of a weapon family: on the table, in loot, trades and creative only while that family is in use. */
    public ThrownEnchantment(String family, Rarity rarity, EnchantmentCategory category, int maxLevel, int minBase, int minPerLevel, int maxBase, int maxPerLevel) {
        super(rarity, category, new EquipmentSlot[] {EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND});
        this.family = family;
        this.maxLevel = maxLevel;
        this.minBase = minBase;
        this.minPerLevel = minPerLevel;
        this.maxBase = maxBase;
        this.maxPerLevel = maxPerLevel;
    }

    @Override
    public int getMaxLevel() {
        return maxLevel;
    }

    @Override
    public int getMinCost(int level) {
        return minBase + (level - 1) * minPerLevel;
    }

    @Override
    public int getMaxCost(int level) {
        return maxBase + (level - 1) * maxPerLevel;
    }

    /** Whether this enchantment's weapon family is in use. */
    public boolean active() {
        return family == null || com.fundamentum.system.Systems.on(com.fundamentum.system.Systems.enchantments(family));
    }

    @Override
    public boolean isDiscoverable() {
        return active() && super.isDiscoverable();
    }

    @Override
    public boolean isTradeable() {
        return active() && super.isTradeable();
    }

    @Override
    public boolean isAllowedOnBooks() {
        return active() && super.isAllowedOnBooks();
    }

    @Override
    public boolean canApplyAtEnchantingTable(net.minecraft.world.item.ItemStack stack) {
        return active() && super.canApplyAtEnchantingTable(stack);
    }

    @Override
    public boolean allowedInCreativeTab(net.minecraft.world.item.Item book, java.util.Set<EnchantmentCategory> allowedCategories) {
        return active() && super.allowedInCreativeTab(book, allowedCategories);
    }
}
