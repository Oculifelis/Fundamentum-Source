package com.fundamentum.covtest;

import com.fundamentum.flail.FlailHit;
import com.fundamentum.flail.FlailHooks;
import com.fundamentum.flail.FlailSim;
import com.fundamentum.flail.FlailSpec;
import com.fundamentum.flail.Flails;
import com.fundamentum.gauntlet.Gauntlets;
import com.fundamentum.hook.HookEntity;
import com.fundamentum.hook.Hooks;
import com.fundamentum.moon.NightEvent;
import com.fundamentum.moon.NightEvents;
import com.fundamentum.port.FLife;
import com.fundamentum.port.FVanilla;
import com.fundamentum.scythe.Scythes;
import com.fundamentum.slots.Slots;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.IntConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server checks for public API no other suite names (flail hooks, gauntlets, grappling hooks, night events, the scythe
 * packet; bosses, armour set files, set rewards, effects, sickness, item matchers and the health cap in CovSystems), only
 * in {@code gradlew runServer -Pcovtest} (world under run-covtest). A fake player works through timed steps; every check logs a COVTEST line, then covtest-result.txt gets a RESULT line and the server stops.
 */
public final class CovSelfTest {
    private CovSelfTest() { }

    private static final Logger LOG = LoggerFactory.getLogger("Fundamentum");
    private static final List<String> LINES = new ArrayList<>();
    private static final BlockPos AT = new BlockPos(8, 200, 8);
    private static final Identifier STICK = Identifier.parse("minecraft:stick");
    private static final Identifier NAMED = Identifier.parse("covtest:named");
    private static final String TIMED = "covtest:timed";
    private static final String DUSK = "covtest:dusk";
    private static final int END = 350;

    private static boolean failed;
    private static int ticks;
    private static int start = -1;
    private static ServerLevel level;
    private static ServerPlayer p;
    private static Zombie husk;
    private static float before;

    // flail hook state: 0 cancels the hit, 1 raises its damage
    private static int flailMode;
    private static final List<FlailHit> HITS = new ArrayList<>();
    private static int namedHits;
    private static float landedDealt;
    private static int landedCount;

    // gauntlet finisher hook
    private static int finishes;
    private static LivingEntity finishTarget;
    private static float punch1;

    // night event listener
    private static final List<String> STARTS = new ArrayList<>();
    private static final List<String> ENDS = new ArrayList<>();

    private static HookEntity firstHook;

    public static void init() {
        if (System.getProperty("fundamentum.covtest") == null) return;
        FLife.serverTick(CovSelfTest::tick);
    }

    static void check(boolean ok, String what) {
        String line = (ok ? "PASS " : "FAIL ") + what;
        if (!ok) failed = true;
        LINES.add(line);
        if (ok) LOG.info("COVTEST {}", line);
        else LOG.error("COVTEST {}", line);
    }

    private static boolean near(double a, double b) {
        return Math.abs(a - b) < 1.0E-6;
    }

    private static void tick(MinecraftServer server) {
        ticks++;
        if (ticks == 5) server.overworld().setChunkForced(0, 0, true);
        if (start < 0) {
            // Entities added before the forced chunk ticks them would never be hit or move.
            if (ticks >= 40 && server.overworld().isPositionEntityTicking(AT)) start = ticks;
            else if (ticks < 600) return;
            else start = ticks;
        }
        int t = ticks - start;
        try {
            step(server, t);
        } catch (Throwable e) {
            LOG.error("COVTEST threw", e);
            check(false, "threw at step " + t + ": " + e);
        }
        if (t != END) return;
        LINES.add(failed ? "RESULT FAIL" : "RESULT PASS");
        LOG.info("COVTEST RESULT {}", failed ? "FAIL" : "PASS");
        try {
            Files.write(Path.of("covtest-result.txt"), LINES);
        } catch (IOException e) {
            LOG.error("COVTEST could not write the result file", e);
        }
        server.halt(false);
    }

