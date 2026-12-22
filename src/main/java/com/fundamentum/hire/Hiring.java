package com.fundamentum.hire;

import com.fundamentum.condition.Conditions;
import com.fundamentum.config.ConfigValue;
import com.fundamentum.config.FConfig;
import com.fundamentum.data.DataTable;
import com.fundamentum.data.Limits;
import com.fundamentum.event.FEvents;
import com.fundamentum.faction.FactionDef;
import com.fundamentum.faction.Factions;
import com.fundamentum.faction.Provoke;
import com.fundamentum.link.Readouts;
import com.fundamentum.link.Signals;
import com.fundamentum.mobgoal.MobGoals;
import com.fundamentum.port.FId;
import com.fundamentum.port.FLevelData;
import com.fundamentum.port.FLife;
import com.fundamentum.port.FTags;
import com.fundamentum.port.FVanilla;
import com.fundamentum.quest.QuestNpc;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Hiring: players pay a faction for a squad of its mobs that follows orders under a contract. Offers are datapack
 * JSON in {@code data/<ns>/fundamentum/hire/}, per-faction routes and defaults in {@code fundamentum/hire_factions/},
 * and content-mod items that act as contract or order items in {@code fundamentum/hire_tools/}. Standing is the
 * faction rep and ranks that already exist. Server side only; everything here runs on the server thread.
 */
public final class Hiring {
    private Hiring() { }

    static final Logger LOG = LoggerFactory.getLogger("Fundamentum");

    public static final String FOLLOW = "follow";
    public static final String STAY = "stay";
    public static final String GUARD = "guard";
    public static final String ATTACK = "attack";
    public static final String RECALL = "recall";
    public static final String DISMISS = "dismiss";
    public static final String AGGRESSIVE = "aggressive";
    public static final String DEFENSIVE = "defensive";
    public static final String PASSIVE = "passive";

    /** The most mobs one unit line of an offer can bring, the same as the highest per-player limit. */
    private static final int MAX_UNITS = 256;

    /** Persistent-data key on each hired mob: its contract id. */
    public static final String TAG = "fundamentum:hireling";
    public static final FId ROUTE_RECRUITER = FId.of("fundamentum", "recruiter");
    public static final FId ROUTE_CONTRACT_ITEM = FId.of("fundamentum", "contract_item");
    public static final FId ROUTE_BANNER = FId.of("fundamentum", "banner");
    public static final FId SIGNAL_HIRED = FId.of("fundamentum", "hired");
    public static final FId READOUT = FId.of("fundamentum", "hirelings");

    static final FLevelData<HireStore> DATA = FLevelData.of(FId.of("fundamentum", "hire_contracts"), HireStore.CODEC, HireStore::new);

    // ---- extension points

    /** A cost key other mods add, e.g. a coin purse or a mana pool. */
    public interface CostType {
        /** Null when the player can pay {@code value} (already scaled by {@code factor} where it makes sense). */
        @Nullable String check(ServerPlayer player, Offer offer, JsonElement value, double factor);

        void take(ServerPlayer player, Offer offer, JsonElement value, double factor);
    }

    /** An order other mods add. Return false to refuse it. */
    public interface OrderType {
        boolean give(@Nullable ServerPlayer player, Contract contract, Order order);
    }

    /** One way to show offers to a player (a recruiter, a contract item, a banner block, a key menu...). */
    public interface Route {
        void open(ServerPlayer player, FId route, @Nullable Entity recruiter, @Nullable BlockPos block, List<OfferView> offers);
    }

    /** An order and its point or target. */
    public record Order(String type, @Nullable BlockPos pos, double radius, @Nullable LivingEntity target) {
        public static Order of(String type) {
            return new Order(type, null, 8, null);
        }

        public static Order follow() {
            return of(FOLLOW);
        }

        public static Order stay(@Nullable BlockPos pos) {
            return new Order(STAY, pos, 0, null);
        }

        public static Order guard(BlockPos pos, double radius) {
            return new Order(GUARD, pos, radius, null);
        }

