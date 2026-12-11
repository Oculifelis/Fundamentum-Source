package com.fundamentum.aura;

import com.fundamentum.api.Internal;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/**
 * Raises a chunk's Thaumaturge aura base, and how fast its vis grows back, from another mod. Thaumaturge has no API for
 * this, so a hook in Fundamentum (loaded only when Thaumaturge is) adds these bonuses wherever Thaumaturge reads a
 * chunk's base: the aura balance each second, its base lookups ({@code AuraHelper.getAuraBase}) and the goggles readout.
 * <p>On this game version the hook is not in yet: the table works and can be filled, so addons can share one code path,
 * but Thaumaturge does not read it. The 26.1.2 build has the hook.
 * <ul>
 * <li>{@link #register} sets one source's base bonus on a chunk; {@link #registerRegrowth} sets its regrowth bonus (extra
 * vis per second while the chunk is under its base); {@link #remove} drops both.</li>
 * <li>Bonuses from different sources add up. Registering again with the same source replaces that source's value.</li>
 * <li>Nothing is saved. A source re-registers its bonus on chunk load or on its own tick; everything for a level is
 * dropped when the level unloads.</li>
 * <li>Thaumaturge's stored base never changes, so removing a bonus (or removing the mod that set it) leaves the chunk as it
 * was. A chunk Thaumaturge gives no aura (base 0) stays without one, and the raised base never goes under 1.</li>
 * </ul>
 * Safe to call with or without Thaumaturge installed; without it the table is kept but nothing reads it. Server levels
 * only: calls on a client level do nothing. Call from the server thread.
 * <pre>
 * AuraBaseModifiers.register(level, new ChunkPos(pos), ResourceLocation.fromNamespaceAndPath("mymod", "ley_frame"), 40);
 * AuraBaseModifiers.registerRegrowth(level, new ChunkPos(pos), ResourceLocation.fromNamespaceAndPath("mymod", "ley_frame"), 2F);
 * </pre>
 */
public final class AuraBaseModifiers {
    private AuraBaseModifiers() { }

    private static final AuraModifierTable<ResourceKey<Level>, ResourceLocation> TABLE = new AuraModifierTable<>();
    private static boolean hooked;

    /** Fundamentum calls this once at start up. */
    @Internal
    public static void init() {
        if (hooked) return;
        hooked = true;
        NeoForge.EVENT_BUS.addListener((LevelEvent.Unload event) -> {
            if (event.getLevel() instanceof Level level && !level.isClientSide()) TABLE.clear(level.dimension());
        });
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> TABLE.clearAll());
    }

    /** Whether Thaumaturge is installed, so the bonuses do something. */
    public static boolean active() {
        return ModList.get() != null && ModList.get().isLoaded("thaumaturge");
    }

    /** Sets {@code sourceId}'s base bonus on a chunk (may be negative; 0 drops it). Replaces this source's earlier value. */
    public static void register(Level level, ChunkPos chunkPos, ResourceLocation sourceId, int bonus) {
        if (level == null || level.isClientSide()) return;
        TABLE.setBase(level.dimension(), chunkPos.x, chunkPos.z, sourceId, bonus);
    }

    /**
     * Sets {@code sourceId}'s regrowth bonus on a chunk: extra vis per second while the chunk's vis and flux are under its
     * base (Thaumaturge's own regrowth runs once a second too). Never fills past the base. 0 drops it.
     */
    public static void registerRegrowth(Level level, ChunkPos chunkPos, ResourceLocation sourceId, float visPerSecond) {
        if (level == null || level.isClientSide()) return;
        TABLE.setRegrowth(level.dimension(), chunkPos.x, chunkPos.z, sourceId, visPerSecond);
    }

    /** Drops {@code sourceId}'s base and regrowth bonuses on a chunk. Whether it had any. */
    public static boolean remove(Level level, ChunkPos chunkPos, ResourceLocation sourceId) {
        if (level == null || level.isClientSide()) return false;
        return TABLE.remove(level.dimension(), chunkPos.x, chunkPos.z, sourceId);
    }

    /** Drops every bonus in a level (also done when it unloads). */
    public static void clear(Level level) {
        if (level != null) TABLE.clear(level.dimension());
    }

    /** The summed base bonus on a chunk. */
    public static int baseBonus(Level level, ChunkPos chunkPos) {
        if (level == null || level.isClientSide()) return 0;
        return TABLE.base(level.dimension(), chunkPos.x, chunkPos.z);
    }

    /** The summed regrowth bonus on a chunk, in vis per second. */
    public static float regrowthBonus(Level level, ChunkPos chunkPos) {
        if (level == null || level.isClientSide()) return 0;
        return TABLE.regrowth(level.dimension(), chunkPos.x, chunkPos.z);
    }

    /** The chunk's base with the bonuses on: {@code base} itself when it is 0 or there is no bonus, else never under 1. */
    @Internal
    public static int raised(Level level, int chunkX, int chunkZ, int base) {
        if (base <= 0 || level == null) return base;
        int bonus = TABLE.base(level.dimension(), chunkX, chunkZ);
        if (bonus == 0) return base;
        return (int) Math.max(1, Math.min(Short.MAX_VALUE, (long) base + bonus));
    }

    /** {@link #raised} for the chunk holding a block. */
    @Internal
    public static int raised(Level level, BlockPos pos, int base) {
        return raised(level, pos.getX() >> 4, pos.getZ() >> 4, base);
    }

    /** {@link #regrowthBonus} by chunk coordinates, for the hook. */
    @Internal
    public static float regrowth(Level level, int chunkX, int chunkZ) {
        return level == null ? 0 : TABLE.regrowth(level.dimension(), chunkX, chunkZ);
    }
}
