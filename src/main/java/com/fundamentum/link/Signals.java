package com.fundamentum.link;

import com.fundamentum.event.FEvents;
import com.fundamentum.port.FId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The cross-mod signal bus. A mod posts a {@link Signal} under its own id; any mod listens by id, with no compile or
 * reflection link between them, and a mod that is absent simply never posts.
 * <pre>
 * // publisher (Campanile)
 * Signals.post(Signal.of(LinkIds.BELL_RUNG, level, pos).by(ringer).kind(bellId).strength(radius));
 * // listener (Votum)
 * Signals.listen(LinkIds.BELL_RUNG, s -&gt; { if (near(shrine, s.pos())) ... });
 * </pre>
 * Listeners run in the order they were added, on the thread that posts (the server thread). A signal declared
 * cancellable with {@link #declare} can be stopped with {@link Call#cancel}; any other signal ignores cancelling.
 * A listener that throws is logged and skipped. A signal posted from inside a listener is allowed, but nesting
 * deeper than {@link #MAX_DEPTH} is dropped so two mods cannot ring each other forever.
 */
public final class Signals {
    private Signals() { }

    private static final Logger LOG = LoggerFactory.getLogger("Fundamentum");

    /** The deepest a signal may be posted from inside another signal's listener. */
    public static final int MAX_DEPTH = 8;

    /** What a listener can do with the signal it hears. */
    public interface Call {
        /** Stops the signal (ignored when the id was not declared cancellable). */
        void cancel();

        boolean cancelled();
    }

    @FunctionalInterface
    public interface Listener {
        void on(Signal signal, Call call);
    }

    private static final Map<FId, List<Listener>> BY_ID = new ConcurrentHashMap<>();
    private static final List<Listener> ALL = new CopyOnWriteArrayList<>();
    private static final Set<FId> CANCELLABLE = ConcurrentHashMap.newKeySet();
    private static final Set<FId> POSTED = ConcurrentHashMap.newKeySet();
    private static final ThreadLocal<int[]> DEPTH = ThreadLocal.withInitial(() -> new int[1]);

    private static boolean wired;

    /** Hooks the bus into the ecosystem events. Runs by itself on first use. */
    static synchronized void wire() {
        if (wired) return;
        wired = true;
        FEvents.listen(Signal.class, Signals::dispatch);
    }

    /** Marks an id as one listeners may cancel (or not). Publishers call it once at start-up. */
    public static void declare(FId id, boolean cancellable) {
        if (cancellable) CANCELLABLE.add(id);
        else CANCELLABLE.remove(id);
    }

    public static boolean cancellable(FId id) {
        return CANCELLABLE.contains(id);
    }

    /** Hears every signal with this id. */
    public static void listen(FId id, Consumer<Signal> listener) {
        listen(id, (s, call) -> listener.accept(s));
    }

    /** Hears every signal with this id, with the chance to cancel it. */
    public static void listen(FId id, Listener listener) {
        wire();
        BY_ID.computeIfAbsent(id, k -> new CopyOnWriteArrayList<>()).add(listener);
    }

    /** Hears every signal of every id, for logs, scripts and bridges. */
    public static void listenAll(Listener listener) {
        wire();
        ALL.add(listener);
    }

    /**
     * Posts a signal. Returns true when a listener cancelled it (always false for an id that is not cancellable).
     * Answers a listener left with {@link Signal#answer} are in the same signal object afterwards.
     */
    public static boolean post(Signal signal) {
        wire();
        int[] depth = DEPTH.get();
        if (depth[0] >= MAX_DEPTH) {
            LOG.warn("Signal {} dropped: posted {} levels deep", signal.id(), depth[0]);
            return false;
        }
        POSTED.add(signal.id());
        depth[0]++;
        try {
            return FEvents.post(signal);
        } finally {
            depth[0]--;
        }
    }

    /** Short form of {@link #post(Signal)}. */
    public static boolean post(FId id, @Nullable ServerLevel level, BlockPos pos, @Nullable ServerPlayer player, @Nullable FId kind, double strength) {
        return post(new Signal(id, level, pos, player, kind, strength, null));
    }

    /** Whether anything listens to this id: lets a publisher skip building an expensive payload. */
    public static boolean heard(FId id) {
        return !ALL.isEmpty() || !BY_ID.getOrDefault(id, List.of()).isEmpty();
    }

    /** Every id that has been posted since start-up, sorted. For debugging. */
    public static Collection<FId> posted() {
        List<FId> out = new ArrayList<>(POSTED);
        out.sort(java.util.Comparator.comparing(FId::toString));
        return out;
    }

    private static void dispatch(Signal signal, FEvents.Call fcall) {
        CallImpl call = new CallImpl(CANCELLABLE.contains(signal.id()));
        for (Listener l : BY_ID.getOrDefault(signal.id(), List.of())) {
            run(l, signal, call);
            if (call.cancelled) break;
        }
        if (!call.cancelled) {
            for (Listener l : ALL) {
                run(l, signal, call);
                if (call.cancelled) break;
            }
        }
        if (call.cancelled) fcall.cancel();
    }

    private static void run(Listener l, Signal signal, CallImpl call) {
        try {
            l.on(signal, call);
        } catch (RuntimeException ex) {
            LOG.error("Listener for signal {} failed", signal.id(), ex);
        }
    }

    private static final class CallImpl implements Call {
        private final boolean cancellable;
        boolean cancelled;

        CallImpl(boolean cancellable) {
            this.cancellable = cancellable;
        }

        @Override
        public void cancel() {
            if (this.cancellable) this.cancelled = true;
        }

        @Override
        public boolean cancelled() {
            return this.cancelled;
        }
    }
}