        public static Order attack(LivingEntity target) {
            return new Order(ATTACK, null, 0, target);
        }
    }

    /** An offer as one player sees it: {@code locked} is why it can't be hired now (null when it can). */
    public record OfferView(Offer offer, @Nullable String locked, List<JsonObject> costs) { }

    /** The result of a hire: the new contract, or the reason it was refused. */
    public record HireResult(@Nullable Contract contract, @Nullable String refused) {
        public boolean ok() {
            return contract != null;
        }
    }

    private static final Map<FId, CostType> COSTS = new ConcurrentHashMap<>();
    private static final Map<FId, OrderType> ORDERS = new ConcurrentHashMap<>();
    private static final Map<FId, Route> ROUTES = new ConcurrentHashMap<>();

    /**
     * Shows offers when the route has no handler of its own and no listener cancels {@link HireEvents.OffersOpened}:
     * the hire offers screen, or a chat list for clients without Fundamentum.
     */
    static volatile Route screen = Hiring::offersScreen;

    public static void registerCost(FId id, CostType type) {
        calledOn(id);
        COSTS.put(id, type);
    }

    public static void registerOrder(FId id, OrderType type) {
        calledOn(id);
        ORDERS.put(id, type);
    }

    /** Adds or replaces the handler that shows offers for one route id. */
    public static void registerRoute(FId id, Route route) {
        com.fundamentum.system.Systems.use(com.fundamentum.system.Systems.HIRING);
        ROUTES.put(id, route);
    }

    private static void calledOn(FId id) {
        if (!id.namespace().equals("fundamentum")) com.fundamentum.system.Systems.use(com.fundamentum.system.Systems.HIRING);
    }

    /** Replaces the default offer display (Fundamentum's own screen, or a mod's). */
    public static void setScreen(Route route) {
        if (route != null) screen = route;
    }

    static @Nullable CostType cost(String key) {
        FId id = FId.tryOf(key.contains(":") ? key : "fundamentum:" + key);
        return id == null ? null : COSTS.get(id);
    }

    // ---- data

    private static volatile Map<FId, Offer> offers = Map.of();
    private static volatile Map<FId, JsonObject> factionData = Map.of();
    private static volatile Map<FId, JsonObject> tools = Map.of();

    static ConfigValue<Boolean> enabled;
    static ConfigValue<Boolean> hirePvp;
    static ConfigValue<Boolean> recallUnloaded;
    static ConfigValue<Integer> maxPerPlayer;

    static @Nullable MinecraftServer server;
    private static boolean initialised;

    public static synchronized void init() {
        if (initialised) return;
        initialised = true;
        FConfig c = FConfig.create(FId.of("fundamentum", "hiring"));
        enabled = c.bool("enabled", true);
        com.fundamentum.system.Systems.ownSwitch(com.fundamentum.system.Systems.HIRING, enabled, false);
        com.fundamentum.system.Systems.content(com.fundamentum.system.Systems.HIRING, () -> !offers.isEmpty());
        maxPerPlayer = c.integer("max_hirelings_per_player", 8, 0, 256);
        hirePvp = c.bool("hire_pvp", false);
        recallUnloaded = c.bool("recall_unloaded", true);
        HireEvents.register();
        HireCosts.registerBuiltIns();
        FLife.jsonData(FId.of("fundamentum", "hire_factions"), "fundamentum/hire_factions", Hiring::loadFactions);
        FLife.jsonData(FId.of("fundamentum", "hire"), "fundamentum/hire", Hiring::loadOffers);
        FLife.jsonData(FId.of("fundamentum", "hire_tools"), "fundamentum/hire_tools", Hiring::loadTools);
        FLife.serverStarted(s -> {
            server = s;
            if (!DATA.get(s).contracts.isEmpty()) com.fundamentum.system.Systems.useInWorld(com.fundamentum.system.Systems.HIRING);
        });
        FLife.serverStopped(s -> {
            server = null;
            HireRuntime.clear();
        });
        Signals.declare(SIGNAL_HIRED, false);
        Readouts.register(READOUT, q -> {
            if (!(q.entity() instanceof ServerPlayer p)) return null;
            FId f = q.args().containsKey("faction") ? FId.tryOf(q.args().get("faction")) : null;
            return Readouts.Reading.of(count(p, f));
        });
        Conditions.register("hirelings", (j, ctx) -> {
            ServerPlayer p = ctx.player();
            if (p == null) return false;
            int n = count(p, Conditions.id(j, "faction"));
            return n >= J.i(j, "min", 1) && n <= J.i(j, "max", Integer.MAX_VALUE);
        });
        Conditions.register("has_contract", (j, ctx) -> {
            ServerPlayer p = ctx.player();
            FId offer = Conditions.id(j, "offer");
            return p != null && contracts(p).stream().anyMatch(k -> offer == null || k.offer.equals(offer));
        });
        HireRuntime.init();
        HireCommand.init();
        HireOrderMsg.register();
        HireOffersMsg.register();
        MobGoals.addFactions(new HireRuntime.Hook());
    }

