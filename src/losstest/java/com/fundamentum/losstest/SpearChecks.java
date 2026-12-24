package com.fundamentum.losstest;

import static com.fundamentum.losstest.LossSelfTest.AT;
import static com.fundamentum.losstest.LossSelfTest.check;

import com.fundamentum.attribute.ExtraStats;
import com.fundamentum.damage.DamageClasses;
import com.fundamentum.port.FVanilla;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;

/** Vanilla spear hits count as melee hits. Part of {@code -Plosstest}. */
final class SpearChecks {
    private SpearChecks() { }

    static void run(ServerLevel level) {
        ServerPlayer p = FVanilla.fakePlayer(level, "lossspear");
        p.setPos(AT.getX() + 0.5, AT.getY(), AT.getZ() + 0.5);
        DamageSource spear = new DamageSource(level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(DamageTypes.SPEAR), p);
        check(DamageClasses.is(spear, DamageClasses.MELEE), "a spear hit is a melee hit");
        check(spear.is(ExtraStats.HIT_BONUS), "a spear hit takes hit bonuses");
        LivingEntity cow = EntityTypes.IRON_GOLEM.create(level, EntitySpawnReason.COMMAND);
        cow.setPos(AT.getX() + 3.5, AT.getY(), AT.getZ() + 0.5);
        level.addFreshEntity(cow);
        p.getAttribute(DamageClasses.MELEE.damage()).setBaseValue(2);
        float before = cow.getHealth();
        cow.hurtServer(level, spear, 5);
        float dealt = before - cow.getHealth();
        check(Math.abs(dealt - 10) < 0.5F, "melee damage 2 doubles a spear hit (5 -> " + dealt + ")");
        p.getAttribute(DamageClasses.MELEE.damage()).setBaseValue(1);
        cow.discard();
    }
}
