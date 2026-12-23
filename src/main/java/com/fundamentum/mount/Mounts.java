package com.fundamentum.mount;

import com.fundamentum.data.Unknown;
import com.fundamentum.slots.Slots;
import com.fundamentum.data.DataTable;
import com.fundamentum.data.DataTables;
import com.fundamentum.config.ConfigValue;
import com.fundamentum.config.FConfig;
import com.fundamentum.event.Events;
import com.fundamentum.event.FEvents;
import com.fundamentum.port.FId;
import com.fundamentum.port.FNet;
import com.fundamentum.port.FStreamCodec;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

/**
 * Summoned mounts, Terraria style: an item in the {@code mount} Curios slot, and the mount hotkey (default V) summons
 * its creature and seats the player on it; the hotkey again, getting off, unequipping the item, dying, changing
 * dimension or logging out puts it away. Which creature an item summons is data, in
 * {@code data/<namespace>/fundamentum/mounts/<name>.json} keyed by its "item" field (default: the file id):
 * <pre>{"item": "mymod:bat_whistle", "entity": "mymod:giant_bat", "speed": 0.3, "jump": 0.9, "flying": true,
 *  "flight_speed": 0.06, "step_height": 1.0, "health": 30, "invulnerable": true}</pre>
 * Only "entity" is required. Stats set the creature's attributes (where it has them); "flying" turns its gravity off;
 * "body" (1.15.0) is an item put in the creature's body slot, e.g. {@code "minecraft:white_harness"} for a happy ghast.
 * Mods make custom mounts by extending {@link MountEntity}; any rideable creature works too. Tamable creatures are tamed
 * to the rider, and anything that can wear a saddle is saddled. A creature the rider could not steer in vanilla (a pig
 * or strider without its stick, a llama, a dolphin) is steered by Fundamentum (1.15.0): it turns with the rider's look,
 * walks with their movement keys at its "speed", and in water or with "flying" climbs and dives where they look.
 * Summoned mounts are never saved (leftovers are removed on load) and, unless the data says otherwise, take no damage.
 * <p>
 * Since 2.1.0: a mount that can die ({@code "invulnerable": false}) leaves its item on a cooldown when it does
 * ({@code "death_cooldown"} ticks, default the {@code fundamentum:mounts} config's {@code death_cooldown_ticks}, 2400).
 * {@code "walk_on"} is a fluid tag the mount stands on and {@code "climbs"} lets it climb walls like a spider. Summoning
 * posts {@link Events.MountSummon} (cancelable) and putting it away posts {@link Events.MountDismiss} with the reason.
 * Hits by a summoned mount count as its rider's summon: {@code summon_damage} and the whip mark apply, and its kills
 * drop player loot. A mount entity that implements {@link RiderActions} hears the rider's attack key and the mount
 * ability key (default G).
 */
public final class Mounts {
    /** One mount item's definition. Stats left null keep the creature's own values. */
    public record Def(ResourceLocation entity, @Nullable Double speed, @Nullable Double jump, boolean flying, @Nullable Double flightSpeed,
                      @Nullable Double stepHeight, @Nullable Double health, boolean invulnerable, @Nullable ResourceLocation body,
                      @Nullable Integer deathCooldown, @Nullable ResourceLocation walkOn, boolean climbs) {
        public Def(ResourceLocation entity, @Nullable Double speed, @Nullable Double jump, boolean flying, @Nullable Double flightSpeed,
                   @Nullable Double stepHeight, @Nullable Double health, boolean invulnerable, @Nullable ResourceLocation body) {
            this(entity, speed, jump, flying, flightSpeed, stepHeight, health, invulnerable, body, null, null, false);
        }

        public Def(ResourceLocation entity, @Nullable Double speed, @Nullable Double jump, boolean flying, @Nullable Double flightSpeed,
                   @Nullable Double stepHeight, @Nullable Double health, boolean invulnerable) {
            this(entity, speed, jump, flying, flightSpeed, stepHeight, health, invulnerable, null);
        }

        static Def fromJson(JsonObject json) {
            return new Def(ResourceLocation.parse(json.get("entity").getAsString()), number(json, "speed"), number(json, "jump"),
                json.has("flying") && json.get("flying").getAsBoolean(), number(json, "flight_speed"), number(json, "step_height"),
                number(json, "health"), !json.has("invulnerable") || json.get("invulnerable").getAsBoolean(),
                json.has("body") ? ResourceLocation.parse(json.get("body").getAsString()) : null,
                json.has("death_cooldown") ? json.get("death_cooldown").getAsInt() : null,
                json.has("walk_on") ? ResourceLocation.parse(json.get("walk_on").getAsString().replaceFirst("^#", "")) : null,
                json.has("climbs") && json.get("climbs").getAsBoolean());
        }

        /** Ticks the item waits after this mount dies: its own "death_cooldown", else the config default. */
        public int deathCooldownTicks() {
            return deathCooldown != null ? Math.max(0, deathCooldown) : cooldownConfig();
        }

        private static @Nullable Double number(JsonObject json, String field) {
            return json.has(field) ? json.get(field).getAsDouble() : null;
        }
    }

