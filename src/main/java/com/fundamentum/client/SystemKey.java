package com.fundamentum.client;

import com.fundamentum.guide.Guides;
import com.fundamentum.port.FVanilla;
import com.fundamentum.system.Systems;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.settings.KeyModifier;

/**
 * A hotkey whose default key is bound only while its own system is in use, so a player whose mods use none of
 * Fundamentum's keys has none of them bound. {@link #tick()} looks about once a second, since a system can turn on or off
 * while the game runs or differ on the server joined. A key the player or modpack set or cleared is never touched
 * ({@link KeyDefaults} tells them apart). While the system is off, unbound counts as the default in Controls, unless
 * another mod gave the key a default of its own (Default Options does that for modpacks), which then stands.
 */
public final class SystemKey extends KeyMapping {
    private static final List<SystemKey> ALL = new ArrayList<>();
    private static KeyDefaults defaults;
    private static int ticks;
    private static boolean surveyed;

    private final InputConstants.Key bound;
    private final BooleanSupplier use;
    private boolean inUse;
    private boolean looked;
    private boolean pack;

    public SystemKey(String name, int key, BooleanSupplier use) {
        super(name, InputConstants.Type.KEYSYM, key, Keys.CATEGORY);
        this.bound = getKey();
        this.use = use;
        ALL.add(this);
    }

    /**
     * The game's own default until the system is first looked at: a mod that sets defaults while the options load only
     * gives a key the new one when it is still on the old.
     */
    @Override
    public InputConstants.Key getDefaultKey() {
        return !this.looked || packDefault() ? super.getDefaultKey() : this.inUse ? this.bound : InputConstants.UNKNOWN;
    }

    /** Whether another mod changed the default this key was made with. */
    private boolean packDefault() {
        return !super.getDefaultKey().equals(this.bound) || getDefaultKeyModifier() != KeyModifier.NONE;
    }

    @Override
    public boolean isDefault() {
        return getKey().equals(getDefaultKey()) && getKeyModifier() == getDefaultKeyModifier();
    }

    /** The Reset button: the key follows its system again. */
    @Override
    public void setToDefault() {
        setKeyModifierAndCode(getDefaultKeyModifier(), getDefaultKey());
        if (defaults != null) {
            defaults.reset(getName(), getDefaultKey().getName(), packDefault());
            defaults.save();
        }
    }

    /** Reads which keys the options file has a line for. Called before the options are loaded. */
    static void readSaved() {
        defaults = KeyDefaults.load(FVanilla.configDir().resolve("fundamentum").resolve("fundamentum").resolve("hotkeys.json"),
            FVanilla.configDir().resolveSibling("options.txt"));
    }

    /** Called every client tick. */
    public static void tick() {
        // not before the resources are in: the guide key asks for the pages they hold
        if (ticks++ % 20 != 0 || defaults == null || Guides.library() == Guides.Library.EMPTY) return;
        com.fundamentum.hud.HudLayers.checkGates();
        boolean every = Systems.on(Systems.DEFAULT_KEYS);
        if (!surveyed) {
            surveyed = true;
            Map<String, String> bounds = new LinkedHashMap<>();
            for (SystemKey k : ALL) if (k.getName().startsWith("key.fundamentum.")) bounds.put(k.getName(), k.bound.getName());
            // with such a mod installed the older version may have bound them all, and a player or pack cleared them
            if (!Systems.dependentsPresent()) defaults.survey(bounds);
        }
        boolean moved = false;
        for (SystemKey k : ALL) {
            boolean on = every || k.use.getAsBoolean();
            boolean pack = k.packDefault();
            if (k.looked && on == k.inUse && pack == k.pack) continue;
            k.looked = true;
            k.pack = pack;
            k.inUse = on;
            String key = defaults.step(k.getName(), k.getKey().getName(), k.getKeyModifier() == KeyModifier.NONE, k.bound.getName(),
                pack ? k.getDefaultKey().getName() : null, on);
            if (key == null) continue;
            if (pack) k.setKeyModifierAndCode(k.getDefaultKeyModifier(), k.getDefaultKey());
            else k.setKey(InputConstants.getKey(key));
            moved = true;
        }
        if (moved) {
            KeyMapping.resetMapping();
            defaults.save();
            Minecraft.getInstance().options.save();
            defaults.settled();
        }
        defaults.save();
    }
}
