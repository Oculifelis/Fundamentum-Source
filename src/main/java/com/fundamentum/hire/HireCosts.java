package com.fundamentum.hire;

import com.fundamentum.faction.FactionDef;
import com.fundamentum.faction.Factions;
import com.fundamentum.port.FId;
import com.fundamentum.port.FTags;
import com.fundamentum.port.FVanilla;
import com.fundamentum.religion.Religion;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * The cost keys a hire, renewal or upkeep bundle may hold: {@code items}, {@code xp} (levels), {@code favour} (per
 * deity), {@code rep} (standing spent with the offer's faction, or per faction), and any key a mod adds with
 * {@link Hiring#registerCost}. Every key in a bundle is paid together or not at all.
 */
final class HireCosts {
    private HireCosts() { }

    private static final List<String> SKIP = List.of("use_rank_price", "alternatives", "name");

    static void registerBuiltIns() {
        Hiring.registerCost(FId.of("fundamentum", "xp"), new Hiring.CostType() {
            @Override
            public @Nullable String check(ServerPlayer p, Offer offer, JsonElement value, double factor) {
                int n = scaled(value.getAsInt(), factor);
                return p.experienceLevel >= n ? null : "needs " + n + " levels";
            }

            @Override
            public void take(ServerPlayer p, Offer offer, JsonElement value, double factor) {
                p.giveExperienceLevels(-scaled(value.getAsInt(), factor));
            }
        });
        Hiring.registerCost(FId.of("fundamentum", "favour"), new Hiring.CostType() {
            @Override
            public @Nullable String check(ServerPlayer p, Offer offer, JsonElement value, double factor) {
                for (var e : value.getAsJsonObject().entrySet()) {
                    FId god = FId.tryOf(e.getKey());
                    if (god == null || Religion.favour(p, god) < e.getValue().getAsDouble()) return "needs favour with " + e.getKey();
                }
                return null;
            }

            @Override
            public void take(ServerPlayer p, Offer offer, JsonElement value, double factor) {
                for (var e : value.getAsJsonObject().entrySet()) {
                    FId god = FId.tryOf(e.getKey());
                    if (god != null) Religion.addFavour(p, god, -e.getValue().getAsDouble());
                }
            }
        });
        Hiring.registerCost(FId.of("fundamentum", "rep"), new Hiring.CostType() {
            @Override
            public @Nullable String check(ServerPlayer p, Offer offer, JsonElement value, double factor) {
                for (var e : repMap(offer, value).entrySet()) {
                    FactionDef d = Factions.get(e.getKey());
                    if (d == null) return "unknown faction " + e.getKey();
                    int floor = d.min();
                    if (e.getKey().equals(offer.faction()) && !offer.minRank().isEmpty() && d.rank(offer.minRank()) != null) {
                        floor = d.rank(offer.minRank()).min();
                    }
                    if (Factions.rep(p, e.getKey()) - e.getValue() < floor) return "not enough standing with " + e.getKey();
                }
                return null;
            }

            @Override
            public void take(ServerPlayer p, Offer offer, JsonElement value, double factor) {
                repMap(offer, value).forEach((f, n) -> Factions.addRep(p, f, -n));
            }
        });
    }

    private static Map<FId, Integer> repMap(Offer offer, JsonElement value) {
        Map<FId, Integer> out = new java.util.LinkedHashMap<>();
        if (value.isJsonPrimitive()) {
            out.put(offer.faction(), value.getAsInt());
        } else if (value.isJsonObject()) {
            for (var e : value.getAsJsonObject().entrySet()) {
                FId f = FId.tryOf(e.getKey());
                if (f != null) out.put(f, e.getValue().getAsInt());
            }
        }
        return out;
    }

    static int scaled(int n, double factor) {
        return n <= 0 ? 0 : Math.max(1, (int) Math.ceil(n * factor - 1e-9));
    }

    /** The rank price factor when the bundle asks for it, else 1. */
    static double factor(@Nullable ServerPlayer p, Offer offer, JsonObject bundle) {
        if (p == null || !J.b(bundle, "use_rank_price", false)) return 1;
        FactionDef d = Factions.get(offer.faction());
        if (d == null) return 1;
        FactionDef.Rank r = d.rankAt(Factions.rep(p, offer.faction()));
        return r == null || r.price() <= 0 ? 1 : r.price();
    }

    /** Why the bundle can't be paid from these containers (and the player, for non-item keys), or null. */
    static @Nullable String check(@Nullable ServerPlayer p, Offer offer, JsonObject bundle, List<Container> from) {
        double f = factor(p, offer, bundle);
        for (JsonObject it : J.objects(bundle.get("items"))) {
            int want = scaled(J.i(it, "count", 1), f);
            if (count(from, J.s(it, "id", "")) < want) return "needs " + want + " " + J.s(it, "id", "?");
        }
        for (var e : bundle.entrySet()) {
            if (e.getKey().equals("items") || SKIP.contains(e.getKey())) continue;
            Hiring.CostType t = Hiring.cost(e.getKey());
            if (t == null) return "unknown cost " + e.getKey();
            if (p == null) return "owner away";
            String why = t.check(p, offer, e.getValue(), f);
            if (why != null) return why;
        }
        return null;
    }

    /** Takes the bundle; call {@link #check} first. Item counts taken are added to {@code paid}. */
    static void take(@Nullable ServerPlayer p, Offer offer, JsonObject bundle, List<Container> from, @Nullable Map<String, Integer> paid) {
        double f = factor(p, offer, bundle);
        for (JsonObject it : J.objects(bundle.get("items"))) {
            String id = J.s(it, "id", "");
            int want = scaled(J.i(it, "count", 1), f);
            remove(from, id, want, paid);
        }
        for (var e : bundle.entrySet()) {
            if (e.getKey().equals("items") || SKIP.contains(e.getKey())) continue;
            Hiring.CostType t = Hiring.cost(e.getKey());
            if (t != null && p != null) t.take(p, offer, e.getValue(), f);
        }
    }

    static boolean matches(ItemStack s, String id) {
        if (s.isEmpty() || id.isEmpty()) return false;
        if (id.startsWith("#")) {
            FId tag = FId.tryOf(id.substring(1));
            return tag != null && s.is(FTags.item(tag));
        }
        return FVanilla.idOf(s.getItem()).toString().equals(id);
    }

    static int count(List<Container> from, String id) {
        int n = 0;
        for (Container c : from) {
            for (int i = 0; i < c.getContainerSize(); i++) {
                ItemStack s = c.getItem(i);
                if (matches(s, id)) n += s.getCount();
            }
        }
        return n;
    }

    static void remove(List<Container> from, String id, int want, @Nullable Map<String, Integer> paid) {
        for (Container c : from) {
            for (int i = 0; i < c.getContainerSize() && want > 0; i++) {
                ItemStack s = c.getItem(i);
                if (!matches(s, id)) continue;
                int take = Math.min(want, s.getCount());
                if (paid != null) paid.merge(FVanilla.idOf(s.getItem()).toString(), take, Integer::sum);
                s.shrink(take);
                want -= take;
            }
            c.setChanged();
        }
    }

    /** Gives items back to the player (dropped at their feet when full). */
    static void refund(ServerPlayer p, Map<String, Integer> items, double share) {
        if (share <= 0) return;
        List<ItemStack> back = new ArrayList<>();
        items.forEach((id, n) -> {
            FId fid = FId.tryOf(id);
            Item item = fid == null ? null : FVanilla.item(fid);
            int k = (int) Math.floor(n * share + 1e-9);
            if (item == null || k <= 0) return;
            while (k > 0) {
                int s = Math.min(k, item.getDefaultMaxStackSize());
                back.add(new ItemStack(item, s));
                k -= s;
            }
        });
        for (ItemStack s : back) {
            if (!p.getInventory().add(s)) p.drop(s, false, net.minecraft.util.Prediction.SERVER_ONLY);
        }
    }
}
