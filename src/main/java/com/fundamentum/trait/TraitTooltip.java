package com.fundamentum.trait;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;

/**
 * Client only: lists an item's traits under its name, each as its coloured name with a tier numeral (none when the
 * trait has one tier) and a gray description line. Names come from {@code trait.<ns>.<path>}, descriptions from
 * {@code trait.<ns>.<path>.desc.<tier>} when that key exists, else {@code trait.<ns>.<path>.desc}; a trait file's
 * {@code name}, {@code description} and a tier's {@code description} give other keys. A tier's {@code args} fill the
 * description's {@code %s} slots. A trait with {@code show_numeral: false} shows no numeral, and a weapon type or
 * assignment with {@code hide_tooltip: true} hides the lines for its items.
 */
public final class TraitTooltip {
    private TraitTooltip() { }

    private static final String[] NUMERALS = {"I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};

    public static void init() {
        MinecraftForge.EVENT_BUS.addListener(TraitTooltip::onTooltip);
    }

    public static String numeral(int n) {
        return n >= 1 && n <= NUMERALS.length ? NUMERALS[n - 1] : Integer.toString(n);
    }

    private static void onTooltip(ItemTooltipEvent event) {
        Traits.Profile profile = Traits.profile(event.getItemStack());
        List<Traits.Active> traits = profile.traits();
        if (traits.isEmpty() || profile.hideTooltip()) return;
        List<Component> lines = new ArrayList<>();
        for (Traits.Active a : traits) {
            lines.add(name(a));
            Component desc = description(a);
            if (desc != null) lines.add(Component.literal("  ").append(desc).withStyle(ChatFormatting.GRAY));
        }
        List<Component> tip = event.getToolTip();
        tip.addAll(Math.min(1, tip.size()), lines);
    }

    static Component name(Traits.Active a) {
        ResourceLocation id = a.id();
        String key = a.trait().name() != null ? a.trait().name() : "trait." + id.getNamespace() + "." + id.getPath();
        MutableComponent c = Component.translatableWithFallback(key, id.getPath());
        if (a.trait().showNumeral() && a.trait().tiers().size() > 1) c.append(" " + numeral(a.tier()));
        Style style = a.trait().colour() != null ? Style.EMPTY.withColor(a.trait().colour()) : Style.EMPTY.withColor(ChatFormatting.GOLD);
        return c.withStyle(style);
    }

    static Component description(Traits.Active a) {
        ResourceLocation id = a.id();
        String base = "trait." + id.getNamespace() + "." + id.getPath() + ".desc";
        Object[] args = a.effects().args().toArray();
        String tierKey = a.effects().description();
        if (tierKey != null) return Component.translatable(tierKey, args);
        int tier = Math.min(a.tier(), a.trait().tiers().size());
        if (I18n.exists(base + "." + tier)) return Component.translatable(base + "." + tier, args);
        String key = a.trait().description() != null ? a.trait().description() : base;
        return I18n.exists(key) ? Component.translatable(key, args) : null;
    }
}