    /** A fake player never joins the level or ticks, so Curios has not laid out its slots; this does what joining would. */
    private static void settle(ServerPlayer player) {
        top.theillusivec4.curios.api.CuriosApi.getCuriosInventory(player).ifPresent(inv -> {
            if (inv.getCurios().isEmpty()) inv.reset();
        });
        NeoForge.EVENT_BUS.post(new EntityTickEvent.Post(player));
    }

    private static Zombie spawnHusk(double ahead) {
        Zombie z = EntityTypes.HUSK.create(level, EntitySpawnReason.COMMAND);
        z.snapTo(AT.getX() + 0.5, AT.getY(), AT.getZ() + 0.5 + ahead, 180.0F, 0.0F);
        z.setNoAi(true);
        z.setPersistenceRequired();
        level.addFreshEntity(z);
        return z;
    }

    private static void face(float yaw, float pitch) {
        p.snapTo(AT.getX() + 0.5, AT.getY(), AT.getZ() + 0.5, yaw, pitch);
        p.setYHeadRot(yaw);
    }

    private static void step(MinecraftServer server, int t) {
        if (t >= 1 && t < 80) {
            p.getCooldowns().tick();
            Flails.tick(p);
        }
        switch (t) {
            case 0 -> setup(server);
            case 1 -> flailCase(0);
            case 5 -> check(Flails.swing(p), "flail: the stick swings as a data flail");
            case 30 -> flailCancelled();
            case 40 -> flailCase(1);
            case 45 -> check(Flails.swing(p), "flail: the stick swings again after its cooldown");
            case 70 -> flailBoosted();
            case 80 -> gauntletStart();
            case 83 -> gauntletRate();
            case 85 -> gauntletPunch1();
            case 110 -> gauntletPunch2();
            case 112 -> gauntletEnd();
            case 115 -> check(near(p.getAttributeValue(Attributes.ATTACK_SPEED), 4.0),
                "gauntlet: putting it away drops the punch rate (" + p.getAttributeValue(Attributes.ATTACK_SPEED) + ")");
            case 120 -> hookFire();
            case 135 -> hookLatched();
            case 136 -> hookCount();
            case 137 -> hookRelease();
            case 140 -> airHookFire();
            case 150 -> airHookAnchored();
            case 185 -> airHookGone();
            case 190 -> CovSystems.pure(spawnHusk(3));
            case 192 -> CovSystems.boss(server, level, p, spawnHusk(2));
            case 195 -> CovSystems.sicknessLive(p);
            case 200 -> { husk = spawnHusk(3); CovSystems.effectStart(husk); }
            case 230 -> CovSystems.effectEnd(husk);
            case 240 -> CovMore.damage(level);
            case 242 -> CovMore.statPatch();
            case 244 -> CovMore.creatures(level, p);
            case 246 -> CovMore.mobGoals(level);
            case 248 -> CovMore.portal(server);
            case 250 -> CovMore.jukebox(server, level, AT);
            case 252 -> CovMore.biomes(server);
            case 253 -> { CovFixes.whirl(p); CovFixes.heal(level, p, spawnHusk(3)); CovFixes.spear(level, p); }
            case 254 -> CovMore.mount(level, p, AT);
            case 284 -> CovGauntlets.defs();
            case 285 -> { face(0.0F, 0.0F); CovGauntlets.start(p, spawnHusk(1.2), spawnHusk(1.2)); }
            case 286 -> CovGauntlets.vetoed(p);
            case 298 -> CovGauntlets.punch1(p);
            case 310 -> CovGauntlets.finisher(p);
            case 312 -> CovGauntlets.moved();
            case 324 -> CovGauntlets.punch3(p);
            case 336 -> CovGauntlets.charged(p);
            case 340 -> CovGauntlets.end(p);
            default -> { }
        }
    }

