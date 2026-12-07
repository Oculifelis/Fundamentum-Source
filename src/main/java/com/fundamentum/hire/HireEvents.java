package com.fundamentum.hire;

import com.fundamentum.event.FEvents;
import com.fundamentum.port.FId;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import org.jetbrains.annotations.Nullable;

/** Hiring events on the {@link FEvents} bus, ids {@code fundamentum:<snake_case name>}. */
public final class HireEvents {
    private HireEvents() { }

    /** An offer is about to be shown or hired. Cancel to hide it from this player. */
    public record HireOffered(ServerPlayer player, FId offer, @Nullable Entity recruiter) { }

    /** A player hired a squad. */
    public record Hired(ServerPlayer player, Contract contract, List<Mob> units) { }

    /** A hire was refused; {@code reason} is a short English phrase. */
    public record HireRefused(ServerPlayer player, FId offer, String reason) { }

    /** An order is about to be given. Cancel to stop it. */
    public record OrderGiven(@Nullable ServerPlayer player, Contract contract, String order) { }

    /** An upkeep payment is due. Cancel when a listener paid it itself; nothing is then taken. */
    public record UpkeepDue(@Nullable ServerPlayer owner, Contract contract) { }

    /** An upkeep payment was missed past its grace time. */
    public record UpkeepMissed(Contract contract) { }

    /** A contract's loyalty changed. */
    public record LoyaltyChanged(Contract contract, double from, double to) { }

    /** A squad deserted its owner. */
    public record Deserted(Contract contract) { }

    /** A contract ended. Reason: term, dismissed, deserted, all_dead, owner_died, peaceful or removed. */
    public record ContractEnded(Contract contract, String reason) { }

    /** A hired unit died. */
    public record HirelingDied(Contract contract, Mob unit, @Nullable Entity killer) { }

    /**
     * A route is about to show offers to a player (a recruiter, a contract item, a banner block or a mod's own route).
     * Cancel to show them some other way; left alone, they open on the hire offers screen (a chat list for clients
     * without Fundamentum).
     */
    public record OffersOpened(ServerPlayer player, FId route, @Nullable Entity recruiter, @Nullable BlockPos block,
                               List<Hiring.OfferView> offers) { }

    static void register() {
        reg("hire_offered", HireOffered.class, true);
        reg("hired", Hired.class, false);
        reg("hire_refused", HireRefused.class, false);
        reg("order_given", OrderGiven.class, true);
        reg("upkeep_due", UpkeepDue.class, true);
        reg("upkeep_missed", UpkeepMissed.class, false);
        reg("loyalty_changed", LoyaltyChanged.class, false);
        reg("deserted", Deserted.class, false);
        reg("contract_ended", ContractEnded.class, false);
        reg("hireling_died", HirelingDied.class, false);
        reg("offers_opened", OffersOpened.class, true);
    }

    private static void reg(String name, Class<? extends Record> type, boolean cancellable) {
        if (FEvents.type(type) == null) FEvents.register(FId.of("fundamentum", name), type, cancellable);
    }
}