    /** Merges every copy of each id in pack order; {@code "enabled": false} removes it. */
    private static Map<FId, JsonObject> fold(Map<FId, List<JsonElement>> map, String idField) {
        Map<FId, JsonObject> out = new LinkedHashMap<>();
        map.forEach((file, list) -> {
            for (JsonElement e : list) {
                if (!e.isJsonObject()) continue;
                JsonObject o = e.getAsJsonObject();
                FId id = J.has(o, idField) ? FId.tryOf(J.s(o, idField, "")) : file;
                if (id == null) continue;
                JsonObject base = out.get(id);
                out.put(id, base == null ? o.deepCopy() : DataTable.deepMerge(base, o));
            }
        });
        out.values().removeIf(o -> !J.b(o, "enabled", true));
        return out;
    }

    private static void loadFactions(Map<FId, List<JsonElement>> map) {
        factionData = Map.copyOf(fold(map, "faction"));
    }

    private static void loadOffers(Map<FId, List<JsonElement>> map) {
        Map<FId, Offer> out = new LinkedHashMap<>();
        fold(map, "id").forEach((id, o) -> {
            FId faction = FId.tryOf(J.s(o, "faction", ""));
            if (faction == null) {
                LOG.warn("Hire offer {} has no faction; skipped", id);
                return;
            }
            JsonObject defaults = J.o(factionData.getOrDefault(faction, J.EMPTY), "defaults");
            JsonObject merged = defaults.entrySet().isEmpty() ? o : DataTable.deepMerge(defaults.deepCopy(), o);
            if (J.objects(merged.get("units")).isEmpty()) {
                LOG.warn("Hire offer {} has no units; skipped", id);
                return;
            }
            Limits.reading("hire offer " + id, () -> {
                for (JsonObject u : J.objects(merged.get("units"))) Limits.count(u, "count", MAX_UNITS);
                return null;
            });
            out.put(id, new Offer(id, faction, merged));
        });
        offers = Map.copyOf(out);
    }

    private static void loadTools(Map<FId, List<JsonElement>> map) {
        tools = Map.copyOf(fold(map, "item"));
    }

    public static Map<FId, Offer> offers() {
        return offers;
    }

    public static @Nullable Offer offer(FId id) {
        return offers.get(id);
    }

    /** The hire_tools entry for an item id, or null. */
    public static @Nullable JsonObject tool(FId item) {
        return tools.get(item);
    }

    /** True when the faction lets this route show its offers (all routes are on unless its hire_factions file says no). */
    public static boolean routeOn(FId faction, FId route) {
        JsonObject r = J.o(factionData.getOrDefault(faction, J.EMPTY), "routes");
        String key = route.namespace().equals("fundamentum") ? route.path() : route.toString();
        return J.b(r, key, true);
    }

    // ---- store