    // ------------------------------------------------------------------------------------------------ setup and pure checks
    private static void setup(MinecraftServer server) {
        level = server.overworld();
        for (int x = -6; x <= 6; x++) {
            for (int z = -6; z <= 8; z++) {
                level.setBlockAndUpdate(AT.offset(x, -1, z), Blocks.STONE.defaultBlockState());
                for (int y = 0; y < 6; y++) level.setBlockAndUpdate(AT.offset(x, y, z), Blocks.AIR.defaultBlockState());
            }
        }
        // the wall a hook latches onto, 6 blocks ahead (+z)
        for (int x = -3; x <= 3; x++) {
            for (int y = 0; y < 5; y++) level.setBlockAndUpdate(AT.offset(x, y, 6), Blocks.STONE.defaultBlockState());
        }
        p = FVanilla.fakePlayer(level, "covtest");
        face(0.0F, 0.0F);
        settle(p);

        nightEvents();
        scythePacket();
        gauntletDefs();
        hookDefs();

        // flail hooks, by item and by name
        FlailSpec spec = Flails.spec(new ItemStack(Items.STICK));
        check(spec != null && spec.onHit.contains(NAMED.toString()), "flail: the stick's file loads with its on_hit name");
        Flails.hooks(STICK, new FlailHooks() {
            @Override
            public void hit(FlailHit hit) {
                HITS.add(hit);
                if (flailMode == 0) hit.cancel();
                else hit.damage = 1000.0F;
            }

            @Override
            public void landed(ServerPlayer player, ItemStack stack, FlailSpec s, LivingEntity target, float dealt) {
                landedCount++;
                landedDealt = dealt;
            }
        });
        Flails.hook(NAMED, new FlailHooks() {
            @Override
            public void hit(FlailHit hit) {
                namedHits++;
            }
        });
    }

