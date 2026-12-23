package com.fundamentum.hire;

import com.fundamentum.event.FEvents;
import com.fundamentum.faction.FactionDef;
import com.fundamentum.faction.Factions;
import com.fundamentum.faction.Provoke;
import com.fundamentum.mobgoal.FactionHook;
import com.fundamentum.port.FId;
import com.fundamentum.port.FLife;
import com.fundamentum.port.FMobs;
import com.fundamentum.port.FVanilla;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RangedAttackGoal;
import net.minecraft.world.entity.ai.goal.RangedBowAttackGoal;
import net.minecraft.world.entity.ai.goal.RangedCrossbowAttackGoal;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.EntityTravelToDimensionEvent;
import net.minecraftforge.event.entity.living.LivingChangeTargetEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import org.jetbrains.annotations.Nullable;

/** The live side of hiring: spawning, the contract clock, loyalty, targets, orders in the world and end of contract. */
final class HireRuntime {
    private HireRuntime() { }

    static final String LEAVE_TAG = "fundamentum:hire_leave";
    private static final Map<UUID, Mob> LIVE = new ConcurrentHashMap<>();
    private static final Set<Mob> GOALS = java.util.Collections.newSetFromMap(new WeakHashMap<>());
    private static final Map<Mob, Long> LEAVING = new WeakHashMap<>();
    private static final Map<UUID, List<Mob>> TRAVEL = new HashMap<>();
    private record Recall(String contract, UUID unit, ResourceKey<Level> dim, int cx, int cz, long until) { }
    private static final List<Recall> RECALLS = new ArrayList<>();
    /** Open offer lists per player, so a click in chat can hire from the recruiter that showed them. */
    record Session(FId route, @Nullable UUID recruiter, @Nullable BlockPos block, List<FId> offers, long until,
                   @Nullable String contractItem) { }
    static final Map<UUID, Session> SESSIONS = new HashMap<>();
    private static int tick;

    static void clear() {
        LIVE.clear();
        GOALS.clear();
        LEAVING.clear();
        TRAVEL.clear();
        RECALLS.clear();
        SESSIONS.clear();
    }

    static @Nullable Mob live(UUID id) {
        Mob m = LIVE.get(id);
        return m == null || m.isRemoved() ? null : m;
    }

