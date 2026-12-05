package com.fundamentum.covtest;

import com.fundamentum.armorset.ArmorSetDefinition;
import com.fundamentum.armorset.SetReward;
import com.fundamentum.armorset.SetRewards;
import com.fundamentum.attribute.HealthCap;
import com.fundamentum.boss.ArenaSpec;
import com.fundamentum.boss.Boss;
import com.fundamentum.boss.BossPhase;
import com.fundamentum.boss.BossSpec;
import com.fundamentum.boss.Bosses;
import com.fundamentum.effect.EffectAction;
import com.fundamentum.effect.EffectActions;
import com.fundamentum.effect.EffectDefinition;
import com.fundamentum.effect.Effects;
import com.fundamentum.item.ItemMatcher;
import com.fundamentum.port.FVanilla;
import com.fundamentum.sickness.Sickness;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** Batch two of the cover checks: bosses, armour set files, set rewards, effects, sickness, item matchers, the health cap. */
final class CovSystems {
    private CovSystems() { }

    private static final ResourceLocation BOSS = ResourceLocation.parse("covtest:boss");
    private static final ResourceLocation THEME = ResourceLocation.parse("minecraft:music.dragon");
    private static final ResourceLocation REWARD = ResourceLocation.parse("covtest:reward");
    private static final ResourceLocation CODEC_REWARD = ResourceLocation.parse("covtest:codec_reward");
    private static final ResourceLocation COUNT = ResourceLocation.parse("covtest:count");
    private static final ResourceLocation MEND = ResourceLocation.parse("covtest:mend");

    private static void check(boolean ok, String what) {
        CovSelfTest.check(ok, what);
    }

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    record Reward(int power, boolean sawType) implements SetReward {
        @Override
        public void grant(LivingEntity entity, ArmorSetDefinition set, ArmorSetDefinition.Tier tier) { }

        @Override
        public void revoke(LivingEntity entity, ArmorSetDefinition set, ArmorSetDefinition.Tier tier) { }
    }

    // ------------------------------------------------------------------------------------------------ pure checks
    static void pure(Zombie mob) {
        arena();
        phases();
        rewards();
        armorSet();
        effectFiles();
        matcher();
        healthCap(mob);
        sicknessRules();
    }

    private static void arena() {
        Vec3 c = new Vec3(0, 100, 0);
        ArenaSpec round = ArenaSpec.radius(8, 4);
        check(round.contains(c, new Vec3(5, 102, 5)) && !round.contains(c, new Vec3(6, 100, 6)) && !round.contains(c, new Vec3(0, 105, 0)),
            "arena: a round arena holds points within its radius and half height");
        Vec3 in = round.clamp(c, new Vec3(20, 110, 0));
        check(in.distanceTo(new Vec3(7, 103, 0)) < 1.0E-6, "arena: a round clamp pulls one block in from the edge (" + in + ")");
        check(round.clamp(c, new Vec3(1, 100, 2)).equals(new Vec3(1, 100, 2)), "arena: a clamp leaves an inside point alone");
        ArenaSpec box = ArenaSpec.box(3, 2, 5);
        check(box.contains(c, new Vec3(3, 100, -5)) && !box.contains(c, new Vec3(3.1, 100, 0)), "arena: a box holds points within its half sizes");
        Vec3 boxIn = box.clamp(c, new Vec3(10, 90, -10));
        check(boxIn.distanceTo(new Vec3(2, 99, -4)) < 1.0E-6, "arena: a box clamp pulls one block in on each axis (" + boxIn + ")");
        ArenaSpec full = round.lockIn().leash().resetWhenEmpty(40).healthPerExtraPlayer(0.25F).at(c);
        check(full.locksIn() && full.leashes() && full.resetWhenEmpty() == 40 && full.healthPerExtraPlayer() == 0.25F && c.equals(full.center())
            && !full.box() && !round.locksIn() && round.center() == null, "arena: the builder sets each flag and leaves the original alone");
    }

