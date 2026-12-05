package com.fundamentum.covtest;

import com.fundamentum.biome.BiomeSlicesConfig;
import com.fundamentum.biome.SlicedSurfaceRules;
import com.fundamentum.creature.CreatureTypes;
import com.fundamentum.damage.Elements;
import com.fundamentum.damage.SharedDamage;
import com.fundamentum.data.StatPatch;
import com.fundamentum.mobgoal.MobGoalType;
import com.fundamentum.mobgoal.MobGoals;
import com.fundamentum.mount.MountEntity;
import com.fundamentum.music.JukeboxProgress;
import com.fundamentum.port.FId;
import com.fundamentum.portal.PortalRecipe;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.JukeboxSong;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.item.crafting.SingleRecipeInput;

/** Batch three of the cover checks: shared damage, elements, stat patches, creature types, mob goals, portals, jukeboxes, biome slices, mounts. */
final class CovMore {
    private CovMore() { }

    private static void check(boolean ok, String what) {
        CovSelfTest.check(ok, what);
    }

    private static boolean near(double a, double b) {
        return Math.abs(a - b) < 1.0E-4;
    }

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    private static <T extends Entity> T make(EntityType<T> type, ServerLevel level) {
        return type.create(level, EntitySpawnReason.COMMAND);
    }

    private static TagKey<DamageType> damageTag(String id) {
        return TagKey.create(Registries.DAMAGE_TYPE, Identifier.parse(id));
    }

    // ---- damage ----

    private static boolean classified;

    static void damage(ServerLevel level) {
        check(SharedDamage.FIRE.identifier().toString().equals("fundamentum:fire") && SharedDamage.BULLET.identifier().toString().equals("fundamentum:bullet")
            && SharedDamage.of(Elements.HOLY).equals(SharedDamage.HOLY) && SharedDamage.of(Elements.SOUL_FIRE).equals(SharedDamage.SOUL_FIRE),
            "shared damage: the keys are fundamentum ids and of(element) gives the element's own type");

        DamageSource fire = SharedDamage.source(level, SharedDamage.FIRE);
        check(fire.is(DamageTypeTags.IS_FIRE) && fire.is(damageTag("fundamentum:class/mage")) && fire.getEntity() == null && fire.getDirectEntity() == null,
            "shared damage: fire is in #is_fire and #class/mage, with no one behind it");
        check(SharedDamage.source(level, SharedDamage.ICE).is(DamageTypeTags.IS_FREEZING)
            && SharedDamage.source(level, SharedDamage.ELECTRIC).is(DamageTypeTags.IS_LIGHTNING),
            "shared damage: ice is freezing and electric is lightning");
        DamageSource bullet = SharedDamage.source(level, SharedDamage.BULLET);
        check(bullet.is(DamageTypeTags.IS_PROJECTILE) && bullet.is(damageTag("fundamentum:class/marksman")) && !bullet.is(damageTag("fundamentum:class/mage")),
            "shared damage: a bullet is a marksman projectile, not mage damage");

        Mob zombie = make(EntityTypes.ZOMBIE, level);
        Mob pig = make(EntityTypes.PIG, level);
        DamageSource touch = SharedDamage.source(level, SharedDamage.HOLY, zombie);
        DamageSource shot = SharedDamage.source(level, SharedDamage.HOLY, pig, zombie);
        check(touch.getEntity() == zombie && touch.getDirectEntity() == zombie && shot.getDirectEntity() == pig && shot.getEntity() == zombie,
            "shared damage: the attacker and direct entity land where they should");

        check(Elements.of(fire).contains(Elements.FIRE) && !Elements.of(fire).contains(Elements.ICE)
            && Elements.of(SharedDamage.source(level, SharedDamage.SOUL_FIRE)).contains(Elements.FIRE),
            "elements: a fire hit is fire, a soul fire hit is fire too");
        check(Elements.of(level.damageSources().generic()).isEmpty(), "elements: a plain hit has no element");
        check(Elements.FIRE.nameKey().equals("element.fundamentum.element.fire") && Elements.FIRE.color() == -1 && !Elements.FIRE.fromData()
            && Elements.get(Identifier.parse("fundamentum:fire")) == Elements.FIRE && Elements.get(Identifier.parse("covtest:none")) == null,
            "elements: a code element's name key, colour and lookup");
        check(Elements.SOUL_FIRE.parent() == Elements.FIRE && Elements.SOUL_FIRE.isA(Elements.FIRE) && !Elements.FIRE.isA(Elements.SOUL_FIRE),
            "elements: soul fire is a variant of fire, not the other way round");

        Elements.Element spark = Elements.variant(Identifier.parse("covtest:spark"), Elements.ELECTRIC, Elements.ELECTRIC.damage(), Elements.ELECTRIC.resistance());
        check(Elements.get(spark.id()) == spark && spark.parent() == Elements.ELECTRIC && spark.isA(Elements.ELECTRIC)
            && spark.damageTypes().location().toString().equals("covtest:element/spark") && spark.weapons().location().toString().equals("covtest:element/spark"),
            "elements: a variant added in code gets its own tags and its parent");

        check(near(Elements.multiplier(null, pig, fire), 1.0), "elements: no resistance, no change");
        pig.getAttribute(Elements.FIRE.resistance()).setBaseValue(0.25);
        check(near(Elements.multiplier(null, pig, fire), 0.75), "elements: 25% fire resistance takes a quarter off (" + Elements.multiplier(null, pig, fire) + ")");
        zombie.getAttribute(Elements.FIRE.damage()).setBaseValue(2.0);
        DamageSource zFire = SharedDamage.source(level, SharedDamage.FIRE, zombie);
        check(near(Elements.multiplier(zombie, pig, zFire), 1.5), "elements: double fire damage against 25% resistance is 1.5 (" + Elements.multiplier(zombie, pig, zFire) + ")");
        check(near(Elements.multiplier(zombie, pig, SharedDamage.source(level, SharedDamage.ICE, zombie)), 1.0), "elements: fire stats leave an ice hit alone");

        Elements.registerClassifier((element, source) -> classified && element == Elements.EARTH && source.is(net.minecraft.world.damagesource.DamageTypes.GENERIC));
        DamageSource generic = level.damageSources().generic();
        boolean before = Elements.EARTH.matches(generic);
        classified = true;
        boolean during = Elements.EARTH.matches(generic) && Elements.of(generic).contains(Elements.EARTH);
        classified = false;
        check(!before && during && !Elements.EARTH.matches(generic), "elements: a classifier from code makes more hits count as an element");
        zombie.discard();
        pig.discard();
    }