    static @Nullable HireStore store() {
        MinecraftServer s = server;
        return s == null ? null : DATA.get(s);
    }

    static void dirty() {
        MinecraftServer s = server;
        if (s != null) DATA.markDirty(s.overworld());
    }

    static String dim(Level level) {
        return level.dimension().location().toString();
    }

    // ---- reading

    /** Every contract the player owns. */
    public static List<Contract> contracts(ServerPlayer player) {
        HireStore st = store();
        if (st == null) return List.of();
        List<Contract> out = new ArrayList<>();
        for (Contract c : st.contracts.values()) {
            if (c.owner.equals(player.getUUID())) out.add(c);
        }
        return out;
    }

    public static @Nullable Contract contract(String id) {
        HireStore st = store();
        return st == null ? null : st.contracts.get(id);
    }

    /** The live contract this mob serves under, or null. */
    public static @Nullable Contract contractOf(Entity e) {
        if (!(e instanceof Mob)) return null;
        String id = e.getPersistentData().getString(TAG);
        if (id.isEmpty()) return null;
        HireStore st = store();
        return st == null ? null : st.contracts.get(id);
    }

    public static boolean isHireling(Entity e) {
        return contractOf(e) != null;
    }

    /** The owner of a hired mob when online, else null. */
    public static @Nullable ServerPlayer owner(Entity e) {
        Contract c = contractOf(e);
        return c == null ? null : ownerOf(c);
    }

    static @Nullable ServerPlayer ownerOf(Contract c) {
        MinecraftServer s = server;
        ServerPlayer p = s == null ? null : s.getPlayerList().getPlayer(c.owner);
        return p != null ? p : STAND_INS.get(c.owner);
    }

    /** Players outside the player list (fake players) that count as online owners while bound. */
    private static final Map<UUID, ServerPlayer> STAND_INS = new ConcurrentHashMap<>();

    /** Lets a fake player own hirelings as if online; unbind with {@link #unbindOwner}. */
    public static void bindOwner(ServerPlayer player) {
        STAND_INS.put(player.getUUID(), player);
    }

    public static void unbindOwner(ServerPlayer player) {
        STAND_INS.remove(player.getUUID());
    }

    /** True when the mob is a hireling of this player. */
    public static boolean ownedBy(Entity e, ServerPlayer player) {
        Contract c = contractOf(e);
        return c != null && c.owner.equals(player.getUUID());
    }

    /** How many hired units the player has, optionally only those of one faction. */
    public static int count(ServerPlayer player, @Nullable FId faction) {
        int n = 0;
        for (Contract c : contracts(player)) {
            if (faction == null || c.faction.equals(faction)) n += c.units.size();
        }
        return n;
    }

    // ---- offers

    /** Offers this player can see here, each with the reason it is locked. Recruiter and block may both be null. */
    public static List<OfferView> offers(ServerPlayer player, @Nullable Entity recruiter, @Nullable BlockPos block) {
        List<OfferView> out = new ArrayList<>();
        for (Offer o : offers.values()) {
            if (!offeredBy(o, recruiter, block, player)) continue;
            if (FEvents.post(new HireEvents.HireOffered(player, o.id(), recruiter))) continue;
            out.add(new OfferView(o, locked(player, o, recruiter, block), o.costs()));
        }
        return out;
    }

    /** True when the recruiter or block offers this; with neither, every offer counts. */
    static boolean offeredBy(Offer o, @Nullable Entity recruiter, @Nullable BlockPos block, ServerPlayer player) {
        if (recruiter == null && block == null) return true;
        JsonObject r = o.recruiters();
        if (recruiter != null) {
            if (o.anyMember()) return Factions.isMember(recruiter, o.faction());
            for (String k : J.strings(r.get("entities"))) {
                if (matchesType(k, recruiter.getType())) return true;
            }
            if (recruiter instanceof QuestNpc npc && npc.npcType() != null) {
                if (J.strings(r.get("npcs")).contains(npc.npcType().toString())) return true;
            }
            return false;
        }
        BlockState state = player.level().getBlockState(block);
        for (String k : J.strings(r.get("blocks"))) {
            if (k.startsWith("#") ? FId.tryOf(k.substring(1)) != null && state.is(FTags.block(FId.of(k.substring(1))))
                : FVanilla.idOf(state.getBlock()).toString().equals(k)) {
                return true;
            }
        }
        return false;
    }