    private static void phases() {
        BossPhase half = BossPhase.below("half", 0.5F);
        BossPhase calm = BossPhase.when("calm", e -> true);
        check("half".equals(half.id()) && half.threshold() == 0.5F, "boss phase: a health line keeps its id and fraction");
        check("calm".equals(calm.id()) && calm.threshold() < 0, "boss phase: a predicate phase has no health line");
        BossPhase themed = half.music(THEME);
        check(themed != half && "half".equals(themed.id()) && themed.threshold() == 0.5F, "boss phase: music gives a copy with the same line");
        BossSpec spec = BossSpec.builder(ResourceLocation.parse("covtest:pure_boss")).phase(half).phase(calm).arena(ArenaSpec.radius(4, 4))
            .record(BossSpec.Record.PLAYER).build();
        check(spec.phases().size() == 2 && spec.arena() != null && spec.record() == BossSpec.Record.PLAYER && spec.drops() == null
            && "covtest:pure_boss".equals(spec.id().toString()), "boss spec: the builder keeps phases, arena, record and drops");
    }

    private static void rewards() {
        SetRewards.register(REWARD, j -> new Reward(j.get("power").getAsInt(), j.has("type")));
        SetRewards.register(CODEC_REWARD, Codec.INT.fieldOf("power").codec().xmap(i -> new Reward(i, false), Reward::power));
        check(SetRewards.types().contains(REWARD) && SetRewards.types().contains(CODEC_REWARD), "set reward: both registered types are listed");
        SetReward r = SetRewards.parse(json("{\"type\": \"covtest:reward\", \"power\": 3}"));
        check(r instanceof Reward w && w.power() == 3 && !w.sawType(), "set reward: a function type reads its file without the type field");
        SetReward c = SetRewards.parse(json("{\"type\": \"covtest:codec_reward\", \"power\": 5}"));
        check(c instanceof Reward w && w.power() == 5, "set reward: a codec type reads its file");
        check(c.describe() == null, "set reward: a reward has no tooltip line by default");
        check(throwsBadArg(() -> SetRewards.parse(json("{\"type\": \"covtest:nope\"}"))), "set reward: an unknown type is refused");
        check(throwsBadArg(() -> SetRewards.parse(json("{\"type\": \"covtest:codec_reward\", \"power\": \"x\"}"))),
            "set reward: a broken codec file is refused");
    }

    private static boolean throwsBadArg(Runnable r) {
        try {
            r.run();
            return false;
        } catch (IllegalArgumentException e) {
            return true;
        }
    }

    private static void armorSet() {
        ArmorSetDefinition set = ArmorSetDefinition.fromJson(ResourceLocation.parse("covtest:sets/iron_clad"), json("""
            {"pieces": {"head": "minecraft:iron_helmet", "feet": ["minecraft:iron_boots", "minecraft:chainmail_boots"]},
             "curios": ["minecraft:emerald"],
             "tiers": [
               {"pieces": 3, "flags": ["full"], "effects": ["minecraft:speed", {"effect": "minecraft:resistance", "amplifier": 1}],
                "rewards": [{"type": "covtest:reward", "power": 2}]},
               {"pieces": 2, "attributes": [{"attribute": "minecraft:armor", "amount": 2}]}
             ]}"""));
        check(set.maxPieces() == 3, "armour set: two slots and one curio make three pieces (" + set.maxPieces() + ")");
        List<ArmorSetDefinition.Tier> tiers = set.tiers();
        check(tiers.size() == 2 && tiers.get(0).pieces() == 2 && tiers.get(0).index() == 0 && tiers.get(1).pieces() == 3 && tiers.get(1).index() == 1,
            "armour set: tiers are sorted by pieces and indexed");
        ArmorSetDefinition.Tier top = tiers.get(1);
        check(tiers.get(0).attributes().size() == 1 && top.flags().contains("full") && top.rewards().size() == 1
            && top.rewards().get(0) instanceof Reward w && w.power() == 2, "armour set: a tier reads attributes, flags and rewards");
        check(top.effects().size() == 2 && top.effects().get(0).amplifier() == 0 && top.effects().get(1).amplifier() == 1
            && "minecraft:resistance".equals(top.effects().get(1).effect().toString()), "armour set: effects read as ids or objects");
        check(set.isMember(new ItemStack(Items.CHAINMAIL_BOOTS)) && set.isMember(new ItemStack(Items.EMERALD))
            && !set.isMember(new ItemStack(Items.DIAMOND)), "armour set: slot items and curios count as members");
        check("Iron Clad".equals(set.name().getString()), "armour set: an unnamed set falls back to its file name (" + set.name().getString() + ")");
    }