    // ---- stat patches ----

    static void statPatch() {
        JsonObject stats = json("{\"damage\": 8, \"magazine\": 6, \"fire_mode\": \"single\", \"spread\": 1.5}");
        JsonObject tier = json("{\"damage\": {\"multiply\": 1.25}, \"magazine\": {\"add\": 4}, \"fire_mode\": \"burst\"}");
        JsonObject out = StatPatch.apply(stats, tier);
        check(out.get("damage").getAsDouble() == 10.0 && out.get("magazine").getAsJsonPrimitive().toString().equals("10") && "burst".equals(out.get("fire_mode").getAsString())
            && out.get("spread").getAsDouble() == 1.5, "stat patch: multiply, add and a plain value apply (" + out + ")");
        check(stats.get("damage").getAsInt() == 8 && stats.get("magazine").getAsInt() == 6, "stat patch: the stats passed in are not changed");

        JsonObject clamp = StatPatch.apply(stats, json("{\"damage\": {\"add\": 100, \"max\": 20}, \"spread\": {\"multiply\": 0, \"min\": 0.5}, \"range\": {\"add\": 3}}"));
        check(clamp.get("damage").getAsInt() == 20 && clamp.get("spread").getAsDouble() == 0.5 && clamp.get("range").getAsInt() == 3,
            "stat patch: max and min clamp, a missing stat counts as 0 (" + clamp + ")");

        JsonObject order = StatPatch.apply(stats, json("{\"damage\": {\"set\": 2, \"add\": 1, \"multiply\": 3}}"), json("{\"damage\": {\"add\": 1}}"));
        check(order.get("damage").getAsInt() == 10, "stat patch: set, add, multiply run in order and patches stack (" + order.get("damage") + ")");

        JsonObject objects = StatPatch.apply(stats, json("{\"ammo\": {\"set\": {\"id\": \"minecraft:arrow\"}}, \"extra\": {\"note\": \"kept\"}, \"empty\": {}}"));
        check(objects.getAsJsonObject("ammo").get("id").getAsString().equals("minecraft:arrow") && objects.getAsJsonObject("extra").get("note").getAsString().equals("kept")
            && objects.getAsJsonObject("empty").size() == 0, "stat patch: a non-number set and an object that is not steps are copied as they are");
        JsonObject frac = StatPatch.apply(stats, json("{\"damage\": {\"multiply\": 0.3}}"));
        check(frac.get("damage").getAsJsonPrimitive().toString().contains("."), "stat patch: a fractional result stays a decimal (" + frac.get("damage") + ")");
    }

