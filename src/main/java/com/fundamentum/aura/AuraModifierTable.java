package com.fundamentum.aura;

import com.fundamentum.api.Internal;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The plain table behind {@link AuraBaseModifiers}: per level, per chunk, per source, a base bonus and a regrowth bonus.
 * Sums are kept per chunk, so a lookup is two map reads. Nothing here touches the game, so unit tests use it directly.
 *
 * @param <L> the level key (a dimension key in the game)
 * @param <S> the source key (an id in the game)
 */
@Internal
public final class AuraModifierTable<L, S> {
    private record Bonus(int base, float regrowth) { }

    private static final class Chunk<S> {
        final Map<S, Bonus> sources = new LinkedHashMap<>();
        int base;
        float regrowth;

        void sum() {
            long b = 0;
            float r = 0;
            for (Bonus bonus : this.sources.values()) {
                b += bonus.base();
                r += bonus.regrowth();
            }
            this.base = (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, b));
            this.regrowth = r;
        }
    }

    private final Map<L, Map<Long, Chunk<S>>> levels = new HashMap<>();

    /** The packed key for a chunk. */
    public static long key(int chunkX, int chunkZ) {
        return (chunkX & 0xFFFFFFFFL) | ((long) chunkZ << 32);
    }

    /** Sets this source's base bonus on a chunk, keeping its regrowth bonus. */
    public synchronized void setBase(L level, int chunkX, int chunkZ, S source, int bonus) {
        Bonus old = find(level, chunkX, chunkZ, source);
        put(level, chunkX, chunkZ, source, new Bonus(bonus, old == null ? 0 : old.regrowth()));
    }

    /** Sets this source's regrowth bonus on a chunk, keeping its base bonus. */
    public synchronized void setRegrowth(L level, int chunkX, int chunkZ, S source, float bonus) {
        Bonus old = find(level, chunkX, chunkZ, source);
        put(level, chunkX, chunkZ, source, new Bonus(old == null ? 0 : old.base(), bonus));
    }

    /** Drops this source's bonuses on a chunk. Whether there was one. */
    public synchronized boolean remove(L level, int chunkX, int chunkZ, S source) {
        Map<Long, Chunk<S>> chunks = this.levels.get(level);
        if (chunks == null) return false;
        long key = key(chunkX, chunkZ);
        Chunk<S> chunk = chunks.get(key);
        if (chunk == null || chunk.sources.remove(source) == null) return false;
        if (chunk.sources.isEmpty()) {
            chunks.remove(key);
            if (chunks.isEmpty()) this.levels.remove(level);
        } else {
            chunk.sum();
        }
        return true;
    }

    /** The summed base bonus on a chunk, 0 if none. */
    public synchronized int base(L level, int chunkX, int chunkZ) {
        Chunk<S> chunk = chunk(level, chunkX, chunkZ);
        return chunk == null ? 0 : chunk.base;
    }

    /** The summed regrowth bonus on a chunk, 0 if none. */
    public synchronized float regrowth(L level, int chunkX, int chunkZ) {
        Chunk<S> chunk = chunk(level, chunkX, chunkZ);
        return chunk == null ? 0 : chunk.regrowth;
    }

    /** Drops every bonus in one level. */
    public synchronized void clear(L level) {
        this.levels.remove(level);
    }

    /** Drops every bonus. */
    public synchronized void clearAll() {
        this.levels.clear();
    }

    /** How many chunks in a level carry a bonus. */
    public synchronized int chunkCount(L level) {
        Map<Long, Chunk<S>> chunks = this.levels.get(level);
        return chunks == null ? 0 : chunks.size();
    }

    private Chunk<S> chunk(L level, int chunkX, int chunkZ) {
        Map<Long, Chunk<S>> chunks = this.levels.get(level);
        return chunks == null ? null : chunks.get(key(chunkX, chunkZ));
    }

    private Bonus find(L level, int chunkX, int chunkZ, S source) {
        Chunk<S> chunk = chunk(level, chunkX, chunkZ);
        return chunk == null ? null : chunk.sources.get(source);
    }

    private void put(L level, int chunkX, int chunkZ, S source, Bonus bonus) {
        if (bonus.base() == 0 && bonus.regrowth() == 0) {
            remove(level, chunkX, chunkZ, source);
            return;
        }
        Chunk<S> chunk = this.levels.computeIfAbsent(level, k -> new HashMap<>()).computeIfAbsent(key(chunkX, chunkZ), k -> new Chunk<>());
        chunk.sources.put(source, bonus);
        chunk.sum();
    }
}
