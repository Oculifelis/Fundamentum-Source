package com.fundamentum.party;

import com.fundamentum.link.Readouts;
import com.fundamentum.mana.Mana;
import com.fundamentum.port.FId;
import com.fundamentum.port.FLife;
import com.fundamentum.port.FNet;
import com.fundamentum.port.FStreamCodec;
import com.fundamentum.port.FTags;
import com.fundamentum.stamina.Stamina;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;

/**
 * Sends each player whose tracker is on what it lists: a roster (groups and members, sent when it changes) and the
 * member state as deltas, only the fields that changed. Health goes up to four times a second, mana and stamina twice
 * and only within {@code detail_range}, position once a second near and every three seconds far, and never when
 * {@code share_position} keeps it from the viewer's group. Nothing goes to a player who has not switched the tracker on.
 */
public final class PartySync {
    private PartySync() { }

    public static final FId DOWNED = FId.of("fundamentum", "downed");
    public static final TagKey<MobEffect> SHOWN = FTags.of(Registries.MOB_EFFECT, FId.of("fundamentum", "party_shown"));
    public static final TagKey<MobEffect> HIDDEN = FTags.of(Registries.MOB_EFFECT, FId.of("fundamentum", "party_hidden"));

    // ---- messages

    public record GroupInfo(int kind, String title, int colour, String emblem, String rank, boolean sharesPosition) { }

    public record MemberInfo(UUID id, String name, int group, int order) { }

    /** The viewer's groups and members; a member's index in {@code members} names it in {@link State}. */
    public record Roster(List<GroupInfo> groups, List<MemberInfo> members) {
        public static final FStreamCodec<Roster> CODEC = FStreamCodec.of((b, r) -> {
            b.writeVarInt(r.groups.size());
            for (GroupInfo g : r.groups) {
                b.writeByte(g.kind);
                b.writeUtf(g.title);
                b.writeInt(g.colour);
                b.writeUtf(g.emblem);
                b.writeUtf(g.rank);
                b.writeBoolean(g.sharesPosition);
            }
            b.writeVarInt(r.members.size());
            for (MemberInfo m : r.members) {
                b.writeUUID(m.id);
                b.writeUtf(m.name);
                b.writeVarInt(m.group);
                b.writeVarInt(m.order);
            }
        }, b -> {
            int n = b.readVarInt();
            List<GroupInfo> gs = new ArrayList<>(n);
            for (int i = 0; i < n; i++) gs.add(new GroupInfo(b.readByte(), b.readUtf(), b.readInt(), b.readUtf(), b.readUtf(), b.readBoolean()));
            int m = b.readVarInt();
            List<MemberInfo> ms = new ArrayList<>(m);
            for (int i = 0; i < m; i++) ms.add(new MemberInfo(b.readUUID(), b.readUtf(), b.readVarInt(), b.readVarInt()));
            return new Roster(List.copyOf(gs), List.copyOf(ms));
        });
    }

    public static final int F_FLAGS = 1;
    public static final int F_HEALTH = 2;
    public static final int F_POOLS = 4;
    public static final int F_POSITION = 8;
    public static final int F_DOWNED = 16;
    public static final int F_EFFECTS = 32;
    public static final int F_ALL = 63;

