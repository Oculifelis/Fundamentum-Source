package com.fundamentum.party;

import com.fundamentum.condition.Conditions;
import com.fundamentum.event.FEvents;
import com.fundamentum.faction.Factions;
import com.fundamentum.link.Readouts;
import com.fundamentum.port.FId;
import com.fundamentum.port.FLevelData;
import com.fundamentum.port.FLife;
import com.fundamentum.unlock.UnlockHolder;
import com.fundamentum.unlock.Unlocks;
import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.Nullable;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerEvent;

/**
 * Player parties. Off until a mod calls {@code Systems.use(Systems.PARTIES)} or a player switches them on (see
 * {@link com.fundamentum.system.Systems}). Formed with {@code /party}, saved with the world, shown by the party tracker. A party has a leader
 * and up to {@code max_party_size} members in join order. Players without a party fall back to their scoreboard team
 * (through {@link Unlocks#team}) when {@code use_teams} is on. Invites live in memory and run out after
 * {@code invite_seconds}.
 *
 * <p>Also here: the {@code in_party} condition ({@code {"type": "in_party", "min": 2, "max": 8}}, counting online and
 * offline members, a team when there is no party) and the readout {@code fundamentum:party_size}.
 */
public final class Parties {
    private Parties() { }

    public static final FId PARTY_SIZE = FId.of("fundamentum", "party_size");

