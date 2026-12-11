package com.fundamentum.covtest;

import static com.fundamentum.covtest.CovSelfTest.check;

import com.fundamentum.gauntlet.Gauntlets;
import com.fundamentum.port.FLife;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The gauntlet API added after the first finisher: registering by item id, step hooks and the punch veto, named finisher
 * actions, the finisher's effects list, stacking, self effects, fire, area hit, burst color, pull and lift, the
 * charged-punch rule, and the opt-out tags. The nether brick is the test gauntlet (covtest data and tags).
 */
final class CovGauntlets {
    private CovGauntlets() { }

    private static final ResourceLocation ITEM = ResourceLocation.parse("minecraft:nether_brick");
    private static final List<String> STEPS = new ArrayList<>();
    private static boolean veto;
    private static int vetoAsked;
    private static int marks;
    private static int markN;
    private static int finishes;
    private static LivingEntity a;
    private static LivingEntity b;
    private static float bBefore;
    private static float d1;

    private static boolean near(double x, double y) {
        return Math.abs(x - y) < 1.0E-6;
    }

    /** The amplifier of the effect with this description id on the entity, or -1. */
    private static int amp(LivingEntity who, String id) {
        for (MobEffectInstance i : who.getActiveEffects()) {
            if (i.getDescriptionId().equals(id)) return i.getAmplifier();
        }
        return -1;
    }

    private static boolean tagged(Item item, String tag) {
        return new ItemStack(item).is(TagKey.create(Registries.ITEM, ResourceLocation.parse(tag)));
    }

    static void defs() {
        Gauntlets.registerAction(ResourceLocation.parse("covtest:mark"), (puncher, target, stack, params) -> {
            marks++;
            markN = params.has("n") ? params.get("n").getAsInt() : -1;
        });
        Gauntlets.register(ITEM, new Gauntlets.GauntletDefinition(9, 9, 9, Gauntlets.Finisher.DEFAULT, false)
            .withHook((puncher, target, stack, def) -> finishes++)
            .withStepHook((step, puncher, stack, target) -> STEPS.add(step + ":" + (target == a)))
            .withVeto((step, puncher, stack, target) -> {
                vetoAsked = step;
                return !veto;
            }));
        Gauntlets.GauntletDefinition def = Gauntlets.def(new ItemStack(Items.NETHER_BRICK));
        check(def != null && def.comboLength() == 2 && def.hook() != null && def.stepHook() != null && def.veto() != null,
            "gauntlet api: registering by item id works, and the data file keeps every code hook (" + def + ")");
        if (def == null) return;
        Gauntlets.Finisher f = def.finisher();
        check(near(f.damageMultiplier(), 2.0) && near(f.bonusDamage(), 4) && f.effects().size() == 2 && f.effects().get(1).stack()
            && f.effects().get(1).maxAmplifier() == 3 && f.selfEffects().size() == 1 && f.actions().size() == 1,
            "gauntlet api: bonus damage, the effects list, stacking and self effects are read (" + f + ")");
        check(near(f.igniteSeconds(), 3) && near(f.lift(), 0.6) && near(f.pull(), 0.8) && near(f.areaRadius(), 3)
            && near(f.areaDamageFraction(), 0.5) && f.areaEffects() && f.burstColor() == 0xFF4A1C && f.burstCount() == 12
            && f.charged() == Gauntlets.ChargedRule.NO_BONUS, "gauntlet api: fire, lift, pull, area, burst and the charged rule are read");
        check(Gauntlets.Finisher.DEFAULT.allEffects().isEmpty() && Gauntlets.Finisher.DEFAULT.burstColor() == -1,
            "gauntlet api: the default finisher has no effects and no burst");
        check(!tagged(Items.NETHER_BRICK, "minecraft:enchantable/sharp_weapon") && tagged(Items.NETHER_BRICK, "fundamentum:gauntlets"),
            "gauntlet tags: an item in #fundamentum:gauntlets_no_sharp stays out of sharp_weapon");
        check(tagged(Items.NETHER_BRICK, "minecraft:enchantable/fire_aspect") && tagged(Items.NETHER_BRICK, "minecraft:enchantable/weapon")
            && tagged(Items.NETHER_BRICK, "fundamentum:kind/blunt"), "gauntlet tags: the other auto-added tags still hold it");
    }