    public static final DataTable<Def> MOUNTS = DataTables
        .register(ResourceLocation.fromNamespaceAndPath("fundamentum", "mounts"), "fundamentum/mounts", Def::fromJson)
        .keyField("item");

    /** Persistent-data key on a summoned mount: its rider's UUID. */
    private static final String OWNER = "fundamentum:mount_owner";
    private static final String INVULNERABLE = "fundamentum:mount_invulnerable";
    private static final String STEER = "fundamentum:mount_steer";
    /** Client side: ids of mounts this client's player steers through Fundamentum (see {@link SteerPayload}). */
    private static final Set<Integer> CLIENT_STEERED = ConcurrentHashMap.newKeySet();
    /** Each player's summoned mount, and the item that summoned it. */
    private static final Map<UUID, Active> ACTIVE = new ConcurrentHashMap<>();

    private static final String WALK_ON = "fundamentum:mount_walk_on";
    private static final String CLIMBS = "fundamentum:mount_climbs";
    /** Player persistent data: mount item id to the game time its death cooldown ends. */
    private static final String COOLDOWNS = "fundamentum:mount_cooldowns";
    /** Client side: walk_on and climbs of the mount this client rides (see {@link Traits}). */
    private static final Map<Integer, Traits> CLIENT_TRAITS = new ConcurrentHashMap<>();
    private static final Map<String, TagKey<Fluid>> FLUID_TAGS = new ConcurrentHashMap<>();
    public static final FId CONFIG_ID = FId.of("fundamentum", "mounts");
    public static final FId TRAITS = FId.of("fundamentum", "mount_traits");
    public static final FId RIDER_ACTION = FId.of("fundamentum", "rider_action");
    private static @Nullable ConfigValue<Integer> deathCooldownTicks;

    /** {@code gear} is what the mount came out wearing: it is part of the mount, not something to take off it. */
    private record Active(Entity mount, Item item, ItemStack stack, ServerPlayer player, List<ItemStack> gear) {}

    /** Server to the rider: mount {@code id}'s fluid tag to stand on ("" for none) and whether it climbs. */
    public record Traits(int id, String walkOn, boolean climbs) {
        public static final FStreamCodec<Traits> CODEC = FStreamCodec.composite(FStreamCodec.INT, Traits::id,
            FStreamCodec.STRING, Traits::walkOn, FStreamCodec.BOOL, Traits::climbs, Traits::new);
    }

    /** Client to server: the rider pressed attack ({@code kind} 0) or let go of the mount ability key (1). */
    public record RiderAction(int kind, int heldTicks) {
        public static final FStreamCodec<RiderAction> CODEC = FStreamCodec.composite(FStreamCodec.INT, RiderAction::kind,
            FStreamCodec.INT, RiderAction::heldTicks, RiderAction::new);
    }

    /** The default death cooldown from the {@code fundamentum:mounts} config. */
    public static int cooldownConfig() {
        return deathCooldownTicks == null ? 2400 : deathCooldownTicks.getOr(2400);
    }

