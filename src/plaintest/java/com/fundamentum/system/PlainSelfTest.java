package com.fundamentum.system;

import com.fundamentum.port.FId;
import com.fundamentum.port.FLife;
import com.fundamentum.port.FReg;
import com.fundamentum.unify.Unify;
import com.fundamentum.unify.UnifyHooks;
import com.fundamentum.unify.UnifyMap;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The plain-install test, only in {@code gradlew runServer -Pplaintest} (world under run-plaintest). Fundamentum alone
 * must change nothing: every system is off, no system pack is offered, and unify leaves a Goety-like craft alone
 * ({@code plaintest:magic_emerald} shares the emerald gem tag, as Goety's Awakened Emerald does). Then unify is switched
 * on in its config, the bestiary in the systems config, and the elements called on through the API; after a /reload
 * those are on, their packs are loaded, a plain duplicate emerald is unified and the magic emerald still is not. The same
 * file on every version. Writes plaintest-result.txt and stops the server. Log lines start with PLAINTEST.
 */
public final class PlainSelfTest {
    private PlainSelfTest() { }

    private static final Logger LOG = LoggerFactory.getLogger("Fundamentum");
    private static final List<String> LINES = new ArrayList<>();
    private static boolean failed;
    private static int ticks;

    static FReg.Ref<Item> MAGIC_EMERALD, EMERALD;

    public static void init() {
        if (System.getProperty("fundamentum.plaintest") == null) return;
        MAGIC_EMERALD = FReg.item(id("magic_emerald"), new Item.Properties());
        EMERALD = FReg.item(id("emerald"), new Item.Properties());
        FLife.serverTick(PlainSelfTest::tick);
    }

    private static FId id(String s) {
        return FId.of("plaintest", s);
    }

    private static void check(boolean ok, String what) {
        String line = (ok ? "PASS " : "FAIL ") + what;
        if (!ok) failed = true;
        LINES.add(line);
        if (ok) LOG.info("PLAINTEST {}", line);
        else LOG.error("PLAINTEST {}", line);
    }

    private static boolean packs(MinecraftServer server, boolean available) {
        for (String p : available ? server.getPackRepository().getAvailableIds() : server.getPackRepository().getSelectedIds()) {
            if (p.startsWith("mod/fundamentum:packs/")) return true;
        }
        return false;
    }

    private static boolean selected(MinecraftServer server, String pack) {
        return server.getPackRepository().getSelectedIds().contains("mod/fundamentum:packs/" + pack);
    }

    private static void tick(MinecraftServer server) {
        ticks++;
        try {
            if (ticks == 40) plain(server);
            else if (ticks == 200) enabled(server);
            else return;
        } catch (Throwable t) {
            LOG.error("PLAINTEST threw", t);
            check(false, "threw " + t);
            ticks = 200;
        }
        if (ticks < 200) return;
        Unify.ENABLED.reset();
        Systems.configSwitch(Systems.BESTIARY).reset();
        LINES.add(failed ? "RESULT FAIL" : "RESULT PASS");
        LOG.info("PLAINTEST RESULT {}", failed ? "FAIL" : "PASS");
        try {
            Files.write(Path.of("plaintest-result.txt"), LINES);
        } catch (IOException e) {
            LOG.error("PLAINTEST could not write the result file", e);
        }
        server.halt(false);
    }

    private static void plain(MinecraftServer server) {
        List<String> on = new ArrayList<>();
        for (String s : Systems.all()) if (Systems.on(s)) on.add(s);
        check(on.isEmpty(), "every system is off on a plain install " + on);
        check(!Systems.dependentsPresent(), "no installed mod depends on Fundamentum");
        check(!packs(server, true), "no system pack is offered");
        check(!Unify.active() && Unify.map().isEmpty(), "unify is off and has no map");
        check(id("magic_emerald").equals(UnifyHooks.shapelessResult(server, id("infuse"))), "the magic emerald craft gives the magic emerald");
        check(id("emerald").equals(UnifyHooks.shapelessResult(server, id("make_emerald"))), "a duplicate emerald craft is left alone too");
        check(!Systems.descriptions("minecraft") && Systems.descriptions("fundamentum"), "other mods' items get no description lines");

        // the rule unify uses, on Goety's own ids
        FId gem = FId.of("c", "gems/emerald");
        FId block = FId.of("c", "storage_blocks/emerald");
        check(UnifyMap.extraWords(FId.of("minecraft", "emerald"), gem).isEmpty()
            && UnifyMap.extraWords(FId.of("goety", "magic_emerald"), gem).equals(Set.of("magic"))
            && UnifyMap.extraWords(FId.of("goety", "awakened_emerald_block"), block).equals(Set.of("awakened"))
            && UnifyMap.extraWords(FId.of("minecraft", "emerald_block"), block).isEmpty(), "Goety's emeralds have their own words");
        check(UnifyMap.extraWords(FId.of("create", "deepslate_zinc_ore"), FId.of("c", "ores/zinc")).isEmpty()
            && UnifyMap.extraWords(FId.of("thermal", "raw_nickel"), FId.of("c", "raw_materials/nickel")).isEmpty()
            && UnifyMap.extraWords(FId.of("immersiveengineering", "plate_copper"), FId.of("c", "plates/copper")).isEmpty()
            && UnifyMap.extraWords(FId.of("minecraft", "stick"), FId.of("c", "rods/wooden")).isEmpty(), "form and stone words are not counted");
        check(UnifyMap.extraWords(FId.of("gtceu", "aluminium_dust"), FId.of("c", "dusts/aluminum")).isEmpty()
            && UnifyMap.extraWords(FId.of("electrodynamics", "dustbronze"), FId.of("c", "dusts/bronze")).isEmpty()
            && UnifyMap.extraWords(FId.of("tfc", "metal/ingot/brass"), FId.of("c", "ingots/brass")).isEmpty()
            && UnifyMap.extraWords(FId.of("simpleores", "mythril_ingot"), FId.of("c", "ingots/mithril")).isEmpty(), "spellings and run-together names still count as duplicates");
        check(UnifyMap.extraWords(FId.of("anvilcraft", "copper_pressure_plate"), FId.of("c", "plates/copper")).equals(Set.of("pressure"))
            && UnifyMap.extraWords(FId.of("ae2", "charged_certus_quartz_crystal"), FId.of("c", "gems/certus_quartz")).equals(Set.of("charged"))
            && UnifyMap.extraWords(FId.of("old_elysium", "poor_iron_ingot"), FId.of("c", "ingots/iron")).equals(Set.of("poor")), "other distinct items keep their words");

        // switch three systems on: unify and the bestiary by config, the elements by a mod's call
        Unify.ENABLED.set(true);
        Systems.configSwitch(Systems.BESTIARY).set(true);
        Systems.use(Systems.ELEMENTS);
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), "reload");
    }

    private static void enabled(MinecraftServer server) {
        check(Unify.active() && Systems.on(Systems.BESTIARY) && Systems.on(Systems.ELEMENTS), "config and a mod's call switch systems on");
        check(!Systems.on(Systems.SOUL_FIRE) && !Systems.on(Systems.HEALTH_CAP), "systems nobody called on stay off");
        check(selected(server, "elements_default") && selected(server, "bestiary"), "their packs load on /reload");
        check(!selected(server, "soul_fire") && !selected(server, "slot_wings"), "other packs stay out");
        UnifyMap map = Unify.map();
        check(FId.of("minecraft", "emerald").equals(map.target(id("emerald"))), "a plain duplicate emerald is unified");
        check(map.target(id("magic_emerald")) == null, "the magic emerald is not unified");
        check(id("magic_emerald").equals(UnifyHooks.shapelessResult(server, id("infuse"))), "the magic emerald craft still gives the magic emerald");
        check(FId.of("minecraft", "emerald").equals(UnifyHooks.shapelessResult(server, id("make_emerald"))), "the duplicate emerald craft now gives an emerald");
    }
}