    private static void nightEvents() {
        Optional<NightEvent> timed = NightEvents.get(TIMED), dusk = NightEvents.get(DUSK);
        check(timed.isPresent() && dusk.isPresent(), "night event: both test files load");
        if (timed.isEmpty() || dusk.isEmpty()) return;
        NightEvent e = timed.get();
        check(near(e.chance(), 0.25) && e.priority() == 2 && e.duration() == 200 && !e.withMoon() && e.minDay() == 3 && e.cooldown() == 2,
            "night event: chance, priority, duration, with_moon, min_day and cooldown are read (" + e + ")");
        check(e.dimension().equals("minecraft:overworld"), "night event: the dimension defaults to the overworld");
        check(e.requires().equals(List.of("covtest:a")) && e.excludes().equals(List.of("covtest:b")), "night event: requires and excludes are read");
        check(e.title().title().equals("event.covtest.timed") && e.title().color() == -1 && !e.title().isEmpty(),
            "night event: a title given as a string takes the fog colour");
        check(e.json().has("covtest_field") && e.json().get("covtest_field").getAsInt() == 7, "night event: a mod's own field stays in json()");
        NightEvent d = dusk.get();
        check(d.withMoon() && d.duration() == 0 && d.chance() == 0.0, "night event: with_moon defaults on, duration and chance to 0");
        check(d.title().color() == 0xFF0000 && d.color(d.title().color()) == 0xFF0000 && e.color(-1) == e.fog().color(),
            "night event: a title's own colour wins over the fog's");
        NightEvent parsed = NightEvent.parse("covtest:inline", new com.google.gson.JsonObject());
        check(parsed.id().equals("covtest:inline") && parsed.title() == NightEvent.Title.NONE && parsed.moons().isEmpty(),
            "night event: an empty file parses to the defaults");

        String ow = "minecraft:overworld";
        check(e.eligible(ow, f -> f.equals("covtest:a"), 5, -1, ""), "eligible: all conditions met");
        check(!e.eligible(ow, f -> f.equals("covtest:a"), 2, -1, ""), "eligible: not before min_day");
        check(!e.eligible(ow, f -> f.equals("covtest:a"), 5, 4, ""), "eligible: not inside its cooldown");
        check(e.eligible(ow, f -> f.equals("covtest:a"), 5, 2, ""), "eligible: again once the cooldown passed");
        check(!e.eligible(ow, f -> false, 5, -1, ""), "eligible: not without a required flag");
        check(!e.eligible(ow, f -> true, 5, -1, ""), "eligible: not with an excluded flag");
        check(!e.eligible(ow, f -> f.equals("covtest:a"), 5, -1, "covtest:red"), "eligible: with_moon false keeps it off moon nights");
        check(!e.eligible("minecraft:the_nether", f -> f.equals("covtest:a"), 5, -1, ""), "eligible: not in another dimension");
        check(!d.eligible(ow, f -> false, 0, -1, "") && d.eligible(ow, f -> false, 0, -1, "covtest:red"),
            "eligible: a moons list needs one of its moons");

        // live: chance hooks, raise, replace, end, start, clear
        NightEvents.registerChance((l, ev, c) -> ev.id().equals(TIMED) ? c * 2 : c);
        check(near(NightEvents.chanceTonight(level, e), 0.5) && near(NightEvents.chanceTonight(level, d), 0.0),
            "night event: a registered Chance scales only the events it means to");
        NightEvents.Listener listener = new NightEvents.Listener() {
            @Override
            public void onStart(ServerLevel l, NightEvent ev) {
                STARTS.add(ev.id());
            }

            @Override
            public void onEnd(ServerLevel l, NightEvent ev, String outcome) {
                ENDS.add(ev.id() + "=" + outcome);
            }
        };
        NightEvents.addListener(listener);
        NightEvents.clear(level);
        STARTS.clear();
        ENDS.clear();
        check(!NightEvents.raise(level, "covtest:nope"), "raise: an unknown event is refused");
        check(NightEvents.refusal(level, "covtest:nope").equals(Optional.of("unknown")), "refusal: unknown");
        check(NightEvents.refusal(level, DUSK).equals(Optional.of("daylight")), "refusal: a dusk-to-dawn event in daylight");
        check(NightEvents.raise(level, TIMED), "raise: the timed event starts");
        long left = NightEvents.ticksLeft(level);
        check(NightEvents.isUp(level, TIMED) && NightEvents.current(level).map(NightEvent::id).orElse("").equals(TIMED),
            "raise: the timed event is up now");
        check(left > 0 && left <= 200, "ticksLeft: counts down from its duration (" + left + ")");
        check(NightEvents.holdsMoonsOff(level), "holdsMoonsOff: true while a with_moon false event runs");
        check(NightEvents.pos(level).isEmpty(), "pos: a raised event has no place");
        check(STARTS.equals(List.of(TIMED)), "listener: onStart heard the timed event " + STARTS);
        check(NightEvents.refusal(level, TIMED).equals(Optional.of("taken")), "refusal: taken while another runs");
        check(NightEvents.raise(level, DUSK, 100), "raise: a second event with its own ticks");
        check(NightEvents.isUp(level, DUSK) && ENDS.equals(List.of(TIMED + "=" + NightEvents.REPLACED)),
            "listener: the first event ended as replaced " + ENDS);
        check(!NightEvents.holdsMoonsOff(level), "holdsMoonsOff: false for an event that allows moons");
        NightEvents.end(level, "won");
        check(NightEvents.current(level).isEmpty() && NightEvents.ticksLeft(level) == -1, "end: nothing runs after end");
        check(ENDS.size() == 2 && ENDS.get(1).equals(DUSK + "=won"), "listener: end passes the mod's outcome " + ENDS);
        BlockPos table = AT.offset(2, 0, 2);
        Optional<String> no = NightEvents.start(level, TIMED, table);
        check(no.isEmpty() && NightEvents.isUp(level, TIMED), "start: a timed event starts in daylight " + no);
        check(NightEvents.pos(level).equals(Optional.of(table)), "pos: a started event keeps its place");
        NightEvents.clear(level);
        check(ENDS.size() == 3 && ENDS.get(2).equals(TIMED + "=" + NightEvents.CLEARED) && NightEvents.current(level).isEmpty(),
            "clear: ends it as cleared " + ENDS);
        NightEvents.removeListener(listener);
        NightEvents.raise(level, TIMED, 20);
        NightEvents.clear(level);
        check(ENDS.size() == 3, "removeListener: a removed listener hears nothing more");
    }

