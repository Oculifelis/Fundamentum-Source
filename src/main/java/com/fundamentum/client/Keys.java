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
 * and off (K), the hireling order wheel (J), the stats screen and the HUD editor (both unbound). */
@EventBusSubscriber(modid = "fundamentum", value = Dist.CLIENT)
public final class Keys {
    public static final KeyMapping.Category CATEGORY = new KeyMapping.Category(Identifier.fromNamespaceAndPath("fundamentum", "fundamentum"));
    public static final KeyMapping MOUNT = new KeyMapping("key.fundamentum.mount", InputConstants.Type.KEYSYM, key(GLFW.GLFW_KEY_V), CATEGORY);
    /** Held and let go while riding a mount with {@link com.fundamentum.mount.RiderActions}. */
    public static final KeyMapping MOUNT_ABILITY = new KeyMapping("key.fundamentum.mount_ability", InputConstants.Type.KEYSYM, key(GLFW.GLFW_KEY_G), CATEGORY);
    public static final KeyMapping HOOK = new KeyMapping("key.fundamentum.hook", InputConstants.Type.KEYSYM, key(GLFW.GLFW_KEY_H), CATEGORY);
    /** Dodges toward the movement keys (see com.fundamentum.dodge). Left Alt by default. */
    public static final KeyMapping DODGE = new KeyMapping("key.fundamentum.dodge", InputConstants.Type.KEYSYM, key(GLFW.GLFW_KEY_LEFT_ALT), CATEGORY);
    /** Switches the player's minions and sentries off and on (see com.fundamentum.summon.SummonToggle). K by default. */
    public static final KeyMapping SUMMONS = new KeyMapping("key.fundamentum.summons", InputConstants.Type.KEYSYM, key(GLFW.GLFW_KEY_K), CATEGORY);
    /** Opens the hireling order wheel (see com.fundamentum.hire.client.HireWheelScreen). J by default. */
    public static final KeyMapping HIRE_ORDERS = new KeyMapping("key.fundamentum.hire_orders", InputConstants.Type.KEYSYM, key(GLFW.GLFW_KEY_J), CATEGORY);
    /** Opens the stats screen; unbound until the player picks a key. */
    public static final KeyMapping STATS = new KeyMapping("key.fundamentum.stats", InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), CATEGORY);

    /** Opens the quest journal; unbound until the player picks a key ({@code /quests} works too). */
    public static final KeyMapping QUESTS = new KeyMapping("key.fundamentum.quests", InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), CATEGORY);

    /** Hold to see every party tracker row and scroll them with the mouse wheel. O, since P opens Social Interactions. */
    public static final KeyMapping PARTY = new KeyMapping("key.fundamentum.party", InputConstants.Type.KEYSYM, key(GLFW.GLFW_KEY_O), CATEGORY);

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
    }

    /**
     * A default key: bound only when a mod that depends on Fundamentum is installed or the {@code default_keys} system is
     * on, so Fundamentum alone takes no keys. Read once, as the key mappings are made.
     */
    public static int key(int glfw) {
        return com.fundamentum.system.Systems.dependentsPresent() || com.fundamentum.system.Systems.on(com.fundamentum.system.Systems.DEFAULT_KEYS)
            ? glfw : InputConstants.UNKNOWN.getValue();
    }

    private Keys() {}
}