    /** True when an entity type is this id or in this #tag. */
    static boolean matchesType(String key, EntityType<?> type) {
        if (key.startsWith("#")) {
            FId tag = FId.tryOf(key.substring(1));
            return tag != null && FTags.is(type, FTags.entity(tag));
        }
        return FVanilla.idOf(type).toString().equals(key);
    }

    /**
     * True when the entity matches a {@code targets} or {@code refuses} key: a faction id (membership), an entity id,
     * or a #tag.
     */
    static boolean matches(String key, Entity e) {
        if (key.startsWith("owner_member:")) return false;
        FId id = key.startsWith("#") ? null : FId.tryOf(key);
        if (id != null && Factions.get(id) != null) return Factions.isMember(e, id);
        return matchesType(key, e.getType());
    }

    /** Why this player can't hire the offer here now, or null when they can. */
    public static @Nullable String locked(ServerPlayer player, Offer o, @Nullable Entity recruiter, @Nullable BlockPos block) {
        if (!enabled.get()) return "hiring is off";
        FactionDef d = Factions.get(o.faction());
        if (d == null) return "unknown faction " + o.faction();
        if (!o.minRank().isEmpty()) {
            FactionDef.Rank r = d.rank(o.minRank());
            if (r != null && Factions.rep(player, o.faction()) < r.min()) return "needs rank " + r.id();
        }
        if (!Conditions.all(o.requires(), Conditions.Context.of(player))) return "requirements not met";
        if (recruiter != null && "hostile".equals(Factions.attitude(recruiter, player))) return "the recruiter is hostile";
        if (Provoke.isProvoking(player, o.faction())) return "provoked";
        for (var e : o.refuses().entrySet()) {
            if (!"no_hire".equals(e.getValue())) continue;
            String k = e.getKey();
            if (k.startsWith("owner_member:")) {
                FId f = FId.tryOf(k.substring("owner_member:".length()));
                if (f != null && Factions.member(player, f)) return "refuses to serve a member of " + f;
            } else if (employs(player, k)) {
                return "refuses to serve beside " + k;
            }
        }
        if (player.level().getDifficulty() == Difficulty.PEACEFUL && monsters(o)) return "not on peaceful";
        HireStore st = store();
        if (st == null) return "no world";
        if (o.perPlayer() > 0 && contracts(player).stream().filter(c -> c.offer.equals(o.id())).count() >= o.perPlayer()) {
            return "limit reached";
        }
        long now = player.level().getGameTime();
        Long ready = st.cooldowns.get(player.getUUID() + "|" + o.id());
        if (ready != null && now < ready) return "ready in " + ((ready - now) / 1200 + 1) + " min";
        String sk = stockKey(o, recruiter, block);
        if (sk != null) {
            long[] s = st.stock.get(sk);
            if (s != null && s[0] <= 0 && now < s[1]) return "none left";
        }
        int max = maxPerPlayer.get();
        if (max > 0 && count(player, null) + minUnits(o) > max) return "too many hirelings";
        return null;
    }

    /** True when the player has a hireling (or a contract with a faction) that matches the key. */
    static boolean employs(ServerPlayer player, String key) {
        for (Contract c : contracts(player)) {
            if (c.faction.toString().equals(key)) return true;
            for (String kind : c.unitKinds.values()) {
                FId t = FId.tryOf(kind);
                EntityType<?> type = t == null ? null : FVanilla.entityType(t);
                if (type != null && matchesType(key, type)) return true;
            }
        }
        return false;
    }

