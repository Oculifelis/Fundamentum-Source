package com.fundamentum;

import com.fundamentum.attribute.HealthCap;
import com.fundamentum.attribute.StatAttributes;
import com.fundamentum.command.Showcase;
import com.fundamentum.command.Tps;
import com.fundamentum.cosmetic.CosmeticArmor;
import com.fundamentum.creature.CreatureTypes;
import com.fundamentum.damage.DamageClasses;
import com.fundamentum.damage.Elements;
import com.fundamentum.data.DataTables;
import com.fundamentum.element.ElementInteractions;
import com.fundamentum.glow.Glows;
import com.fundamentum.hook.Hooks;
import com.fundamentum.moon.Moons;
import com.fundamentum.moon.NightEvents;
import com.fundamentum.mount.Mounts;
import com.fundamentum.portal.PortalCrafting;
import com.fundamentum.portal.PortalSelfTest;
import com.fundamentum.pose.Poses;
import com.fundamentum.sickness.Sickness;
import com.fundamentum.sky.FractalSkies;
import com.fundamentum.sky.PsychedelicMoon;
import com.fundamentum.sky.SkyConfig;
import com.fundamentum.sky.SkySelfTest;
import com.fundamentum.summon.Summons;
import com.fundamentum.trigger.Triggers;
import com.fundamentum.whip.Whips;
import com.fundamentum.whip.WhipsConfig;
import com.fundamentum.wings.Wings;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;

/**
 * Fundamentum: the shared groundwork under Oculifelis's mods. Each piece lives in its own package (attribute: the health
 * ceiling and shared combat stats; data: data tables; creature: creature types; sickness: use sickness; item: item
 * matching; slots: the wings, mount, hook, summon and quiver slots (Curios or built in); wings: Terraria-style wings;
 * cosmetic: cosmetic armour; arrow: 3D arrows; mount: summoned mounts; hook: grappling hooks; client: the hotkeys and
 * tooltips; command: /fundamentum showcase and tps; trigger: left click as a trigger; pose: how items are held, and pose
 * clips; moon: special moons and night events; summon: minions; damage: damage classes and elements; whip: cord whips;
 * glow: coloured Glowing outlines; portal: portal crafting, items thrown through a portal changing; element: elemental
 * auras, reactions and affinities; recipeview: one declaration feeds JEI, EMI and REI; sky: fractal skies and the Psychedelic Moon; biome: data-driven biome slices;
 * curve: shared curves; net: the 1.20.1 network channels; effect: data-driven status effects; armorset: armour set bonuses;
 * ammo: ammo search and quivers; mana: the mana bridge to other mods' pools; hud: HUD layer order and switches);
 * mods that rely on one list fundamentum as a required dependency.
 */
@Mod(Fundamentum.MODID)
public final class Fundamentum {
    public static final String MODID = "fundamentum";

