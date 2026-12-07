package com.fundamentum.party;

import com.fundamentum.event.FEvents;
import com.fundamentum.port.FId;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;

/** Party events through {@link FEvents}. Only {@link Invite} can be cancelled. */
public final class PartyEvent {
    private PartyEvent() { }

    /** A player joined a party (also the leader of a new party). */
    public record Joined(ServerPlayer player, String party) { }

    /** A player left a party, was kicked, or the party was disbanded. The player may be offline. */
    public record Left(UUID player, String party, String why) { }

    /** A player is about to invite another; cancel to stop it. */
    public record Invite(ServerPlayer from, ServerPlayer to) { }

    /** The leader changed. */
    public record LeaderChanged(UUID leader, String party) { }

    static void register() {
        FEvents.register(FId.of("fundamentum", "party_joined"), Joined.class, false);
        FEvents.register(FId.of("fundamentum", "party_left"), Left.class, false);
        FEvents.register(FId.of("fundamentum", "party_invite"), Invite.class, true);
        FEvents.register(FId.of("fundamentum", "party_leader_changed"), LeaderChanged.class, false);
    }
}
