package com.fundamentum.event;

import com.fundamentum.condition.Conditions;
import com.fundamentum.config.ConfigValue;
import com.fundamentum.config.FConfig;
import com.fundamentum.data.DataTables;
import com.fundamentum.effect.Effects;
import com.fundamentum.port.FAttach;
import com.fundamentum.port.FId;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.entity.LivingEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Server-side, data-defined responses to ecosystem events. Rules are indexed once per reload. */
final class EventRules {
    private static final Logger LOG = LoggerFactory.getLogger("Fundamentum");
    private static final FId ID = FId.of("fundamentum:event_rules");
    private static final ConfigValue<List<FId>> DISABLED = FConfig.create(ID).idList("disabled_rules", List.of());
    private static final FAttach<Map<String, Long>> COOLDOWNS =
        FAttach.<Map<String, Long>>builder(FId.of("fundamentum:event_rule_cooldowns"), Map::of)
            .codec(Codec.unboundedMap(Codec.STRING, Codec.LONG)).build();
    private static volatile Map<FId, List<Entry>> byEvent = Map.of();
    // Only accessed on the server thread. A reward can synchronously fire another event.
    private static final Set<FId> applying = new HashSet<>();

    private record Entry(FId id, Rule rule) {}

    private record Rule(FId event, String recipient, JsonObject where, JsonElement conditions,
                        FId effect, int duration, int amplifier, int cooldown) {
        static Rule read(JsonObject json) {
            int duration = GsonHelper.getAsInt(json, "duration_ticks");
            int amplifier = GsonHelper.getAsInt(json, "amplifier", 0);
            int cooldown = GsonHelper.getAsInt(json, "cooldown_ticks", 0);
            if (duration < 1 || amplifier < 0 || cooldown < 0) {
                throw new IllegalArgumentException("Expected a positive duration and nonnegative amplifier and cooldown");
            }
            return new Rule(FId.of(GsonHelper.getAsString(json, "event")), GsonHelper.getAsString(json, "recipient"),
                GsonHelper.getAsJsonObject(json, "where", new JsonObject()), json.get("conditions"),
                FId.of(GsonHelper.getAsString(json, "effect")), duration, amplifier, cooldown);
        }
    }

    static void init() {
        DataTables.register(ID.vanilla(), "fundamentum/event_rules", Rule::read).onLoad(table -> {
            Map<FId, List<Entry>> index = new HashMap<>();
            table.entries().forEach((id, rule) -> index.computeIfAbsent(rule.event(), key -> new ArrayList<>())
                .add(new Entry(FId.from(id), rule)));
            byEvent = Map.copyOf(index);
        });
    }

    static void afterEvent(FId event, Record payload) {
        List<Entry> entries = byEvent.get(event);
        if (entries == null) return;
        Map<String, Object> fields = FEvents.fields(payload);
        for (Entry entry : entries) {
            Rule rule = entry.rule();
            if (!(fields.get(rule.recipient()) instanceof LivingEntity recipient)
                || !(recipient.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) continue;
            try {
                if (applying.contains(entry.id()) || DISABLED.get().contains(entry.id())
                    || !FEvents.matchesFields(fields, rule.where()) || !Conditions.test(rule.conditions(), recipient)) continue;
                apply(entry, recipient, level.getGameTime());
            } catch (RuntimeException e) {
                LOG.error("Could not apply event rule {}", entry.id(), e);
            }
        }
    }

    private static void apply(Entry entry, LivingEntity recipient, long now) {
        Rule rule = entry.rule();
        String key = entry.id().toString();
        Map<String, Long> deadlines = COOLDOWNS.getOrNull(recipient);
        if (deadlines != null && deadlines.getOrDefault(key, 0L) > now) return;
        applying.add(entry.id());
        try {
            if (Effects.apply(recipient, rule.effect().vanilla(), rule.duration(), rule.amplifier()) && rule.cooldown() > 0) {
                // Other rules may have run while applying the effect. Keep their live cooldowns.
                Map<String, Long> next = new HashMap<>(COOLDOWNS.get(recipient));
                next.values().removeIf(expires -> expires <= now);
                next.put(key, now + rule.cooldown());
                COOLDOWNS.set(recipient, next);
            }
        } finally {
            applying.remove(entry.id());
        }
    }

    private EventRules() {}
}