    /**
     * One member's state. {@code mask} says which fields are set: flags ({@link PartyView}), health and absorption
     * (0..255 of max health), mana and stamina (0..255), block x and z with the dimension id, downed seconds, and up to
     * two effect ids (empty for none).
     */
    public record Delta(int index, int mask, int flags, int health, int absorption, int mana, int stamina, int x, int z,
                        String dimension, int downed, String effectA, String effectB) {
        Delta masked(int m) {
            return new Delta(index, m, flags, health, absorption, mana, stamina, x, z, dimension, downed, effectA, effectB);
        }

        /** This delta's set fields laid over {@code base}. */
        public Delta over(Delta base) {
            if (base == null) return this.masked(F_ALL);
            return new Delta(index, F_ALL,
                (mask & F_FLAGS) != 0 ? flags : base.flags,
                (mask & F_HEALTH) != 0 ? health : base.health,
                (mask & F_HEALTH) != 0 ? absorption : base.absorption,
                (mask & F_POOLS) != 0 ? mana : base.mana,
                (mask & F_POOLS) != 0 ? stamina : base.stamina,
                (mask & F_POSITION) != 0 ? x : base.x,
                (mask & F_POSITION) != 0 ? z : base.z,
                (mask & F_POSITION) != 0 ? dimension : base.dimension,
                (mask & F_DOWNED) != 0 ? downed : base.downed,
                (mask & F_EFFECTS) != 0 ? effectA : base.effectA,
                (mask & F_EFFECTS) != 0 ? effectB : base.effectB);
        }
    }

    public record State(List<Delta> deltas) {
        public static final FStreamCodec<State> CODEC = FStreamCodec.of((b, s) -> {
            b.writeVarInt(s.deltas.size());
            for (Delta d : s.deltas) write(b, d);
        }, b -> {
            int n = b.readVarInt();
            List<Delta> out = new ArrayList<>(n);
            for (int i = 0; i < n; i++) out.add(read(b));
            return new State(List.copyOf(out));
        });
    }

    private static void write(FriendlyByteBuf b, Delta d) {
        b.writeVarInt(d.index);
        b.writeByte(d.mask);
        if ((d.mask & F_FLAGS) != 0) b.writeByte(d.flags);
        if ((d.mask & F_HEALTH) != 0) {
            b.writeByte(d.health);
            b.writeByte(d.absorption);
        }
        if ((d.mask & F_POOLS) != 0) {
            b.writeByte(d.mana);
            b.writeByte(d.stamina);
        }
        if ((d.mask & F_POSITION) != 0) {
            b.writeVarInt(zig(d.x));
            b.writeVarInt(zig(d.z));
            b.writeUtf(d.dimension);
        }
        if ((d.mask & F_DOWNED) != 0) b.writeByte(d.downed);
        if ((d.mask & F_EFFECTS) != 0) {
            b.writeUtf(d.effectA);
            b.writeUtf(d.effectB);
        }
    }

    private static Delta read(FriendlyByteBuf b) {
        int index = b.readVarInt();
        int mask = b.readUnsignedByte();
        int flags = (mask & F_FLAGS) != 0 ? b.readUnsignedByte() : 0;
        int health = 0, absorption = 0, mana = 0, stamina = 0, x = 0, z = 0, downed = 0;
        String dim = "", ea = "", eb = "";
        if ((mask & F_HEALTH) != 0) {
            health = b.readUnsignedByte();
            absorption = b.readUnsignedByte();
        }
        if ((mask & F_POOLS) != 0) {
            mana = b.readUnsignedByte();
            stamina = b.readUnsignedByte();
        }
        if ((mask & F_POSITION) != 0) {
            x = unzig(b.readVarInt());
            z = unzig(b.readVarInt());
            dim = b.readUtf();
        }
        if ((mask & F_DOWNED) != 0) downed = b.readUnsignedByte();
        if ((mask & F_EFFECTS) != 0) {
            ea = b.readUtf();
            eb = b.readUtf();
        }
        return new Delta(index, mask, flags, health, absorption, mana, stamina, x, z, dim, downed, ea, eb);
    }

    private static int zig(int v) {
        return (v << 1) ^ (v >> 31);
    }

    private static int unzig(int v) {
        return (v >>> 1) ^ -(v & 1);
    }

    /** From the client: its tracker layer was switched on or off. */
    public record HudOn(boolean on) {
        public static final FStreamCodec<HudOn> CODEC = FStreamCodec.BOOL.map(HudOn::new, HudOn::on);
    }

    // ---- server side