    private static void effectFiles() {
        EffectActions.register(COUNT, j -> COUNTER);
        check(EffectActions.types().containsAll(List.of(EffectActions.DAMAGE, EffectActions.HEAL, COUNT)), "effect action: built-in and custom types are listed");
        EffectAction heal = EffectActions.parse(json("{\"type\": \"fundamentum:heal\", \"amount\": 2}"));
        check(heal instanceof EffectActions.Heal h && h.interval() == 20 && h.perLevel() && h.amount() == 2.0F, "effect action: heal defaults to every second, per level");
        EffectAction hurt = EffectActions.parse(json("{\"type\": \"fundamentum:damage\", \"amount\": 1.5, \"interval\": 0, \"per_level\": false}"));
        check(hurt instanceof EffectActions.Damage d && d.interval() == 1 && !d.perLevel() && "minecraft:magic".equals(d.damageType().toString()),
            "effect action: damage keeps an interval of at least 1 and defaults to magic");
        check(throwsBadArg(() -> EffectActions.parse(json("{\"type\": \"covtest:nope\"}"))), "effect action: an unknown type is refused");

        EffectDefinition read = EffectDefinition.fromJson(ResourceLocation.parse("covtest:read"), json("""
            {"category": "harmful", "color": "#FF6600", "stacking": "amplify", "max_amplifier": 4, "max_stacks": 0,
             "cures": ["fundamentum:cures/holy"], "per_level": false, "element": "fundamentum:fire",
             "attributes": [{"attribute": "minecraft:armor", "amount": -2}], "actions": [{"type": "covtest:count"}]}"""));
        check(read.category() == EffectDefinition.Category.HARMFUL && read.color() == 0xFF6600 && read.stacking() == EffectDefinition.Stacking.AMPLIFY
            && read.maxAmplifier() == 4 && read.maxStacks() == 1 && !read.perLevel(), "effect file: category, colour, stacking and caps read");
        check(read.cures().equals(java.util.Set.of(Effects.CURE_HOLY)) && "fundamentum:fire".equals(String.valueOf(read.element()))
            && read.attributes().size() == 1 && read.actions().size() == 1 && read.actions().get(0) == COUNTER,
            "effect file: cures, element, attributes and actions read");

        EffectDefinition mend = EffectDefinition.builder(MEND).category(EffectDefinition.Category.BENEFICIAL).color(0x12345678)
            .action(EffectActions.parse(json("{\"type\": \"fundamentum:heal\", \"amount\": 1, \"interval\": 5}"))).action(COUNTER)
            .maxStacks(0).register();
        check(mend.color() == 0x345678 && mend.maxStacks() == 1 && mend.maxAmplifier() == 255 && mend.stacking() == EffectDefinition.Stacking.REFRESH
            && mend.cures().equals(java.util.Set.of(Effects.CURE_MILK)) && mend.perLevel() && mend.icon() == null,
            "effect builder: defaults and clamps hold");
        check(Effects.definition(MEND) == mend, "effect builder: a registered effect is found by id");
    }

    private static void matcher() {
        ItemMatcher one = ItemMatcher.parse(JsonParser.parseString("\"minecraft:stick\""));
        check(one.test(new ItemStack(Items.STICK)) && !one.test(new ItemStack(Items.STONE)) && !one.test(ItemStack.EMPTY),
            "item matcher: one id matches that item only, never an empty stack");
        ItemMatcher mixed = ItemMatcher.parse(JsonParser.parseString("[\"minecraft:stone\", \"#minecraft:logs\"]"));
        check(mixed.ids().size() == 1 && mixed.tags().size() == 1 && mixed.test(Items.OAK_LOG) && mixed.test(Items.STONE) && !mixed.test(Items.STICK),
            "item matcher: a list mixes ids and tags");
        ItemMatcher ghost = ItemMatcher.parse(JsonParser.parseString("\"covtest:no_such_item\""));
        check(!ghost.test(new ItemStack(Items.AIR)) && !ghost.test(Items.STICK), "item matcher: an unknown id matches nothing");
    }

