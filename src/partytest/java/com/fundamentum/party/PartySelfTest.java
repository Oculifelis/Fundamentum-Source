package com.fundamentum.party;

import com.fundamentum.condition.Conditions;
import com.fundamentum.event.FEvents;
import com.fundamentum.faction.Factions;
import com.fundamentum.link.Readouts;
import com.fundamentum.port.FId;
import com.fundamentum.port.FLife;
import com.fundamentum.port.FVanilla;
import com.google.gson.JsonParser;
import io.netty.buffer.Unpooled;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The party test, only in {@code gradlew runServer -Ppartytest} (world under run-partytest). Checks the party commands'
 * logic (invite, accept, kick, lead, leave, disband, cancelling), the in_party condition and party_size readout, who
 * shares positions, the groups a player sees (a party member never shows again under a faction company), offline rows
 * and their expiry, the away filters and sorting, downed and dead state, and the state packet round trip. Writes
 * partytest-result.txt and stops the server. Log lines start with PARTYTEST.
 */
public final class PartySelfTest {
    private PartySelfTest() { }

    private static final Logger LOG = LoggerFactory.getLogger("Fundamentum");
    private static final List<String> LINES = new ArrayList<>();
    private static final FId GUILD = FId.of("partytest", "guild");
    private static final FId SHRINE = FId.of("partytest", "shrine");
    private static boolean failed;
    private static boolean block;
    private static volatile UUID downedId;
    private static int ticks;

    public static void init() {
        if (System.getProperty("fundamentum.partytest") == null) return;
        FLife.serverTick(PartySelfTest::tick);
        FEvents.listen(PartyEvent.Invite.class, (e, call) -> {
            if (block) call.cancel();
        });
        Readouts.register(PartySync.DOWNED, 100, q -> q.entity() != null && q.entity().getUUID().equals(downedId)
            ? Readouts.Reading.of(30.4) : null);
    }

    private static void check(boolean ok, String what) {
        String line = (ok ? "PASS " : "FAIL ") + what;
        if (!ok) failed = true;
        LINES.add(line);
        if (ok) LOG.info("PARTYTEST {}", line);
        else LOG.error("PARTYTEST {}", line);
    }

    private static void tick(MinecraftServer server) {
        ticks++;
        if (ticks == 5) server.overworld().setChunkForced(0, 0, true);
        if (ticks == 40) {
            try {
                run(server);
            } catch (Throwable t) {
                LOG.error("PARTYTEST threw", t);
                check(false, "threw " + t);
            }
        }
        if (ticks != 60) return;
        LINES.add(failed ? "RESULT FAIL" : "RESULT PASS");
        LOG.info("PARTYTEST RESULT {}", failed ? "FAIL" : "PASS");
        try {
            Files.write(Path.of("partytest-result.txt"), LINES);
        } catch (IOException e) {
            LOG.error("PARTYTEST could not write the result file", e);
        }
        server.halt(false);
    }

    private static ServerPlayer player(ServerLevel level, String name, double x, double z) {
        ServerPlayer p = FVanilla.fakePlayer(level, name);
        p.setPos(x, 100, z);
        p.setHealth(p.getMaxHealth());
        return p;
    }

    private static void run(MinecraftServer server) {
        ServerLevel level = server.overworld();
        Parties.clear(server);
        PartySync.clearAway();
        ServerPlayer a = player(level, "pt_anna", 0.5, 0.5);
        ServerPlayer b = player(level, "pt_bram", 4.5, 0.5);
        ServerPlayer c = player(level, "pt_cora", 8.5, 0.5);
        ServerPlayer d = player(level, "pt_dirk", 12.5, 0.5);

        api(server, a, b, c);
        sharing(server, a, b);
        overlap(server, a, b, c, d);
        away(server, a, b, c);
        view();
        state(server, a);
        Parties.clear(server);
        PartySync.clearAway();
    }

