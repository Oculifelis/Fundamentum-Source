package com.fundamentum.hire;

import com.fundamentum.port.FId;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One loaded hire offer from {@code data/<ns>/fundamentum/hire/}, already merged over its faction's defaults from
 * {@code fundamentum/hire_factions}. The raw JSON is kept so other mods can read their own keys.
 */
public record Offer(FId id, FId faction, JsonObject json) {
    /** Minecraft day length in ticks. */
    static final long DAY = 24000;
    static final long MINUTE = 1200;

    public String name() {
        return J.s(json, "name", id.toString());
    }

    public String minRank() {
        return J.s(json, "min_rank", "");
    }

    public JsonElement requires() {
        return json.get("requires");
    }

    public JsonObject recruiters() {
        return J.o(json, "recruiters");
    }

    /** True when the offer names no recruiters, so any member of its faction offers it. */
    public boolean anyMember() {
        JsonObject r = recruiters();
        return r.entrySet().isEmpty();
    }

    public List<JsonObject> units() {
        return J.objects(json.get("units"));
    }

    /** Every cost bundle the player may pick: the main {@code cost} first, then each alternative. */
    public List<JsonObject> costs() {
        List<JsonObject> out = new ArrayList<>();
        JsonObject main = J.o(json, "cost");
        JsonObject first = main.deepCopy();
        first.remove("alternatives");
        out.add(first);
        for (JsonObject alt : J.objects(main.get("alternatives"))) {
            JsonObject a = alt.deepCopy();
            if (!a.has("use_rank_price") && main.has("use_rank_price")) a.add("use_rank_price", main.get("use_rank_price"));
            out.add(a);
        }
        return out;
    }

    public JsonObject contract() {
        return J.o(json, "contract");
    }

    public JsonObject upkeep() {
        return J.o(contract(), "upkeep");
    }

    public JsonObject loyalty() {
        return J.o(json, "loyalty");
    }

    public JsonObject limits() {
        return J.o(json, "limits");
    }

    /** Contract term in ticks; 0 for no end. Default three days. */
    public long termTicks() {
        return (long) (J.d(contract(), "term_days", 3) * DAY);
    }

    public boolean worldClock() {
        return "world".equals(J.s(contract(), "clock", "online"));
    }

    /** Upkeep period in ticks; 0 for no upkeep. */
    public long upkeepTicks() {
        JsonObject u = upkeep();
        return u.entrySet().isEmpty() ? 0 : (long) (J.d(u, "every_minutes", 20) * MINUTE);
    }

    public long graceTicks() {
        return (long) (J.d(upkeep(), "grace_minutes", 5) * MINUTE);
    }

    /** Where upkeep is paid from: inventory, pay_chest or any. */
    public String upkeepFrom() {
        return J.s(upkeep(), "from", "inventory");
    }

    public String onEnd() {
        return J.s(contract(), "on_end", "leave");
    }

    public double loyaltyStart() {
        return J.d(loyalty(), "start", 60);
    }

    public double loyaltyMax() {
        return J.d(loyalty(), "max", 100);
    }

    public double disobeyBelow() {
        return J.d(loyalty(), "disobey_below", 25);
    }

    public double desertBelow() {
        return J.d(loyalty(), "desert_below", 1);
    }

    public String onDesert() {
        return J.s(loyalty(), "on_desert", "leave");
    }

    public double decayPerDay() {
        return J.d(loyalty(), "decay_per_day", 0);
    }

    public double gain(String key) {
        return J.d(J.o(loyalty(), "gain"), key, 0);
    }

    public double loss(String key) {
        return J.d(J.o(loyalty(), "loss"), key, 0);
    }

    /** Loyalty for giving one of this item, or 0. */
    public double gift(FId item) {
        for (JsonObject g : J.objects(J.o(loyalty(), "gain").get("gift"))) {
            if (item.toString().equals(J.s(g, "item", ""))) return J.d(g, "loyalty", 0);
        }
        return 0;
    }

    /** {@code targets}: key (faction id, entity id or #tag) to attack, defend or ignore. */
    public Map<String, String> targets() {
        Map<String, String> out = new LinkedHashMap<>();
        J.o(json, "targets").entrySet().forEach(e -> out.put(e.getKey(), e.getValue().getAsString()));
        return out;
    }

    public boolean inheritEnemies() {
        return J.b(json, "inherit_enemies", true);
    }

    /** {@code refuses}: key to no_hire, desert, or a number as text (loyalty lost per minute nearby). */
    public Map<String, String> refuses() {
        Map<String, String> out = new LinkedHashMap<>();
        J.o(json, "refuses").entrySet().forEach(e -> out.put(e.getKey(), e.getValue().getAsString()));
        return out;
    }

    /** Orders this offer's units take; empty means every order. */
    public List<String> orders() {
        return J.strings(json.get("orders"));
    }

    public boolean takes(String order) {
        List<String> l = orders();
        return l.isEmpty() || l.contains(order);
    }

    /** What happens when the owner provokes the units' faction: ignore, desert, or a number as text. */
    public String provoke() {
        return J.s(json, "provoke", "ignore");
    }

    public double refundOnDeath() {
        return J.d(J.o(json, "on_death"), "refund", 0);
    }

    public String ownerDeath() {
        return J.s(json, "owner_death", "stay");
    }

    public int perPlayer() {
        return J.i(limits(), "per_player", 0);
    }

    public long cooldownTicks() {
        return (long) (J.d(limits(), "cooldown_minutes", 0) * MINUTE);
    }

    public int stock() {
        return J.i(J.o(limits(), "stock"), "per_recruiter", 0);
    }

    public long restockTicks() {
        return (long) (J.d(J.o(limits(), "stock"), "restock_days", 1) * DAY);
    }
}
