package com.fundamentum.transfer;

import com.leclowndu93150.thaumaturge.api.aspect.AspectDataMaps;
import com.leclowndu93150.thaumaturge.api.aspect.AspectIndexAccess;
import com.leclowndu93150.thaumaturge.api.aspect.AspectList;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;

/** Loaded only when Thaumaturge is present: every Fundamentum item has base aspects from the data map and the aspect index reads them. */
final class ThaumAspectCheck {
    private ThaumAspectCheck() {}

    static List<String> run() {
        List<String> out = new ArrayList<>();
        for (String id : new String[] {"guide_book", "boss_bag", "relic"}) {
            Item item = BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("fundamentum", id));
            AspectList data = item.builtInRegistryHolder().getData(AspectDataMaps.BASE_ASPECTS);
            AspectList seen = AspectIndexAccess.of(item);
            boolean ok = data != null && !data.isEmpty() && seen != null && !seen.isEmpty();
            out.add((ok ? "PASS " : "FAIL ") + "fundamentum:" + id + " data=" + data + " index=" + seen);
        }
        return out;
    }
}