    static boolean monsters(Offer o) {
        for (JsonObject u : o.units()) {
            FId t = FId.tryOf(J.s(u, "entity", ""));
            EntityType<?> type = t == null ? null : FVanilla.entityType(t);
            if (type != null && type.getCategory() == MobCategory.MONSTER) return true;
        }
        return false;
    }

    static int minUnits(Offer o) {
        int n = 0;
        for (JsonObject u : o.units()) {
            JsonElement c = u.get("count");
            n += c != null && c.isJsonObject() ? J.i(c.getAsJsonObject(), "min", 1) : J.i(u, "count", 1);
        }
        return n;
    }

    static @Nullable String stockKey(Offer o, @Nullable Entity recruiter, @Nullable BlockPos block) {
        if (o.stock() <= 0) return null;
        if (recruiter != null) return recruiter.getUUID() + "|" + o.id();
        if (block != null) return block.asLong() + "|" + o.id();
        return null;
    }

    // ---- hiring

    /** Pays bundle {@code costChoice} (0 is the main cost), spawns the units and makes the contract. */
    public static HireResult hire(ServerPlayer player, FId offerId, @Nullable Entity recruiter, int costChoice) {
        return hire(player, offerId, recruiter, null, costChoice, true);
    }

    /** As {@link #hire}, from a block recruiter such as a banner. */
    public static HireResult hireAt(ServerPlayer player, FId offerId, BlockPos block, int costChoice) {
        return hire(player, offerId, null, block, costChoice, true);
    }

    /** Hires without checks or payment (commands and tests). */
    public static HireResult give(ServerPlayer player, FId offerId) {
        return hire(player, offerId, null, null, -1, false);
    }

    private static HireResult hire(ServerPlayer player, FId offerId, @Nullable Entity recruiter, @Nullable BlockPos block, int costChoice, boolean checked) {
        Offer o = offers.get(offerId);
        if (o == null) return refuse(player, offerId, "unknown offer");
        HireStore st = store();
        if (st == null) return refuse(player, offerId, "no world");
        JsonObject bundle = null;
        if (checked) {
            if (!offeredBy(o, recruiter, block, player)) return refuse(player, offerId, "not offered here");
            if (FEvents.post(new HireEvents.HireOffered(player, o.id(), recruiter))) return refuse(player, offerId, "hidden");
            String why = locked(player, o, recruiter, block);
            if (why != null) return refuse(player, offerId, why);
            List<JsonObject> costs = o.costs();
            if (costChoice < 0 || costChoice >= costs.size()) return refuse(player, offerId, "no such cost");
            bundle = costs.get(costChoice);
            why = HireCosts.check(player, o, bundle, List.of(player.getInventory()));
            if (why != null) return refuse(player, offerId, why);
        }
        ServerLevel level = (ServerLevel) player.level();
        Entity anchor = recruiter != null ? recruiter : player;
        String id = "h" + st.nextId++;
        int max = maxPerPlayer.get();
        int spare = checked && max > 0 ? Math.max(0, max - count(player, null) - minUnits(o)) : Integer.MAX_VALUE;
        List<Mob> units = HireRuntime.spawnUnits(o, level, block != null ? block.above() : anchor.blockPosition(), id, spare);
        if (units.isEmpty()) {
            st.nextId--;
            return refuse(player, offerId, "no units could be made");
        }
        Contract c = new Contract(id, player.getUUID(), player.getGameProfile().getName(), o.id(), o.faction());
        if (bundle != null) HireCosts.take(player, o, bundle, List.of(player.getInventory()), c.paid);
        for (Mob m : units) {
            c.units.add(m.getUUID());
            c.unitKinds.put(m.getUUID(), FVanilla.idOf(m.getType()).toString());
        }
        c.hiredCount = units.size();
        c.loyalty = Math.min(o.loyaltyMax(), o.loyaltyStart());
        c.termEnd = o.termTicks();
        c.upkeepAt = o.upkeepTicks();
        st.contracts.put(id, c);
        long now = level.getGameTime();
        if (o.cooldownTicks() > 0) st.cooldowns.put(player.getUUID() + "|" + o.id(), now + o.cooldownTicks());
        String sk = checked ? stockKey(o, recruiter, block) : null;
        if (sk != null) {
            long[] s = st.stock.get(sk);
            if (s == null || now >= s[1] && s[0] < o.stock()) s = new long[] {o.stock(), now + o.restockTicks()};
            s[0] = Math.max(0, s[0] - 1);
            st.stock.put(sk, s);
        }
        dirty();
        for (Mob m : units) {
            level.addFreshEntity(m);
            HireRuntime.add(level, m);
        }
        FactionDef d = Factions.get(o.faction());
        if (d != null) Factions.act(player, d, "hire");
        FEvents.post(new HireEvents.Hired(player, c, List.copyOf(units)));
        Signals.post(SIGNAL_HIRED, level, player.blockPosition(), player, o.id(), units.size());
        HireRuntime.refusalDeserts(player, o, units);
        return new HireResult(c, null);
    }