    private static void api(MinecraftServer server, ServerPlayer a, ServerPlayer b, ServerPlayer c) {
        check("party.fundamentum.self".equals(Parties.invite(a, a)), "cannot invite yourself");
        check("party.fundamentum.no_invite".equals(Parties.accept(b, null)), "accepting with no invite fails");
        check(Parties.invite(a, b) == null && Parties.invited(b, a.getUUID()), "invite is stored");
        check(Parties.accept(b, null) == null, "accept works");
        Parties.Party p = Parties.partyOf(a);
        check(p != null && p.has(a.getUUID()) && p.has(b.getUUID()) && a.getUUID().equals(p.leader()), "accept makes a party led by the inviter");
        check(Parties.size(a) == 2 && Parties.size(b) == 2, "party size is 2");
        check(Conditions.test(JsonParser.parseString("{\"type\":\"in_party\",\"min\":2}"), b)
            && !Conditions.test(JsonParser.parseString("{\"type\":\"in_party\",\"min\":2}"), c), "in_party condition");
        check(Readouts.value(Parties.PARTY_SIZE, Readouts.Query.of(a), -1) == 2, "party_size readout");
        check("party.fundamentum.not_leader".equals(Parties.invite(b, c)), "only the leader invites");
        block = true;
        check("party.fundamentum.cancelled".equals(Parties.invite(a, c)), "a listener can cancel an invite");
        block = false;
        check(Parties.invite(a, c) == null && Parties.accept(c, a.getUUID()) == null && Parties.size(a) == 3, "third member joins");
        check(Parties.kick(a, c.getUUID()) == null && Parties.partyOf(c) == null && Parties.size(a) == 2, "kick removes a member");
        check(Parties.lead(a, b.getUUID()) == null && b.getUUID().equals(Parties.leader(a)), "lead hands over the party");
        check(Parties.leave(b) == null && Parties.partyOf(a) == null, "a party left with one member ends");
        Parties.invite(a, b);
        Parties.accept(b, null);
        Parties.invite(a, c);
        Parties.accept(c, null);
        check(Parties.size(c) == 3 && Parties.leave(a) == null && Parties.partyOf(b) != null
            && b.getUUID().equals(Parties.leader(b)), "the next member leads when the leader leaves");
        check(Parties.disband(b) == null && Parties.partyOf(c) == null, "disband ends the party");
        PartyConfig.maxPartySize.set(2);
        Parties.invite(a, b);
        Parties.accept(b, null);
        check("party.fundamentum.full".equals(Parties.invite(a, c)), "a full party takes no invites");
        PartyConfig.maxPartySize.reset();
        Parties.clear(server);
    }

