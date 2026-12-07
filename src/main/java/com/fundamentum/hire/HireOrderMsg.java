package com.fundamentum.hire;

import com.fundamentum.port.FId;
import com.fundamentum.port.FNet;
import com.fundamentum.port.FStreamCodec;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

/**
 * An order picked on the order wheel (the client's hire order key). {@code pos} is the block the player looked at (or
 * stood on), {@code target} the network id of the entity looked at, or -1. When that entity is one of the player's own
 * hirelings, the order goes to its contract only; otherwise it goes to every contract the player holds.
 */
public record HireOrderMsg(String order, BlockPos pos, int target) {
    public static final FStreamCodec<HireOrderMsg> CODEC = FStreamCodec.composite(FStreamCodec.STRING, HireOrderMsg::order,
        FStreamCodec.BLOCK_POS, HireOrderMsg::pos, FStreamCodec.INT, HireOrderMsg::target, HireOrderMsg::new);

    static final FId ID = FId.of("fundamentum", "hire_order");
    /** The orders the wheel shows, in clockwise order from the top. */
    public static final List<String> WHEEL = List.of(Hiring.FOLLOW, Hiring.STAY, Hiring.GUARD, Hiring.ATTACK, Hiring.RECALL,
        Hiring.AGGRESSIVE, Hiring.DEFENSIVE, Hiring.PASSIVE);
    private static final double REACH = 64;

    static void register() {
        FNet.register(ID, HireOrderMsg.class, CODEC, FNet.Side.TO_SERVER, (m, ctx) -> {
            if (ctx.isServer() && ctx.player() instanceof ServerPlayer p && p.isAlive()) apply(p, m);
        });
    }

    /** Gives the order and tells the player how many contracts took it. Returns that count. */
    static int apply(ServerPlayer p, HireOrderMsg m) {
        if (!WHEEL.contains(m.order())) return 0;
        Entity looked = m.target() < 0 ? null : p.level().getEntity(m.target());
        if (looked != null && looked.distanceToSqr(p) > REACH * REACH) looked = null;
        BlockPos pos = m.pos().distSqr(p.blockPosition()) <= REACH * REACH ? m.pos() : p.blockPosition();
        Hiring.Order order;
        switch (m.order()) {
            case Hiring.STAY -> order = Hiring.Order.stay(pos);
            case Hiring.GUARD -> order = Hiring.Order.guard(pos, 8);
            case Hiring.ATTACK -> {
                if (!(looked instanceof LivingEntity le) || Hiring.ownedBy(le, p)) {
                    p.displayClientMessage(Component.translatable("fundamentum.hire.wheel.no_target"), true);
                    return 0;
                }
                order = Hiring.Order.attack(le);
            }
            default -> order = Hiring.Order.of(m.order());
        }
        Contract only = looked != null && !Hiring.ATTACK.equals(m.order()) && Hiring.ownedBy(looked, p) ? Hiring.contractOf(looked) : null;
        List<Contract> to = only != null ? List.of(only) : Hiring.contracts(p);
        int n = 0;
        for (Contract c : to) {
            if (Hiring.order(p, c, order)) n++;
        }
        p.displayClientMessage(Component.translatable("fundamentum.hire.wheel.done",
            Component.translatable("fundamentum.hire.order." + m.order()), n), true);
        return n;
    }
}