    private static HireResult refuse(ServerPlayer player, FId offer, String why) {
        FEvents.post(new HireEvents.HireRefused(player, offer, why));
        return new HireResult(null, why);
    }

    // ---- contract changes

    /** Gives an order to one contract. False when refused (unknown order, cancelled, or loyalty too low to attack). */
    public static boolean order(@Nullable ServerPlayer player, Contract c, Order order) {
        Offer o = offers.get(c.offer);
        if (o == null || c.turned()) return false;
        String t = order.type();
        if (!o.takes(t) && !RECALL.equals(t)) return false;
        if (FEvents.post(new HireEvents.OrderGiven(player, c, t))) return false;
        switch (t) {
            case FOLLOW -> {
                c.order = FOLLOW;
                c.orderDim = "";
                c.resume = "";
            }
            case STAY, GUARD -> {
                c.order = t;
                c.orderRadius = GUARD.equals(t) ? Math.max(2, order.radius() <= 0 ? 8 : order.radius()) : 0;
                if (order.pos() != null) {
                    c.orderPos = order.pos().asLong();
                    c.orderDim = player != null ? dim(player.level()) : c.orderDim;
                } else {
                    c.orderDim = "";
                }
                c.resume = "";
            }
            case ATTACK -> {
                if (order.target() == null || c.loyalty < o.disobeyBelow()) return false;
                c.attackTarget = order.target().getUUID();
                HireRuntime.attack(c, order.target());
            }
            case RECALL -> HireRuntime.recall(c);
            case DISMISS -> dismiss(c, c.termEnd <= 0 || c.clock < c.termEnd);
            case AGGRESSIVE, DEFENSIVE, PASSIVE -> c.stance = t;
            default -> {
                FId id = FId.tryOf(t.contains(":") ? t : "fundamentum:" + t);
                OrderType custom = id == null ? null : ORDERS.get(id);
                if (custom == null || !custom.give(player, c, order)) return false;
            }
        }
        dirty();
        return true;
    }

    /** Changes loyalty, clamped to 0..max; desertion follows on the next contract step. */
    public static void addLoyalty(Contract c, double delta) {
        Offer o = offers.get(c.offer);
        double max = o == null ? 100 : o.loyaltyMax();
        double before = c.loyalty;
        c.loyalty = Math.max(0, Math.min(max, c.loyalty + delta));
        if (c.loyalty != before) {
            FEvents.post(new HireEvents.LoyaltyChanged(c, before, c.loyalty));
            dirty();
        }
    }

    /** Ends a contract now. {@code broken} applies the faction's contract_broken act instead of contract_done. */
    public static void dismiss(Contract c, boolean broken) {
        HireRuntime.end(c, "dismissed", broken ? "contract_broken" : "contract_done", "leave");
    }

