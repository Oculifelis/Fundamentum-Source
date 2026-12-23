package com.fundamentum.hire;

import static com.fundamentum.losstest.LossSelfTest.AT;
import static com.fundamentum.losstest.LossSelfTest.check;
import static com.fundamentum.losstest.LossSelfTest.count;

import com.fundamentum.port.FId;
import com.fundamentum.port.FVanilla;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

/** A contract item is used up by its hire, and refunds never exceed the price. Part of {@code -Plosstest}. */
public final class HireLossChecks {
    private HireLossChecks() { }

    private static final FId PACT = FId.of("losstest", "pact");

    private static void use(ServerPlayer p) {
        MinecraftForge.EVENT_BUS.post(new PlayerInteractEvent.RightClickItem(p, InteractionHand.MAIN_HAND));
    }

    private static void end(Hiring.HireResult r) {
        if (!r.ok()) return;
        List<Mob> units = Hiring.units(r.contract());
        Hiring.dismiss(r.contract(), false);
        units.forEach(Mob::discard);
    }

    public static void run(ServerLevel level) {
        ServerPlayer p = FVanilla.fakePlayer(level, "losshire");
        p.setPos(AT.getX() + 0.5, AT.getY(), AT.getZ() + 0.5);
        Hiring.bindOwner(p);

        // the contract is put away for another contract item before the offer is taken
        p.getInventory().clearContent();
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.PAPER));
        p.getInventory().setItem(20, new ItemStack(Items.EMERALD, 4));
        use(p);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOOK));
        p.getInventory().setItem(21, new ItemStack(Items.PAPER));
        Hiring.HireResult r = HireRuntime.take(p, PACT, 0);
        check(r.ok(), "a contract in the pack still hires (" + r.refused() + ")");
        check(count(p, Items.PAPER) == 0, "and is used up (" + count(p, Items.PAPER) + " left)");
        check(count(p, Items.BOOK) == 1, "the other contract item in hand is kept");
        end(r);

        // the contract is gone before the offer is taken
        p.getInventory().clearContent();
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.PAPER));
        p.getInventory().setItem(20, new ItemStack(Items.EMERALD, 4));
        use(p);
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        r = HireRuntime.take(p, PACT, 0);
        check(!r.ok() && count(p, Items.EMERALD) == 4, "no contract, no hire and no payment (" + r.refused() + ")");
        end(r);

        // the usual way, with the stack in hand
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.PAPER, 2));
        use(p);
        r = HireRuntime.take(p, PACT, 0);
        check(r.ok() && count(p, Items.PAPER) == 1 && count(p, Items.EMERALD) == 0, "a contract in hand is used up once");
        check(!HireRuntime.take(p, PACT, 0).ok(), "and hires once");
        if (!r.ok()) return;

        // renewed three times: each of the two units is still worth at most half of what was paid
        Contract c = r.contract();
        p.getInventory().add(new ItemStack(Items.EMERALD, 3));
        boolean renewed = Hiring.renew(p, c) && Hiring.renew(p, c) && Hiring.renew(p, c);
        check(renewed && count(p, Items.EMERALD) == 0 && c.termLeft() == 4 * Offer.DAY, "three renewals add three terms");
        List<Mob> units = new ArrayList<>(Hiring.units(c));
        check(units.size() == 2, "the squad has two units");
        for (int i = 0; i < units.size(); i++) {
            units.get(i).die(p.damageSources().generic());
            check(count(p, Items.EMERALD) == 2 * (i + 1), "death " + (i + 1) + " refunds half the price (" + count(p, Items.EMERALD) + " back of 4)");
            units.get(i).discard();
        }
        p.getInventory().clearContent();
        Hiring.unbindOwner(p);
    }
}