    public Fundamentum() {
        var modBus = FMLJavaModLoadingContext.get().getModEventBus();
        // the version-neutral layer (port/): attachments, level and stack data, packets, registration
        com.fundamentum.port.Port.init(modBus);
        loadPortTest(modBus);
        com.fundamentum.config.FConfig.init();
        // every optional system is off until the config or a mod turns it on (system/Systems)
        com.fundamentum.system.Systems.init();
        com.fundamentum.system.SystemPacks.init(modBus);
        loadTest("com.fundamentum.config.ConfigSelfTest");
        com.fundamentum.event.EventHooks.init();
        loadTest("com.fundamentum.event.EventSelfTest");
        loadTest("com.fundamentum.link.LinkSelfTest");
        com.fundamentum.unlock.Unlocks.init();
        loadTest("com.fundamentum.unlock.UnlockSelfTest");
        com.fundamentum.stat.Stats.init();
        loadTest("com.fundamentum.stat.StatSelfTest");
        loadTest("com.fundamentum.attribute.ApothicSelfTest");
        loadTest("com.fundamentum.compat.jade.JadeSelfTest");
        loadTest("com.fundamentum.recipeview.RecipeViewSelfTest");
        loadTest("com.fundamentum.relic.RelicSelfTest");
        loadTest("com.fundamentum.slots.SlotSelfTest");
        loadTest("com.fundamentum.unify.UnifySelfTest");
        loadTest("com.fundamentum.system.PlainSelfTest");
        loadTest("com.fundamentum.system.PackOrderSelfTest");
        loadTest("com.fundamentum.multiblock.MultiblockSelfTest");
        com.fundamentum.port.FTransfer.init(modBus);
        com.fundamentum.transfer.Transfer.init();
        com.fundamentum.transfer.AspectPower.init();
        loadTest("com.fundamentum.transfer.TransferSelfTest");
        loadTest("com.fundamentum.compat.discount.DiscountSelfTest");
        // other mods raise a chunk's Thaumaturge aura base (aura/AuraBaseModifiers)
        com.fundamentum.aura.AuraBaseModifiers.init();
        com.fundamentum.port.FMobs.init(modBus);
        com.fundamentum.mobgoal.MobGoals.init();
        loadTest("com.fundamentum.mobgoal.MobGoalSelfTest");
        com.fundamentum.port.FClimate.init(modBus);
        com.fundamentum.climate.Seasons.init();
        loadTest("com.fundamentum.climate.ClimateSelfTest");
        com.fundamentum.food.Food.init();
        loadTest("com.fundamentum.food.FoodSelfTest");
        com.fundamentum.survival.Survival.init();
        loadTest("com.fundamentum.survival.SurvivalSelfTest");
        com.fundamentum.dodge.Dodges.init();
        com.fundamentum.poise.Poise.init();
        com.fundamentum.shield.Parry.init();
        com.fundamentum.fx.Shake.init();
        loadTest("com.fundamentum.combat.CombatSelfTest");
        loadTest("com.fundamentum.dodge.DodgeSelfTest");
        com.fundamentum.weight.Weights.init();
        loadTest("com.fundamentum.weight.WeightSelfTest");
        loadTest("com.fundamentum.port.PerfSelfTest");
        var context = ModLoadingContext.get();
        if (com.fundamentum.system.Systems.on(com.fundamentum.system.Systems.HEALTH_CAP)) HealthCap.lift();
        DataTables.init();
        StatAttributes.init(modBus);
        com.fundamentum.attribute.DefenceStats.init();
        com.fundamentum.attribute.ExtraStats.init();
        com.fundamentum.attribute.OffenceStats.init();
        loadTest("com.fundamentum.attribute.OffenceSelfTest");
        com.fundamentum.attribute.MagicStats.init();
        loadTest("com.fundamentum.attribute.MagicSelfTest");
        loadTest("com.fundamentum.attribute.SurvivalStatsSelfTest");
        loadTest("com.fundamentum.attribute.MovementSelfTest");
        loadTest("com.fundamentum.attribute.UtilitySelfTest");
        loadTest("com.fundamentum.attribute.DefenceSelfTest");
        Elements.init();
        com.fundamentum.damage.DataElements.init();
        DamageClasses.init();
        ElementInteractions.init(modBus);
        com.fundamentum.soulfire.SoulFlames.init(modBus);
        com.fundamentum.weapon.ClaimCheck.init();
        com.fundamentum.shield.Shields.init(modBus);
        com.fundamentum.effect.Effects.init(modBus);
        com.fundamentum.armorset.ArmorSets.init(modBus);
        com.fundamentum.ammo.Ammo.init(modBus);
        loadSystemsTest(modBus);
        context.registerConfig(ModConfig.Type.COMMON, com.fundamentum.soulfire.SoulFireConfig.SPEC, "fundamentum-soulfire.toml");
        CreatureTypes.init();
        Sickness.init(modBus);
        Wings.init();
        CosmeticArmor.init(modBus);
        com.fundamentum.slots.Slots.init();
        Mounts.init(modBus);
        Hooks.init(modBus);
        Summons.init(modBus);
        com.fundamentum.summon.Sentries.init(modBus);
        com.fundamentum.summon.SummonToggle.init();
        loadTest("com.fundamentum.summon.SummonToggleSelfTest");
        loadTest("com.fundamentum.mount.MountSelfTest");
        loadTest("com.fundamentum.covtest.CovSelfTest");
        com.fundamentum.faction.Factions.init();
        loadTest("com.fundamentum.faction.FactionSelfTest");
        com.fundamentum.hire.Hiring.init();
        loadTest("com.fundamentum.hire.HireSelfTest");
        com.fundamentum.party.Parties.init();
        loadTest("com.fundamentum.party.PartySelfTest");
        com.fundamentum.quest.Quests.init();
        com.fundamentum.condition.ConditionalTags.init();
        com.fundamentum.quest.QuestNpcs.init(modBus);
        loadTest("com.fundamentum.quest.QuestSelfTest");
        loadTest("com.fundamentum.losstest.LossSelfTest");
        loadTest("com.fundamentum.claimtest.ClaimSelfTest");
        com.fundamentum.religion.Religion.init();
        loadTest("com.fundamentum.religion.ReligionSelfTest");
        loadTest("com.fundamentum.script.ScriptSelfTest");
        com.fundamentum.spear.Spears.init(modBus);
        com.fundamentum.gauntlet.Gauntlets.init(modBus);
        com.fundamentum.thrown.ThrownWeapons.init(modBus);
        TypesSelfTest.init();
        Showcase.init();
        Tps.init();
        Triggers.init(modBus);
        Whips.init(modBus);
        com.fundamentum.enchant.FEnchantments.init(modBus);
        com.fundamentum.flail.Flails.init(modBus);
        com.fundamentum.ball.PhysicsBalls.init(modBus);
        loadTest("com.fundamentum.ball.BallSelfTest");
        com.fundamentum.item.ItemStats.init();
        com.fundamentum.trait.Traits.init(modBus);
        loadTest("com.fundamentum.trait.TraitSelfTest");
        com.fundamentum.trade.Trades.init();
        Glows.init(modBus);
        context.registerConfig(ModConfig.Type.CLIENT, WhipsConfig.SPEC);
        Poses.init(modBus);
        Moons.init(modBus);
        NightEvents.init(modBus);
        PortalCrafting.init(modBus);
        com.fundamentum.relic.Relics.init(modBus);
        // recipe viewer pages (JEI, EMI, REI): portal crafting and relic info
        com.fundamentum.portal.PortalViews.init();
        com.fundamentum.relic.RelicViews.init();
        com.fundamentum.bossbag.BagPreview.init();
        com.fundamentum.bossbag.BagViews.init();
        com.fundamentum.loot.LootViews.init();
        com.fundamentum.effect.EffectCureViews.init();
        com.fundamentum.element.ElementReactionViews.init();
        com.fundamentum.moon.MoonViews.init();
        com.fundamentum.scythe.ScytheViews.init();
        com.fundamentum.armorset.ArmorSetViews.init();
        PortalSelfTest.init();
        FractalSkies.init();
        PsychedelicMoon.init();
        SkySelfTest.init();
        context.registerConfig(ModConfig.Type.COMMON, PsychedelicMoon.SPEC);
        context.registerConfig(ModConfig.Type.CLIENT, SkyConfig.SPEC, "fundamentum-sky-client.toml");
        context.registerConfig(ModConfig.Type.CLIENT, com.fundamentum.client.ItemHudConfig.SPEC, "fundamentum-hud-client.toml");
        com.fundamentum.biome.BiomeSlices.init();
        context.registerConfig(ModConfig.Type.COMMON, com.fundamentum.biome.BiomeSlicesConfig.SPEC, "fundamentum-biomes.toml");
        // bosses, boss music, loot helpers, material sets
        com.fundamentum.music.BossMusic.init(modBus);
        com.fundamentum.boss.Bosses.init(modBus);
        com.fundamentum.loot.Loots.init(modBus);
        com.fundamentum.bossbag.BossBags.init(modBus);
        com.fundamentum.guide.book.GuideBooks.init(modBus);
        com.fundamentum.material.Materials.init(modBus);
        com.fundamentum.unify.UnifyHooks.init(modBus);
        com.fundamentum.multiblock.Multiblocks.init();
        context.registerConfig(ModConfig.Type.COMMON, com.fundamentum.material.MaterialConfig.SPEC, "fundamentum-materials.toml");
        // music rules (music/MusicDirector, boss music included) and the guide (guide/Guides)
        com.fundamentum.music.MusicDirector.init();
        loadTest("com.fundamentum.music.MusicSelfTest");
        com.fundamentum.guide.Guides.init();
        loadTest("com.fundamentum.guide.GuideSelfTest");
        if (FMLEnvironment.dist.isClient()) {
            FundamentumClient.init();
        }
    }

    /** A self test with a no-argument {@code init()}, only when its source folder is on the class path (-P<name>test). */
    private static void loadTest(String className) {
        try {
            Class.forName(className).getMethod("init").invoke(null);
        } catch (ClassNotFoundException absent) {
            // a normal build
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The porting layer test, only when {@code src/porttest} is on the class path (-Pporttest). */
    private static void loadPortTest(net.minecraftforge.eventbus.api.IEventBus modBus) {
        try {
            Class.forName("com.fundamentum.port.PortSelfTest").getMethod("init").invoke(null);
        } catch (ClassNotFoundException absent) {
            // a normal build
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The systems test (effects, armour sets, ammo, shield block events), only when {@code src/systemstest} is on the class path (-Psystemstest). */
    private static void loadSystemsTest(net.minecraftforge.eventbus.api.IEventBus modBus) {
        try {
            Class.forName("com.fundamentum.SystemsSelfTest").getMethod("init", net.minecraftforge.eventbus.api.IEventBus.class).invoke(null, modBus);
        } catch (ClassNotFoundException absent) {
            // a normal build
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