    /** Pays the renewal cost from the owner's inventory and adds a full term. False when it can't be paid. */
    public static boolean renew(ServerPlayer player, Contract c) {
        Offer o = offers.get(c.offer);
        if (o == null || o.termTicks() <= 0 || !c.owner.equals(player.getUUID())) return false;
        JsonObject cost = J.o(J.o(o.contract(), "renew"), "cost");
        if (!J.has(o.contract(), "renew")) return false;
        List<Container> from = List.of(player.getInventory());
        if (HireCosts.check(player, o, cost, from) != null) return false;
        HireCosts.take(player, o, cost, from, null);
        c.termEnd = Math.max(c.termEnd, c.clock) + o.termTicks();
        dirty();
        return true;
    }

    /** Marks the chest upkeep is paid from for every contract of the player that takes pay from a chest. */
    public static int setPayChest(ServerPlayer player, BlockPos pos) {
        int n = 0;
        for (Contract c : contracts(player)) {
            Offer o = offers.get(c.offer);
            if (o == null || "inventory".equals(o.upkeepFrom())) continue;
            c.payChest = pos.asLong();
            c.payChestDim = dim(player.level());
            n++;
        }
        if (n > 0) dirty();
        return n;
    }

    /** Moves the contract clock on by {@code ticks} at once, running term, upkeep and loyalty steps (tests, commands). */
    public static void advance(Contract c, long ticks) {
        HireRuntime.advance(c, ticks);
    }

    // ---- showing offers

    /** Shows the offers through the route's handler, a listener of {@link HireEvents.OffersOpened}, or the default. */
    public static void open(ServerPlayer player, FId route, @Nullable Entity recruiter, @Nullable BlockPos block, List<OfferView> list) {
        if (list.isEmpty()) return;
        Route r = ROUTES.get(route);
        if (r != null) {
            r.open(player, route, recruiter, block, list);
            return;
        }
        if (FEvents.post(new HireEvents.OffersOpened(player, route, recruiter, block, List.copyOf(list)))) return;
        screen.open(player, route, recruiter, block, list);
    }

    private static void offersScreen(ServerPlayer player, FId route, @Nullable Entity recruiter, @Nullable BlockPos block, List<OfferView> list) {
        if (!HireOffersMsg.send(player, list)) chatList(player, route, recruiter, block, list);
    }

    private static void chatList(ServerPlayer player, FId route, @Nullable Entity recruiter, @Nullable BlockPos block, List<OfferView> list) {
        for (OfferView v : list) {
            net.minecraft.network.chat.MutableComponent line = Component.translatable(v.offer().name());
            if (v.locked() != null) {
                player.sendSystemMessage(line.append(Component.literal(" (" + v.locked() + ")")));
                continue;
            }
            for (int i = 0; i < v.costs().size(); i++) {
                String cmd = "/hire take " + v.offer().id() + " " + i;
                line.append(Component.literal(" [" + describe(v.costs().get(i)) + "]").withStyle(s -> s
                    .withColor(net.minecraft.ChatFormatting.GREEN)
                    .withClickEvent(new net.minecraft.network.chat.ClickEvent(net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND, cmd))));
            }
            player.sendSystemMessage(line);
        }
    }

    /** A short plain description of a cost bundle, e.g. "12 minecraft:emerald, 2 levels". */
    public static String describe(JsonObject bundle) {
        List<String> parts = new ArrayList<>();
        for (JsonObject it : J.objects(bundle.get("items"))) parts.add(J.i(it, "count", 1) + " " + J.s(it, "id", "?"));
        if (J.has(bundle, "xp")) parts.add(J.i(bundle, "xp", 0) + " levels");
        if (J.has(bundle, "rep")) parts.add("standing");
        if (J.has(bundle, "favour")) parts.add("favour");
        return String.join(", ", parts);
    }

    /** Unit UUID helper for tests and commands: the loaded hired mobs of a contract. */
    public static List<Mob> units(Contract c) {
        List<Mob> out = new ArrayList<>();
        for (UUID u : c.units) {
            Mob m = HireRuntime.live(u);
            if (m != null) out.add(m);
        }
        return out;
    }
}
