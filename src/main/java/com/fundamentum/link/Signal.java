package com.fundamentum.link;

import com.fundamentum.port.FId;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * One cross-mod occurrence: a bell rang, the wind shifted, a vow was broken. {@code id} names what happened
 * ({@code campanile:bell_rung}); the rest says where and how much.
 * <ul>
 * <li>{@code level} and {@code pos}: where it happened (pos is never null; {@code level} may be null only for
 * occurrences with no place).</li>
 * <li>{@code player}: who caused it, or null.</li>
 * <li>{@code kind}: a resource id that sharpens the id (the bell item, the phase, the reaction, the vow), or null.</li>
 * <li>{@code strength}: one number whose meaning the catalogue gives per id (a radius, a wind force, a count).</li>
 * <li>{@code data}: extra named values as text, readable through {@link #text}, {@link #number} and {@link #flag}.
 * A listener may add to it with {@link #answer}; the poster reads the answers back after {@link Signals#post}.</li>
 * </ul>
 * A signal is also an ecosystem event ({@code fundamentum:signal}), so advancements can match it with
 * {@code where: {"id": "campanile:bell_rung", "strength": {"min": 4}}} and the loader bus hears it as
 * {@code FundamentumEvent}.
 */
public record Signal(FId id, @Nullable ServerLevel level, BlockPos pos, @Nullable ServerPlayer player, @Nullable FId kind,
                     double strength, Map<String, String> data) {
    public Signal {
        if (id == null) throw new IllegalArgumentException("a signal needs an id");
        if (pos == null) pos = BlockPos.ZERO;
        data = data == null ? new LinkedHashMap<>() : new LinkedHashMap<>(data);
    }

    /** A signal with no player, kind, strength or data. */
    public static Signal of(FId id, @Nullable ServerLevel level, BlockPos pos) {
        return new Signal(id, level, pos, null, null, 0, null);
    }

    /** A copy caused by this player. */
    public Signal by(@Nullable ServerPlayer who) {
        return new Signal(this.id, this.level, this.pos, who, this.kind, this.strength, this.data);
    }

    /** A copy with this kind. */
    public Signal kind(@Nullable FId what) {
        return new Signal(this.id, this.level, this.pos, this.player, what, this.strength, this.data);
    }

    /** A copy with this strength. */
    public Signal strength(double value) {
        return new Signal(this.id, this.level, this.pos, this.player, this.kind, value, this.data);
    }

    /** A copy with one more data value. */
    public Signal with(String key, String value) {
        Signal s = new Signal(this.id, this.level, this.pos, this.player, this.kind, this.strength, this.data);
        s.data.put(key, value);
        return s;
    }

    public Signal with(String key, double value) {
        return with(key, trim(value));
    }

    public Signal with(String key, boolean value) {
        return with(key, Boolean.toString(value));
    }

    public boolean has(String key) {
        return this.data.containsKey(key);
    }

    public String text(String key, String fallback) {
        return this.data.getOrDefault(key, fallback);
    }

    public double number(String key, double fallback) {
        String v = this.data.get(key);
        if (v == null) return fallback;
        try {
            return Double.parseDouble(v);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public boolean flag(String key) {
        return "true".equalsIgnoreCase(this.data.get(key));
    }

    /** A listener's reply, kept in {@link #data}. A later answer to the same key replaces an earlier one. */
    public void answer(String key, String value) {
        this.data.put(key, value);
    }

    public void answer(String key, double value) {
        this.data.put(key, trim(value));
    }

    public void answer(String key, boolean value) {
        this.data.put(key, Boolean.toString(value));
    }

    private static String trim(double v) {
        return v == Math.rint(v) && Math.abs(v) < 1e15 ? Long.toString((long) v) : Double.toString(v);
    }
}