    private static void sharing(MinecraftServer server, ServerPlayer a, ServerPlayer b) {
        PartyGroups.Kind party = PartyGroups.Kind.PARTY;
        PartyGroups.Kind team = PartyGroups.Kind.TEAM;
        PartyGroups.Kind company = PartyGroups.Kind.COMPANY;
        PartyConfig.Sharing s = PartyConfig.Sharing.PARTY;
        check(PartyGroups.sharesPosition(party, s) && !PartyGroups.sharesPosition(team, s) && !PartyGroups.sharesPosition(company, s), "PARTY shares with the party only");
        s = PartyConfig.Sharing.TEAM_AND_PARTY;
        check(PartyGroups.sharesPosition(party, s) && PartyGroups.sharesPosition(team, s) && !PartyGroups.sharesPosition(company, s), "TEAM_AND_PARTY adds teams");
        s = PartyConfig.Sharing.ALL_GROUPS;
        check(PartyGroups.sharesPosition(party, s) && PartyGroups.sharesPosition(team, s) && PartyGroups.sharesPosition(company, s), "ALL_GROUPS shares with companies");
        s = PartyConfig.Sharing.NONE;
        check(!PartyGroups.sharesPosition(party, s) && !PartyGroups.sharesPosition(team, s) && !PartyGroups.sharesPosition(company, s), "NONE shares with nobody");
        check(PartyConfig.sharePosition.get() == PartyConfig.Sharing.PARTY, "position sharing defaults to the party");

        PartyGroups.Member mb = new PartyGroups.Member(b.getUUID(), "pt_bram", b, null);
        PartySync.Delta shared = PartySync.current(a, mb, 0, true);
        PartySync.Delta hidden = PartySync.current(a, mb, 0, false);
        check((shared.flags() & PartyView.POSITION) != 0 && shared.x() == b.getBlockX() && "minecraft:overworld".equals(shared.dimension()), "a shared member sends a position");
        check((hidden.flags() & PartyView.POSITION) == 0 && hidden.x() == 0 && hidden.z() == 0 && hidden.dimension().isEmpty(), "an unshared member sends no position");
        check((hidden.flags() & PartyView.ONLINE) != 0 && hidden.health() == 255, "an unshared member still sends health (got " + hidden.health() + ")");

        b.setPos(1000.5, 100, 0.5);
        PartySync.Delta far = PartySync.current(a, mb, 0, true);
        check((far.flags() & PartyView.FAR) != 0 && far.health() == 255 && far.effectA().isEmpty(), "a far member is flagged far and sends no detail");
        b.setPos(4.5, 100, 0.5);

        ServerLevel nether = server.getLevel(Level.NETHER);
        if (nether != null) {
            ServerPlayer n = player(nether, "pt_nell", 0.5, 0.5);
            PartySync.Delta other = PartySync.current(a, new PartyGroups.Member(n.getUUID(), "pt_nell", n, null), 0, true);
            check((other.flags() & PartyView.OTHER_DIMENSION) != 0 && "minecraft:the_nether".equals(other.dimension()), "another dimension is flagged with its id");
        }
    }

    private static void overlap(MinecraftServer server, ServerPlayer a, ServerPlayer b, ServerPlayer c, ServerPlayer d) {
        Parties.clear(server);
        Parties.invite(a, b);
        Parties.accept(b, null);
        for (ServerPlayer p : List.of(a, b, d)) if (!Factions.member(p, GUILD)) Factions.join(p, GUILD);
        if (!Factions.member(a, SHRINE)) Factions.join(a, SHRINE);
        check(Factions.member(a, GUILD) && Factions.member(d, GUILD) && Factions.member(a, SHRINE), "test players joined the factions");
        check(Parties.company(GUILD) && !Parties.company(SHRINE), "a joinable faction is a company unless its party block says no");

        List<PartyGroups.Group> gs = PartyGroups.of(a, List.of(a, b, c, d), List.of());
        check(gs.size() == 2, "two groups: the party and one company (got " + gs.size() + ")");
        if (gs.size() < 2) return;
        PartyGroups.Group party = gs.get(0);
        PartyGroups.Group company = gs.get(1);
        check(party.kind() == PartyGroups.Kind.PARTY && ids(party).equals(List.of(a.getUUID(), b.getUUID())), "the party lists both members");
        check(company.kind() == PartyGroups.Kind.COMPANY && ids(company).equals(List.of(d.getUUID())), "the company lists only the member outside the party");
        check((company.colour() & 0xFFFFFF) == 0x40C060 && "minecraft:lantern".equals(company.emblem()) && "recruit".equals(company.rank()),
            "the company takes its bar colour, emblem and rank from data");
        int seenB = 0;
        for (PartyGroups.Group g : gs) for (UUID u : ids(g)) if (u.equals(b.getUUID())) seenB++;
        check(seenB == 1, "a player in the party and the faction shows once, under Party");

        PartyConfig.factionCompany.set(false);
        check(PartyGroups.of(a, List.of(a, b, c, d), List.of()).size() == 1, "faction_company off hides companies");
        PartyConfig.factionCompany.reset();

        List<PartyGroups.Group> fromD = PartyGroups.of(d, List.of(a, b, c, d), List.of());
        check(fromD.size() == 1 && fromD.get(0).kind() == PartyGroups.Kind.COMPANY && ids(fromD.get(0)).get(0).equals(d.getUUID())
            && ids(fromD.get(0)).containsAll(List.of(a.getUUID(), b.getUUID())), "outside the party, the company lists everyone with the viewer first");
        Factions.leave(a, GUILD);
        Factions.leave(b, GUILD);
        Factions.leave(d, GUILD);
        Factions.leave(a, SHRINE);
        Parties.clear(server);
    }

