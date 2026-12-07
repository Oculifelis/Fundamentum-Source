package com.fundamentum.party;

import com.fundamentum.faction.FactionDef;
import com.fundamentum.faction.Factions;
import com.fundamentum.port.FId;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;
import net.minecraft.server.level.ServerPlayer;

/**
 * Who a player's tracker lists, in groups: their party (or scoreboard team when they have no party), then one company
 * per faction they joined that forms one. A player shows once: a player in both the party and a company shows under
 * the party only, and a player in two companies under the first. Players who left recently (see {@link Away}) are
 * listed too, from what was saved when they logged out. Pure server logic over a given list of online players, so the
 * self test can feed it players that are not in the player list.
 */
public final class PartyGroups {
    private PartyGroups() { }

    public enum Kind { PARTY, TEAM, COMPANY }

    /** A player who logged out: their name, last health and absorption (0..255) and their groups then. */
    public record Away(UUID id, String name, int health, int absorption, @Nullable String team, List<FId> factions, long tick) { }

    /** One listed member: online ({@code player} set) or away ({@code away} set). */
    public record Member(UUID id, String name, @Nullable ServerPlayer player, @Nullable Away away) { }

    /**
     * One group. {@code colour} is 0 for the party's own bar; {@code emblem} an item or sprite id, or empty;
     * {@code rank} the viewer's rank id in a company, or empty.
     */
    public record Group(Kind kind, String key, String title, int colour, String emblem, String rank, List<Member> members) { }

    /** True when members of a group of this kind may see each other's distance and compass. */
    public static boolean sharesPosition(Kind kind, PartyConfig.Sharing sharing) {
        return switch (sharing) {
            case PARTY -> kind == Kind.PARTY;
            case TEAM_AND_PARTY -> kind == Kind.PARTY || kind == Kind.TEAM;
            case ALL_GROUPS -> true;
            case NONE -> false;
        };
    }

    /** The viewer's groups. {@code online} is every online player; {@code away} the players who logged out recently. */
    public static List<Group> of(ServerPlayer viewer, Collection<ServerPlayer> online, Collection<Away> away) {
        List<Group> out = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        Map<UUID, ServerPlayer> byId = new LinkedHashMap<>();
        for (ServerPlayer p : online) byId.put(p.getUUID(), p);
        Map<UUID, Away> awayById = new LinkedHashMap<>();
        for (Away a : away) if (!byId.containsKey(a.id())) awayById.put(a.id(), a);

        Parties.Party party = Parties.partyOf(Parties.serverOf(viewer), viewer.getUUID());
        if (party != null) {
            List<Member> ms = new ArrayList<>();
            for (UUID u : party.members()) {
                ServerPlayer p = byId.get(u);
                Away a = awayById.get(u);
                if (p == null && a == null) continue;
                ms.add(new Member(u, p != null ? p.getScoreboardName() : party.name(u), p, p == null ? a : null));
                seen.add(u);
            }
            out.add(new Group(Kind.PARTY, "party:" + party.id(), "", 0, "", "", ms));
        } else {
            String team = Parties.teamKey(viewer);
            if (team != null) {
                List<Member> ms = new ArrayList<>();
                for (ServerPlayer p : online) {
                    if (team.equals(Parties.teamKey(p)) && seen.add(p.getUUID())) ms.add(new Member(p.getUUID(), p.getScoreboardName(), p, null));
                }
                for (Away a : awayById.values()) if (team.equals(a.team()) && seen.add(a.id())) ms.add(new Member(a.id(), a.name(), null, a));
                int slash = team.indexOf('/');
                out.add(new Group(Kind.TEAM, "team:" + team, slash < 0 ? team : team.substring(slash + 1), 0, "", "", ms));
            }
        }

        if (PartyConfig.factionCompany.get()) {
            for (FId f : Factions.memberships(viewer)) {
                if (!Parties.company(f)) continue;
                FactionDef d = Factions.get(f);
                List<Member> ms = new ArrayList<>();
                // the viewer's own row stays in the first group they show in
                if (seen.add(viewer.getUUID())) ms.add(new Member(viewer.getUUID(), viewer.getScoreboardName(), viewer, null));
                for (ServerPlayer p : online) {
                    if (p == viewer || seen.contains(p.getUUID()) || !Factions.member(p, f)) continue;
                    seen.add(p.getUUID());
                    ms.add(new Member(p.getUUID(), p.getScoreboardName(), p, null));
                }
                for (Away a : awayById.values()) if (a.factions().contains(f) && seen.add(a.id())) ms.add(new Member(a.id(), a.name(), null, a));
                FactionDef.Rank r = Factions.rank(viewer, f);
                out.add(new Group(Kind.COMPANY, "company:" + f, d.displayName(), barColour(d), emblem(d), r == null ? "" : r.id(), ms));
            }
        }
        return out;
    }

    /** The faction's {@code party.bar_color}, else its {@code color}, as 0xRRGGBB with full alpha. */
    static int barColour(FactionDef d) {
        JsonObject b = Parties.partyBlock(d);
        if (b != null && b.has("bar_color")) {
            Integer c = parseColour(b.get("bar_color").getAsString());
            if (c != null) return c;
        }
        return 0xFF000000 | d.color();
    }

    static @Nullable Integer parseColour(String s) {
        String t = s.startsWith("#") ? s.substring(1) : s;
        try {
            return 0xFF000000 | Integer.parseInt(t, 16);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** The faction's {@code party.emblem}, else its {@code icon}, else empty. */
    static String emblem(FactionDef d) {
        JsonObject b = Parties.partyBlock(d);
        if (b != null && b.has("emblem")) return b.get("emblem").getAsString();
        return d.icon() == null ? "" : d.icon().toString();
    }
}
