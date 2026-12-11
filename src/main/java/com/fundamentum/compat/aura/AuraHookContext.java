package com.fundamentum.compat.aura;

import com.fundamentum.api.Internal;
import net.minecraft.server.level.ServerLevel;

/**
 * What the Thaumaturge aura hooks ({@code compat.aura.mixin}) share while Thaumaturge balances one level: the level being
 * balanced, and the regrowth bonus of the chunk being balanced right now. Server thread only.
 */
@Internal
public final class AuraHookContext {
    private AuraHookContext() { }

    /** The level whose aura is being balanced, or null outside the balance. */
    public static ServerLevel level;

    /** The regrowth bonus of the chunk being balanced, in vis per balance step (one a second). */
    public static float regrowth;
}