    private static List<UUID> ids(PartyGroups.Group g) {
        List<UUID> out = new ArrayList<>();
        for (PartyGroups.Member m : g.members()) out.add(m.id());
        return out;
    }

    private static void away(MinecraftServer server, ServerPlayer a, ServerPlayer b, ServerPlayer c) {
        Parties.clear(server);
        Parties.invite(a, b);
        Parties.accept(b, null);
        Parties.invite(a, c);
        Parties.accept(c, null);
        long now = server.getTickCount();
        PartySync.putAway(new PartyGroups.Away(c.getUUID(), "pt_cora", 128, 0, null, List.of(), now));
        List<PartyGroups.Group> gs = PartyGroups.of(a, List.of(a, b), PartySync.away(server));
        PartyGroups.Member off = null;
        for (PartyGroups.Member m : gs.get(0).members()) if (m.id().equals(c.getUUID())) off = m;
        check(off != null && off.player() == null && off.away() != null, "an offline party member is kept as an away row");
        if (off != null) {
            PartySync.Delta st = PartySync.current(a, off, 2, true);
            check((st.flags() & PartyView.ONLINE) == 0 && st.health() == 128 && (st.flags() & PartyView.POSITION) == 0, "an away row sends its last health and no position");
        }
        PartyConfig.offlineKeepMinutes.set(1);
        PartySync.putAway(new PartyGroups.Away(c.getUUID(), "pt_cora", 128, 0, null, List.of(), now - 1300));
        check(PartySync.away(server).isEmpty(), "an away row expires after offline_keep_minutes");
        PartyConfig.offlineKeepMinutes.reset();
        gs = PartyGroups.of(a, List.of(a, b), PartySync.away(server));
        check(gs.get(0).members().size() == 2, "an expired member leaves the list");
        PartySync.clearAway();
        Parties.clear(server);
    }

    private static void view() {
        UUID self = new UUID(0, 1);
        PartyView.Row me = new PartyView.Row(self, "me", 0, 0, PartyView.ONLINE | PartyView.POSITION, 255, 0);
        PartyView.Row near = new PartyView.Row(new UUID(0, 2), "near", 0, 1, PartyView.ONLINE | PartyView.POSITION, 60, 10);
        PartyView.Row far = new PartyView.Row(new UUID(0, 3), "far", 0, 2, PartyView.ONLINE | PartyView.POSITION | PartyView.FAR, 200, 500);
        PartyView.Row other = new PartyView.Row(new UUID(0, 4), "other", 0, 3,
            PartyView.ONLINE | PartyView.POSITION | PartyView.OTHER_DIMENSION, 255, Double.MAX_VALUE);
        PartyView.Row off = new PartyView.Row(new UUID(0, 5), "aoff", 0, 4, 0, 100, Double.MAX_VALUE);
        PartyView.Row company = new PartyView.Row(new UUID(0, 6), "comp", 1, 0, PartyView.ONLINE, 30, Double.MAX_VALUE);
        List<PartyView.Row> rows = List.of(off, company, far, other, near, me);

        PartyView.Filter all = new PartyView.Filter(true, true, true, true);
        PartyView.Filter def = new PartyView.Filter(false, true, true, true);
        check(!PartyView.visible(me, self, def) && PartyView.visible(me, self, all), "show_self");
        PartyView.Filter noFar = new PartyView.Filter(false, false, true, true);
        check(!PartyView.visible(far, self, noFar) && PartyView.visible(near, self, noFar), "show_far hides only far rows");
        check(!PartyView.visible(other, self, new PartyView.Filter(false, true, false, true)), "show_other_dimension hides other dimensions");
        PartyView.Filter noOff = new PartyView.Filter(false, true, true, false);
        check(!PartyView.visible(off, self, noOff) && PartyView.visible(near, self, noOff), "show_offline hides offline rows");

        List<String> nearest = names(PartyView.arrange(rows, self, def, PartyConfig.Sort.NEAREST));
        check(nearest.equals(List.of("near", "far", "other", "aoff", "comp")), "nearest first, offline last, groups in order (got " + nearest + ")");
        List<String> low = names(PartyView.arrange(rows, self, def, PartyConfig.Sort.LOWEST_HEALTH));
        check(low.equals(List.of("near", "far", "other", "aoff", "comp")), "lowest health first (got " + low + ")");
        List<String> byName = names(PartyView.arrange(rows, self, all, PartyConfig.Sort.NAME));
        check(byName.equals(List.of("far", "me", "near", "other", "aoff", "comp")), "by name (got " + byName + ")");
    }