    private static final class Viewer {
        Roster roster;
        List<PartyGroups.Member> members = List.of();
        List<Boolean> shares = List.of();
        Delta[] last = new Delta[0];
        long[] poolsAt = new long[0];
        long[] posAt = new long[0];
        int version = -1;
    }

    private static final Set<UUID> ON = ConcurrentHashMap.newKeySet();
    private static final Map<UUID, Viewer> VIEWERS = new ConcurrentHashMap<>();
    private static final Map<UUID, PartyGroups.Away> AWAY = new ConcurrentHashMap<>();

    static void init() {
        FNet.register(FId.of("fundamentum", "party_roster"), Roster.class, Roster.CODEC, FNet.Side.TO_CLIENT,
            (msg, ctx) -> clientRoster(msg));
        FNet.register(FId.of("fundamentum", "party_state"), State.class, State.CODEC, FNet.Side.TO_CLIENT,
            (msg, ctx) -> clientState(msg));
        FNet.register(FId.of("fundamentum", "party_hud_on"), HudOn.class, HudOn.CODEC, FNet.Side.TO_SERVER, (msg, ctx) -> {
            UUID id = ctx.player().getUUID();
            if (msg.on()) ON.add(id);
            else ON.remove(id);
            VIEWERS.remove(id);
        });
        FLife.serverTick(PartySync::tick);
        FLife.playerLoggedIn(p -> AWAY.remove(p.getUUID()));
        FLife.serverStopped(s -> {
            ON.clear();
            VIEWERS.clear();
            AWAY.clear();
        });
    }

    /** Client handlers, set by the client side so this class loads on a server. */
    public interface ClientSink {
        void roster(Roster r);

        void state(State s);
    }

    private static volatile ClientSink sink;

    public static void clientSink(ClientSink s) {
        sink = s;
    }

    private static void clientRoster(Roster r) {
        ClientSink s = sink;
        if (s != null) s.roster(r);
    }

    private static void clientState(State st) {
        ClientSink s = sink;
        if (s != null) s.state(st);
    }

    static void loggedOut(ServerPlayer p) {
        ON.remove(p.getUUID());
        VIEWERS.remove(p.getUUID());
        AWAY.put(p.getUUID(), snapshot(p, Parties.serverOf(p).getTickCount()));
    }

    /** What is kept of a player who logged out. */
    static PartyGroups.Away snapshot(ServerPlayer p, long tick) {
        int[] h = health(p);
        return new PartyGroups.Away(p.getUUID(), p.getScoreboardName(), h[0], h[1], Parties.teamKey(p),
            List.copyOf(com.fundamentum.faction.Factions.memberships(p)), tick);
    }

    /** Players who logged out within {@code offline_keep_minutes}. */
    static Collection<PartyGroups.Away> away(MinecraftServer server) {
        long keep = PartyConfig.offlineKeepMinutes.get() * 1200L;
        long now = server.getTickCount();
        AWAY.values().removeIf(a -> now - a.tick() > keep);
        return AWAY.values();
    }

    /** Test hooks. */
    static void putAway(PartyGroups.Away a) {
        AWAY.put(a.id(), a);
    }

    static void clearAway() {
        AWAY.clear();
    }

    private static void tick(MinecraftServer server) {
        long now = server.getTickCount();
        if (now % 5 != 0 || ON.isEmpty()) return;
        if (!com.fundamentum.system.Systems.on(com.fundamentum.system.Systems.PARTIES)) {
            VIEWERS.clear();
            return;
        }
        List<ServerPlayer> online = server.getPlayerList().getPlayers();
        Collection<PartyGroups.Away> away = away(server);
        for (ServerPlayer viewer : online) {
            if (!ON.contains(viewer.getUUID())) continue;
            Viewer v = VIEWERS.computeIfAbsent(viewer.getUUID(), k -> new Viewer());
            if (v.roster == null || v.version != Parties.version() || now % 20 == 0) rebuild(viewer, v, online, away);
            List<Delta> out = deltas(viewer, v, now);
            if (!out.isEmpty()) FNet.toPlayer(viewer, new State(out));
        }
    }

