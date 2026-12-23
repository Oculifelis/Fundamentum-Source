package com.fundamentum.losstest;

import static com.fundamentum.losstest.LossSelfTest.AT;
import static com.fundamentum.losstest.LossSelfTest.check;
import static com.fundamentum.losstest.LossSelfTest.count;

import com.fundamentum.mount.Mounts;
import com.fundamentum.port.FVanilla;
import com.fundamentum.slots.Slots;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.HorseInventoryMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;

/** What a summoned mount wears can't be taken, and what the rider adds comes back. Part of {@code -Plosstest}. */
final class MountLossChecks {
    private MountLossChecks() { }

    private static final int SADDLE = 0;
    private static final int BODY = 1;

    private static AbstractHorse summon(ServerPlayer p, Item item) {
        // a fake player never joins the level or ticks, so Curios has not laid out its slots; this does what joining would
        top.theillusivec4.curios.api.CuriosApi.getCuriosInventory(p).ifPresent(inv -> {
            if (inv.getCurios().isEmpty()) inv.reset();
        });
        NeoForge.EVENT_BUS.post(new EntityTickEvent.Post(p));
        Slots.set(p, Slots.MOUNT, 0, new ItemStack(item));
        return Mounts.summon(p) && Mounts.active(p) instanceof AbstractHorse h ? h : null;
    }

    /** The horse screen as the server opens it; a fake player's own open call does nothing. */
    private static HorseInventoryMenu open(ServerPlayer p, AbstractHorse horse) {
        SimpleContainer inside;
        try {
            java.lang.reflect.Field f = AbstractHorse.class.getDeclaredField("inventory");
            f.setAccessible(true);
            inside = (SimpleContainer) f.get(horse);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        HorseInventoryMenu menu = new HorseInventoryMenu(1, p.getInventory(), inside, horse, 0);
        p.containerMenu = menu;
        NeoForge.EVENT_BUS.post(new PlayerContainerEvent.Open(p, menu));
        return menu;
    }

    /** Tries every way of taking an item out of a slot; true when the player ends up with it. */
    private static boolean takes(ServerPlayer p, HorseInventoryMenu menu, int slot, Item item) {
        menu.clicked(slot, 0, ContainerInput.PICKUP, p);
        if (menu.getCarried().is(item)) return true;
        menu.clicked(slot, 0, ContainerInput.QUICK_MOVE, p);
        menu.clicked(slot, 3, ContainerInput.SWAP, p);
        menu.clicked(slot, 1, ContainerInput.THROW, p);
        return count(p, item) > 0 || !menu.getSlot(slot).getItem().is(item);
    }

    private static int dropped(ServerLevel level, Item item) {
        return level.getEntitiesOfClass(ItemEntity.class, new AABB(AT).inflate(16), e -> e.getItem().is(item)).size();
    }

    static void run(ServerLevel level) {
        ServerPlayer p = FVanilla.fakePlayer(level, "lossmount");
        p.setPos(AT.getX() + 0.5, AT.getY(), AT.getZ() + 0.5);

        // a horse whose data names its armour
        AbstractHorse horse = summon(p, Items.STICK);
        check(horse != null, "the armoured mount comes out");
        if (horse == null) return;
        HorseInventoryMenu menu = open(p, horse);
        check(menu.getSlot(SADDLE).getItem().is(Items.SADDLE) && menu.getSlot(BODY).getItem().is(Items.IRON_HORSE_ARMOR), "its screen shows a saddle and armour");
        check(!takes(p, menu, SADDLE, Items.SADDLE), "its saddle can't be taken");
        menu.setCarried(ItemStack.EMPTY);
        check(!takes(p, menu, BODY, Items.IRON_HORSE_ARMOR), "its own armour can't be taken");
        menu.setCarried(ItemStack.EMPTY);
        p.getInventory().clearContent();
        Mounts.dismiss(p);
        check(count(p, Items.SADDLE) == 0 && count(p, Items.IRON_HORSE_ARMOR) == 0, "putting it away hands nothing out");

        // a horse without armour, given some by its rider
        horse = summon(p, Items.LEAD);
        check(horse != null, "the plain mount comes out");
        if (horse == null) return;
        menu = open(p, horse);
        menu.setCarried(new ItemStack(Items.DIAMOND_HORSE_ARMOR));
        menu.clicked(BODY, 0, ContainerInput.PICKUP, p);
        check(menu.getCarried().isEmpty() && menu.getSlot(BODY).getItem().is(Items.DIAMOND_HORSE_ARMOR), "the rider can put armour on it");
        menu = open(p, horse);
        menu.clicked(BODY, 0, ContainerInput.PICKUP, p);
        check(menu.getCarried().is(Items.DIAMOND_HORSE_ARMOR), "and take it off again");
        menu.clicked(BODY, 0, ContainerInput.PICKUP, p);
        Mounts.dismiss(p);
        check(count(p, Items.DIAMOND_HORSE_ARMOR) == 1 && count(p, Items.SADDLE) == 0,
            "putting the mount away gives the armour back (" + count(p, Items.DIAMOND_HORSE_ARMOR) + ")");

        // the same when it dies, once and not also as a drop
        p.getInventory().clearContent();
        horse = summon(p, Items.LEAD);
        if (horse == null) {
            check(false, "the plain mount comes out again");
            return;
        }
        menu = open(p, horse);
        menu.setCarried(new ItemStack(Items.DIAMOND_HORSE_ARMOR));
        menu.clicked(BODY, 0, ContainerInput.PICKUP, p);
        horse.kill(level);
        check(count(p, Items.DIAMOND_HORSE_ARMOR) == 1 && dropped(level, Items.DIAMOND_HORSE_ARMOR) == 0 && dropped(level, Items.SADDLE) == 0,
            "a mount that dies gives the armour back once (" + count(p, Items.DIAMOND_HORSE_ARMOR) + " carried, " + dropped(level, Items.DIAMOND_HORSE_ARMOR)
                + " dropped, " + dropped(level, Items.SADDLE) + " saddles dropped)");
        p.containerMenu = p.inventoryMenu;
        p.getInventory().clearContent();
        Slots.set(p, Slots.MOUNT, 0, ItemStack.EMPTY);
    }
}