    /** The UUID of a summoned mount's rider, or null for anything else. */
    public static @Nullable UUID ownerId(@Nullable Entity entity) {
        if (entity == null || !isSummoned(entity)) {
            return null;
        }
        try {
            return UUID.fromString(entity.getPersistentData().getString(OWNER));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** A summoned mount's rider on this server, or null. */
    public static @Nullable ServerPlayer owner(@Nullable Entity entity) {
        UUID id = ownerId(entity);
        Active active = id == null ? null : ACTIVE.get(id);
        if (active != null && active.mount() == entity) {
            return active.player();
        }
        return id == null || !(entity.level() instanceof ServerLevel level) ? null : level.getServer().getPlayerList().getPlayer(id);
    }

    /**
     * A damage source for a mount's own attack: the mount hits and the rider is the cause, so kills count as the rider's
     * (player loot and experience) and the summon bonuses apply.
     */
    public static DamageSource damageSource(Entity mount, @Nullable Player rider) {
        Holder<DamageType> type = mount.level().registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(DamageTypes.MOB_ATTACK);
        return new DamageSource(type, mount, rider != null ? rider : mount);
    }

    /** Ticks left on a player's death cooldown for a mount item; 0 when it can be summoned. */
    public static int cooldownLeft(Player player, Item item) {
        CompoundTag tag = player.getPersistentData().getCompound(COOLDOWNS);
        long left = tag.getLong(BuiltInRegistries.ITEM.getKey(item).toString()) - gameTime(player);
        return left > 0 ? (int) Math.min(Integer.MAX_VALUE, left) : 0;
    }

    /** Starts a mount item's death cooldown for a player (0 or less clears it). */
    public static void startCooldown(Player player, Item item, int ticks) {
        CompoundTag tag = player.getPersistentData().getCompound(COOLDOWNS);
        String key = BuiltInRegistries.ITEM.getKey(item).toString();
        if (ticks <= 0) {
            tag.remove(key);
        } else {
            tag.putLong(key, gameTime(player) + ticks);
            player.getCooldowns().addCooldown(item, ticks);
        }
        player.getPersistentData().put(COOLDOWNS, tag);
    }

    private static long gameTime(Player player) {
        return player.level() instanceof ServerLevel level ? level.getServer().overworld().getGameTime() : player.level().getGameTime();
    }

    /** True when a summoned mount stands on this fluid ("walk_on"), on either side. */
    public static boolean walksOn(Entity entity, FluidState fluid) {
        String tag;
        if (entity.level().isClientSide()) {
            Traits traits = CLIENT_TRAITS.get(entity.getId());
            tag = traits == null ? "" : traits.walkOn();
        } else {
            tag = entity.getPersistentData().getString(WALK_ON);
        }
        if (tag.isEmpty() || fluid.isEmpty()) {
            return false;
        }
        return fluid.is(FLUID_TAGS.computeIfAbsent(tag, t -> TagKey.create(Registries.FLUID, ResourceLocation.parse(t))));
    }

    /** True when a summoned mount climbs walls ("climbs"), on either side. */
    public static boolean climbs(Entity entity) {
        if (entity.level().isClientSide()) {
            Traits traits = CLIENT_TRAITS.get(entity.getId());
            return traits != null && traits.climbs();
        }
        return entity.getPersistentData().getBoolean(CLIMBS);
    }

    /** The definition for a mount item, or null when it is not one. */
    public static @Nullable Def def(ItemStack stack) {
        return stack.isEmpty() ? null : MOUNTS.get(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    /** A player's summoned mount, or null. */
    public static @Nullable Entity active(Player player) {
        Active active = ACTIVE.get(player.getUUID());
        return active == null ? null : active.mount();
    }

    /** True for a creature Fundamentum summoned as a mount. */
    public static boolean isSummoned(Entity entity) {
        return entity.getPersistentData().contains(OWNER);
    }

    /** The hotkey: put the mount away if one is out, otherwise summon it. */
    public static void toggle(ServerPlayer player) {
        if (active(player) != null) {
            dismiss(player, "key");
        } else {
            summon(player);
        }
    }

    /** Summons the mount in the player's mount slot and seats them on it; false (with a message) when there is none. */
    public static boolean summon(ServerPlayer player) {
        dismiss(player, "other");
        ItemStack stack = Slots.equipped(player, Slots.MOUNT);
        Def def = def(stack);
        if (stack.isEmpty() || def == null) {
            player.displayClientMessage(stack.isEmpty() ? Component.translatable("fundamentum.mount.none")
                : Component.translatable("fundamentum.mount.unknown", stack.getHoverName()), true);
            return false;
        }
        int wait = cooldownLeft(player, stack.getItem());
        if (wait > 0) {
            player.displayClientMessage(Component.translatable("fundamentum.mount.cooldown", stack.getHoverName(), (wait + 19) / 20), true);
            return false;
        }
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getOptional(def.entity()).orElse(null);
        ServerLevel level = player.serverLevel();
        Entity mount = type == null ? null : type.create(level);
        if (mount == null) {
            if (type == null) {
                Unknown.warn("entity", def.entity(), "mount for " + stack.getItem());
            }
            return false;
        }
        mount.moveTo(player.getX(), player.getY(), player.getZ(), player.getYRot(), 0.0F);
        mount.getPersistentData().putString(OWNER, player.getUUID().toString());
        mount.getPersistentData().putBoolean(INVULNERABLE, def.invulnerable());
        if (mount instanceof LivingEntity living) {
            set(living, Attributes.MOVEMENT_SPEED, def.speed());
            set(living, Attributes.JUMP_STRENGTH, def.jump());
            set(living, Attributes.FLYING_SPEED, def.flightSpeed());
            set(living, Attributes.STEP_HEIGHT, def.stepHeight());
            set(living, Attributes.MAX_HEALTH, def.health());
            living.setHealth(living.getMaxHealth());
        }
        if (mount instanceof AbstractHorse horse) {
            horse.setOwnerUUID(player.getUUID());
            horse.setTamed(true);
        }
        if (mount instanceof TamableAnimal tamable && !tamable.isTame()) {
            tamable.tame(player);
        }
        if (mount instanceof Mob mob) {
            // 1.21.1 has no saddle equipment slot: saddle anything Saddleable (horses, pigs, striders)
            if (mob instanceof net.minecraft.world.entity.Saddleable saddleable && saddleable.isSaddleable() && !saddleable.isSaddled()) {
                saddleable.equipSaddle(new ItemStack(Items.SADDLE), null);
            }
            if (def.body() != null) {
                BuiltInRegistries.ITEM.getOptional(def.body()).ifPresent(item -> mob.setItemSlot(EquipmentSlot.BODY, new ItemStack(item)));
            }
        }
        mount.setNoGravity(def.flying());
        if (def.walkOn() != null) {
            mount.getPersistentData().putString(WALK_ON, def.walkOn().toString());
        }
        if (def.climbs()) {
            mount.getPersistentData().putBoolean(CLIMBS, true);
        }
        if (FEvents.post(new Events.MountSummon(player, mount, def, stack))) {
            mount.discard();
            return false;
        }
        ACTIVE.put(player.getUUID(), new Active(mount, stack.getItem(), stack, player, gear(mount)));
        level.addFreshEntity(mount);
        player.startRiding(mount, true);
        // Vanilla would not let the rider steer this one (no stick, no saddle slot, a dolphin): Fundamentum steers it.
        if (mount instanceof Mob && mount.getControllingPassenger() != player) {
            mount.getPersistentData().putBoolean(STEER, true);
            com.fundamentum.port.FNet.send(player, new SteerPayload(mount.getId(), true));
        }
        if (def.walkOn() != null || def.climbs()) {
            FNet.toPlayer(player, new Traits(mount.getId(), def.walkOn() == null ? "" : def.walkOn().toString(), def.climbs()));
        }
        poof(mount);
        return true;
    }

    /** True for a summoned mount Fundamentum steers for its rider (on either side). */
    public static boolean steers(Entity entity) {
        return entity.level().isClientSide() ? CLIENT_STEERED.contains(entity.getId()) : entity.getPersistentData().getBoolean(STEER);
    }

    /**
     * One tick of a steered mount's movement, in place of vanilla's ridden travel: it faces where the rider looks, walks
     * with their keys (backwards and sideways slower) at its movement speed, and in water or with no gravity climbs and
     * dives with their pitch.
     */
    public static void steerTravel(LivingEntity mount, Player rider) {
        float yaw = rider.getYRot();
        mount.setYRot(yaw);
        mount.yRotO = yaw;
        mount.setXRot(0.0F);
        mount.yBodyRot = yaw;
        mount.yHeadRot = yaw;
        float forward = rider.zza < 0.0F ? rider.zza * 0.25F : rider.zza;
        float strafe = rider.xxa * 0.5F;
        double up = 0.0;
        if (mount.isInWater() || mount.isNoGravity()) {
            float pitch = rider.getXRot() * Mth.DEG_TO_RAD;
            up = -Mth.sin(pitch) * forward;
            forward *= Mth.cos(pitch);
        }
        if (mount.isControlledByLocalInstance()) {
            mount.setSpeed((float) mount.getAttributeValue(Attributes.MOVEMENT_SPEED));
            mount.travel(new Vec3(strafe, up, forward));
        } else {
            mount.setDeltaMovement(Vec3.ZERO);
        }
    }

    /** Puts a player's mount away, if they have one out. */
    public static void dismiss(Player player) {
        dismiss(player, "other");
    }

    /**
     * Puts a player's mount away, if they have one out, and posts {@link Events.MountDismiss} with {@code reason}
     * ({@code key}, {@code rider_off}, {@code died}, {@code item_gone}, {@code rider_died}, {@code logout},
     * {@code dimension} or {@code other}).
     */
    public static void dismiss(Player player, String reason) {
        Active active = ACTIVE.remove(player.getUUID());
        if (active == null) {
            return;
        }
        if (player instanceof ServerPlayer sp) {
            if (active.mount().getPersistentData().getBoolean(STEER)) {
                com.fundamentum.port.FNet.send(sp, new SteerPayload(active.mount().getId(), false));
            }
            if (active.mount().getPersistentData().contains(WALK_ON) || active.mount().getPersistentData().getBoolean(CLIMBS)) {
                FNet.toPlayer(sp, new Traits(active.mount().getId(), "", false));
            }
            FEvents.post(new Events.MountDismiss(sp, active.mount(), reason, active.stack()));
        }
        returnArmor(active);
        if (!active.mount().isRemoved()) {
            poof(active.mount());
            active.mount().ejectPassengers();
            active.mount().discard();
        }
    }

    /** The very stacks a freshly summoned mount wears: its saddle and body item. */
    private static List<ItemStack> gear(Entity mount) {
        List<ItemStack> gear = new ArrayList<>();
        if (mount instanceof AbstractHorse horse) {
            gear.add(horse.getSlot(400).get()); // the saddle; this Minecraft version has no equipment slot for it
        }
        gear.add(bodyItem(mount));
        gear.removeIf(ItemStack::isEmpty);
        return gear;
    }

    private static ItemStack bodyItem(Entity mount) {
        return mount instanceof Mob mob ? mob.getItemBySlot(EquipmentSlot.BODY) : ItemStack.EMPTY;
    }

    /** True for a stack some summoned mount came out wearing. */
    private static boolean isGear(ItemStack stack) {
        if (!stack.isEmpty()) {
            for (Active active : ACTIVE.values()) {
                for (ItemStack worn : active.gear()) {
                    if (worn == stack) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Gives back armour the rider put on the mount; what it came out wearing goes away with it. */
    private static void returnArmor(Active active) {
        ItemStack worn = bodyItem(active.mount());
        if (worn.isEmpty() || active.gear().stream().anyMatch(s -> s == worn)) {
            return;
        }
        ItemStack back = worn.copy();
        worn.setCount(0);
        if (!active.player().getInventory().add(back)) {
            active.player().drop(back, false);
        }
    }

    /** A summoned mount's inventory screen shows its own saddle and armour but does not hand them out. */
    private static void lockGear(PlayerContainerEvent.Open event) {
        if (ACTIVE.isEmpty()) {
            return;
        }
        List<Slot> slots = event.getContainer().slots;
        for (int i = 0; i < slots.size(); i++) {
            Slot slot = slots.get(i);
            if (isGear(slot.getItem())) {
                slots.set(i, new GearSlot(slot));
            }
        }
    }

    /** A slot that shows what is in {@code slot} and lets nothing in or out. */
    private static final class GearSlot extends Slot {
        private final Slot slot;

        private GearSlot(Slot slot) {
            super(slot.container, slot.getContainerSlot(), slot.x, slot.y);
            this.slot = slot;
            this.index = slot.index;
        }

        @Override
        public ItemStack getItem() {
            return slot.getItem();
        }

        @Override
        public boolean isActive() {
            return slot.isActive();
        }

        @Override
        public boolean mayPickup(Player player) {
            return false;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return false;
        }
    }

    private static void set(LivingEntity entity, Holder<Attribute> attribute, @Nullable Double value) {
        AttributeInstance instance = value == null ? null : entity.getAttribute(attribute);
        if (instance != null) {
            instance.setBaseValue(value);
        }
    }

    private static void poof(Entity mount) {
        if (mount.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.POOF, mount.getX(), mount.getY() + mount.getBbHeight() / 2, mount.getZ(), 12,
                mount.getBbWidth() / 2, mount.getBbHeight() / 3, mount.getBbWidth() / 2, 0.02);
        }
    }

    public static void init(IEventBus modBus) {
        modBus.addListener(Mounts::payloads);
        if (deathCooldownTicks == null) {
            deathCooldownTicks = FConfig.create(CONFIG_ID).integer("death_cooldown_ticks", 2400, 0, 1_000_000);
        }
        FNet.register(TRAITS, Traits.class, Traits.CODEC, FNet.Side.TO_CLIENT, (msg, ctx) -> {
            if (msg.walkOn().isEmpty() && !msg.climbs()) {
                CLIENT_TRAITS.remove(msg.id());
            } else {
                CLIENT_TRAITS.put(msg.id(), msg);
            }
        });
        FNet.register(RIDER_ACTION, RiderAction.class, RiderAction.CODEC, FNet.Side.TO_SERVER, (msg, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player && player.isAlive() && player.getVehicle() instanceof RiderActions actions) {
                if (msg.kind() == 0) {
                    actions.riderAttack(player);
                } else if (msg.kind() == 1) {
                    actions.riderAbility(player, Mth.clamp(msg.heldTicks(), 0, 72000));
                }
            }
        });
        NeoForge.EVENT_BUS.addListener(Mounts::tick);
        NeoForge.EVENT_BUS.addListener(Mounts::lockGear);
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> dismiss(e.getEntity(), "logout"));
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerChangedDimensionEvent e) -> dismiss(e.getEntity(), "dimension"));
        NeoForge.EVENT_BUS.addListener((LivingDeathEvent e) -> {
            if (e.getEntity() instanceof Player player) {
                dismiss(player, "rider_died");
            } else if (isSummoned(e.getEntity())) {
                mountDied(e.getEntity());
            }
        });
        NeoForge.EVENT_BUS.addListener((LivingIncomingDamageEvent e) -> {
            if (e.getEntity().getPersistentData().getBoolean(INVULNERABLE)) {
                e.setCanceled(true);
            }
        });
        // A summoned mount loaded from disk (a horse after a crash, say) belongs to no one: remove it.
        NeoForge.EVENT_BUS.addListener((EntityJoinLevelEvent e) -> {
            if (!e.getLevel().isClientSide() && isSummoned(e.getEntity()) && ACTIVE.values().stream().noneMatch(a -> a.mount() == e.getEntity())) {
                e.setCanceled(true);
            }
        });
    }

    /** A summoned mount died: its item goes on the death cooldown and the mount is put away. */
    private static void mountDied(Entity mount) {
        for (Map.Entry<UUID, Active> entry : ACTIVE.entrySet()) {
            if (entry.getValue().mount() == mount) {
                ServerPlayer player = entry.getValue().player();
                Def def = def(entry.getValue().stack());
                startCooldown(player, entry.getValue().item(), def != null ? def.deathCooldownTicks() : cooldownConfig());
                dismiss(player, "died");
                return;
            }
        }
    }

    /** Puts the mount away once its rider is off it, it died, or the item left the mount slot. */
    private static void tick(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            Active active = ACTIVE.get(player.getUUID());
            if (active == null) {
                return;
            }
            if (!active.mount().isAlive()) {
                dismiss(player, "died");
            } else if (player.getVehicle() != active.mount()) {
                dismiss(player, "rider_off");
            } else if (player.tickCount % 10 == 0 && !Slots.equipped(player, Slots.MOUNT).is(active.item())) {
                dismiss(player, "item_gone");
            }
        }
    }

    private static void payloads(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(TogglePayload.TYPE, TogglePayload.STREAM_CODEC, TogglePayload::handle)
            .playToClient(SteerPayload.TYPE, SteerPayload.STREAM_CODEC, SteerPayload::handle);
    }

    /** Server to the rider: Fundamentum steers mount {@code id} for you (or no longer). */
    public record SteerPayload(int id, boolean on) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<SteerPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath("fundamentum", "steer_mount"));
        public static final StreamCodec<ByteBuf, SteerPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, SteerPayload::id, ByteBufCodecs.BOOL, SteerPayload::on, SteerPayload::new);

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        static void handle(SteerPayload payload, IPayloadContext context) {
            if (payload.on()) {
                CLIENT_STEERED.add(payload.id());
            } else {
                CLIENT_STEERED.remove(payload.id());
            }
        }
    }

    /** Client side: forget steered mounts when leaving a world. */
    static void clearClient() {
        CLIENT_STEERED.clear();
        CLIENT_TRAITS.clear();
    }

    /** Client to server: the mount hotkey was pressed. */
    public record TogglePayload() implements CustomPacketPayload {
        public static final TogglePayload INSTANCE = new TogglePayload();
        public static final CustomPacketPayload.Type<TogglePayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath("fundamentum", "toggle_mount"));
        public static final StreamCodec<ByteBuf, TogglePayload> STREAM_CODEC = StreamCodec.unit(INSTANCE);

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        static void handle(TogglePayload payload, IPayloadContext context) {
            if (context.player() instanceof ServerPlayer player && player.isAlive() && !player.isSpectator()) {
                toggle(player);
            }
        }
    }

    private Mounts() {}
}
