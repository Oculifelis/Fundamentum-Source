package com.fundamentum.link;

import com.fundamentum.port.FId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Soft readouts: a mod registers a function under an id ({@code tempestas:wind}), and any other mod asks it a question
 * by that id, with no compile link and no reflection. A mod that is absent has registered nothing, so the ask returns
 * empty and the caller uses its own default.
 * <pre>
 * // publisher (Tempestas)
 * Readouts.register(LinkIds.WIND, q -&gt; Readouts.Reading.of(windAt(q.level(), q.pos())).number("direction", dir));
 * // partner (Campanile)
 * double wind = Readouts.value(LinkIds.WIND, Readouts.Query.at(level, pos), 0);
 * </pre>
 * A reader returns null when the question does not apply to it. When several readers share an id the highest priority
 * is asked first and the first non-null answer wins. A reader that throws is logged and skipped.
 */
public final class Readouts {
    private Readouts() { }

    private static final Logger LOG = LoggerFactory.getLogger("Fundamentum");

    /** The question: where, who or what it is about, and any named arguments as text. */
    public record Query(@Nullable Level level, BlockPos pos, @Nullable Entity entity, ItemStack stack, Map<String, String> args) {
        public Query {
            if (pos == null) pos = BlockPos.ZERO;
            if (stack == null) stack = ItemStack.EMPTY;
            args = args == null ? Map.of() : Map.copyOf(args);
        }

        public static Query at(@Nullable Level level, BlockPos pos) {
            return new Query(level, pos, null, ItemStack.EMPTY, null);
        }

        public static Query of(Entity entity) {
            return new Query(entity.level(), entity.blockPosition(), entity, ItemStack.EMPTY, null);
        }

        public static Query of(ItemStack stack) {
            return new Query(null, BlockPos.ZERO, null, stack, null);
        }

        public Query with(String key, String value) {
            Map<String, String> m = new LinkedHashMap<>(this.args);
            m.put(key, value);
            return new Query(this.level, this.pos, this.entity, this.stack, m);
        }

        public String arg(String key, String fallback) {
            return this.args.getOrDefault(key, fallback);
        }
    }

    /** The answer: one main number, plus named numbers and named text. Yes/no readouts use 1 and 0. */
    public record Reading(double value, Map<String, Double> numbers, Map<String, String> text) {
        public Reading {
            numbers = numbers == null ? Map.of() : Map.copyOf(numbers);
            text = text == null ? Map.of() : Map.copyOf(text);
        }

        public static Reading of(double value) {
            return new Reading(value, null, null);
        }

        public static Reading of(boolean yes) {
            return of(yes ? 1 : 0);
        }

        public static Reading ofText(String key, String value) {
            return new Reading(0, null, Map.of(key, value));
        }

        public Reading with(String key, double v) {
            Map<String, Double> m = new LinkedHashMap<>(this.numbers);
            m.put(key, v);
            return new Reading(this.value, m, this.text);
        }

        public Reading withText(String key, String v) {
            Map<String, String> m = new LinkedHashMap<>(this.text);
            m.put(key, v);
            return new Reading(this.value, this.numbers, m);
        }

        public double number(String key, double fallback) {
            return this.numbers.getOrDefault(key, fallback);
        }

        public String text(String key, String fallback) {
            return this.text.getOrDefault(key, fallback);
        }

        public boolean yes() {
            return this.value != 0;
        }
    }

    @FunctionalInterface
    public interface Reader {
        /** The answer, or null when this reader has nothing to say about the query. */
        @Nullable Reading read(Query query);
    }

    private record Entry(int priority, Reader reader) { }

    private static final Map<FId, List<Entry>> READERS = new ConcurrentHashMap<>();

    public static void register(FId id, Reader reader) {
        register(id, 0, reader);
    }

    /** Registers a reader. Higher priority is asked first. */
    public static void register(FId id, int priority, Reader reader) {
        List<Entry> list = READERS.computeIfAbsent(id, k -> new CopyOnWriteArrayList<>());
        list.add(new Entry(priority, reader));
        List<Entry> sorted = new ArrayList<>(list);
        sorted.sort((a, b) -> Integer.compare(b.priority, a.priority));
        list.clear();
        list.addAll(sorted);
    }

    /** Whether any reader is registered under this id. */
    public static boolean has(FId id) {
        return !READERS.getOrDefault(id, List.of()).isEmpty();
    }

    /** Every id that has a reader, sorted. */
    public static Collection<FId> ids() {
        List<FId> out = new ArrayList<>(READERS.keySet());
        out.removeIf(id -> READERS.get(id).isEmpty());
        out.sort(java.util.Comparator.comparing(FId::toString));
        return out;
    }

    /** Asks the readers of this id; the first non-null answer, or empty. */
    public static Optional<Reading> read(FId id, Query query) {
        for (Entry e : READERS.getOrDefault(id, List.of())) {
            try {
                Reading r = e.reader.read(query);
                if (r != null) return Optional.of(r);
            } catch (RuntimeException ex) {
                LOG.error("Readout {} failed", id, ex);
            }
        }
        return Optional.empty();
    }

    /** The main number of a readout, or the fallback when nothing answers. */
    public static double value(FId id, Query query, double fallback) {
        return read(id, query).map(Reading::value).orElse(fallback);
    }

    /** A yes/no readout, or the fallback when nothing answers. */
    public static boolean yes(FId id, Query query, boolean fallback) {
        return read(id, query).map(Reading::yes).orElse(fallback);
    }
}
