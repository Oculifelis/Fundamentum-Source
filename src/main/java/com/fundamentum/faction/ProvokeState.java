package com.fundamentum.faction;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * One player's provoke of one faction: the sources keeping it on, and when it ends once the last of them stops. Each
 * source carries its own radius and linger. Plain bookkeeping with no game objects, so it is tested on its own.
 */
final class ProvokeState {
    /** One source's radius in blocks and linger in ticks. */
    record Spec(double radius, int lingerTicks) { }

    private final Map<String, Spec> sources = new LinkedHashMap<>();
    private long lingerUntil = Long.MIN_VALUE;
    private double lingerRadius;

    /** Turns a source on, or updates it. Starting again while the provoke lingers makes it active again. */
    void start(String source, double radius, int lingerTicks) {
        sources.put(source, new Spec(radius, Math.max(0, lingerTicks)));
        lingerUntil = Long.MIN_VALUE;
    }

    /**
     * Turns a source off at game tick {@code now}. When it was the last one, the provoke lingers for that source's linger
     * and true is returned. Stopping a source that is not on does nothing.
     */
    boolean stop(String source, long now) {
        Spec s = sources.remove(source);
        if (s == null || !sources.isEmpty()) return false;
        lingerUntil = now + s.lingerTicks();
        lingerRadius = s.radius();
        return true;
    }

    /** True while at least one source keeps it on (new members are drawn in only then). */
    boolean active() {
        return !sources.isEmpty();
    }

    /** True while active or lingering: members already drawn in keep the target. */
    boolean live(long now) {
        return active() || now < lingerUntil;
    }

    /** The largest radius among the active sources, or the last one's while lingering. */
    double radius() {
        if (sources.isEmpty()) return lingerRadius;
        double r = 0;
        for (Spec s : sources.values()) r = Math.max(r, s.radius());
        return r;
    }

    Set<String> sources() {
        return Set.copyOf(sources.keySet());
    }

    /**
     * Whether a mob already drawn to one provoking player switches to another one that reached it. It switches when the
     * current player no longer actively provokes (only lingers, or stopped), is in another dimension, or is farther away
     * than the new one. Ties keep the current player.
     */
    static boolean switches(boolean holderActive, boolean holderSameLevel, double holderDistSq, double newDistSq) {
        return !holderActive || !holderSameLevel || newDistSq < holderDistSq;
    }

    /** Seconds to ticks, rounded, never below zero. */
    static int ticks(double seconds) {
        if (!(seconds > 0)) return 0;
        return (int) Math.min(Integer.MAX_VALUE, Math.round(seconds * 20));
    }

    /** A radius given by a caller or a data entry: NaN, zero or less means the default; the rest is capped. */
    static double radius(double asked, double fallback, double max) {
        double r = asked > 0 ? asked : fallback;
        return Math.min(max, Math.max(1, r));
    }
}
