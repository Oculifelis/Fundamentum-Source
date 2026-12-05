package com.fundamentum.link;

import com.fundamentum.port.FId;

/**
 * The agreed signal and readout ids between the Carte Blanche mods. Each id belongs to the mod named in its namespace,
 * which is the only mod that posts the signal or registers the readout. The meaning of strength, kind and data per id
 * is written in the hook catalogue. Ids are plain strings underneath, so a mod may also write them out itself.
 */
public final class LinkIds {
    private LinkIds() { }

    private static FId id(String ns, String path) {
        return FId.of(ns, path);
    }

    // ---- signals: Campanile ----
    public static final FId BELL_RUNG = id("campanile", "bell_rung");
    public static final FId BELL_CAST = id("campanile", "bell_cast");
    public static final FId SHATTER_TONE = id("campanile", "shatter_tone");
    public static final FId SPIRIT_BELL = id("campanile", "spirit_bell");
    public static final FId STORM_TOLL = id("campanile", "storm_toll");
    public static final FId RATTLE = id("campanile", "rattle");
    public static final FId DOOR_CHIME = id("campanile", "door_chime");

    // ---- signals: Fulgurum ----
    public static final FId CRADLE_TEMPERED = id("fulgurum", "cradle_tempered");
    public static final FId ARC_FORK_PULSE = id("fulgurum", "arc_fork_pulse");
    public static final FId SPECIMEN_STAMPED = id("fulgurum", "specimen_stamped");
    public static final FId SPECIMEN_STUDIED = id("fulgurum", "specimen_studied");
    public static final FId CAIRN_WARMED = id("fulgurum", "cairn_warmed");

    // ---- signals: Lararium, Perigee, Tempestas, Votum ----
    public static final FId LARARIUM_BEAT = id("lararium", "beat");
    public static final FId PHASE_CHANGED = id("perigee", "phase_changed");
    public static final FId CANDLE_LIT = id("perigee", "candle_lit");
    public static final FId WIND_SHIFT = id("tempestas", "wind_shift");
    public static final FId GUST = id("tempestas", "gust");
    public static final FId VOW_SWORN = id("votum", "vow_sworn");
    public static final FId VOW_KEPT = id("votum", "vow_kept");
    public static final FId VOW_BROKEN = id("votum", "vow_broken");

    // ---- readouts: Tempestas ----
    public static final FId WIND = id("tempestas", "wind");
    public static final FId FOG = id("tempestas", "fog");
    public static final FId SURGE = id("tempestas", "surge");
    public static final FId SWELL = id("tempestas", "swell");
    public static final FId SQUALL = id("tempestas", "squall");

    // ---- readouts: Perigee ----
    public static final FId TIDE = id("perigee", "tide");
    public static final FId PHASE = id("perigee", "phase");
    public static final FId STAR_CHART = id("perigee", "star_chart");

    // ---- readouts: Lararium ----
    public static final FId BEAT_PATTERN = id("lararium", "beat_pattern");
    public static final FId SPOOL_LOG = id("lararium", "spool_log");
    public static final FId GUEST_LEDGER = id("lararium", "guest_ledger");

    // ---- readouts: Fulgurum ----
    public static final FId MONOCLE_READ = id("fulgurum", "monocle_read");
    public static final FId PRISM_SIGNATURE = id("fulgurum", "prism_signature");
    public static final FId CAIRN_STATE = id("fulgurum", "cairn_state");

    // ---- readouts: Campanile ----
    public static final FId SHEPHERD_COLLAR = id("campanile", "shepherd_collar");
    public static final FId BELL_TUNING = id("campanile", "bell_tuning");
    public static final FId MUFFLER = id("campanile", "muffler");

    // ---- readouts: Votum ----
    public static final FId SHRINE = id("votum", "shrine");
    public static final FId VOW = id("votum", "vow");
    public static final FId STAFF_CAP = id("votum", "staff_cap");

    // ---- readouts: Fundamentum ----
    /** Active element auras on an entity (query entity, or a living entity at the position). */
    public static final FId AURA = id("fundamentum", "aura");
}
