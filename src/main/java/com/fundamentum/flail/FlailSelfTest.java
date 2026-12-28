package com.fundamentum.flail;

import com.fundamentum.scythe.ScytheHooks;
import com.fundamentum.scythe.ScytheSpec;
import com.fundamentum.scythe.Scythes;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.event.TickEvent;
import org.slf4j.Logger;

/**
 * The in-game flail and scythe tests, for development servers started with {@code -Dfundamentum.flailtest=true}
 * ({@code gradlew runServer -Pflailtest}): a fake player uses each example flail and scythe on a zombie high above spawn,
 * one case at a time; every case logs {@code FLAILTEST PASS} or {@code FLAILTEST FAIL}, then {@code FLAILTEST DONE n/m}
 * and the server stops. The drawn chain needs a client and is not covered.
 */
final class FlailSelfTest {
    private static final Logger LOG = LogUtils.getLogger();
    private static final BlockPos AT = new BlockPos(8, 200, 8);

    /** One case: what is held, where the zombie stands, what the player does on which tick, and what must be true after. */
    private interface Act {
        void at(FakePlayer p, int tick);
    }

    private interface Check {
        String fail(FakePlayer p, Zombie z, float before);
    }

    private record Case(String name, Item item, double ahead, int ticks, Act act, Check check) {}

    /** What the test hooks saw: "swung", "spun", "released", "launched", "sneak down", "sneak up", "move whirl", "landed attack", ... */
    private static final Set<String> SEEN = ConcurrentHashMap.newKeySet();
    /** While true, the iron hoe's crescent wave hook takes the wave over (the built-in wave is skipped). */
    private static volatile boolean ownWave;

    private static void hooks() {
        FlailHooks flail = new FlailHooks() {
            @Override
            public void swung(ServerPlayer player, ItemStack stack, FlailSpec spec, int side, boolean visualOnly) {
                SEEN.add("swung");
            }

            @Override
            public void spun(ServerPlayer player, ItemStack stack, FlailSpec spec) {
                SEEN.add("spun");
            }

            @Override
            public void released(ServerPlayer player, ItemStack stack, FlailSpec spec, double charge) {
                SEEN.add("released");
            }

            @Override
            public void launched(ServerPlayer player, ItemStack stack, FlailSpec spec, double charge) {
                SEEN.add("launched");
            }

            @Override
            public void sneakUsed(ServerPlayer player, ItemStack stack, FlailSpec spec, boolean down) {
                SEEN.add(down ? "sneak down" : "sneak up");
            }
        };
        for (String path : List.of("example_flail_links", "example_flail_hybrid", "example_flail_launch")) {
            Flails.hooks(new ResourceLocation("fundamentum", path), flail);
        }
        ScytheHooks scythe = new ScytheHooks() {
            @Override
            public void landed(ServerPlayer player, ItemStack stack, ScytheSpec spec, LivingEntity target, String move, float dealt) {
                if (dealt > 0) {
                    SEEN.add("landed " + move);
                }
            }

            @Override
            public void moveUsed(ServerPlayer player, ItemStack stack, ScytheSpec spec, String move) {
                SEEN.add("move " + move);
            }

            @Override
            public boolean crescentWave(ServerPlayer player, ItemStack stack, ScytheSpec spec, Vec3 start, Vec3 dir) {
                SEEN.add("own wave");
                return ownWave;
            }
        };
        Scythes.hooks(new ResourceLocation("fundamentum", "example_scythe"), scythe);
        Scythes.hooks(new ResourceLocation("iron_hoe"), scythe);
    }

    private static Check saw(String... keys) {
        return (p, z, before) -> {
            for (String k : keys) {
                if (!SEEN.contains(k)) {
                    return "no \"" + k + "\", saw " + SEEN;
                }
            }
            return null;
        };
    }