    private static void scythePacket() {
        ByteBuf buf = Unpooled.buffer();
        Scythes.UsePayload.STREAM_CODEC.encode(buf, new Scythes.UsePayload(true, false));
        Scythes.UsePayload a = Scythes.UsePayload.STREAM_CODEC.decode(buf);
        buf = Unpooled.buffer();
        Scythes.UsePayload.STREAM_CODEC.encode(buf, new Scythes.UsePayload(false, true));
        Scythes.UsePayload b = Scythes.UsePayload.STREAM_CODEC.decode(buf);
        check(a.down() && !a.sneak() && !b.down() && b.sneak(), "scythe: the use packet survives its codec");
        check(Scythes.spec(new ItemStack(Items.STONE)) == null, "scythe: a plain item is no scythe");
    }

    private static void gauntletDefs() {
        Gauntlets.GauntletDefinition brick = Gauntlets.def(new ItemStack(Items.BRICK));
        check(brick != null && brick.comboLength() == 2 && brick.comboWindow() == 60 && near(brick.punchRate(), 100) && !brick.dualWield(),
            "gauntlet: the data file's combo, window and punch rate are read (" + brick + ")");
        if (brick != null) {
            Gauntlets.Finisher f = brick.finisher();
            check(near(f.damageMultiplier(), 3.0) && "minecraft:slowness".equals(String.valueOf(f.effect())) && f.effectDuration() == 80
                && f.effectAmplifier() == 1 && near(f.knockback(), 0), "gauntlet: the finisher is read (" + f + ")");
        }
        check(near(Gauntlets.Finisher.DEFAULT.damageMultiplier(), 1.5) && near(Gauntlets.Finisher.DEFAULT.knockback(), 0.5),
            "gauntlet: the default finisher is x1.5 with 0.5 knockback");
        check(Gauntlets.def(new ItemStack(Items.STONE)) == null && Gauntlets.def(ItemStack.EMPTY) == null, "gauntlet: a plain item is none");

        Gauntlets.FinisherHook hook = (puncher, target, stack, def) -> {
            finishes++;
            finishTarget = target;
        };
        Gauntlets.GauntletDefinition code = new Gauntlets.GauntletDefinition(4, 10, 2.0, Gauntlets.Finisher.DEFAULT, true).withHook(hook);
        Gauntlets.register(Items.FLINT, code);
        Gauntlets.register(Items.BRICK, new Gauntlets.GauntletDefinition(9, 9, 9, Gauntlets.Finisher.DEFAULT, false, hook));
        check(Gauntlets.def(new ItemStack(Items.FLINT)) == code, "gauntlet: a code-only gauntlet is its registered definition");
        Gauntlets.GauntletDefinition both = Gauntlets.def(new ItemStack(Items.BRICK));
        check(both != null && both.comboLength() == 2 && both.hook() == hook, "gauntlet: a data file overrides code stats but keeps the code hook");
    }

    private static void hookDefs() {
        Hooks.Def trip = Hooks.def(new ItemStack(Items.TRIPWIRE_HOOK)), rope = Hooks.def(new ItemStack(Items.STRING));
        check(trip != null && near(trip.range(), 12) && near(trip.shootSpeed(), 1.5) && trip.count() == 2 && !trip.still()
            && near(trip.pullSpeed(), Hooks.Def.DEFAULT.pullSpeed()) && trip.texture() == null && trip.airSeconds() == 0,
            "hook: a hook file's fields are read, the rest default (" + trip + ")");
        check(rope != null && rope.still() && near(rope.airSeconds(), 1) && rope.count() == 1
            && "covtest:textures/entity/rope.png".equals(String.valueOf(rope.texture())), "hook: still, air_seconds and texture are read (" + rope + ")");
        check(Hooks.def(new ItemStack(Items.STONE)) == null && Hooks.def(ItemStack.EMPTY) == null, "hook: a plain item is no hook");
        check(near(Hooks.Def.DEFAULT.range(), 18) && Hooks.Def.DEFAULT.count() == 1, "hook: the default hook reaches 18 blocks, one at a time");
    }