    static void start(ServerPlayer p, LivingEntity first, LivingEntity second) {
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.NETHER_BRICK));
        FLife.fireHandChanged(p);
        a = first;
        b = second;
        b.setPos(b.getX() + 1.5, b.getY(), b.getZ());
        bBefore = b.getHealth();
        veto = true;
    }

    static void vetoed(ServerPlayer p) {
        float h = a.getHealth();
        p.attack(a);
        check(h - a.getHealth() > 0, "gauntlet api: a vetoed punch still lands as a plain hit");
        check(Gauntlets.step(p) == 0 && STEPS.isEmpty() && vetoAsked == 1,
            "gauntlet api: the veto keeps the punch out of the combo (step " + Gauntlets.step(p) + ", asked for " + vetoAsked + ")");
        veto = false;
    }

    static void punch1(ServerPlayer p) {
        float h = a.getHealth();
        p.attack(a);
        d1 = h - a.getHealth();
        check(Gauntlets.step(p) == 1 && STEPS.equals(List.of("1:true")), "gauntlet api: the step hook hears step 1 (" + STEPS + ")");
    }

    static void finisher(ServerPlayer p) {
        float h = a.getHealth();
        p.attack(a);
        float d2 = h - a.getHealth();
        check(STEPS.equals(List.of("1:true", "2:true")), "gauntlet api: the step hook hears the finisher step (" + STEPS + ")");
        check(d2 > d1 * 2.0F + 3.5F, "gauntlet api: the finisher adds its bonus damage (" + d1 + " then " + d2 + ")");
        check(amp(a, "effect.minecraft.weakness") == 0 && amp(a, "effect.minecraft.slowness") == 0,
            "gauntlet api: every effect in the list lands");
        check(a.getRemainingFireTicks() > 0, "gauntlet api: the finisher sets the target on fire (" + a.getRemainingFireTicks() + ")");
        check(amp(p, "effect.minecraft.haste") == 0, "gauntlet api: the self effect lands on the puncher");
        check(b.getHealth() < bBefore && amp(b, "effect.minecraft.weakness") == 0,
            "gauntlet api: the area hit reaches a second target with damage and effects (" + bBefore + " to " + b.getHealth() + ")");
        check(marks == 2 && markN == 2, "gauntlet api: the named action runs with its own fields, also in the area (" + marks + ")");
        check(finishes == 1, "gauntlet api: the code finisher hook runs (" + finishes + ")");
    }

    static void moved() {
        a.clearFire();
        double vy = a.getDeltaMovement().y, vz = a.getDeltaMovement().z;
        check(vy > 0.1 && vz < 0, "gauntlet api: lift raises and pull draws the target in (" + a.getDeltaMovement() + ")");
    }

    static void punch3(ServerPlayer p) {
        p.attack(a);
        check(Gauntlets.step(p) == 1, "gauntlet api: the punch after a finisher starts a new combo");
    }

    static void charged(ServerPlayer p) {
        float h = a.getHealth();
        Gauntlets.markCharged(p);
        p.attack(a);
        float d = h - a.getHealth();
        check(Gauntlets.step(p) == 2 && d < d1 + 0.5F, "gauntlet api: a charged finisher with \"no_bonus\" adds no damage (" + d1 + " then " + d + ")");
        check(amp(a, "effect.minecraft.slowness") == 1, "gauntlet api: a stacking effect goes up one level (" + amp(a, "effect.minecraft.slowness") + ")");
        check(finishes == 2, "gauntlet api: the rest of a \"no_bonus\" finisher still applies (" + finishes + ")");
    }

    static void end(ServerPlayer p) {
        a.discard();
        b.discard();
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        FLife.fireHandChanged(p);
    }
}