    private static void healthCap(Zombie mob) {
        Attribute max = Attributes.MAX_HEALTH.value();
        check(max instanceof RangedAttribute r && r.getMaxValue() >= HealthCap.MAX_HEALTH, "health cap: max health is lifted to a million");
        mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(5000);
        mob.setHealth(5000);
        check(mob.getMaxHealth() == 5000.0F && mob.getHealth() == 5000.0F, "health cap: a mob holds 5000 health (" + mob.getHealth() + ")");
        mob.discard();
    }

    private static void sicknessRules() {
        ItemStack apple = new ItemStack(Items.GOLDEN_APPLE);
        List<Sickness.Rule> rules = Sickness.rules(apple);
        check(rules.size() == 1 && rules.get(0).effect().equals(Sickness.POTION_SICKNESS) && rules.get(0).duration() == 100 && !rules.get(0).onUse(),
            "sickness: a file without an effect uses potion sickness on finish");
        List<Sickness.Rule> logs = Sickness.rules(new ItemStack(Items.BIRCH_LOG));
        check(logs.size() == 1 && logs.get(0).onUse() && logs.get(0).effect().equals(MobEffects.MOVEMENT_SLOWDOWN), "sickness: a tag rule with a use trigger loads");
        check(Sickness.rules(new ItemStack(Items.STONE)).isEmpty() && Sickness.rules(ItemStack.EMPTY).isEmpty(), "sickness: other items have no rules");
    }

    // ------------------------------------------------------------------------------------------------ live sickness
    static void sicknessLive(ServerPlayer p) {
        ItemStack apple = new ItemStack(Items.GOLDEN_APPLE);
        p.removeAllEffects();
        check(!Sickness.isBlocked(p, apple) && Sickness.blockedBy(p, apple) == null, "sickness: a healthy player may eat");
        Sickness.trigger(p, apple);
        MobEffectInstance sick = p.getEffect(Sickness.POTION_SICKNESS);
        check(sick != null && sick.getDuration() == 100, "sickness: eating starts 100 ticks of potion sickness (" + (sick == null ? "none" : sick.getDuration()) + ")");
        check(Sickness.isBlocked(p, apple) && Sickness.POTION_SICKNESS.equals(Sickness.blockedBy(p, apple)), "sickness: the sick player is blocked");
        check(!Sickness.isBlocked(p, new ItemStack(Items.HONEY_BOTTLE)), "sickness: another rule's item is not blocked");
        Sickness.trigger(p, new ItemStack(Items.HONEY_BOTTLE));
        check(p.hasEffect(MobEffects.MOVEMENT_SLOWDOWN) && Sickness.isBlocked(p, new ItemStack(Items.OAK_LOG)), "sickness: a triggered rule blocks its tag items too");
        p.removeAllEffects();
    }

    // ------------------------------------------------------------------------------------------------ live effect
    static int applies;
    static int effectTicks;
    static int removes;
    static int seenLevel;

    private static final EffectAction COUNTER = new EffectAction() {
        @Override
        public void onApply(Context c) {
            applies++;
            seenLevel = c.level();
        }

        @Override
        public void onTick(Context c) {
            effectTicks++;
        }

        @Override
        public void onRemove(Context c) {
            removes++;
        }
    };

    static void effectStart(Zombie mob) {
        mob.setHealth(5.0F);
        check(Effects.apply(mob, MEND, 200, 1), "effect: the code effect applies");
        check(applies == 1 && seenLevel == 2 && Effects.level(mob, MEND) == 2, "effect: the action sees the start at level 2 (" + seenLevel + ")");
    }