    // ------------------------------------------------------------------------------------------------ flails
    private static void flailCase(int mode) {
        flailMode = mode;
        HITS.clear();
        namedHits = 0;
        landedCount = 0;
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
        face(0.0F, 0.0F);
        husk = spawnHusk(1.8);
        before = husk.getHealth();
    }

    private static void flailCancelled() {
        check(!HITS.isEmpty(), "flail: the item hook heard the hit (" + HITS.size() + ")");
        check(namedHits > 0, "flail: the named on_hit hook heard the hit too");
        if (!HITS.isEmpty()) {
            FlailHit h = HITS.get(0);
            check(h.player == p && h.target == husk && h.stack.is(Items.STICK) && h.spec == Flails.spec(STICK),
                "FlailHit: carries the player, target, stack and spec");
            check(h.head >= 0 && h.speed >= 0 && h.mode == FlailSim.Mode.SWING && h.damage > 0 && h.contact != null && h.cancelled(),
                "FlailHit: head, speed, mode, damage, contact and the cancel flag (" + h.mode + ", " + h.damage + ")");
        }
        check(husk.getHealth() == before, "flail: a cancelled hit deals nothing (" + before + " -> " + husk.getHealth() + ")");
        check(landedCount == 0, "flail: a cancelled hit never lands");
        husk.discard();
    }

    private static void flailBoosted() {
        check(!HITS.isEmpty() && !husk.isAlive(), "flail: a hook raising FlailHit.damage kills the husk (health " + husk.getHealth() + ")");
        check(landedCount > 0 && landedDealt > 20, "flail: landed hears the dealt damage (" + landedDealt + ")");
        husk.discard();
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        Flails.tick(p);
        check(Flails.sim(p) == null, "flail: no flail state once it is put away");
    }