    // ---- creature types ----

    static void creatures(ServerLevel level, ServerPlayer p) {
        check(CreatureTypes.type("undead").location().toString().equals("fundamentum:creature/undead")
            && CreatureTypes.type("mymod:spirit").location().toString().equals("mymod:creature/spirit"),
            "creature types: a plain name is a fundamentum type, a full id keeps its namespace");
        Mob zombie = make(EntityTypes.ZOMBIE, level);
        Mob spider = make(EntityTypes.SPIDER, level);
        Mob pig = make(EntityTypes.PIG, level);
        check(CreatureTypes.is(zombie, "undead") && CreatureTypes.is(spider, "arthropod") && !CreatureTypes.is(pig, "undead"),
            "creature types: zombies are undead and spiders arthropods, pigs are neither");
        check(CreatureTypes.DAMAGE_RULES.entries().size() >= 2, "creature types: the test's damage rules load (" + CreatureTypes.DAMAGE_RULES.entries().keySet() + ")");
        DamageSource holy = SharedDamage.source(level, SharedDamage.HOLY);
        check(near(CreatureTypes.multiplier(zombie, holy), 1.5) && near(CreatureTypes.multiplier(zombie, SharedDamage.source(level, SharedDamage.FIRE)), 1.0)
            && near(CreatureTypes.multiplier(pig, holy), 1.0), "creature types: the undead rule scales only holy hits on undead (" + CreatureTypes.multiplier(zombie, holy) + ")");
        ItemStack held = p.getMainHandItem().copy();
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
        double withStick = CreatureTypes.multiplier(spider, p.damageSources().playerAttack(p));
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.FEATHER));
        double withFeather = CreatureTypes.multiplier(spider, p.damageSources().playerAttack(p));
        p.setItemInHand(InteractionHand.MAIN_HAND, held);
        check(near(withStick, 2.0) && near(withFeather, 1.0), "creature types: a weapon rule needs the weapon in its tag (" + withStick + ", " + withFeather + ")");
        zombie.discard();
        spider.discard();
        pig.discard();
    }

    // ---- mob goals ----

    private static Mob shooterMob;
    private static boolean shooterOn;
    private static final int[] asked = new int[2];

    static void mobGoals(ServerLevel level) {
        FId id = FId.of("covtest", "cov_target");
        MobGoals.register(id, true, (mob, params) -> null);
        MobGoalType type = MobGoals.type(id);
        check(type != null && type.target() && MobGoals.types().contains(id) && type.factory().create(null, null) == null,
            "mob goals: a target goal type registered from code keeps its flag and factory");

        Mob zombie = make(EntityTypes.ZOMBIE, level);
        Mob pig = make(EntityTypes.PIG, level);
        shooterMob = zombie;
        MobGoals.addShooter((mob, target, ammo, power) -> {
            if (mob != shooterMob) return false;
            asked[0]++;
            return false;
        });
        MobGoals.addShooter((mob, target, ammo, power) -> {
            if (mob != shooterMob) return false;
            asked[1]++;
            return shooterOn;
        });
        boolean none = MobGoals.fire(zombie, pig, new ItemStack(Items.ARROW), 1.0F);
        check(!none && asked[0] == 1 && asked[1] == 1, "mob goals: every shooter that declines is asked, and a mob with no ranged attack fires nothing");
        shooterOn = true;
        boolean fired = MobGoals.fire(zombie, pig, new ItemStack(Items.ARROW), 1.0F);
        check(fired && asked[1] == 2 && asked[0] == 1, "mob goals: the newest shooter is asked first and stops the others when it fires");
        shooterOn = false;
        shooterMob = null;
        zombie.discard();
        pig.discard();
    }

    // ---- portal recipes ----

    static void portal(MinecraftServer server) {
        RegistryOps<com.google.gson.JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, server.registryAccess());
        PortalRecipe keep = PortalRecipe.MAP_CODEC.codec().parse(ops, json("{\"ingredient\": \"minecraft:iron_ingot\", \"portal\": \"minecraft:nether_portal\","
            + " \"dimension\": \"minecraft:the_nether\", \"result\": {\"id\": \"minecraft:gold_ingot\", \"count\": 2}, \"keep_components\": true}")).getOrThrow();
        check(keep.keepComponents() && keep.dimension().orElseThrow().equals(Level.NETHER)
            && keep.portal().orElseThrow().stream().anyMatch(h -> h.value() == Blocks.NETHER_PORTAL),
            "portal recipe: the codec reads portal, dimension and keep_components");
        PortalRecipe plain = PortalRecipe.MAP_CODEC.codec().parse(ops, json("{\"ingredient\": \"minecraft:iron_ingot\", \"result\": {\"id\": \"minecraft:gold_ingot\"}}")).getOrThrow();
        check(!plain.keepComponents() && plain.portal().isEmpty() && plain.dimension().isEmpty(), "portal recipe: portal and dimension are optional, keep_components defaults to off");

        ItemStack thrown = new ItemStack(Items.IRON_INGOT);
        thrown.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal("Named"));
        check(keep.matches(new SingleRecipeInput(thrown), server.overworld()) && !keep.matches(new SingleRecipeInput(new ItemStack(Items.STICK)), server.overworld()),
            "portal recipe: it matches its ingredient only");
        ItemStack kept = keep.craft(thrown, 3);
        ItemStack fresh = plain.craft(thrown, 3);
        check(kept.is(Items.GOLD_INGOT) && kept.getCount() == 3 && "Named".equals(kept.getHoverName().getString()),
            "portal recipe: keep_components carries the name over (" + kept + ")");
        check(fresh.is(Items.GOLD_INGOT) && fresh.getCount() == 3 && !fresh.has(net.minecraft.core.component.DataComponents.CUSTOM_NAME),
            "portal recipe: without keep_components the result is a fresh item");
    }

    // ---- jukebox ----

    static void jukebox(MinecraftServer server, ServerLevel level, BlockPos at) {
        check(JukeboxProgress.clock(72).equals("1:12") && JukeboxProgress.clock(3725).equals("1:02:05") && JukeboxProgress.clock(-3).equals("0:00")
            && JukeboxProgress.timeText(72, 185).equals("1:12 / 3:05") && JukeboxProgress.timeText(400, 185).equals("3:05 / 3:05"),
            "jukebox: clock and time text format and clamp");
        Optional<Holder<JukeboxSong>> cat = JukeboxProgress.song(server.registryAccess(), new ItemStack(Items.MUSIC_DISC_CAT));
        check(cat.isPresent() && JukeboxProgress.song(server.registryAccess(), new ItemStack(Items.STICK)).isEmpty(), "jukebox: a disc has a song and a stick has none");
        if (cat.isEmpty()) return;
        JukeboxProgress.Track half = new JukeboxProgress.Track(at, cat.get(), cat.get().value().lengthInTicks() / 2.0);
        JukeboxProgress.Track over = new JukeboxProgress.Track(at, cat.get(), cat.get().value().lengthInTicks() + 100.0);
        check(Math.abs(half.progress() - 0.5F) < 0.01F && !half.finished() && over.progress() == 1.0F && over.finished()
            && near(over.elapsedSeconds(), over.lengthTicks() / 20.0) && near(half.hearingRange(), 64.0),
            "jukebox: track progress, finish and hearing range (" + half.progress() + ", " + half.hearingRange() + ")");
        check(half.name().getString().contains("cat"), "jukebox: the track is named after its disc (" + half.name().getString() + ")");

        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), server.registryAccess());
        JukeboxProgress.TRACK_STREAM_CODEC.encode(buf, half);
        JukeboxProgress.Track back = JukeboxProgress.TRACK_STREAM_CODEC.decode(buf);
        check(back.pos().equals(at) && back.song().value().equals(cat.get().value()) && back.elapsedTicks() == half.elapsedTicks(),
            "jukebox: a track survives its stream codec");

        BlockPos box = at.offset(4, 0, -4);
        level.setBlockAndUpdate(box, Blocks.JUKEBOX.defaultBlockState());
        JukeboxBlockEntity jukebox = (JukeboxBlockEntity) level.getBlockEntity(box);
        check(jukebox != null && JukeboxProgress.of(jukebox).isEmpty(), "jukebox: an empty jukebox plays nothing");
        if (jukebox == null) return;
        jukebox.setTheItem(new ItemStack(Items.MUSIC_DISC_CAT));
        Optional<JukeboxProgress.Track> live = JukeboxProgress.of(jukebox);
        check(live.isPresent() && live.get().pos().equals(box) && live.get().song().value().equals(cat.get().value()) && live.get().elapsedTicks() < 5,
            "jukebox: a jukebox playing cat reports its track (" + live + ")");
        jukebox.setTheItem(ItemStack.EMPTY);
        level.setBlockAndUpdate(box, Blocks.AIR.defaultBlockState());
    }

    // ---- biome slices ----

    static void biomes(MinecraftServer server) {
        check(BiomeSlicesConfig.SPEC.isLoaded() && BiomeSlicesConfig.ENABLED.get() && BiomeSlicesConfig.DISABLED.get().isEmpty()
            && BiomeSlicesConfig.TERRABLENDER_WEIGHT.get() == 10, "biome slices: the config loads with slices on, none left out and weight 10");
        boolean mixed = server.overworld().getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator noise
            && (Object) noise.generatorSettings().value() instanceof SlicedSurfaceRules;
        check(mixed, "biome slices: the overworld's noise settings take prepended surface rules");
    }

    // ---- mounts ----

    @SuppressWarnings({"unchecked", "rawtypes"})
    static void mount(ServerLevel level, ServerPlayer p, BlockPos at) {
        AttributeSupplier attrs = MountEntity.createAttributes().build();
        check(attrs.getBaseValue(Attributes.MAX_HEALTH) == 20.0 && attrs.getBaseValue(Attributes.MOVEMENT_SPEED) == 0.25
            && attrs.getBaseValue(Attributes.JUMP_STRENGTH) == 0.7 && attrs.getBaseValue(Attributes.FLYING_SPEED) == 0.05
            && attrs.getBaseValue(Attributes.STEP_HEIGHT) == 1.0, "mount entity: the default attributes");

        // Fundamentum registers no mount type of its own, so borrow the horse's (it has every attribute a mount reads).
        MountEntity mount = new MountEntity((EntityType) EntityTypes.HORSE, level);
        mount.snapTo(at.getX() + 6.5, at.getY(), at.getZ() + 0.5, 0.0F, 0.0F);
        level.addFreshEntity(mount);
        check(!mount.shouldBeSaved() && !mount.removeWhenFarAway(10000) && !mount.causeFallDamage(20, 1.0F, level.damageSources().fall())
            && !mount.isFlying() && mount.canJump(), "mount entity: never saved, never despawns, no fall damage, walks and jumps");
        mount.setNoGravity(true);
        check(mount.isFlying() && !mount.canJump(), "mount entity: no gravity makes it fly, and fliers don't jump");
        mount.setNoGravity(false);

        Mob pig = make(EntityTypes.PIG, level);
        pig.snapTo(mount.getX(), mount.getY(), mount.getZ(), 0.0F, 0.0F);
        level.addFreshEntity(pig);
        Mob pig2 = make(EntityTypes.PIG, level);
        pig2.snapTo(mount.getX(), mount.getY(), mount.getZ(), 0.0F, 0.0F);
        level.addFreshEntity(pig2);
        // Not forced: a forced ride skips canAddPassenger.
        boolean first = pig.startRiding(mount, false, false);
        boolean second = pig2.startRiding(mount, false, false);
        check(first && !second && mount.getPassengers().size() == 1, "mount entity: it carries one rider (" + first + ", " + second + ")");
        check(mount.getControllingPassenger() == null, "mount entity: a creature rider doesn't steer it");
        pig.stopRiding();
        pig.discard();
        pig2.discard();
        mount.discard();
    }
}