    private static List<Case> cases() {
        Item pendulum = item("example_flail_pendulum"), links = item("example_flail_links"), launch = item("example_flail_launch");
        Item hybrid = item("example_flail_hybrid"), scythe = item("example_scythe");
        Item parts = item("example_flail_parts"), lash = item("example_flail_lash");
        Check hurt = (p, z, before) -> z.getHealth() < before || !z.isAlive() ? null : "not hurt, health " + z.getHealth();
        return List.of(
            new Case("pendulum flail swing hits and sets alight (molten)", pendulum, 1.5, 30, (p, t) -> {
                if (t == 5 && !Flails.swing(p)) {
                    LOG.info("FLAILTEST note: swing refused");
                }
            }, (p, z, before) -> z.getHealth() >= before ? "not hurt, health " + z.getHealth() : z.getRemainingFireTicks() <= 0 ? "not on fire" : null),
            new Case("links flail swing hits", links, 1.8, 30, (p, t) -> {
                if (t == 5) {
                    Flails.swing(p);
                }
            }, hurt),
            new Case("parts flail swing hits with its head", parts, 1.6, 30, (p, t) -> {
                if (t == 5) {
                    Flails.swing(p);
                }
            }, hurt),
            new Case("parts flail with no head hitbox deals no flail hit", lash, 0.9, 30, (p, t) -> {
                if (t == 5) {
                    Flails.swing(p);
                }
            }, (p, z, before) -> z.getHealth() < before ? "hurt by the lash, health " + z.getHealth() : null),
            new Case("parts flail with no head hitbox keeps the item's own attack and use", lash, 0.9, 30, (p, t) -> {
                if (t == 5) {
                    ItemStack held = p.getMainHandItem();
                    if (com.fundamentum.trigger.Triggers.takesPart(held) || Flails.takesInput(held)) {
                        throw new IllegalStateException("left click or use is still taken by the flail");
                    }
                    Flails.use(p, true);
                    Flails.use(p, false);
                    FlailSim sim = Flails.sim(p);
                    if (sim != null && sim.mode != FlailSim.Mode.IDLE) {
                        throw new IllegalStateException("use started a flail move: " + sim.mode);
                    }
                    for (Zombie z : p.level().getEntitiesOfClass(Zombie.class, p.getBoundingBox().inflate(4))) {
                        p.attack(z);
                    }
                }
            }, hurt),
            new Case("launch flail throws its head out to range", launch, 5.0, 40, (p, t) -> {
                if (t == 5) {
                    Flails.use(p, true);
                } else if (t == 6) {
                    Flails.use(p, false);
                }
            }, (p, z, before) -> z.getHealth() >= before ? "not hurt at 5 blocks, health " + z.getHealth()
                : z.getTicksFrozen() <= 0 ? "not frozen (ice)" : null),
            new Case("hybrid flail spun and let go hits", hybrid, 3.0, 70, (p, t) -> {
                if (t == 5) {
                    Flails.use(p, true);
                } else if (t == 40) {
                    Flails.use(p, false);
                }
            }, hurt),
            new Case("swing, spin, let go and launch fire their flail hooks", links, 30.0, 2, (p, t) -> { }, saw("swung", "spun", "released", "launched")),
            new Case("sneak and use goes to the flail's hook (\"sneak_use\": \"hook\")", links, 30.0, 8, (p, t) -> {
                if (t == 5) {
                    p.setShiftKeyDown(true);
                    Flails.use(p, true, true);
                } else if (t == 6) {
                    Flails.use(p, false, true);
                    FlailSim sim = Flails.sim(p);
                    if (sim != null && sim.mode != FlailSim.Mode.IDLE) {
                        throw new IllegalStateException("sneak use started a flail move: " + sim.mode);
                    }
                }
            }, saw("sneak down", "sneak up")),
            new Case("a swing moves the arm and keeps the attack charge", links, 30.0, 60, (p, t) -> {
                if (t == 5) {
                    try {
                        java.lang.reflect.Field charge = net.minecraft.world.entity.LivingEntity.class.getDeclaredField("attackStrengthTicker");
                        charge.setAccessible(true);
                        charge.setInt(p, 100);
                        p.swinging = false;
                        if (!Flails.swing(p)) {
                            throw new IllegalStateException("swing refused");
                        }
                        if (!p.swinging || charge.getInt(p) != 100) {
                            throw new IllegalStateException("swinging " + p.swinging + ", attack ticks " + charge.getInt(p));
                        }
                    } catch (ReflectiveOperationException e) {
                        throw new IllegalStateException(e);
                    }
                }
            }, (p, z, before) -> null),
            new Case("a flail on cooldown doesn't swing again", links, 30.0, 12, (p, t) -> {
                if (t == 5 && !Flails.swing(p)) {
                    throw new IllegalStateException("first swing refused");
                }
                if (t == 6 && Flails.swing(p)) {
                    throw new IllegalStateException("second swing went through the cooldown");
                }
            }, (p, z, before) -> null),
            new Case("scythe whirl hits around the player", scythe, 2.0, 40, (p, t) -> {
                if (t == 5) {
                    Scythes.use(p, true, false);
                } else if (t == 35) {
                    Scythes.use(p, false, false);
                }
            }, hurt),
            new Case("scythe hooks see the move used and the hit it landed", scythe, 30.0, 2, (p, t) -> { }, saw("move whirl", "landed whirl")),
            new Case("a plain scythe attack lands as \"attack\"", scythe, 1.5, 8, (p, t) -> {
                if (t == 5) {
                    p.level().getEntitiesOfClass(Zombie.class, p.getBoundingBox().inflate(4)).forEach(p::attack);
                }
            }, saw("landed attack")),
            new Case("scythe reap pull drags a zombie in", scythe, 5.0, 8, (p, t) -> {
                if (t == 5) {
                    Scythes.use(p, true, true);
                    Scythes.use(p, false, true);
                }
            }, (p, z, before) -> z.getDeltaMovement().z < -0.1 ? null : "not pulled, motion " + z.getDeltaMovement()),
            new Case("crescent wave travels out and hits", Items.IRON_HOE, 6.0, 30, (p, t) -> {
                if (t == 5) {
                    Scythes.use(p, true, false);
                    Scythes.use(p, false, false);
                }
            }, hurt),
            // waits out the 60 tick cooldown of the wave before it
            new Case("a crescent wave hook can take the wave over", Items.IRON_HOE, 6.0, 70, (p, t) -> {
                if (t == 45) {
                    SEEN.remove("own wave");
                    ownWave = true;
                    Scythes.use(p, true, false);
                    Scythes.use(p, false, false);
                    ownWave = false;
                }
            }, (p, z, before) -> !SEEN.contains("own wave") ? "the hook was not asked" : z.getHealth() < before ? "the built-in wave still flew" : null),
            new Case("backswing sweeps the arc", Items.IRON_HOE, 2.0, 8, (p, t) -> {
                if (t == 5) {
                    ScytheSpec spec = Scythes.spec(p.getMainHandItem());
                    if (spec == null || Scythes.backswing(p, p.getMainHandItem(), spec) < 1) {
                        throw new IllegalStateException("backswing hit nothing");
                    }
                }
            }, hurt),
            new Case("a scythe kill harvests a soul", scythe, 2.0, 35, (p, t) -> {
                if (t == 5) {
                    p.level().getEntitiesOfClass(Zombie.class, p.getBoundingBox().inflate(4)).forEach(z -> z.setHealth(0.5F));
                    Scythes.use(p, true, false);
                } else if (t == 30) {
                    Scythes.use(p, false, false);
                }
            }, (p, z, before) -> Scythes.souls(p) >= 1 ? null : "no soul, alive " + z.isAlive()));
    }

