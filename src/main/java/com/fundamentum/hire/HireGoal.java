package com.fundamentum.hire;

import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;

/**
 * Moves a hireling for its contract's order while it has no target: follow keeps it near the owner, stay holds it
 * still (at the order point when there is one), guard keeps it inside the guarded area. Placed above the mob's own
 * wander goals so it does not stray. Leaving or a turned squad stops it.
 */
final class HireGoal extends Goal {
    private final Mob mob;
    private int repath;

    HireGoal(Mob mob) {
        this.mob = mob;
        setFlags(EnumSet.of(Flag.MOVE));
    }

    @Override
    public boolean canUse() {
        Contract c = Hiring.contractOf(mob);
        return c != null && !c.turned() && mob.getTarget() == null && !mob.isPassenger();
    }

    @Override
    public boolean canContinueToUse() {
        return canUse();
    }

    @Override
    public void start() {
        repath = 0;
    }

    @Override
    public void stop() {
        mob.getNavigation().stop();
    }

    @Override
    public void tick() {
        Contract c = Hiring.contractOf(mob);
        if (c == null || --repath > 0) return;
        repath = 10;
        switch (c.order) {
            case Hiring.FOLLOW -> {
                ServerPlayer owner = Hiring.ownerOf(c);
                if (owner == null || owner.level() != mob.level()) {
                    mob.getNavigation().stop();
                } else if (mob.distanceToSqr(owner) > 4.5 * 4.5) {
                    mob.getNavigation().moveTo(owner, 1.15);
                } else {
                    mob.getNavigation().stop();
                    mob.getLookControl().setLookAt(owner);
                }
            }
            case Hiring.STAY, Hiring.GUARD -> {
                BlockPos p = c.orderPos();
                double keep = Hiring.GUARD.equals(c.order) ? Math.max(2, c.orderRadius * 0.5) : 1.5;
                if (p != null && Hiring.dim(mob.level()).equals(c.orderDim) && mob.distanceToSqr(p.getX() + 0.5, p.getY(), p.getZ() + 0.5) > keep * keep) {
                    mob.getNavigation().moveTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 1.0);
                } else {
                    mob.getNavigation().stop();
                }
            }
            default -> mob.getNavigation().stop();
        }
    }
}