    private static void rebuild(ServerPlayer viewer, Viewer v, List<ServerPlayer> online, Collection<PartyGroups.Away> away) {
        v.version = Parties.version();
        List<PartyGroups.Group> groups = PartyGroups.of(viewer, online, away);
        PartyConfig.Sharing sharing = PartyConfig.sharePosition.get();
        List<GroupInfo> gs = new ArrayList<>();
        List<MemberInfo> ms = new ArrayList<>();
        List<PartyGroups.Member> members = new ArrayList<>();
        List<Boolean> shares = new ArrayList<>();
        for (PartyGroups.Group g : groups) {
            boolean share = PartyGroups.sharesPosition(g.kind(), sharing);
            gs.add(new GroupInfo(g.kind().ordinal(), g.title(), g.colour(), g.emblem(), g.rank(), share));
            int order = 0;
            for (PartyGroups.Member m : g.members()) {
                ms.add(new MemberInfo(m.id(), m.name(), gs.size() - 1, order++));
                members.add(m);
                shares.add(share);
            }
        }
        Roster r = new Roster(List.copyOf(gs), List.copyOf(ms));
        boolean sameMembers = r.equals(v.roster);
        v.members = members;
        v.shares = shares;
        if (sameMembers) return;
        v.roster = r;
        v.last = new Delta[members.size()];
        v.poolsAt = new long[members.size()];
        v.posAt = new long[members.size()];
        FNet.toPlayer(viewer, r);
    }

    private static List<Delta> deltas(ServerPlayer viewer, Viewer v, long now) {
        List<Delta> out = new ArrayList<>();
        for (int i = 0; i < v.members.size(); i++) {
            Delta cur = current(viewer, v.members.get(i), i, v.shares.get(i));
            Delta last = v.last[i];
            if (last == null) {
                v.last[i] = cur;
                v.poolsAt[i] = now;
                v.posAt[i] = now;
                out.add(cur.masked(F_ALL));
                continue;
            }
            int mask = changes(last, cur, now - v.poolsAt[i] >= 10, now - v.posAt[i] >= ((cur.flags & PartyView.FAR) != 0 ? 60 : 20));
            if (mask == 0) continue;
            if ((mask & F_POOLS) != 0) v.poolsAt[i] = now;
            if ((mask & F_POSITION) != 0) v.posAt[i] = now;
            v.last[i] = cur.masked(mask).over(last);
            out.add(cur.masked(mask));
        }
        return out;
    }

    /** Which fields of {@code cur} differ from {@code last} enough to send, given the pool and position timers. */
    static int changes(Delta last, Delta cur, boolean poolsDue, boolean posDue) {
        int mask = 0;
        if (cur.flags != last.flags) mask |= F_FLAGS;
        if (cur.health != last.health || cur.absorption != last.absorption) mask |= F_HEALTH;
        if (poolsDue && (Math.abs(cur.mana - last.mana) >= 4 || Math.abs(cur.stamina - last.stamina) >= 4
            || (cur.mana != last.mana && (cur.mana == 0 || cur.mana == 255))
            || (cur.stamina != last.stamina && (cur.stamina == 0 || cur.stamina == 255)))) mask |= F_POOLS;
        if (posDue && (cur.x != last.x || cur.z != last.z || !cur.dimension.equals(last.dimension))) mask |= F_POSITION;
        if (cur.downed != last.downed) mask |= F_DOWNED;
        if (!cur.effectA.equals(last.effectA) || !cur.effectB.equals(last.effectB)) mask |= F_EFFECTS;
        return mask;
    }

