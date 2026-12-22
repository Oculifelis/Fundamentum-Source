package com.fundamentum.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import org.lwjgl.glfw.GLFW;

/** Fundamentum's hotkeys, in its own key category: the mount (V), the grappling hook (H), dodge (Left Alt), summons on
 * and off (K), the hireling order wheel (J), the party tracker (O), the stats screen, the quest journal and the HUD editor
 * (all three unbound). A default key is bound only while its own system is in use (see {@link SystemKey}). */
@EventBusSubscriber(modid = "fundamentum", value = Dist.CLIENT)
public final class Keys {
    public static final KeyMapping.Category CATEGORY = new KeyMapping.Category(Identifier.fromNamespaceAndPath("fundamentum", "fundamentum"));
    public static final KeyMapping MOUNT = new SystemKey("key.fundamentum.mount", GLFW.GLFW_KEY_V, () -> com.fundamentum.system.Systems.on(com.fundamentum.system.Systems.slot("mount")));
    /** Held and let go while riding a mob with {@link com.fundamentum.mount.RiderActions}. Bound with the mount slot, or once
     * the player has ridden such a mob. G by default. */
    public static final KeyMapping MOUNT_ABILITY = new SystemKey("key.fundamentum.mount_ability", GLFW.GLFW_KEY_G, () -> com.fundamentum.mount.MountsClient.ridden() || com.fundamentum.system.Systems.on(com.fundamentum.system.Systems.slot("mount")));
    public static final KeyMapping HOOK = new SystemKey("key.fundamentum.hook", GLFW.GLFW_KEY_H, () -> com.fundamentum.system.Systems.on(com.fundamentum.system.Systems.slot("hook")));
    /** Dodges toward the movement keys (see com.fundamentum.dodge). Left Alt by default. */
    public static final KeyMapping DODGE = new SystemKey("key.fundamentum.dodge", GLFW.GLFW_KEY_LEFT_ALT, () -> com.fundamentum.system.Systems.on(com.fundamentum.system.Systems.DODGE));
    /** Switches the player's minions and sentries off and on (see com.fundamentum.summon.SummonToggle). K by default. */
    public static final KeyMapping SUMMONS = new SystemKey("key.fundamentum.summons", GLFW.GLFW_KEY_K, () -> com.fundamentum.system.Systems.on(com.fundamentum.system.Systems.SUMMONS));
    /** Opens the hireling order wheel (see com.fundamentum.hire.client.HireWheelScreen). J by default. */
    public static final KeyMapping HIRE_ORDERS = new SystemKey("key.fundamentum.hire_orders", GLFW.GLFW_KEY_J, () -> com.fundamentum.system.Systems.on(com.fundamentum.system.Systems.HIRING));
    /** Opens the stats screen; unbound until the player picks a key. */
    public static final KeyMapping STATS = new KeyMapping("key.fundamentum.stats", InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), CATEGORY);

    /** Opens the quest journal; unbound until the player picks a key ({@code /quests} works too). */
    public static final KeyMapping QUESTS = new KeyMapping("key.fundamentum.quests", InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), CATEGORY);

    /** Hold to see every party tracker row and scroll them with the mouse wheel. O, since P opens Social Interactions. */
    public static final KeyMapping PARTY = new SystemKey("key.fundamentum.party", GLFW.GLFW_KEY_O, () -> com.fundamentum.system.Systems.on(com.fundamentum.system.Systems.PARTIES));

    /** Opens the HUD editor; unbound until the player picks a key. */
    public static final KeyMapping HUD_EDITOR = new KeyMapping("key.fundamentum.hud_editor", InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), CATEGORY);

    @SubscribeEvent
    public static void register(RegisterKeyMappingsEvent event) {
        event.registerCategory(CATEGORY);
        event.register(MOUNT);
        event.register(MOUNT_ABILITY);
        event.register(HOOK);
        event.register(DODGE);
        event.register(SUMMONS);
        event.register(HIRE_ORDERS);
        event.register(STATS);
        event.register(QUESTS);
        event.register(HUD_EDITOR);
        event.register(PARTY);
        SystemKey.readSaved();
    }

    /**
     * The key when any mod that depends on Fundamentum is installed or {@code default_keys} is on, else unbound. Kept for
     * mods that call it; Fundamentum's own keys follow their systems (see {@link SystemKey}).
     */
    @Deprecated
    public static int key(int glfw) {
        return com.fundamentum.system.Systems.dependentsPresent() || com.fundamentum.system.Systems.on(com.fundamentum.system.Systems.DEFAULT_KEYS)
            ? glfw : InputConstants.UNKNOWN.getValue();
    }

    private Keys() {}
}