    /** One party: the leader, the members in join order (leader included) and their last known names. */
    public record Party(String id, UUID leader, List<UUID> members, Map<String, String> names) {
        static final Codec<Party> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("id").forGetter(Party::id),
            Codec.STRING.xmap(UUID::fromString, UUID::toString).fieldOf("leader").forGetter(Party::leader),
            Codec.STRING.xmap(UUID::fromString, UUID::toString).listOf().fieldOf("members").forGetter(Party::members),
            Codec.unboundedMap(Codec.STRING, Codec.STRING).optionalFieldOf("names", Map.of()).forGetter(Party::names)
        ).apply(i, Party::new));

        public boolean has(UUID player) {
            return this.members.contains(player);
        }

        public String name(UUID player) {
            return this.names.getOrDefault(player.toString(), player.toString().substring(0, 8));
        }

        Party with(List<UUID> members, UUID leader, Map<String, String> names) {
            return new Party(this.id, leader, List.copyOf(members), Map.copyOf(names));
        }
    }

    static final FLevelData<Map<String, Party>> DATA = FLevelData.of(FId.of("fundamentum", "parties"),
        Codec.unboundedMap(Codec.STRING, Party.CODEC), HashMap::new);

    /** Open invites: invitee, then inviter with the server tick the invite runs out. */
    private static final Map<UUID, Map<UUID, Long>> INVITES = new ConcurrentHashMap<>();

    /** Bumped on every party change, so the tracker knows to resend rosters. */
    private static volatile int version;

    private static boolean initialised;

    public static synchronized void init() {
        if (initialised) return;
        initialised = true;
        PartyConfig.init();
        PartyEvent.register();
        PartyCommand.init();
        PartySync.init();
        Conditions.register("in_party", (j, c) -> {
            ServerPlayer p = c.player();
            return p != null && Conditions.inRange(size(p), j);
        });
        Readouts.register(PARTY_SIZE, q -> q.entity() instanceof ServerPlayer p ? Readouts.Reading.of(size(p)) : null);
        FLife.serverStarted(Parties::worldLoaded);
        FLife.serverTick(Parties::expireInvites);
        MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) PartySync.loggedOut(p);
        });
    }

    /** A world with saved parties keeps parties on. */
    public static void worldLoaded(MinecraftServer server) {
        if (!DATA.get(server).isEmpty()) com.fundamentum.system.Systems.useInWorld(com.fundamentum.system.Systems.PARTIES);
    }

    public static int version() {
        return version;
    }

    static void changed() {
        version++;
    }

    static MinecraftServer serverOf(ServerPlayer p) {
        return ((ServerLevel) p.level()).getServer();
    }

    // ---- reading

    /** The player's party, or null. */
    public static @Nullable Party partyOf(MinecraftServer server, UUID player) {
        for (Party p : DATA.get(server).values()) if (p.has(player)) return p;
        return null;
    }

    public static @Nullable Party partyOf(ServerPlayer player) {
        return partyOf(serverOf(player), player.getUUID());
    }

    /** Every party on the server. */
    public static Map<String, Party> all(MinecraftServer server) {
        return Map.copyOf(DATA.get(server));
    }

    /** The members of the player's party in join order (the player included), or an empty list. */
    public static List<UUID> members(ServerPlayer player) {
        Party p = partyOf(player);
        return p == null ? List.of() : p.members();
    }

    public static @Nullable UUID leader(ServerPlayer player) {
        Party p = partyOf(player);
        return p == null ? null : p.leader();
    }

    /** {@code party:<id>}, {@code team:<provider>/<team>} when {@code use_teams} is on and there is no party, or null. */
    public static @Nullable String group(ServerPlayer player) {
        Party p = partyOf(player);
        if (p != null) return "party:" + p.id();
        String t = teamKey(player);
        return t == null ? null : "team:" + t;
    }

    static @Nullable String teamKey(ServerPlayer player) {
        if (PartyConfig.useTeams == null || !PartyConfig.useTeams.get()) return null;
        UnlockHolder h = Unlocks.team(player);
        return h == null ? null : h.key();
    }

    /** Party members (or the team's online players when there is no party), counting the player. 1 alone. */
    public static int size(ServerPlayer player) {
        Party p = partyOf(player);
        if (p != null) return p.members().size();
        String t = teamKey(player);
        if (t == null) return 1;
        int n = 0;
        for (ServerPlayer o : serverOf(player).getPlayerList().getPlayers()) if (t.equals(teamKey(o))) n++;
        return Math.max(1, n);
    }

    // ---- changing; each returns null when done, or the lang key of the reason it was not

    public static @Nullable String invite(ServerPlayer from, ServerPlayer to) {
        if (!PartyConfig.enabled.get()) return "party.fundamentum.off";
        // a mod or function that forms parties itself has them in use
        com.fundamentum.system.Systems.useInWorld(com.fundamentum.system.Systems.PARTIES);
        if (from.getUUID().equals(to.getUUID())) return "party.fundamentum.self";
        MinecraftServer server = serverOf(from);
        Party mine = partyOf(server, from.getUUID());
        if (mine != null && !mine.leader().equals(from.getUUID())) return "party.fundamentum.not_leader";
        if (mine != null && mine.members().size() >= PartyConfig.maxPartySize.get()) return "party.fundamentum.full";
        if (partyOf(server, to.getUUID()) != null) return "party.fundamentum.already";
        if (FEvents.post(new PartyEvent.Invite(from, to))) return "party.fundamentum.cancelled";
        long until = server.getTickCount() + PartyConfig.inviteSeconds.get() * 20L;
        INVITES.computeIfAbsent(to.getUUID(), k -> new ConcurrentHashMap<>()).put(from.getUUID(), until);
        return null;
    }

    /** True when the player has an open invite from {@code from} (any inviter when null). */
    public static boolean invited(ServerPlayer player, @Nullable UUID from) {
        Map<UUID, Long> m = INVITES.get(player.getUUID());
        if (m == null || m.isEmpty()) return false;
        return from == null || m.containsKey(from);
    }

    /** Accepts the invite from {@code from}, or the newest one when null. */
    public static @Nullable String accept(ServerPlayer player, @Nullable UUID from) {
        Map<UUID, Long> m = INVITES.get(player.getUUID());
        if (m == null || m.isEmpty()) return "party.fundamentum.no_invite";
        UUID inviter = from;
        if (inviter == null) {
            long best = Long.MIN_VALUE;
            for (Map.Entry<UUID, Long> e : m.entrySet()) {
                if (e.getValue() > best) {
                    best = e.getValue();
                    inviter = e.getKey();
                }
            }
        }
        if (inviter == null || !m.containsKey(inviter)) return "party.fundamentum.no_invite";
        MinecraftServer server = serverOf(player);
        if (partyOf(server, player.getUUID()) != null) return "party.fundamentum.already";
        ServerPlayer leader = server.getPlayerList().getPlayer(inviter);
        Party theirs = partyOf(server, inviter);
        if (theirs != null && !theirs.leader().equals(inviter)) return "party.fundamentum.no_invite";
        if (theirs != null && theirs.members().size() >= PartyConfig.maxPartySize.get()) return "party.fundamentum.full";
        INVITES.remove(player.getUUID());
        final UUID lead = inviter;
        String[] made = new String[1];
        DATA.update(server, all -> {
            Map<String, Party> copy = new HashMap<>(all);
            Party p = null;
            for (Party q : copy.values()) if (q.has(lead)) p = q;
            if (p == null) {
                String id = UUID.randomUUID().toString().substring(0, 8);
                Map<String, String> names = new LinkedHashMap<>();
                names.put(lead.toString(), leader != null ? leader.getScoreboardName() : lead.toString().substring(0, 8));
                p = new Party(id, lead, List.of(lead), names);
                made[0] = id;
            }
            List<UUID> members = new ArrayList<>(p.members());
            members.add(player.getUUID());
            Map<String, String> names = new LinkedHashMap<>(p.names());
            names.put(player.getUUID().toString(), player.getScoreboardName());
            Party now = p.with(members, p.leader(), names);
            copy.put(now.id(), now);
            return copy;
        });
        changed();
        Party now = partyOf(server, player.getUUID());
        if (made[0] != null && leader != null) FEvents.post(new PartyEvent.Joined(leader, now.id()));
        FEvents.post(new PartyEvent.Joined(player, now.id()));
        return null;
    }

    public static void deny(ServerPlayer player, @Nullable UUID from) {
        if (from == null) INVITES.remove(player.getUUID());
        else {
            Map<UUID, Long> m = INVITES.get(player.getUUID());
            if (m != null) m.remove(from);
        }
    }

    public static @Nullable String leave(ServerPlayer player) {
        return remove(serverOf(player), player.getUUID(), "left");
    }

    public static @Nullable String kick(ServerPlayer leader, UUID target) {
        Party p = partyOf(leader);
        if (p == null) return "party.fundamentum.none";
        if (!p.leader().equals(leader.getUUID())) return "party.fundamentum.not_leader";
        if (!p.has(target) || target.equals(leader.getUUID())) return "party.fundamentum.not_member";
        return remove(serverOf(leader), target, "kicked");
    }

    public static @Nullable String lead(ServerPlayer leader, UUID target) {
        Party p = partyOf(leader);
        if (p == null) return "party.fundamentum.none";
        if (!p.leader().equals(leader.getUUID())) return "party.fundamentum.not_leader";
        if (!p.has(target)) return "party.fundamentum.not_member";
        DATA.update(serverOf(leader), all -> {
            Map<String, Party> copy = new HashMap<>(all);
            copy.put(p.id(), p.with(p.members(), target, p.names()));
            return copy;
        });
        changed();
        FEvents.post(new PartyEvent.LeaderChanged(target, p.id()));
        return null;
    }

    public static @Nullable String disband(ServerPlayer leader) {
        Party p = partyOf(leader);
        if (p == null) return "party.fundamentum.none";
        if (!p.leader().equals(leader.getUUID())) return "party.fundamentum.not_leader";
        DATA.update(serverOf(leader), all -> {
            Map<String, Party> copy = new HashMap<>(all);
            copy.remove(p.id());
            return copy;
        });
        changed();
        for (UUID u : p.members()) FEvents.post(new PartyEvent.Left(u, p.id(), "disbanded"));
        return null;
    }

    /** Takes a player out of their party. A party left with one member ends; a leaving leader hands over to the next. */
    static @Nullable String remove(MinecraftServer server, UUID player, String why) {
        Party p = partyOf(server, player);
        if (p == null) return "party.fundamentum.none";
        List<UUID> members = new ArrayList<>(p.members());
        members.remove(player);
        Map<String, String> names = new LinkedHashMap<>(p.names());
        names.remove(player.toString());
        boolean ends = members.size() < 2;
        UUID leader = p.leader().equals(player) && !members.isEmpty() ? members.get(0) : p.leader();
        DATA.update(server, all -> {
            Map<String, Party> copy = new HashMap<>(all);
            if (ends) copy.remove(p.id());
            else copy.put(p.id(), p.with(members, leader, names));
            return copy;
        });
        changed();
        FEvents.post(new PartyEvent.Left(player, p.id(), why));
        if (ends) for (UUID u : members) FEvents.post(new PartyEvent.Left(u, p.id(), "disbanded"));
        else if (!leader.equals(p.leader())) FEvents.post(new PartyEvent.LeaderChanged(leader, p.id()));
        return null;
    }

    private static void expireInvites(MinecraftServer server) {
        if (server.getTickCount() % 20 != 0 || INVITES.isEmpty()) return;
        long now = server.getTickCount();
        INVITES.values().forEach(m -> m.values().removeIf(t -> t < now));
        INVITES.values().removeIf(Map::isEmpty);
    }

    /** Test hook: drops every party and invite. */
    static void clear(MinecraftServer server) {
        DATA.set(server, new HashMap<>());
        INVITES.clear();
        changed();
    }

    /** True when a faction forms a company: its JSON {@code party.company}, else when players may join it and it is no deity. */
    public static boolean company(FId faction) {
        com.fundamentum.faction.FactionDef d = Factions.get(faction);
        if (d == null) return false;
        JsonObject block = partyBlock(d);
        if (block != null && block.has("company")) return block.get("company").getAsBoolean();
        return d.membership().joinable() && !d.deity();
    }

    /** The faction's optional {@code party} JSON block, or null. */
    static @Nullable JsonObject partyBlock(com.fundamentum.faction.FactionDef d) {
        if (d.raw() == null || !d.raw().has("party") || !d.raw().get("party").isJsonObject()) return null;
        return d.raw().getAsJsonObject("party");
    }
}