    private static Item item(String path) {
        return BuiltInRegistries.ITEM.get(new ResourceLocation("fundamentum", path));
    }

    private static List<Case> cases;
    private static int index = -1, tick, passed;
    private static FakePlayer player;
    private static Zombie zombie;
    private static float health;

    private FlailSelfTest() {}

    static void init() {
        if (!Boolean.getBoolean("fundamentum.flailtest")) {
            return;
        }
        hooks();
        MinecraftForge.EVENT_BUS.addListener(FlailSelfTest::tick);
    }

    private static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        MinecraftServer server = event.getServer();
        ServerLevel level = server.overworld();
        if (index < 0) {
            if (server.getTickCount() < 40) {
                return;
            }
            level.setChunkForced(0, 0, true);
            player = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("7c1d2e3f-4a5b-4c6d-8e7f-90a1b2c3d4e5"), "flailtest"));
            for (int x = -6; x <= 6; x++) {
                for (int z = -4; z <= 12; z++) {
                    level.setBlockAndUpdate(AT.offset(x, -1, z), Blocks.STONE.defaultBlockState());
                }
            }
            cases = cases();
            index = 0;
            tick = 0;
            // The data checks: the conflicting scythe file is left out, the good ones are in, every example flail resolved.
            boolean bad = Scythes.spec(new ItemStack(Items.GOLDEN_HOE)) == null;
            report("two scythe moves on use are rejected", bad, bad ? "left out" : "it loaded");
            boolean good = Scythes.spec(new ItemStack(item("example_scythe"))) != null && Scythes.spec(new ItemStack(Items.IRON_HOE)) != null;
            report("good scythe files load", good, "example and wave scythe");
            ScytheSpec plain = Scythes.spec(new ItemStack(Items.STONE_HOE));
            boolean typeOnly = plain != null && plain.whirl == null && plain.reapPull == null && plain.crescentWave == null && plain.inputs.isEmpty();
            report("a scythe file with no moves loads as a type-only scythe", typeOnly, plain == null ? "left out" : "inputs " + plain.inputs);
            FlailSpec ks = Flails.spec(new ItemStack(item("example_flail_links")));
            boolean keys = ks != null && "hook".equals(ks.sneakUse) && !ks.draw;
            report("\"sneak_use\" and \"draw\" read", keys, ks == null ? "no spec" : ks.sneakUse + ", draw " + ks.draw);
            int flails = 0;
            for (FlailPhysics ph : FlailPhysics.values()) {
                FlailSpec s = Flails.spec(new ItemStack(item("example_flail_" + ph.id())));
                if (s != null && s.physics == ph) {
                    flails++;
                }
            }
            FlailSpec ps = Flails.spec(new ItemStack(item("example_flail_parts"))), ls = Flails.spec(new ItemStack(item("example_flail_lash")));
            if (ps != null && ps.parts != null && ps.chainSegments == 5 && ps.headHits && ls != null && ls.parts != null && !ls.headHits) {
                flails += 2;
            }
            report("every example flail resolves", flails == 6 && Flails.errors().isEmpty(), flails + "/6, errors " + Flails.errors());
            // Enchantability from the 1.21-style enchantable tags: flails and scythes are melee weapons with durability.
            StringBuilder missing = new StringBuilder();
            for (String path : List.of("example_flail_links", "example_scythe")) {
                ItemStack stack = new ItemStack(item(path));
                for (Enchantment e : List.of(Enchantments.SHARPNESS, Enchantments.SMITE, Enchantments.KNOCKBACK, Enchantments.FIRE_ASPECT,
                    Enchantments.MOB_LOOTING, Enchantments.UNBREAKING, Enchantments.MENDING, Enchantments.VANISHING_CURSE)) {
                    if (!e.canEnchant(stack)) {
                        missing.append(' ').append(path).append(':').append(e.getDescriptionId());
                    }
                }
                if (!Enchantments.SHARPNESS.canApplyAtEnchantingTable(stack) || !Enchantments.UNBREAKING.canApplyAtEnchantingTable(stack)) {
                    missing.append(' ').append(path).append(":table");
                }
            }
            report("flails and scythes take the melee weapon enchantments", missing.length() == 0, missing.length() == 0 ? "all" : "missing" + missing);
        }
        if (index >= cases.size()) {
            LOG.info("FLAILTEST DONE {}/{}", passed, cases.size() + 6);
            server.halt(false);
            index = Integer.MAX_VALUE / 2;
            return;
        }
        Case c = cases.get(index);
        // In a fresh world the chunk forced above is not ticking entities yet, so a husk added now would never be hit.
        if (tick == 0 && !level.isPositionEntityTicking(AT.offset(0, 0, 3))) {
            return;
        }
        FakePlayer p = player;
        tick++;
        try {
            if (tick == 1) {
                p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(c.item()));
                p.moveTo(AT.getX() + 0.5, AT.getY(), AT.getZ() + 0.5, 0.0F, 0.0F);
                p.setYHeadRot(0.0F);
                p.setShiftKeyDown(false);
                // A husk: a zombie that doesn't burn in daylight (a burning zombie would pass "was hurt" by itself).
                Zombie z = EntityType.HUSK.create(level);
                z.moveTo(AT.getX() + 0.5, AT.getY(), AT.getZ() + 0.5 + c.ahead(), 180.0F, 0.0F);
                z.setNoAi(true);
                z.setPersistenceRequired();
                level.addFreshEntity(z);
                zombie = z;
                health = z.getHealth();
            }
            p.getCooldowns().tick();
            c.act().at(p, tick);
            Flails.tick(p);
            Scythes.tick(p);
            if (tick >= c.ticks()) {
                String fail = c.check().fail(p, zombie, health);
                report(c.name(), fail == null, fail == null ? "health " + health + " -> " + zombie.getHealth() : fail);
                next();
            }
        } catch (RuntimeException e) {
            report(c.name(), false, e.toString());
            next();
        }
    }

    private static void next() {
        if (zombie != null) {
            zombie.discard();
        }
        Scythes.use(player, false, false);
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        Flails.tick(player);
        index++;
        tick = 0;
    }

    private static void report(String name, boolean pass, String detail) {
        if (pass) {
            passed++;
        }
        LOG.info("FLAILTEST {} {}: {}", pass ? "PASS" : "FAIL", name, detail);
    }
}
