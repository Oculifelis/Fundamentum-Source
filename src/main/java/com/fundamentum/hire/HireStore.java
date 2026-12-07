package com.fundamentum.hire;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Everything hiring keeps in the world: contracts, hire cooldowns, recruiter stock, and units whose contract ended
 * while they were unloaded (applied when they next load). Saved as one JSON string so the five trees share a format.
 */
final class HireStore {
    final Map<String, Contract> contracts = new LinkedHashMap<>();
    /** "owner|offer" to the game time the cooldown ends. */
    final Map<String, Long> cooldowns = new LinkedHashMap<>();
    /** "recruiter|offer" to {units left, game time of the next restock}. */
    final Map<String, long[]> stock = new LinkedHashMap<>();
    /** Unit UUID to what happens when it next loads: leave, vanish, neutral or hostile. */
    final Map<String, String> pending = new LinkedHashMap<>();
    long nextId = 1;

    static final Codec<HireStore> CODEC = Codec.STRING.xmap(HireStore::read, HireStore::write);

    static HireStore read(String s) {
        HireStore st = new HireStore();
        try {
            JsonObject o = JsonParser.parseString(s).getAsJsonObject();
            st.nextId = (long) J.d(o, "next_id", 1);
            for (JsonObject c : J.objects(o.get("contracts"))) {
                Contract k = Contract.fromJson(c);
                if (k != null) st.contracts.put(k.id, k);
            }
            J.o(o, "cooldowns").entrySet().forEach(e -> st.cooldowns.put(e.getKey(), e.getValue().getAsLong()));
            J.o(o, "stock").entrySet().forEach(e -> {
                var a = e.getValue().getAsJsonArray();
                st.stock.put(e.getKey(), new long[] {a.get(0).getAsLong(), a.get(1).getAsLong()});
            });
            J.o(o, "pending").entrySet().forEach(e -> st.pending.put(e.getKey(), e.getValue().getAsString()));
        } catch (RuntimeException e) {
            Hiring.LOG.warn("Hire contracts could not be read: {}", e.toString());
        }
        return st;
    }

    static String write(HireStore st) {
        JsonObject o = new JsonObject();
        o.addProperty("next_id", st.nextId);
        var list = new com.google.gson.JsonArray();
        st.contracts.values().forEach(c -> list.add(c.toJson()));
        o.add("contracts", list);
        JsonObject cd = new JsonObject();
        st.cooldowns.forEach(cd::addProperty);
        o.add("cooldowns", cd);
        JsonObject sk = new JsonObject();
        st.stock.forEach((k, v) -> {
            var a = new com.google.gson.JsonArray();
            a.add(v[0]);
            a.add(v[1]);
            sk.add(k, a);
        });
        o.add("stock", sk);
        JsonObject p = new JsonObject();
        st.pending.forEach(p::addProperty);
        o.add("pending", p);
        return o.toString();
    }
}
