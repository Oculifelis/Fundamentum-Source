package com.fundamentum.faction;

import com.fundamentum.config.ConfigValue;
import com.fundamentum.config.FConfig;
import com.fundamentum.mobgoal.FactionHook;
import com.fundamentum.mobgoal.MobGoals;
import com.fundamentum.port.FId;
import com.fundamentum.port.FLife;
import com.fundamentum.port.FMobs;
import com.fundamentum.port.FTags;
import com.fundamentum.port.FVanilla;
import com.google.gson.JsonElement;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Provoke: members of a faction near a player turn on that player for as long as something keeps the provoke on, and
 * keep the target for a short linger after it stops. Server side only.
 *
 * <p><b>From code:</b> {@link #start(ServerPlayer, FId, FId, double, int)} when it begins (for example when a shield is
 * raised), {@link #stop} when it ends. The {@code source} id lets several callers provoke the same faction without
 * ending each other's provoke; calling start again with the same source only updates it, so calling it every tick is
 * fine. <b>From data:</b> {@code data/<ns>/fundamentum/provoke/*.json} ({@link ProvokeEntry}) provokes while a player's
 * item matches; the file id is the source.
 *
 * <p>Rules: members are drawn in every {@value #SCAN_TICKS} ticks while the provoke is active (only around players
 * who provoke; idle players cost nothing), need no line of sight, and include normally neutral or friendly members.
 * While lingering, no new members are drawn in. Each drawn member is held by one player: when several players provoke
 * the same members, the nearest actively provoking player holds each one. When the provoke ends the member's earlier
 * target comes back if it is still valid, else the target is cleared; a member the player struck while provoked keeps
 * fighting by its own rules. Creative and spectator players, peaceful difficulty and the {@code enabled} config set to
 * false draw no one and release everyone. Death and logout end every provoke of that player at once; after a dimension
 * change members in the old dimension are released and members in the new one are drawn in. Goal mobs get the target
 * set; brain mobs also get their attack target (and anger, where they have it) memory. A member with no attack of its
 * own (a cow) only looks the part.
 */
public final class Provoke {
    private Provoke() { }

    public static final double DEFAULT_RADIUS = 16;
    public static final double DEFAULT_LINGER_SECONDS = 5;
    /** Largest radius any call or entry may ask for. */
    public static final double MAX_RADIUS = 64;
    static final int SCAN_TICKS = 10;
    static final int POLL_TICKS = 4;
    static final FId CONFIG_ID = FId.of("fundamentum", "provoke");

    private static final Logger LOG = LoggerFactory.getLogger("Fundamentum");
    private static ConfigValue<Boolean> enabled;
    private static ConfigValue<Double> radius;
    private static ConfigValue<Double> lingerSeconds;

    /** One player's provokes by faction, and the data entries their items match now. */
    private static final class Holder {
        ServerPlayer player;
        final Map<FId, ProvokeState> factions = new LinkedHashMap<>();
        final Map<FId, ProvokeEntry> dataOn = new HashMap<>();
        final int stagger;

        Holder(ServerPlayer player) {
            this.player = player;
            this.stagger = Math.floorMod(player.getUUID().hashCode(), SCAN_TICKS);
        }
    }

    /** A drawn-in member: who holds it, for which faction, and its target from before. */
    private record Claim(ServerPlayer player, FId faction, WeakReference<LivingEntity> before) { }

    private static final Map<UUID, Holder> PLAYERS = new HashMap<>();
    private static final Map<Mob, Claim> CLAIMS = Collections.synchronizedMap(new WeakHashMap<>());
    private static volatile Map<FId, ProvokeEntry> entries = Map.of();
    private static long clock;
    private static boolean initialised;

    static synchronized void init() {
        if (initialised) return;
        initialised = true;
        FConfig c = FConfig.create(CONFIG_ID);
        enabled = c.bool("enabled", true);
        radius = c.decimal("radius", DEFAULT_RADIUS, 1, MAX_RADIUS);
        lingerSeconds = c.decimal("linger_seconds", DEFAULT_LINGER_SECONDS, 0, 300);
        FLife.jsonData(FId.of("fundamentum", "provoke"), "fundamentum/provoke", Provoke::load);
        FLife.serverTick(Provoke::tick);
        FLife.serverStopped(s -> {
            PLAYERS.clear();
            CLAIMS.clear();
        });
        MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) end(p);
        });
        MinecraftForge.EVENT_BUS.addListener((LivingDeathEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) end(p);
        });
        MobGoals.setTopFactions(new Hook());
    }

    // ---- public API

    /** {@link #start(ServerPlayer, FId, FId, double, int)} with the config's radius and linger. */
    public static boolean start(ServerPlayer player, FId faction, FId source) {
        return start(player, faction, source, Double.NaN, -1);
    }

    /**
     * Turns on (or updates) {@code source}'s provoke of {@code faction} around {@code player}. It stays on until
     * {@link #stop} with the same source, or the player dies or logs out. {@code radius} in blocks (zero, less or NaN
     * means the config's, at most {@value #MAX_RADIUS}); {@code lingerTicks} is how long members keep the target after it
     * stops (below zero means the config's). Returns false when provoke is switched off in the config or the faction is
     * unknown.
     */
    public static boolean start(ServerPlayer player, FId faction, FId source, double radius, int lingerTicks) {
        if (player == null || faction == null || source == null || !on() || Factions.get(faction) == null) return false;
        double r = ProvokeState.radius(radius, defaultRadius(), MAX_RADIUS);
        int l = lingerTicks >= 0 ? lingerTicks : ProvokeState.ticks(defaultLinger());
        holder(player).factions.computeIfAbsent(faction, f -> new ProvokeState()).start(source.toString(), r, l);
        return true;
    }

    /** Turns {@code source}'s provoke of {@code faction} off; once no source is left, it lingers, then members let go. */
    public static void stop(ServerPlayer player, FId faction, FId source) {
        if (player == null || faction == null || source == null) return;
        Holder h = PLAYERS.get(player.getUUID());
        ProvokeState s = h == null ? null : h.factions.get(faction);
        if (s != null) s.stop(source.toString(), clock);
    }

    /** Ends every provoke of this player at once, with no linger, and releases their members. */
    public static void end(ServerPlayer player) {
        if (player == null) return;
        PLAYERS.remove(player.getUUID());
        releaseWhere(c -> c.player().getUUID().equals(player.getUUID()));
    }

    /** True while the player provokes the faction, actively or lingering. */
    public static boolean isProvoking(ServerPlayer player, FId faction) {
        Holder h = player == null ? null : PLAYERS.get(player.getUUID());
        ProvokeState s = h == null ? null : h.factions.get(faction);
        return s != null && s.live(clock);
    }

    /** The player this mob was drawn to by a provoke, or null. */
    public static @Nullable ServerPlayer provokedBy(LivingEntity mob) {
        if (!(mob instanceof Mob m)) return null;
        Claim c = CLAIMS.get(m);
        return c == null ? null : c.player();
    }

    // ---- data

    private static void load(Map<FId, List<JsonElement>> files) {
        Map<FId, ProvokeEntry> out = new LinkedHashMap<>();
        files.forEach((id, copies) -> {
            JsonElement top = copies.get(copies.size() - 1);
            try {
                ProvokeEntry e = ProvokeEntry.parse(top.getAsJsonObject());
                if (!e.enabled()) return;
                for (String f : e.factions()) FId.of(f);
                for (String i : e.items()) FId.of(i.startsWith("#") ? i.substring(1) : i);
                out.put(id, e);
            } catch (RuntimeException ex) {
                LOG.warn("Provoke entry {} could not be read: {}", id, ex.getMessage());
            }
        });
        entries = Map.copyOf(out);
    }

    static Map<FId, ProvokeEntry> entries() {
        return entries;
    }

    static boolean matches(ProvokeEntry e, ServerPlayer p) {
        return switch (e.when()) {
            case USING -> p.isUsingItem() && matches(e, p.getUseItem());
            case BLOCKING -> p.isBlocking() && matches(e, p.getUseItem());
            case HELD -> matches(e, p.getMainHandItem()) || matches(e, p.getOffhandItem());
        };
    }

    private static boolean matches(ProvokeEntry e, ItemStack stack) {
        if (stack.isEmpty()) return false;
        String id = FVanilla.idOf(stack.getItem()).toString();
        for (String s : e.items()) {
            if (s.startsWith("#") ? stack.is(FTags.item(FId.of(s.substring(1)))) : s.equals(id)) return true;
        }
        return false;
    }

    /** Starts and stops one player's data sources to match what they hold now. */
    static void poll(ServerPlayer p) {
        Map<FId, ProvokeEntry> now = new HashMap<>();
        if (on() && !p.isSpectator()) {
            entries.forEach((id, e) -> {
                if (matches(e, p)) now.put(id, e);
            });
        }
        Holder h = PLAYERS.get(p.getUUID());
        if (now.isEmpty() && (h == null || h.dataOn.isEmpty())) return;
        if (h == null) h = holder(p);
        for (Iterator<Map.Entry<FId, ProvokeEntry>> it = h.dataOn.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<FId, ProvokeEntry> old = it.next();
            if (old.getValue().equals(now.get(old.getKey()))) continue;
            for (String f : old.getValue().factions()) stop(p, FId.of(f), old.getKey());
            it.remove();
        }
        for (Map.Entry<FId, ProvokeEntry> e : now.entrySet()) {
            if (h.dataOn.containsKey(e.getKey())) continue;
            ProvokeEntry en = e.getValue();
            int linger = Double.isNaN(en.lingerSeconds()) ? -1 : ProvokeState.ticks(en.lingerSeconds());
            for (String f : en.factions()) start(p, FId.of(f), e.getKey(), en.radius(), linger);
            h.dataOn.put(e.getKey(), en);
        }
    }

    // ---- ticking

    private static void tick(MinecraftServer server) {
        clock++;
        if (!entries.isEmpty() && clock % POLL_TICKS == 0) {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) poll(p);
        }
        if (PLAYERS.isEmpty() && CLAIMS.isEmpty()) return;
        if (!on()) {
            PLAYERS.clear();
            releaseWhere(c -> true);
            return;
        }
        for (Iterator<Holder> it = PLAYERS.values().iterator(); it.hasNext(); ) {
            Holder h = it.next();
            h.factions.values().removeIf(s -> !s.live(clock));
            if (h.factions.isEmpty() && h.dataOn.isEmpty()) {
                it.remove();
                continue;
            }
            if (!canProvoke(h.player) || (clock + h.stagger) % SCAN_TICKS != 0) continue;
            h.factions.forEach((f, s) -> {
                if (s.active()) draw(h.player, f, s.radius());
            });
        }
        upkeep();
    }

    /** True when this player can be provoked against now. */
    private static boolean canProvoke(ServerPlayer p) {
        return p.isAlive() && !p.isRemoved() && !p.hasDisconnected() && !p.isCreative() && !p.isSpectator()
            && p.level().getDifficulty() != Difficulty.PEACEFUL;
    }

    /** Draws in the faction's members within the radius. */
    private static void draw(ServerPlayer p, FId faction, double r) {
        double r2 = r * r;
        for (Mob m : p.level().getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(r),
            m -> m.isAlive() && m.distanceToSqr(p) <= r2 && Factions.isMember(m, faction) && m.canAttack(p)
            && !com.fundamentum.hire.Hiring.ownedBy(m, p))) {
            Claim c = CLAIMS.get(m);
            if (c != null) {
                if (c.player() == p) continue;
                Holder other = PLAYERS.get(c.player().getUUID());
                ProvokeState os = other == null ? null : other.factions.get(c.faction());
                boolean otherActive = os != null && os.active() && other.player == c.player() && canProvoke(c.player());
                if (!ProvokeState.switches(otherActive, c.player().level() == m.level(), m.distanceToSqr(c.player()), m.distanceToSqr(p))) continue;
                c = new Claim(p, faction, c.before());
            } else {
                LivingEntity t = m.getTarget();
                c = new Claim(p, faction, new WeakReference<>(t == p ? null : t));
            }
            CLAIMS.put(m, c);
            aim(m, p);
        }
    }

    /** Keeps every drawn member on its player, and lets go of those whose provoke is over. */
    private static void upkeep() {
        List<Map.Entry<Mob, Claim>> all;
        synchronized (CLAIMS) {
            all = new ArrayList<>(CLAIMS.entrySet());
        }
        boolean scan = clock % SCAN_TICKS == 0;
        for (Map.Entry<Mob, Claim> e : all) {
            Mob m = e.getKey();
            Claim c = e.getValue();
            if (m.isRemoved() || !m.isAlive()) {
                CLAIMS.remove(m);
                continue;
            }
            Holder h = PLAYERS.get(c.player().getUUID());
            ProvokeState s = h == null || h.player != c.player() ? null : h.factions.get(c.faction());
            boolean keep = s != null && s.live(clock) && canProvoke(c.player()) && m.level() == c.player().level()
                && (!scan || Factions.isMember(m, c.faction()));
            if (!keep) {
                CLAIMS.remove(m);
                release(m, c);
            } else {
                aim(m, c.player());
            }
        }
    }

    private static void aim(Mob m, ServerPlayer p) {
        if (m.getTarget() != p) m.setTarget(p);
        if (!FMobs.brainDriven(m)) return;
        Brain<?> b = m.getBrain();
        if (b.checkMemory(MemoryModuleType.ATTACK_TARGET, MemoryStatus.REGISTERED)
            && b.getMemory(MemoryModuleType.ATTACK_TARGET).orElse(null) != p) {
            b.setMemory(MemoryModuleType.ATTACK_TARGET, p);
        }
        if (b.checkMemory(MemoryModuleType.ANGRY_AT, MemoryStatus.REGISTERED)) {
            b.setMemoryWithExpiry(MemoryModuleType.ANGRY_AT, p.getUUID(), SCAN_TICKS * 4L);
        }
    }

    private static void releaseWhere(java.util.function.Predicate<Claim> which) {
        List<Map.Entry<Mob, Claim>> all;
        synchronized (CLAIMS) {
            all = new ArrayList<>(CLAIMS.entrySet());
        }
        for (Map.Entry<Mob, Claim> e : all) {
            if (!which.test(e.getValue())) continue;
            CLAIMS.remove(e.getKey());
            release(e.getKey(), e.getValue());
        }
    }

    /** Lets a member go: its earlier target back when still valid, else none. A member the player struck is left alone. */
    private static void release(Mob m, Claim c) {
        ServerPlayer p = c.player();
        if (m.isRemoved() || !m.isAlive() || m.getLastHurtByMob() == p) return;
        if (FMobs.brainDriven(m)) {
            Brain<?> b = m.getBrain();
            if (b.checkMemory(MemoryModuleType.ATTACK_TARGET, MemoryStatus.REGISTERED)
                && b.getMemory(MemoryModuleType.ATTACK_TARGET).orElse(null) == p) {
                b.eraseMemory(MemoryModuleType.ATTACK_TARGET);
            }
            if (b.checkMemory(MemoryModuleType.ANGRY_AT, MemoryStatus.REGISTERED)
                && p.getUUID().equals(b.getMemory(MemoryModuleType.ANGRY_AT).orElse(null))) {
                b.eraseMemory(MemoryModuleType.ANGRY_AT);
            }
        }
        if (m.getTarget() != p) return;
        if (m instanceof NeutralMob n) n.stopBeingAngry();
        LivingEntity before = c.before().get();
        boolean back = before != null && before != p && before.isAlive() && !before.isRemoved() && before.level() == m.level();
        m.setTarget(back ? before : null);
    }

    // ---- defaults

    private static boolean on() {
        return enabled == null || enabled.getOr(true);
    }

    private static double defaultRadius() {
        return radius == null ? DEFAULT_RADIUS : radius.getOr(DEFAULT_RADIUS);
    }

    private static double defaultLinger() {
        return lingerSeconds == null ? DEFAULT_LINGER_SECONDS : lingerSeconds.getOr(DEFAULT_LINGER_SECONDS);
    }

    private static Holder holder(ServerPlayer p) {
        Holder h = PLAYERS.computeIfAbsent(p.getUUID(), u -> new Holder(p));
        if (h.player != p) {
            // a new player object for the same person (after respawn): old members belong to the old one
            ServerPlayer old = h.player;
            h.player = p;
            releaseWhere(c -> c.player() == old);
        }
        return h;
    }

    /**
     * Asked before every other faction hook: a drawn member is hostile to, and never allied with, the player that holds
     * it. It only reads the claim map, so it never calls back into the faction hooks.
     */
    private static final class Hook implements FactionHook {
        @Override
        public Answer hostility(Mob self, LivingEntity other) {
            Claim c = CLAIMS.get(self);
            return c != null && c.player() == other ? Answer.YES : Answer.PASS;
        }

        @Override
        public Answer alliance(Mob self, LivingEntity other) {
            Claim c = CLAIMS.get(self);
            return c != null && c.player() == other ? Answer.NO : Answer.PASS;
        }
    }
}