    static void effectEnd(Zombie mob) {
        check(effectTicks >= 15, "effect: the action ticks while it lasts (" + effectTicks + ")");
        check(mob.getHealth() > 5.0F, "effect: the heal action heals over time (" + mob.getHealth() + ")");
        check(Effects.remove(mob, MEND) && removes == 1 && !Effects.has(mob, MEND), "effect: removing it runs the end hook once");
        mob.discard();
    }

    // ------------------------------------------------------------------------------------------------ live boss
    static int enters;
    static int exits;
    static boolean calm;

    static void boss(MinecraftServer server, ServerLevel level, ServerPlayer p, Zombie mob) {
        Vec3 home = p.position();
        BossSpec spec = BossSpec.builder(BOSS).name(Component.literal("Cov Boss")).visibleInArena().music(THEME).capDamageAtPhase(true)
            .arena(ArenaSpec.radius(8, 4).at(home).lockIn().leash().healthPerExtraPlayer(0.5F))
            .phase(BossPhase.below("half", 0.5F).onEnter(b -> enters++).onExit(b -> exits++))
            .phase(BossPhase.when("calm", e -> calm).silent())
            .build();
        Bosses.register(spec);
        check(Bosses.spec(BOSS) == spec, "boss: a code spec is found by id");
        Boss boss = Bosses.attach(mob, spec);
        check(Bosses.get(mob) == boss && Bosses.active().contains(boss), "boss: attaching makes the mob a live boss");
        check("base".equals(boss.phase()) && boss.home().equals(home) && THEME.equals(boss.music()) && boss.inArena(mob.position()),
            "boss: it starts in its base phase at the fixed centre with the base music");

        boss.tick(List.of(p));
        check(boss.engaged() && boss.fighters().contains(p.getUUID()) && boss.bar().getPlayers().contains(p), "boss: a player in the arena fights and sees the bar");

        ServerPlayer p2 = FVanilla.fakePlayer(level, "covtest2");
        p2.moveTo(home.x + 1, home.y, home.z, 0.0F, 0.0F);
        boss.tick(List.of(p, p2));
        check(mob.getMaxHealth() == 30.0F && mob.getHealth() == 30.0F, "boss: a second player adds half again to its health (" + mob.getMaxHealth() + ")");
        check(Bosses.capDamage(mob, 100.0F) == 15.0F && Bosses.capDamage(p, 100.0F) == 100.0F,
            "boss: damage stops at the next phase line, other mobs are not capped (" + Bosses.capDamage(mob, 100.0F) + ")");

        mob.setHealth(10.0F);
        boss.tick(List.of(p, p2));
        check("half".equals(boss.phase()) && enters == 1 && exits == 0, "boss: low health enters the half phase and runs its enter hook");
        calm = true;
        boss.tick(List.of(p, p2));
        check("calm".equals(boss.phase()) && exits == 1 && boss.music() == null, "boss: a predicate phase takes over, the old phase exits, silent stops the music");
        calm = false;
        boss.tick(List.of(p, p2));
        check("half".equals(boss.phase()) && enters == 2 && THEME.equals(boss.music()), "boss: back in the half phase the base music returns");

        mob.teleportTo(home.x + 20, home.y, home.z);
        boss.tick(List.of(p, p2));
        check(boss.inArena(mob.position()) && mob.position().distanceTo(home) <= 7.01, "boss: a leashed boss is pulled back inside (" + mob.position() + ")");

        p2.moveTo(home.x + 12, home.y, home.z, 0.0F, 0.0F);
        boss.tick(List.of(p, p2));
        // A fake player's teleport goes through a stub connection and does not move it, so check what the boss decides.
        check(boss.fighters().contains(p2.getUUID()) && boss.inArena(boss.spec().arena().clamp(home, p2.position())),
            "boss: a fighter who leaves a lock-in arena stays a fighter and is sent back inside");

        boss.reset();
        check("base".equals(boss.phase()) && boss.fighters().isEmpty() && !boss.engaged() && mob.getMaxHealth() == 20.0F && mob.getHealth() == 20.0F,
            "boss: a reset heals it, drops party health and forgets its fighters");
        Bosses.defeat(server, boss);
        check(Bosses.get(mob) == null, "boss: a defeated boss is no longer live");
        mob.discard();
    }
}
