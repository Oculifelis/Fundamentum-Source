package com.fundamentum.hire;

import com.fundamentum.port.FId;
import com.fundamentum.port.FNet;
import com.fundamentum.port.FStreamCodec;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

/**
 * The offers a route shows, sent to the client for the hire offers screen. Each entry carries what the screen shows:
 * units, every cost bundle at this player's price, the term, the rank it needs and why it is locked ("" when it can be
 * hired). The screen's Hire button sends {@code /hire take <offer> <bundle>}, the same request as the chat links.
 */
public record HireOffersMsg(List<Entry> offers) {
    /** One unit line: an entity id with its count range. */
    public record Unit(String entity, int min, int max) { }

    /** One part of a cost bundle: kind {@code item}, {@code xp}, {@code rep}, {@code favour} or a mod's cost key. */
    public record Part(String kind, String id, int count) { }

    /** One cost bundle; {@code name} is the bundle's own name or "". */
    public record Cost(String name, List<Part> parts) { }

    public record Entry(String id, String name, List<Unit> units, List<Cost> costs, long termTicks, String rank, String locked) { }

    private static void writeStrings(FriendlyByteBuf b, String... s) {
        for (String v : s) b.writeUtf(v);
    }

    static final FStreamCodec<Unit> UNIT = FStreamCodec.of((b, u) -> {
        b.writeUtf(u.entity());
        b.writeVarInt(u.min());
        b.writeVarInt(u.max());
    }, b -> new Unit(b.readUtf(), b.readVarInt(), b.readVarInt()));

    static final FStreamCodec<Part> PART = FStreamCodec.of((b, p) -> {
        writeStrings(b, p.kind(), p.id());
        b.writeVarInt(p.count());
    }, b -> new Part(b.readUtf(), b.readUtf(), b.readVarInt()));

    static final FStreamCodec<Cost> COST = FStreamCodec.composite(FStreamCodec.STRING, Cost::name, PART.list(), Cost::parts, Cost::new);

    static final FStreamCodec<Entry> ENTRY = FStreamCodec.of((b, e) -> {
        writeStrings(b, e.id(), e.name());
        UNIT.list().encode(b, e.units());
        COST.list().encode(b, e.costs());
        b.writeVarLong(e.termTicks());
        writeStrings(b, e.rank(), e.locked());
    }, b -> new Entry(b.readUtf(), b.readUtf(), UNIT.list().decode(b), COST.list().decode(b), b.readVarLong(), b.readUtf(), b.readUtf()));

    public static final FStreamCodec<HireOffersMsg> CODEC = FStreamCodec.composite(ENTRY.list(), HireOffersMsg::offers, HireOffersMsg::new);

    static final FId ID = FId.of("fundamentum", "hire_offers");

    static void register() {
        FNet.register(ID, HireOffersMsg.class, CODEC, FNet.Side.TO_CLIENT, (m, ctx) -> {
            if (!ctx.isServer()) com.fundamentum.hire.client.HireClient.openOffers(m);
        });
    }

    /** The offer list as this player sees it, at the player's own rank price. */
    public static HireOffersMsg of(ServerPlayer player, List<Hiring.OfferView> views) {
        List<Entry> out = new ArrayList<>();
        for (Hiring.OfferView v : views) {
            Offer o = v.offer();
            List<Unit> units = new ArrayList<>();
            for (JsonObject u : o.units()) {
                JsonElement c = u.get("count");
                int min;
                int max;
                if (c != null && c.isJsonObject()) {
                    min = J.i(c.getAsJsonObject(), "min", 1);
                    max = Math.max(min, J.i(c.getAsJsonObject(), "max", min));
                } else {
                    min = max = J.i(u, "count", 1);
                }
                units.add(new Unit(J.s(u, "entity", "?"), min, max));
            }
            List<Cost> costs = new ArrayList<>();
            for (JsonObject bundle : v.costs()) costs.add(cost(player, o, bundle));
            out.add(new Entry(o.id().toString(), o.name(), units, costs, o.termTicks(), o.minRank(),
                v.locked() == null ? "" : v.locked()));
        }
        return new HireOffersMsg(out);
    }

    private static Cost cost(ServerPlayer player, Offer o, JsonObject bundle) {
        double f = HireCosts.factor(player, o, bundle);
        List<Part> parts = new ArrayList<>();
        for (JsonObject it : J.objects(bundle.get("items"))) {
            parts.add(new Part("item", J.s(it, "id", "?"), HireCosts.scaled(J.i(it, "count", 1), f)));
        }
        for (var e : bundle.entrySet()) {
            String k = e.getKey();
            if (k.equals("items") || k.equals("use_rank_price") || k.equals("alternatives") || k.equals("name")) continue;
            JsonElement val = e.getValue();
            if (k.equals("xp")) {
                parts.add(new Part("xp", "", HireCosts.scaled(val.getAsInt(), f)));
            } else if (k.equals("rep") && val.isJsonPrimitive()) {
                parts.add(new Part("rep", o.faction().toString(), val.getAsInt()));
            } else if ((k.equals("rep") || k.equals("favour")) && val.isJsonObject()) {
                for (var x : val.getAsJsonObject().entrySet()) {
                    parts.add(new Part(k, x.getKey(), (int) Math.ceil(x.getValue().getAsDouble())));
                }
            } else {
                parts.add(new Part(k, "", val.isJsonPrimitive() && val.getAsJsonPrimitive().isNumber() ? val.getAsInt() : 0));
            }
        }
        return new Cost(J.s(bundle, "name", ""), parts);
    }

    /** Sends the offers screen when the player's client has it. False when it doesn't (vanilla or mock players). */
    static boolean send(ServerPlayer player, List<Hiring.OfferView> views) {
        if (!FNet.canReceive(player, HireOffersMsg.class)) return false;
        FNet.toPlayer(player, of(player, views));
        return true;
    }
}