    private static List<String> names(List<PartyView.Row> rows) {
        List<String> out = new ArrayList<>();
        for (PartyView.Row r : rows) out.add(r.name());
        return out;
    }

    private static void state(MinecraftServer server, ServerPlayer a) {
        ServerLevel level = server.overworld();
        ServerPlayer down = player(level, "pt_dana", 2.5, 2.5);
        ServerPlayer dead = player(level, "pt_doug", 3.5, 3.5);
        PartyGroups.Member downM = new PartyGroups.Member(down.getUUID(), "pt_dana", down, null);
        PartyGroups.Member deadM = new PartyGroups.Member(dead.getUUID(), "pt_doug", dead, null);
        PartySync.Delta up = PartySync.current(a, downM, 0, true);
        downedId = down.getUUID();
        PartySync.Delta ds = PartySync.current(a, downM, 0, true);
        check((ds.flags() & PartyView.DOWNED) != 0 && (ds.flags() & PartyView.DEAD) == 0 && ds.downed() == 31, "downed flag and seconds left (got " + ds.downed() + ")");
        dead.setHealth(0);
        downedId = dead.getUUID();
        PartySync.Delta dd = PartySync.current(a, deadM, 1, true);
        check((dd.flags() & PartyView.DEAD) != 0 && (dd.flags() & PartyView.DOWNED) == 0 && dd.health() == 0, "dead is its own state, never also downed, with no health");
        downedId = null;
        PartySync.Delta again = PartySync.current(a, downM, 0, true);
        check((again.flags() & PartyView.DOWNED) == 0 && again.downed() == 0, "getting up clears the downed state");

        int mask = PartySync.changes(up, ds, false, false);
        check((mask & PartySync.F_DOWNED) != 0 && (mask & PartySync.F_FLAGS) != 0 && (mask & PartySync.F_POSITION) == 0, "going down sends flags and the downed time only");
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        PartySync.State.CODEC.encode(buf, new PartySync.State(List.of(ds.masked(mask))));
        PartySync.State back = PartySync.State.CODEC.decode(buf);
        PartySync.Delta got = back.deltas().get(0).over(up);
        check(back.deltas().size() == 1 && got.downed() == 31 && got.flags() == ds.flags() && got.health() == up.health()
            && got.x() == up.x() && got.dimension().equals(up.dimension()), "the state packet round trips and keeps unsent fields");
        buf = new FriendlyByteBuf(Unpooled.buffer());
        PartySync.State.CODEC.encode(buf, new PartySync.State(List.of(dd.masked(PartySync.changes(up, dd, true, true)))));
        PartySync.Delta deadGot = PartySync.State.CODEC.decode(buf).deltas().get(0).over(up);
        check((deadGot.flags() & PartyView.DEAD) != 0 && deadGot.health() == 0, "dead reaches the client");
        dead.setHealth(dead.getMaxHealth());
    }
}