    static void init() {
        FLife.serverTick(HireRuntime::tick);
        FLife.playerLoggedIn(HireRuntime::loggedIn);
        FLife.playerChangedDimension((p, from, to) -> arrived(p));
        MinecraftForge.EVENT_BUS.addListener(HireRuntime::onJoin);
        MinecraftForge.EVENT_BUS.addListener((EntityLeaveLevelEvent e) -> {
            if (e.getEntity() instanceof Mob m && LIVE.get(m.getUUID()) == m) LIVE.remove(m.getUUID());
        });
        MinecraftForge.EVENT_BUS.addListener(HireRuntime::onTarget);
        MinecraftForge.EVENT_BUS.addListener(HireRuntime::onDamage);
        MinecraftForge.EVENT_BUS.addListener(HireRuntime::onDeath);
        MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) loggedOut(p);
        });
        MinecraftForge.EVENT_BUS.addListener((EntityTravelToDimensionEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) departing(p);
        });
        MinecraftForge.EVENT_BUS.addListener(HireRuntime::onEntityClick);
        MinecraftForge.EVENT_BUS.addListener(HireRuntime::onBlockClick);
        MinecraftForge.EVENT_BUS.addListener(HireRuntime::onItemClick);
    }

    // ---- spawning

    /** Makes the offer's units, tagged with the contract id, without adding them to the world: the contract must be
     *  stored first, or the join check drops the tag as stale. {@code spare} is how many more units than the offer's least
     *  the owner has room for. */
    static List<Mob> spawnUnits(Offer o, ServerLevel level, BlockPos at, String contractId, int spare) {
        List<Mob> out = new ArrayList<>();
        for (JsonObject u : o.units()) {
            FId typeId = FId.tryOf(J.s(u, "entity", ""));
            EntityType<?> type = typeId == null ? null : FVanilla.entityType(typeId);
            if (type == null) {
                Hiring.LOG.warn("Hire offer {}: unknown entity {}", o.id(), J.s(u, "entity", "?"));
                continue;
            }
            int n;
            JsonElement ce = u.get("count");
            if (ce != null && ce.isJsonObject()) {
                int lo = J.i(ce.getAsJsonObject(), "min", 1);
                int hi = Math.max(lo, J.i(ce.getAsJsonObject(), "max", lo));
                int more = Math.min(spare, level.getRandom().nextInt(hi - lo + 1));
                spare -= more;
                n = lo + more;
            } else {
                n = J.i(u, "count", 1);
            }
            for (int i = 0; i < n; i++) {
                Entity e = type.create(level);
                if (!(e instanceof Mob m)) {
                    if (e != null) e.discard();
                    Hiring.LOG.warn("Hire offer {}: {} is not a mob", o.id(), typeId);
                    break;
                }
                if (FMobs.brainDriven(m)) {
                    Hiring.LOG.info("Hire offer {}: {} is brain-driven; follow and guard orders may not move it", o.id(), typeId);
                }
                double angle = level.getRandom().nextDouble() * Math.PI * 2;
                m.moveTo(at.getX() + 0.5 + Math.cos(angle) * 1.5, at.getY(), at.getZ() + 0.5 + Math.sin(angle) * 1.5, (float) (angle * 57.3), 0);
                if (J.has(u, "nbt") && u.get("nbt").isJsonObject()) {
                    Tag t = JsonOps.INSTANCE.convertTo(NbtOps.INSTANCE, u.get("nbt"));
                    if (t instanceof CompoundTag extra) {
                        CompoundTag data = FVanilla.saveData(m);
                        data.merge(extra);
                        FVanilla.loadInto(m, data);
                    }
                }
                if (J.has(u, "name")) m.setCustomName(Component.translatable(J.s(u, "name", "")));
                equip(m, u, level);
                for (var st : J.o(u, "stats").entrySet()) {
                    FId a = FId.tryOf(st.getKey());
                    AttributeInstance inst = a == null ? null : FVanilla.attribute(m, a);
                    if (inst != null) inst.setBaseValue(st.getValue().getAsDouble());
                }
                m.setHealth(m.getMaxHealth());
                m.setPersistenceRequired();
                m.getPersistentData().putString(Hiring.TAG, contractId);
                out.add(m);
            }
        }
        return out;
    }

    private static void equip(Mob m, JsonObject u, ServerLevel level) {
        boolean keep = J.b(u, "drop_gear", false);
        var ops = net.minecraft.resources.RegistryOps.create(JsonOps.INSTANCE, level.registryAccess());
        for (var e : J.o(u, "equipment").entrySet()) {
            EquipmentSlot slot;
            try {
                slot = EquipmentSlot.byName(e.getKey());
            } catch (IllegalArgumentException ex) {
                continue;
            }
            JsonElement v = e.getValue();
            ItemStack s;
            if (v.isJsonPrimitive()) {
                FId id = FId.tryOf(v.getAsString());
                s = id == null || FVanilla.item(id) == null ? ItemStack.EMPTY : new ItemStack(FVanilla.item(id));
            } else {
                s = ItemStack.CODEC.parse(ops, v).result().orElse(ItemStack.EMPTY);
            }
            if (s.isEmpty()) continue;
            m.setItemSlot(slot, s);
            if (!keep) m.setDropChance(slot, 0);
        }
        FId loot = FId.tryOf(J.s(u, "equipment_loot", ""));
        if (loot != null) {
            LootTable table = level.getServer().getLootData().getLootTable(loot.vanilla());
            LootParams params = new LootParams.Builder(level).create(LootContextParamSets.EMPTY);
            for (ItemStack s : table.getRandomItems(params)) {
                EquipmentSlot slot = m.getEquipmentSlotForItem(s);
                if (!m.getItemBySlot(slot).isEmpty()) continue;
                m.setItemSlot(slot, s);
                if (!keep) m.setDropChance(slot, 0);
            }
        }
    }

    static void add(ServerLevel level, Mob m) {
        LIVE.put(m.getUUID(), m);
        attach(m);
    }

    private static void attach(Mob m) {
        if (!GOALS.add(m)) return;
        m.goalSelector.addGoal(2, new HireGoal(m));
        if (m instanceof PathfinderMob pm && pm.getAttribute(Attributes.ATTACK_DAMAGE) != null && !attacks(m)) {
            m.goalSelector.addGoal(1, new MeleeAttackGoal(pm, 1.2, true));
        }
    }

    private static boolean attacks(Mob mob) {
        for (var w : mob.goalSelector.getAvailableGoals()) {
            Goal g = w.getGoal();
            if (g instanceof MeleeAttackGoal || g instanceof RangedAttackGoal || g instanceof RangedBowAttackGoal<?>
                || g instanceof RangedCrossbowAttackGoal<?>) {
                return true;
            }
        }
        return false;
    }

    private static void onJoin(EntityJoinLevelEvent e) {
        if (e.getLevel().isClientSide() || !(e.getEntity() instanceof Mob m)) return;
        HireStore st = Hiring.store();
        if (st == null) return;
        String mode = st.pending.remove(m.getUUID().toString());
        if (mode != null) {
            Hiring.dirty();
            apply(m, mode, (ServerLevel) e.getLevel());
            return;
        }
        long leave = m.getPersistentData().getLong(LEAVE_TAG);
        if (leave > 0) {
            if (e.getLevel().getGameTime() >= leave) m.discard();
            else LEAVING.put(m, leave);
            return;
        }
        String id = m.getPersistentData().getString(Hiring.TAG);
        if (id.isEmpty()) return;
        Contract c = st.contracts.get(id);
        if (c == null || !c.units.contains(m.getUUID())) {
            m.getPersistentData().remove(Hiring.TAG);
            return;
        }
        LIVE.put(m.getUUID(), m);
        attach(m);
    }

    // ---- ending

    /** Ends the contract, applies {@code act} to the owner's standing, and sends the units off by {@code mode}. */
    static void end(Contract c, String reason, @Nullable String act, String mode) {
        HireStore st = Hiring.store();
        if (st == null || st.contracts.remove(c.id) == null) return;
        MinecraftServer s = Hiring.server;
        for (UUID u : c.units) {
            Mob m = live(u);
            if (m != null) apply(m, mode, (ServerLevel) m.level());
            else st.pending.put(u.toString(), mode);
        }
        ServerPlayer owner = Hiring.ownerOf(c);
        FactionDef d = Factions.get(c.faction);
        if (owner != null && d != null && act != null) Factions.act(owner, d, act);
        if (owner != null) owner.sendSystemMessage(Component.literal("Contract " + c.id + " ended: " + reason));
        FEvents.post(new HireEvents.ContractEnded(c, reason));
        Hiring.dirty();
    }

    /** leave walks off and despawns, vanish removes at once, stay_neutral keeps the mob as a plain one. */
    private static void apply(Mob m, String mode, ServerLevel level) {
        m.getPersistentData().remove(Hiring.TAG);
        LIVE.remove(m.getUUID());
        m.setTarget(null);
        switch (mode) {
            case "vanish" -> {
                level.sendParticles(ParticleTypes.POOF, m.getX(), m.getY() + m.getBbHeight() / 2, m.getZ(), 10, 0.3, 0.3, 0.3, 0.02);
                m.discard();
            }
            case "stay_neutral", "none" -> { }
            default -> {
                long until = level.getGameTime() + 600;
                m.getPersistentData().putLong(LEAVE_TAG, until);
                LEAVING.put(m, until);
            }
        }
    }

    private static void desert(Contract c, Offer o, long now) {
        FEvents.post(new HireEvents.Deserted(c));
        ServerPlayer owner = Hiring.ownerOf(c);
        if ("hostile".equals(o.onDesert())) {
            c.hostileUntil = now + 2 * Offer.MINUTE;
            c.attackTarget = null;
            if (owner != null) {
                owner.sendSystemMessage(Component.literal("Your hirelings turned on you"));
                for (Mob m : Hiring.units(c)) {
                    if (m.level() == owner.level()) m.setTarget(owner);
                }
            }
            Hiring.dirty();
            return;
        }
        end(c, "deserted", "hireling_deserted", o.onDesert());
    }

    // ---- the contract step

    private static void tick(MinecraftServer s) {
        if (++tick % 20 != 0) return;
        HireStore st = Hiring.store();
        if (st == null) return;
        long now = s.overworld().getGameTime();
        for (Contract c : new ArrayList<>(st.contracts.values())) step(s, c, 20, now);
        Iterator<Map.Entry<Mob, Long>> it = LEAVING.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            Mob m = e.getKey();
            if (m.isRemoved()) {
                it.remove();
            } else if (m.level().getGameTime() >= e.getValue()) {
                m.discard();
                it.remove();
            } else if (m.getNavigation().isDone()) {
                Player p = m.level().getNearestPlayer(m, 48);
                Vec3 away = p == null ? m.position().add(m.getRandom().nextGaussian() * 16, 0, m.getRandom().nextGaussian() * 16)
                    : m.position().add(m.position().subtract(p.position()).normalize().scale(16));
                m.getNavigation().moveTo(away.x, away.y, away.z, 1.0);
            }
        }
        RECALLS.removeIf(r -> {
            Contract c = st.contracts.get(r.contract);
            Mob m = live(r.unit);
            ServerPlayer owner = c == null ? null : Hiring.ownerOf(c);
            boolean done = c == null || m != null || now >= r.until;
            if (m != null && owner != null) bring(m, owner);
            if (done) {
                ServerLevel l = s.getLevel(r.dim);
                if (l != null) l.setChunkForced(r.cx, r.cz, false);
            }
            return done;
        });
        SESSIONS.values().removeIf(x -> now > x.until);
    }

    static void advance(Contract c, long ticks) {
        MinecraftServer s = Hiring.server;
        if (s == null) return;
        long now = s.overworld().getGameTime();
        while (ticks > 0 && Hiring.contract(c.id) == c) {
            long dt = Math.min(ticks, Offer.MINUTE);
            step(s, c, dt, now);
            ticks -= dt;
        }
    }

    /** How much of one term is left, 0 to 1: renewals add terms, but refunds only cover what the first one cost. */
    private static double termShare(Contract c, Offer o) {
        return Math.min(1, (double) c.termLeft() / Math.max(1, o.termTicks()));
    }

    private static void step(MinecraftServer s, Contract c, long dt, long now) {
        Offer o = Hiring.offer(c.offer);
        if (o == null) {
            end(c, "removed", null, "stay_neutral");
            return;
        }
        ServerPlayer owner = Hiring.ownerOf(c);
        if (c.turned()) {
            if (now >= c.hostileUntil) end(c, "deserted", "hireling_deserted", "leave");
            return;
        }
        boolean runs = owner != null || o.worldClock();
        if (runs) c.clock += dt;
        if (owner != null && monstersOnPeaceful(owner, o)) {
            if (c.termEnd > 0) HireCosts.refund(owner, c.paid, termShare(c, o));
            end(c, "peaceful", null, "vanish");
            return;
        }
        if (c.termEnd > 0 && c.clock >= c.termEnd) {
            boolean auto = J.b(J.o(o.contract(), "renew"), "auto", false);
            if (!(auto && owner != null && Hiring.renew(owner, c))) {
                end(c, "term", "contract_done", o.onEnd());
                return;
            }
        }
        if (runs) upkeep(c, o, owner, dt);
        if (Hiring.contract(c.id) != c) return;
        if (runs && o.decayPerDay() > 0) Hiring.addLoyalty(c, -o.decayPerDay() * dt / Offer.DAY);
        if (owner != null) standing(c, o, owner, dt);
        if (c.loyalty < o.desertBelow()) {
            desert(c, o, now);
            return;
        }
        if (owner != null && dt <= 20) behave(c, o, owner);
    }

    private static boolean monstersOnPeaceful(ServerPlayer owner, Offer o) {
        return owner.level().getDifficulty() == Difficulty.PEACEFUL && Hiring.monsters(o);
    }

    /** Takes upkeep when due: from the inventory, the marked pay chest, or both. */
    private static void upkeep(Contract c, Offer o, @Nullable ServerPlayer owner, long dt) {
        long every = o.upkeepTicks();
        if (every <= 0 || c.clock < c.upkeepAt) return;
        if (c.graceEnd < 0) c.graceEnd = c.clock + o.graceTicks();
        boolean paid = FEvents.post(new HireEvents.UpkeepDue(owner, c));
        if (!paid) {
            JsonObject cost = J.o(o.upkeep(), "cost");
            List<Container> from = payFrom(c, o, owner);
            if (!from.isEmpty() && HireCosts.check(owner, o, cost, from) == null) {
                HireCosts.take(owner, o, cost, from, null);
                paid = true;
            }
        }
        if (paid) {
            c.upkeepAt += every;
            c.graceEnd = -1;
            if (o.gain("upkeep_paid") > 0) Hiring.addLoyalty(c, o.gain("upkeep_paid"));
        } else if (c.clock >= c.graceEnd) {
            c.upkeepAt += every;
            c.graceEnd = -1;
            FEvents.post(new HireEvents.UpkeepMissed(c));
            if (owner != null) owner.sendSystemMessage(Component.literal("Upkeep missed for contract " + c.id));
            if ("end".equals(J.s(o.upkeep(), "on_missed", "loyalty"))) {
                end(c, "upkeep", "contract_broken", o.onEnd());
                return;
            }
            Hiring.addLoyalty(c, -o.loss("upkeep_missed"));
        }
        Hiring.dirty();
    }

    private static List<Container> payFrom(Contract c, Offer o, @Nullable ServerPlayer owner) {
        List<Container> out = new ArrayList<>();
        String from = o.upkeepFrom();
        if (owner != null && !"pay_chest".equals(from)) out.add(owner.getInventory());
        if (!"inventory".equals(from) && !c.payChestDim.isEmpty() && Hiring.server != null) {
            for (ServerLevel l : Hiring.server.getAllLevels()) {
                if (!Hiring.dim(l).equals(c.payChestDim)) continue;
                BlockPos p = BlockPos.of(c.payChest);
                if (l.isLoaded(p) && l.getBlockEntity(p) instanceof Container box) out.add(box);
            }
        }
        return out;
    }

    /** Rank, provoke and refuses checks that need the owner online. */
    private static void standing(Contract c, Offer o, ServerPlayer owner, long dt) {
        FactionDef d = Factions.get(c.faction);
        if (d != null && !o.minRank().isEmpty() && d.rank(o.minRank()) != null) {
            boolean below = Factions.rep(owner, c.faction) < d.rank(o.minRank()).min();
            if (below && !c.rankBelow) Hiring.addLoyalty(c, -o.loss("rank_below_min"));
            c.rankBelow = below;
        }
        boolean provoking = Provoke.isProvoking(owner, c.faction);
        if (provoking && !c.provokeSeen) {
            String p = o.provoke();
            if ("desert".equals(p)) {
                Hiring.addLoyalty(c, -c.loyalty);
            } else if (!"ignore".equals(p)) {
                try {
                    Hiring.addLoyalty(c, -Double.parseDouble(p));
                } catch (NumberFormatException ignored) {
                    // unknown value: ignore
                }
            }
        }
        c.provokeSeen = provoking;
        for (var e : o.refuses().entrySet()) {
            if ("no_hire".equals(e.getValue())) continue;
            if (!nearby(c, e.getKey())) continue;
            if ("desert".equals(e.getValue())) {
                Hiring.addLoyalty(c, -c.loyalty);
            } else {
                try {
                    Hiring.addLoyalty(c, -Double.parseDouble(e.getValue()) * dt / Offer.MINUTE);
                } catch (NumberFormatException ignored) {
                    // unknown value: ignore
                }
            }
        }
    }

    private static boolean nearby(Contract c, String key) {
        for (Mob m : Hiring.units(c)) {
            for (Entity e : m.level().getEntities(m, m.getBoundingBox().inflate(16))) {
                if (e instanceof LivingEntity && Hiring.contractOf(e) != c && Hiring.matches(key, e)) return true;
            }
        }
        return false;
    }

    /** Leash to the owner, track positions for recall, and pick fights by the contract's rules. */
    private static void behave(Contract c, Offer o, ServerPlayer owner) {
        LivingEntity forced = null;
        if (c.attackTarget != null) {
            Entity t = ((ServerLevel) owner.level()).getEntity(c.attackTarget);
            if (t instanceof LivingEntity le && le.isAlive()) forced = le;
            else c.attackTarget = null;
        }
        for (Mob m : Hiring.units(c)) {
            c.lastPos.put(m.getUUID(), m.blockPosition().asLong());
            c.lastDim.put(m.getUUID(), Hiring.dim(m.level()));
            if (Hiring.FOLLOW.equals(c.order) && m.level() == owner.level() && m.distanceToSqr(owner) > 24 * 24 && m.getTarget() == null) {
                bring(m, owner);
            }
            if (forced != null && forced.level() == m.level()) {
                if (m.getTarget() != forced) m.setTarget(forced);
                continue;
            }
            if (m.getTarget() != null || Hiring.PASSIVE.equals(c.stance)) continue;
            double r = Hiring.GUARD.equals(c.order) ? Math.max(8, c.orderRadius) : 12;
            LivingEntity best = null;
            double bestD = Double.MAX_VALUE;
            for (LivingEntity le : m.level().getEntitiesOfClass(LivingEntity.class, m.getBoundingBox().inflate(r), le -> le != m && le.isAlive())) {
                if (!wanted(m, c, o, le)) continue;
                double dd = m.distanceToSqr(le);
                if (dd < bestD) {
                    bestD = dd;
                    best = le;
                }
            }
            if (best != null) m.setTarget(best);
        }
    }

    static void attack(Contract c, LivingEntity target) {
        for (Mob m : Hiring.units(c)) {
            if (m.level() == target.level()) m.setTarget(target);
        }
    }

    /** Moves the units to the owner: loaded ones at once, unloaded ones after their chunk is loaded for a moment. */
    static void recall(Contract c) {
        ServerPlayer owner = Hiring.ownerOf(c);
        MinecraftServer s = Hiring.server;
        if (owner == null || s == null) return;
        long now = s.overworld().getGameTime();
        for (UUID u : c.units) {
            Mob m = live(u);
            if (m != null) {
                bring(m, owner);
                continue;
            }
            if (!Hiring.recallUnloaded.get()) continue;
            Long pos = c.lastPos.get(u);
            String dim = c.lastDim.get(u);
            if (pos == null || dim == null) continue;
            for (ServerLevel l : s.getAllLevels()) {
                if (!Hiring.dim(l).equals(dim)) continue;
                BlockPos p = BlockPos.of(pos);
                l.setChunkForced(p.getX() >> 4, p.getZ() >> 4, true);
                RECALLS.add(new Recall(c.id, u, l.dimension(), p.getX() >> 4, p.getZ() >> 4, now + 100));
            }
        }
        if (Hiring.FOLLOW.equals(c.resume)) c.resume = "";
        c.order = Hiring.FOLLOW;
        c.orderDim = "";
    }

    /** Puts a unit beside the owner, across dimensions when needed. */
    private static void bring(Mob m, ServerPlayer owner) {
        double a = m.getRandom().nextDouble() * Math.PI * 2;
        double x = owner.getX() + Math.cos(a) * 1.5;
        double z = owner.getZ() + Math.sin(a) * 1.5;
        m.getNavigation().stop();
        if (m.level() == owner.level()) {
            m.teleportTo(x, owner.getY(), z);
        } else {
            Vec3 to = new Vec3(x, owner.getY(), z);
            m.changeDimension((ServerLevel) owner.level(), new net.minecraftforge.common.util.ITeleporter() {
                @Override
                public net.minecraft.world.level.portal.PortalInfo getPortalInfo(Entity entity, ServerLevel dest,
                    java.util.function.Function<ServerLevel, net.minecraft.world.level.portal.PortalInfo> fallback) {
                    return new net.minecraft.world.level.portal.PortalInfo(to, Vec3.ZERO, entity.getYRot(), entity.getXRot());
                }
            });
        }
    }

    // ---- targets

    /** True when the hired mob may fight this target under its contract. */
    static boolean wanted(Mob m, Contract c, Offer o, LivingEntity t) {
        if (!t.isAlive() || t == m) return false;
        if (c.turned()) return t.getUUID().equals(c.owner);
        if (t.getUUID().equals(c.owner)) return false;
        Contract tc = Hiring.contractOf(t);
        if (tc != null && tc.owner.equals(c.owner)) return false;
        ServerPlayer owner = Hiring.ownerOf(c);
        if (t instanceof Player) {
            if (!Hiring.hirePvp.get()) return false;
            return m.getLastHurtByMob() == t || owner != null && owner.getLastHurtByMob() == t;
        }
        String mode = null;
        for (var e : o.targets().entrySet()) {
            if (Hiring.matches(e.getKey(), t)) {
                mode = e.getValue();
                break;
            }
        }
        if ("ignore".equals(mode) || "defend".equals(mode)) return false;
        if (Hiring.PASSIVE.equals(c.stance)) return false;
        if (c.attackTarget != null && c.attackTarget.equals(t.getUUID())) return true;
        if (m.getLastHurtByMob() == t) return true;
        if (owner != null && (owner.getLastHurtByMob() == t || owner.getLastHurtMob() == t)) return true;
        if (t instanceof Mob tm && tm.getTarget() != null) {
            LivingEntity tt = tm.getTarget();
            if (tt == owner) return true;
            Contract ttc = Hiring.contractOf(tt);
            if (ttc != null && ttc.owner.equals(c.owner)) return true;
        }
        if (Hiring.DEFENSIVE.equals(c.stance)) return false;
        if ("attack".equals(mode)) return true;
        if (o.inheritEnemies()) {
            FactionDef d = Factions.get(c.faction);
            if (d != null) {
                for (FactionDef v : Factions.of(t)) {
                    FactionDef.Relation r = Factions.relation(d, v.id());
                    if (r != null && r.enemy()) return true;
                }
            }
        }
        if (Hiring.GUARD.equals(c.order) && t instanceof Enemy) {
            BlockPos p = c.orderPos();
            if (p != null && Hiring.dim(m.level()).equals(c.orderDim) && t.distanceToSqr(p.getX() + 0.5, p.getY(), p.getZ() + 0.5) <= c.orderRadius * c.orderRadius) {
                return true;
            }
        }
        return false;
    }

    private static void onTarget(LivingChangeTargetEvent e) {
        LivingEntity t = e.getNewTarget();
        if (t == null || !(e.getEntity() instanceof Mob m)) return;
        Contract c = Hiring.contractOf(m);
        if (c == null) {
            // Mobs of the same side as a hireling's owner leave it alone only through factions; nothing to do here.
            return;
        }
        Offer o = Hiring.offer(c.offer);
        if (o == null || !wanted(m, c, o, t)) e.setCanceled(true);
    }

    /** Friend-or-foe for Fundamentum's own goals: a hireling's side is its owner and squad. */
    static final class Hook implements FactionHook {
        @Override
        public Answer hostility(Mob self, LivingEntity other) {
            Contract c = Hiring.contractOf(self);
            if (c == null) return Answer.PASS;
            Offer o = Hiring.offer(c.offer);
            return o != null && wanted(self, c, o, other) ? Answer.YES : Answer.NO;
        }

        @Override
        public Answer alliance(Mob self, LivingEntity other) {
            Contract c = Hiring.contractOf(self);
            if (c == null) return Answer.PASS;
            if (other.getUUID().equals(c.owner)) return Answer.YES;
            Contract oc = Hiring.contractOf(other);
            return oc != null && oc.owner.equals(c.owner) ? Answer.YES : Answer.PASS;
        }
    }

    // ---- damage and death

    private static void onDamage(LivingAttackEvent e) {
        Entity src = e.getSource().getEntity();
        if (src == null) return;
        LivingEntity victim = e.getEntity();
        Contract sc = Hiring.contractOf(src);
        Contract vc = Hiring.contractOf(victim);
        if (sc != null && !sc.turned()) {
            boolean ownSide = victim.getUUID().equals(sc.owner) || vc != null && vc.owner.equals(sc.owner);
            if (ownSide) {
                e.setCanceled(true);
                return;
            }
        }
        if (vc != null && src.getUUID().equals(vc.owner)) {
            Offer o = Hiring.offer(vc.offer);
            if (o != null) Hiring.addLoyalty(vc, -o.loss("hit_by_owner"));
        }
    }

    private static void onDeath(LivingDeathEvent e) {
        LivingEntity dead = e.getEntity();
        Entity killer = e.getSource().getEntity();
        HireStore st = Hiring.store();
        if (st == null || dead.level().isClientSide()) return;
        Contract c = Hiring.contractOf(dead);
        if (c != null && dead instanceof Mob m) {
            Offer o = Hiring.offer(c.offer);
            c.units.remove(m.getUUID());
            c.lastPos.remove(m.getUUID());
            c.lastDim.remove(m.getUUID());
            LIVE.remove(m.getUUID());
            FEvents.post(new HireEvents.HirelingDied(c, m, killer));
            ServerPlayer owner = Hiring.ownerOf(c);
            FactionDef d = Factions.get(c.faction);
            if (owner != null && d != null) Factions.act(owner, d, killer == owner ? "hireling_killed" : "hireling_died");
            if (owner != null && o != null && o.refundOnDeath() > 0 && c.hiredCount > 0) {
                double left = c.termEnd > 0 ? termShare(c, o) : 1;
                HireCosts.refund(owner, c.paid, o.refundOnDeath() * left / c.hiredCount);
            }
            if (o != null && !c.units.isEmpty()) Hiring.addLoyalty(c, -o.loss("unit_died"));
            if (c.units.isEmpty()) end(c, "all_dead", null, "none");
            Hiring.dirty();
        }
        Contract kc = killer == null ? null : Hiring.contractOf(killer);
        if (kc != null) {
            Offer o = Hiring.offer(kc.offer);
            ServerPlayer owner = Hiring.ownerOf(kc);
            if (o != null && o.gain("kill_enemy") > 0) Hiring.addLoyalty(kc, o.gain("kill_enemy"));
            if (owner != null && !(dead instanceof Player)) {
                List<FactionDef> victim = Factions.of(dead);
                for (FactionDef d : Factions.all().values()) {
                    if (victim.contains(d)) {
                        Factions.act(owner, d, "hireling_kill_member");
                        continue;
                    }
                    for (FactionDef v : victim) {
                        FactionDef.Relation r = Factions.relation(d, v.id());
                        if (r != null && r.enemy()) {
                            Factions.act(owner, d, "hireling_kill_enemy");
                            break;
                        }
                    }
                }
            }
        }
        if (killer instanceof ServerPlayer p && !(dead instanceof Player)) {
            for (Contract oc : Hiring.contracts(p)) {
                if (Factions.isMember(dead, oc.faction) && Hiring.contractOf(dead) == null) {
                    Offer o = Hiring.offer(oc.offer);
                    if (o != null) Hiring.addLoyalty(oc, -o.loss("owner_kills_member"));
                }
            }
        }
        if (dead instanceof ServerPlayer p) {
            for (Contract oc : Hiring.contracts(p)) {
                Offer o = Hiring.offer(oc.offer);
                if (o != null && "leave".equals(o.ownerDeath())) end(oc, "owner_died", null, "leave");
            }
        }
    }

    // ---- owner presence

    private static void loggedOut(ServerPlayer p) {
        for (Contract c : Hiring.contracts(p)) {
            if (!Hiring.FOLLOW.equals(c.order)) continue;
            c.resume = Hiring.FOLLOW;
            c.order = Hiring.STAY;
            c.orderDim = "";
            for (Mob m : Hiring.units(c)) m.getNavigation().stop();
        }
        SESSIONS.remove(p.getUUID());
        Hiring.dirty();
    }

    private static void loggedIn(ServerPlayer p) {
        for (Contract c : Hiring.contracts(p)) {
            if (Hiring.FOLLOW.equals(c.resume)) {
                c.order = Hiring.FOLLOW;
                c.resume = "";
            }
        }
        Hiring.dirty();
    }

    private static void departing(ServerPlayer p) {
        List<Mob> list = new ArrayList<>();
        for (Contract c : Hiring.contracts(p)) {
            if (!Hiring.FOLLOW.equals(c.order)) continue;
            for (Mob m : Hiring.units(c)) {
                if (m.level() == p.level() && m.distanceToSqr(p) <= 16 * 16 && !m.isPassenger()) list.add(m);
            }
        }
        if (!list.isEmpty()) TRAVEL.put(p.getUUID(), list);
    }

    private static void arrived(ServerPlayer p) {
        List<Mob> list = TRAVEL.remove(p.getUUID());
        if (list == null) return;
        for (Mob m : list) {
            if (!m.isRemoved() && m.isAlive()) bring(m, p);
        }
    }

    // ---- clicks

    private static void onEntityClick(PlayerInteractEvent.EntityInteract e) {
        if (e.getLevel().isClientSide() || e.getHand() != InteractionHand.MAIN_HAND || !(e.getEntity() instanceof ServerPlayer p)) return;
        Entity t = e.getTarget();
        ItemStack held = p.getMainHandItem();
        JsonObject tool = held.isEmpty() ? null : Hiring.tool(FVanilla.idOf(held.getItem()));
        Contract c = Hiring.contractOf(t);
        if (c != null) {
            if (!c.owner.equals(p.getUUID())) {
                p.sendSystemMessage(Component.literal("Serves " + c.ownerName));
                done(e);
                return;
            }
            Offer o = Hiring.offer(c.offer);
            if (o != null && !held.isEmpty()) {
                double g = o.gift(FVanilla.idOf(held.getItem()));
                if (g > 0) {
                    held.shrink(1);
                    Hiring.addLoyalty(c, g);
                    p.sendSystemMessage(Component.literal("Loyalty " + Math.round(c.loyalty)));
                    done(e);
                    return;
                }
            }
            if (tool != null && J.has(tool, "order") && !"cycle".equals(J.s(tool, "order", ""))) {
                String ord = J.s(tool, "order", "");
                Hiring.order(p, c, Hiring.GUARD.equals(ord) ? Hiring.Order.guard(t.blockPosition(), J.d(tool, "radius", 8))
                    : Hiring.STAY.equals(ord) ? Hiring.Order.stay(t.blockPosition()) : Hiring.Order.of(ord));
            } else {
                String next = Hiring.FOLLOW.equals(c.order) ? Hiring.STAY : Hiring.STAY.equals(c.order) ? Hiring.GUARD : Hiring.FOLLOW;
                Hiring.order(p, c, Hiring.GUARD.equals(next) ? Hiring.Order.guard(t.blockPosition(), c.orderRadius)
                    : Hiring.STAY.equals(next) ? Hiring.Order.stay(t.blockPosition()) : Hiring.Order.follow());
            }
            p.displayClientMessage(Component.literal(c.order), true);
            done(e);
            return;
        }
        if (tool != null && J.has(tool, "order") && t instanceof LivingEntity le) {
            boolean any = false;
            for (Contract k : Hiring.contracts(p)) any |= Hiring.order(p, k, Hiring.Order.attack(le));
            if (any) {
                done(e);
                return;
            }
        }
        List<Hiring.OfferView> list = new ArrayList<>();
        for (Hiring.OfferView v : Hiring.offers(p, t, null)) {
            if (!Hiring.routeOn(v.offer().faction(), Hiring.ROUTE_RECRUITER)) continue;
            boolean named = !v.offer().anyMember() && J.strings(v.offer().recruiters().get("entities")).stream().anyMatch(k -> Hiring.matchesType(k, t.getType()));
            if (!named && !p.isShiftKeyDown()) continue;
            list.add(v);
        }
        if (list.isEmpty()) return;
        openSession(p, Hiring.ROUTE_RECRUITER, t, null, list);
        done(e);
    }

    private static void done(PlayerInteractEvent.EntityInteract e) {
        e.setCanceled(true);
        e.setCancellationResult(InteractionResult.SUCCESS);
    }

    private static void onBlockClick(PlayerInteractEvent.RightClickBlock e) {
        if (e.getLevel().isClientSide() || e.getHand() != InteractionHand.MAIN_HAND || !(e.getEntity() instanceof ServerPlayer p)) return;
        BlockPos pos = e.getPos();
        ItemStack held = p.getMainHandItem();
        JsonObject tool = held.isEmpty() ? null : Hiring.tool(FVanilla.idOf(held.getItem()));
        if (tool != null) {
            if (J.b(tool, "pay_chest", false) && p.level().getBlockEntity(pos) instanceof Container) {
                int n = Hiring.setPayChest(p, pos);
                p.displayClientMessage(Component.literal("Pay chest set for " + n + " contracts"), true);
                cancel(e);
                return;
            }
            String ord = J.s(tool, "order", "");
            if (Hiring.STAY.equals(ord) || Hiring.GUARD.equals(ord)) {
                for (Contract c : Hiring.contracts(p)) {
                    Hiring.order(p, c, Hiring.GUARD.equals(ord) ? Hiring.Order.guard(pos.above(), J.d(tool, "radius", 8)) : Hiring.Order.stay(pos.above()));
                }
                p.displayClientMessage(Component.literal(ord), true);
                cancel(e);
                return;
            }
        }
        if (p.isShiftKeyDown() && !held.isEmpty()) return;
        List<Hiring.OfferView> list = new ArrayList<>();
        for (Hiring.OfferView v : Hiring.offers(p, null, pos)) {
            if (Hiring.routeOn(v.offer().faction(), Hiring.ROUTE_BANNER)) list.add(v);
        }
        if (list.isEmpty()) return;
        openSession(p, Hiring.ROUTE_BANNER, null, pos, list);
        cancel(e);
    }

    private static void cancel(PlayerInteractEvent.RightClickBlock e) {
        e.setCanceled(true);
        e.setCancellationResult(InteractionResult.SUCCESS);
    }

    private static void onItemClick(PlayerInteractEvent.RightClickItem e) {
        if (e.getLevel().isClientSide() || e.getHand() != InteractionHand.MAIN_HAND || !(e.getEntity() instanceof ServerPlayer p)) return;
        ItemStack held = e.getItemStack();
        JsonObject tool = held.isEmpty() ? null : Hiring.tool(FVanilla.idOf(held.getItem()));
        if (tool == null) return;
        if (J.has(tool, "contract")) {
            JsonObject k = J.o(tool, "contract");
            FId offer = FId.tryOf(J.s(k, "offer", ""));
            FId faction = FId.tryOf(J.s(k, "faction", ""));
            List<Hiring.OfferView> list = new ArrayList<>();
            for (Hiring.OfferView v : Hiring.offers(p, null, null)) {
                if (offer != null && !v.offer().id().equals(offer)) continue;
                if (faction != null && !v.offer().faction().equals(faction)) continue;
                if (Hiring.routeOn(v.offer().faction(), Hiring.ROUTE_CONTRACT_ITEM)) list.add(v);
            }
            if (list.isEmpty()) return;
            openSession(p, Hiring.ROUTE_CONTRACT_ITEM, null, null, list, J.b(k, "consume", true) ? FVanilla.idOf(held.getItem()).toString() : null);
            e.setCanceled(true);
            e.setCancellationResult(InteractionResult.SUCCESS);
            return;
        }
        if ("recall".equals(J.s(tool, "order", "")) || Hiring.FOLLOW.equals(J.s(tool, "order", ""))) {
            String ord = J.s(tool, "order", "");
            for (Contract c : Hiring.contracts(p)) Hiring.order(p, c, Hiring.Order.of(ord));
            p.displayClientMessage(Component.literal(ord), true);
            e.setCanceled(true);
            e.setCancellationResult(InteractionResult.SUCCESS);
        }
    }

    /** Records what was shown so a pick in chat or on a screen hires from the same place, then shows it. */
    static void openSession(ServerPlayer p, FId route, @Nullable Entity recruiter, @Nullable BlockPos block, List<Hiring.OfferView> list) {
        openSession(p, route, recruiter, block, list, null);
    }

    /** As above; {@code contractItem} is the item that showed these offers when a hire uses one up, else null. */
    private static void openSession(ServerPlayer p, FId route, @Nullable Entity recruiter, @Nullable BlockPos block, List<Hiring.OfferView> list,
                                    @Nullable String contractItem) {
        List<FId> ids = new ArrayList<>();
        for (Hiring.OfferView v : list) ids.add(v.offer().id());
        SESSIONS.put(p.getUUID(), new Session(route, recruiter == null ? null : recruiter.getUUID(), block, ids, p.level().getGameTime() + 2400, contractItem));
        Hiring.open(p, route, recruiter, block, list);
    }

    /** Hires an offer from the player's open session (the chat link and the hire screen use this). */
    static Hiring.HireResult take(ServerPlayer p, FId offer, int choice) {
        Session s = SESSIONS.get(p.getUUID());
        if (s == null || !s.offers.contains(offer) || p.level().getGameTime() > s.until) return new Hiring.HireResult(null, "no open offer");
        Entity recruiter = s.recruiter == null ? null : ((ServerLevel) p.level()).getEntity(s.recruiter);
        if (s.recruiter != null && (recruiter == null || recruiter.distanceToSqr(p) > 8 * 8)) return new Hiring.HireResult(null, "too far");
        if (s.block != null && s.block.distSqr(p.blockPosition()) > 8 * 8) return new Hiring.HireResult(null, "too far");
        if (s.contractItem != null && HireCosts.count(List.of(p.getInventory()), s.contractItem) < 1) {
            return new Hiring.HireResult(null, "needs 1 " + s.contractItem);
        }
        Hiring.HireResult r = s.block != null ? Hiring.hireAt(p, offer, s.block, choice) : Hiring.hire(p, offer, recruiter, choice);
        if (r.ok() && s.contractItem != null) {
            ItemStack held = p.getMainHandItem();
            if (HireCosts.matches(held, s.contractItem)) held.shrink(1);
            else HireCosts.remove(List.of(p.getInventory()), s.contractItem, 1, null);
        }
        if (r.ok()) SESSIONS.remove(p.getUUID());
        return r;
    }

    /** Squads already hired that refuse to serve beside these new units desert or lose loyalty. */
    static void refusalDeserts(ServerPlayer p, Offer hired, List<Mob> units) {
        MinecraftServer s = Hiring.server;
        long now = s == null ? 0 : s.overworld().getGameTime();
        for (Contract c : Hiring.contracts(p)) {
            if (c.offer.equals(hired.id()) && c.units.contains(units.get(0).getUUID())) continue;
            Offer o = Hiring.offer(c.offer);
            if (o == null) continue;
            for (var e : o.refuses().entrySet()) {
                if (!"desert".equals(e.getValue())) continue;
                boolean hit = e.getKey().equals(hired.faction().toString()) || units.stream().anyMatch(m -> Hiring.matches(e.getKey(), m));
                if (hit) {
                    desert(c, o, now);
                    break;
                }
            }
        }
    }
}
