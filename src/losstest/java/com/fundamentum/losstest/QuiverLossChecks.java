package com.fundamentum.losstest;

import static com.fundamentum.losstest.LossSelfTest.check;

import com.fundamentum.ammo.QuiverAccess;
import com.fundamentum.ammo.Quivers;
import java.util.List;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;

/** Shooting from a tagged item with more than 9 slots keeps the rest. Part of {@code -Plosstest}. */
final class QuiverLossChecks {
    private QuiverLossChecks() { }

    static void run(ServerLevel level) {
        QuiverAccess access = Quivers.container(9); // what every item in #fundamentum:quivers uses
        ItemStack pouch = new ItemStack(Items.SHULKER_BOX);
        NonNullList<ItemStack> items = NonNullList.withSize(27, ItemStack.EMPTY);
        items.set(0, new ItemStack(Items.ARROW, 5));
        items.set(12, new ItemStack(Items.ARROW, 6));
        items.set(26, new ItemStack(Items.DIAMOND, 7));
        pouch.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(items));

        List<ItemStack> contents = access.contents(pouch);
        check(contents.size() == 27 && access.size(pouch) == 27, "all 27 slots of a large quiver are read (" + contents.size() + ")");
        contents.get(0).shrink(1);
        access.setContents(pouch, contents);
        NonNullList<ItemStack> after = NonNullList.withSize(27, ItemStack.EMPTY);
        pouch.get(DataComponents.CONTAINER).copyInto(after);
        check(after.get(0).getCount() == 4 && after.get(12).getCount() == 6 && after.get(26).is(Items.DIAMOND) && after.get(26).getCount() == 7,
            "taking one arrow leaves slots 10 and up alone (" + after.get(0) + ", " + after.get(12) + ", " + after.get(26) + ")");

        ItemStack small = new ItemStack(Items.SHULKER_BOX);
        check(access.size(small) == 9 && access.contents(small).size() == 9, "an empty one still has 9");
    }
}