    // ------------------------------------------------------------------------------------------------ gauntlets
    private static void gauntletStart() {
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BRICK));
        face(0.0F, 0.0F);
        FLife.fireHandChanged(p);
        husk = spawnHusk(1.2);
        before = husk.getHealth();
        finishes = 0;
    }

    private static void gauntletRate() {
        check(near(p.getAttributeValue(Attributes.ATTACK_SPEED), 100.0),
            "gauntlet: holding it sets the punch rate (" + p.getAttributeValue(Attributes.ATTACK_SPEED) + ")");
    }

    private static void gauntletPunch1() {
        float h = husk.getHealth();
        p.attack(husk);
        punch1 = h - husk.getHealth();
        check(punch1 > 0, "gauntlet: the first punch lands (" + punch1 + ")");
        check(Gauntlets.step(p) == 1, "gauntlet: the combo is at step 1 (" + Gauntlets.step(p) + ")");
        check(husk.getEffect(MobEffects.SLOWNESS) == null && finishes == 0, "gauntlet: no finisher on the first punch");
    }

    private static void gauntletPunch2() {
        float h = husk.getHealth();
        p.attack(husk);
        float punch2 = h - husk.getHealth();
        check(Gauntlets.step(p) == 2, "gauntlet: the combo is at step 2 (" + Gauntlets.step(p) + ")");
        check(punch2 > punch1 * 2.0F, "gauntlet: the finisher hits harder (" + punch1 + " then " + punch2 + ")");
        MobEffectInstance slow = husk.getEffect(MobEffects.SLOWNESS);
        check(slow != null && slow.getAmplifier() == 1, "gauntlet: the finisher's effect lands (" + slow + ")");
        check(finishes == 1 && finishTarget == husk, "gauntlet: the code hook runs on the finisher (" + finishes + ")");
    }

    private static void gauntletEnd() {
        husk.discard();
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        FLife.fireHandChanged(p);
    }

    // ------------------------------------------------------------------------------------------------ grappling hooks
    private static void hookFire() {
        face(0.0F, 0.0F);
        Slots.set(p, Slots.HOOK, 0, ItemStack.EMPTY);
        check(!Hooks.fire(p) && Hooks.out(p).isEmpty(), "hook: nothing fires with an empty hook slot");
        check(Slots.set(p, Slots.HOOK, 0, new ItemStack(Items.TRIPWIRE_HOOK)), "hook: the hook item goes in the hook slot");
        settle(p);
        check(Hooks.fire(p), "hook: the hook fires");
        List<HookEntity> out = Hooks.out(p);
        check(out.size() == 1, "hook: one hook is out (" + out.size() + ")");
        if (out.isEmpty()) return;
        firstHook = out.get(0);
        check(idIs(firstHook.item(), "minecraft:tripwire_hook") && firstHook.def() == Hooks.def(new ItemStack(Items.TRIPWIRE_HOOK)),
            "HookEntity: knows the item that fired it and its definition");
        check(firstHook.state() == HookEntity.State.FLYING && !firstHook.isLatched() && !Hooks.latched(p), "HookEntity: starts flying");
        Vec3 anchor = HookEntity.anchor(p, 1.0F);
        check(near(anchor.y, p.getY() + p.getBbHeight() * 0.55), "HookEntity: the chain starts at the body's middle");
        check(!firstHook.hurtServer(level, level.damageSources().generic(), 5.0F) && !firstHook.shouldBeSaved(),
            "HookEntity: takes no damage and is never saved");
    }

    private static boolean idIs(Identifier id, String want) {
        return id != null && id.toString().equals(want);
    }

    private static void hookLatched() {
        if (firstHook == null) {
            check(false, "hook: no hook to watch");
            return;
        }
        check(firstHook.isAlive() && firstHook.state() == HookEntity.State.LATCHED && firstHook.isLatched(),
            "HookEntity: latches onto the wall (" + firstHook.state() + " at " + firstHook.position() + ")");
        check(Hooks.latched(p), "hook: the player counts as latched");
        double wall = AT.getZ() + 6;
        check(Math.abs(firstHook.getZ() - wall) < 0.6, "HookEntity: stops at the wall's face (z " + firstHook.getZ() + ")");
    }

    private static void hookCount() {
        Hooks.fire(p);
        Hooks.fire(p);
        List<HookEntity> out = Hooks.out(p);
        check(out.size() == 2, "hook: count 2 keeps two hooks out (" + out.size() + ")");
        check(firstHook == null || firstHook.isRemoved(), "hook: the oldest hook goes first");
    }

    private static void hookRelease() {
        List<HookEntity> was = new ArrayList<>(Hooks.out(p));
        Hooks.release(p);
        check(Hooks.out(p).isEmpty() && was.stream().allMatch(HookEntity::isRemoved) && !Hooks.latched(p), "hook: release lets go of every hook");
    }

    private static void airHookFire() {
        Slots.set(p, Slots.HOOK, 0, new ItemStack(Items.STRING));
        settle(p);
        face(0.0F, -90.0F);
        check(Hooks.fire(p), "hook: the air hook fires straight up");
        List<HookEntity> out = Hooks.out(p);
        firstHook = out.isEmpty() ? null : out.get(0);
    }

    private static void airHookAnchored() {
        check(firstHook != null && firstHook.isAlive() && firstHook.state() == HookEntity.State.ANCHORED && firstHook.isLatched(),
            "HookEntity: anchors in the air at its range (" + (firstHook == null ? "none" : firstHook.state()) + ")");
    }

    private static void airHookGone() {
        check(firstHook != null && firstHook.isRemoved() && Hooks.out(p).isEmpty(), "HookEntity: an air anchor lets go after air_seconds");
        Slots.set(p, Slots.HOOK, 0, ItemStack.EMPTY);
    }
}
