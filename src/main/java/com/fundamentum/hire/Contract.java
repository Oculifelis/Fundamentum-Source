package com.fundamentum.hire;

import com.fundamentum.port.FId;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

/**
 * One hire: who owns it, which offer, the units, the contract clock, upkeep, loyalty and the current order. Saved in
 * the world's level data. Times are in ticks of the contract clock, which runs only while the owner is online unless
 * the offer's {@code contract.clock} is {@code world}.
 */
public final class Contract {
    final String id;
    final UUID owner;
    String ownerName;
    final FId offer;
    final FId faction;
    final List<UUID> units = new ArrayList<>();
    final Map<UUID, String> unitKinds = new LinkedHashMap<>();
    int hiredCount;
    /** What the hire cost in items (item id to count), for refunds. */
    final Map<String, Integer> paid = new LinkedHashMap<>();
    long clock;
    /** Clock time the term ends; 0 for no end. */
    long termEnd;
    /** Clock time the next upkeep payment is due; 0 for no upkeep. */
    long upkeepAt;
    /** Clock time the current missed payment's grace ends; -1 when nothing is missed. */
    long graceEnd = -1;
    double loyalty;
    String order = Hiring.FOLLOW;
    /** The order to go back to after an attack order, or after the owner logs back in. */
    String resume = "";
    long orderPos;
    String orderDim = "";
    double orderRadius = 8;
    String stance = Hiring.AGGRESSIVE;
    long payChest;
    String payChestDim = "";
    boolean rankBelow;
    /** Last seen place of each unit, for recall from unloaded chunks. */
    final Map<UUID, Long> lastPos = new LinkedHashMap<>();
    final Map<UUID, String> lastDim = new LinkedHashMap<>();
    /** Game time the turned squad stops fighting its owner and leaves; 0 when not turned. */
    long hostileUntil;

    // Not saved.
    @Nullable UUID attackTarget;
    boolean provokeSeen;

    Contract(String id, UUID owner, String ownerName, FId offer, FId faction) {
        this.id = id;
        this.owner = owner;
        this.ownerName = ownerName;
        this.offer = offer;
        this.faction = faction;
    }

    public String id() {
        return id;
    }

    public UUID owner() {
        return owner;
    }

    public String ownerName() {
        return ownerName;
    }

    public FId offer() {
        return offer;
    }

    public FId faction() {
        return faction;
    }

    public List<UUID> units() {
        return Collections.unmodifiableList(units);
    }

    public double loyalty() {
        return loyalty;
    }

    public String order() {
        return order;
    }

    public String stance() {
        return stance;
    }

    /** Contract clock ticks used so far. */
    public long clock() {
        return clock;
    }

    /** Ticks left in the term, or -1 when the term never ends. */
    public long termLeft() {
        return termEnd <= 0 ? -1 : Math.max(0, termEnd - clock);
    }

    public boolean turned() {
        return hostileUntil > 0;
    }

    public @Nullable BlockPos orderPos() {
        return orderDim.isEmpty() ? null : BlockPos.of(orderPos);
    }

    public @Nullable BlockPos payChest() {
        return payChestDim.isEmpty() ? null : BlockPos.of(payChest);
    }

    // ---- save

    JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("id", id);
        o.addProperty("owner", owner.toString());
        o.addProperty("owner_name", ownerName);
        o.addProperty("offer", offer.toString());
        o.addProperty("faction", faction.toString());
        JsonArray u = new JsonArray();
        for (UUID x : units) {
            JsonObject e = new JsonObject();
            e.addProperty("id", x.toString());
            e.addProperty("kind", unitKinds.getOrDefault(x, ""));
            if (lastPos.containsKey(x)) e.addProperty("pos", lastPos.get(x));
            if (lastDim.containsKey(x)) e.addProperty("dim", lastDim.get(x));
            u.add(e);
        }
        o.add("units", u);
        o.addProperty("hired", hiredCount);
        JsonObject p = new JsonObject();
        paid.forEach(p::addProperty);
        o.add("paid", p);
        o.addProperty("clock", clock);
        o.addProperty("term_end", termEnd);
        o.addProperty("upkeep_at", upkeepAt);
        o.addProperty("grace_end", graceEnd);
        o.addProperty("loyalty", loyalty);
        o.addProperty("order", order);
        o.addProperty("resume", resume);
        o.addProperty("order_pos", orderPos);
        o.addProperty("order_dim", orderDim);
        o.addProperty("order_radius", orderRadius);
        o.addProperty("stance", stance);
        o.addProperty("pay_chest", payChest);
        o.addProperty("pay_chest_dim", payChestDim);
        o.addProperty("rank_below", rankBelow);
        o.addProperty("hostile_until", hostileUntil);
        return o;
    }

    static @Nullable Contract fromJson(JsonObject o) {
        FId offer = FId.tryOf(J.s(o, "offer", ""));
        FId faction = FId.tryOf(J.s(o, "faction", ""));
        String id = J.s(o, "id", "");
        UUID owner;
        try {
            owner = UUID.fromString(J.s(o, "owner", ""));
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (offer == null || faction == null || id.isEmpty()) return null;
        Contract c = new Contract(id, owner, J.s(o, "owner_name", ""), offer, faction);
        JsonElement u = o.get("units");
        for (JsonObject e : J.objects(u)) {
            try {
                UUID x = UUID.fromString(J.s(e, "id", ""));
                c.units.add(x);
                c.unitKinds.put(x, J.s(e, "kind", ""));
                if (J.has(e, "pos")) c.lastPos.put(x, e.get("pos").getAsLong());
                if (J.has(e, "dim")) c.lastDim.put(x, J.s(e, "dim", ""));
            } catch (IllegalArgumentException ignored) {
                // a broken unit entry is dropped
            }
        }
        c.hiredCount = J.i(o, "hired", c.units.size());
        J.o(o, "paid").entrySet().forEach(en -> c.paid.put(en.getKey(), en.getValue().getAsInt()));
        c.clock = (long) J.d(o, "clock", 0);
        c.termEnd = (long) J.d(o, "term_end", 0);
        c.upkeepAt = (long) J.d(o, "upkeep_at", 0);
        c.graceEnd = (long) J.d(o, "grace_end", -1);
        c.loyalty = J.d(o, "loyalty", 50);
        c.order = J.s(o, "order", Hiring.FOLLOW);
        c.resume = J.s(o, "resume", "");
        c.orderPos = J.has(o, "order_pos") ? o.get("order_pos").getAsLong() : 0;
        c.orderDim = J.s(o, "order_dim", "");
        c.orderRadius = J.d(o, "order_radius", 8);
        c.stance = J.s(o, "stance", Hiring.AGGRESSIVE);
        c.payChest = J.has(o, "pay_chest") ? o.get("pay_chest").getAsLong() : 0;
        c.payChestDim = J.s(o, "pay_chest_dim", "");
        c.rankBelow = J.b(o, "rank_below", false);
        c.hostileUntil = (long) J.d(o, "hostile_until", 0);
        return c;
    }
}