    /** A member's full state as the viewer may see it. */
    static Delta current(ServerPlayer viewer, PartyGroups.Member m, int index, boolean share) {
        ServerPlayer p = m.player();
        if (p == null) {
            PartyGroups.Away a = m.away();
            return new Delta(index, F_ALL, 0, a == null ? 0 : a.health(), a == null ? 0 : a.absorption(), 0, 0, 0, 0, "", 0, "", "");
        }
        int flags = PartyView.ONLINE;
        boolean dead = p.isDeadOrDying();
        if (dead) flags |= PartyView.DEAD;
        int downed = 0;
        if (!dead) {
            Optional<Readouts.Reading> r = Readouts.read(DOWNED, Readouts.Query.of(p));
            if (r.isPresent()) {
                flags |= PartyView.DOWNED;
                downed = (int) Math.max(0, Math.min(255, Math.ceil(r.get().value())));
            }
        }
        boolean otherDim = p.level() != viewer.level();
        double range = PartyConfig.detailRange.get();
        boolean far = !otherDim && p.distanceToSqr(viewer) > range * range;
        boolean detail = !otherDim && !far;
        int x = 0, z = 0;
        String dim = "";
        if (share) {
            flags |= PartyView.POSITION;
            if (otherDim) flags |= PartyView.OTHER_DIMENSION;
            if (far) flags |= PartyView.FAR;
            x = p.getBlockX();
            z = p.getBlockZ();
            dim = p.level().dimension().location().toString();
        }
        int mana = 0, stamina = 0;
        if (Mana.has(p)) {
            flags |= PartyView.HAS_MANA;
            if (detail) mana = byteOf(Mana.fraction(p));
        }
        if (Stamina.has(p)) {
            flags |= PartyView.HAS_STAMINA;
            if (detail) stamina = byteOf(Stamina.fraction(p));
        }
        int[] h = dead ? new int[] {0, 0} : health(p);
        String[] fx = detail ? effects(p) : new String[] {"", ""};
        return new Delta(index, F_ALL, flags, h[0], h[1], mana, stamina, x, z, dim, downed, fx[0], fx[1]);
    }

    static int byteOf(double f) {
        return (int) Math.round(Math.max(0, Math.min(1, f)) * 255);
    }

    static int[] health(ServerPlayer p) {
        float max = Math.max(1, p.getMaxHealth());
        return new int[] {byteOf(p.getHealth() / max), byteOf(p.getAbsorptionAmount() / max)};
    }

    /** Up to two effects to show: those tagged {@code party_shown} first, then harmful, then the longest left. */
    static String[] effects(ServerPlayer p) {
        List<MobEffectInstance> list = new ArrayList<>();
        for (MobEffectInstance e : p.getActiveEffects()) {
            Holder<MobEffect> h = BuiltInRegistries.MOB_EFFECT.wrapAsHolder(e.getEffect());
            if (h.is(HIDDEN)) continue;
            if (!h.is(SHOWN) && !e.showIcon()) continue;
            list.add(e);
        }
        list.sort((a, b) -> {
            int s = Boolean.compare(BuiltInRegistries.MOB_EFFECT.wrapAsHolder(b.getEffect()).is(SHOWN), BuiltInRegistries.MOB_EFFECT.wrapAsHolder(a.getEffect()).is(SHOWN));
            if (s != 0) return s;
            int harm = Boolean.compare(b.getEffect().getCategory() == MobEffectCategory.HARMFUL,
                a.getEffect().getCategory() == MobEffectCategory.HARMFUL);
            if (harm != 0) return harm;
            return Integer.compare(left(b), left(a));
        });
        String[] out = {"", ""};
        for (int i = 0; i < 2 && i < list.size(); i++) {
            var key = BuiltInRegistries.MOB_EFFECT.getKey(list.get(i).getEffect());
            out[i] = key == null ? "" : key.toString();
        }
        return out;
    }

    private static int left(MobEffectInstance e) {
        return e.isInfiniteDuration() ? Integer.MAX_VALUE : e.getDuration();
    }
}
