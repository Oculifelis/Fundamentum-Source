package com.fundamentum.system;

import com.fundamentum.party.Parties;
import com.fundamentum.party.PartyConfig;
import com.fundamentum.port.FId;
import com.fundamentum.port.FLife;
import com.fundamentum.port.FReg;
import com.fundamentum.port.FVanilla;
import com.fundamentum.summon.SummonToggle;
import com.fundamentum.unify.Unify;
import com.fundamentum.unify.UnifyHooks;
import com.fundamentum.unify.UnifyMap;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The plain-install test, only in {@code gradlew runServer -Pplaintest} (world under run-plaintest). Fundamentum alone
 * must change nothing: every system is off, no system pack is offered, and unify leaves a Goety-like craft alone
 * ({@code plaintest:magic_emerald} shares the emerald gem tag, as Goety's Awakened Emerald does). Then unify is switched
 * on in its config, the bestiary in the systems config, and the elements called on through the API; after a /reload
 * those are on, their packs are loaded, a quest from a datapack has turned quests on, a plain duplicate emerald is unified and the magic emerald still is not. The same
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
        dropQuestPack();    // from a run that was cut short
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
            if (p.startsWith("mod/fundamentum:datapacks/")) return true;
        }
        return false;
    }

    private static boolean selected(MinecraftServer server, String pack) {
        return server.getPackRepository().getSelectedIds().contains("mod/fundamentum:datapacks/" + pack);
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
        dropQuestPack();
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

        gated(server);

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
        addQuestPack(server);
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), "reload");
    }

    private static boolean usable(MinecraftServer server, ServerPlayer p, String command) {
        var node = server.getCommands().getDispatcher().getRoot().getChild(command);
        return node != null && node.canUse(server.createCommandSourceStack().withEntity(p));
    }

    /** Parties, quests, hiring, gods and dodges: off, on by config, on by a mod's call, on in a world that has some saved. */
    private static void gated(MinecraftServer server) {
        ServerPlayer a = FVanilla.fakePlayer(server.overworld(), "plain_anna");
        ServerPlayer b = FVanilla.fakePlayer(server.overworld(), "plain_bram");
        for (String c : List.of("party", "quests", "hire", "gods")) check(!usable(server, a, c), "a player has no /" + c);
        check(Systems.active().isEmpty(), "the list players are sent is empty " + Systems.active());

        // the file Fundamentum writes says enabled: true, but only as a commented default
        String file = "";
        try {
            file = Files.readString(PartyConfig.enabled.config().globalFile());
        } catch (IOException e) {
            LOG.error("PLAINTEST could not read the party config", e);
        }
        check(file.contains("// \"enabled\": true") && PartyConfig.enabled.get() && !Systems.on(Systems.PARTIES),
            "the written default in party.json5 does not turn parties on");
        PartyConfig.enabled.set(true);
        check(Systems.on(Systems.PARTIES) && usable(server, a, "party"), "enabled set to true in party.json5 does");
        PartyConfig.enabled.reset();
        check(!Systems.on(Systems.PARTIES), "and taking it out turns them off again");

        for (String s : List.of(Systems.PARTIES, Systems.QUESTS, Systems.HIRING, Systems.RELIGION, Systems.DODGE, Systems.SUMMONS)) {
            Systems.configSwitch(s).set(true);
            boolean on = Systems.on(s) && Systems.active().equals(Set.of(s));
            Systems.configSwitch(s).reset();
            check(on && !Systems.on(s), s + " goes on and off with its switch in systems.json5, alone");
        }

        check(Parties.invite(a, b) == null && Parties.accept(b, null) == null && Systems.on(Systems.PARTIES), "a mod that forms a party has parties on");
        Systems.forgetWorld();
        check(!Systems.on(Systems.PARTIES), "parties are off before the world's saved data is looked at");
        Parties.worldLoaded(server);
        check(Systems.on(Systems.PARTIES) && usable(server, a, "party"), "a world with a saved party keeps parties on");
        PartyConfig.enabled.set(false);
        check(!Systems.on(Systems.PARTIES) && !usable(server, a, "party"), "enabled set to false in party.json5 keeps them off all the same");
        PartyConfig.enabled.reset();
        Parties.disband(a);
        Systems.forgetWorld();
        Parties.worldLoaded(server);
        check(!Systems.on(Systems.PARTIES), "a world whose parties are gone has them off");

        SummonToggle.enabled(a);
        check(Systems.on(Systems.SUMMONS), "a mod reading the summon switch turns its key on");
        Systems.forgetWorld();
        Systems.use(Systems.HIRING);
        check(Systems.on(Systems.HIRING) && usable(server, a, "hire"), "a mod's call turns hiring on");
        Systems.forget(Systems.HIRING);
        check(Systems.active().isEmpty(), "everything is off again " + Systems.active());
    }

    private static final Path QUEST_PACK = Path.of("world", "datapacks", "plainquest");
    private static final String QUEST = "data/plaintest/fundamentum/quests/dirt.json";

    private static void addQuestPack(MinecraftServer server) {
        try (InputStream meta = PlainSelfTest.class.getResourceAsStream("/datapacks/bestiary/pack.mcmeta")) {
            Files.createDirectories(QUEST_PACK.resolve(QUEST).getParent());
            Files.write(QUEST_PACK.resolve("pack.mcmeta"), meta.readAllBytes());
            Files.writeString(QUEST_PACK.resolve(QUEST), "{\"name\": \"Dirt\", \"objectives\": [{\"type\": \"collect\", \"item\": \"minecraft:dirt\", \"count\": 1}]}");
        } catch (IOException | RuntimeException e) {
            LOG.error("PLAINTEST could not write the quest pack", e);
        }
    }

    private static void dropQuestPack() {
        try {
            Files.deleteIfExists(QUEST_PACK.resolve(QUEST));
            Files.deleteIfExists(QUEST_PACK.resolve("pack.mcmeta"));
        } catch (IOException e) {
            LOG.error("PLAINTEST could not remove the quest pack", e);
        }
    }

    private static void enabled(MinecraftServer server) {
        check(Unify.active() && Systems.on(Systems.BESTIARY) && Systems.on(Systems.ELEMENTS), "config and a mod's call switch systems on");
        check(!Systems.on(Systems.SOUL_FIRE) && !Systems.on(Systems.HEALTH_CAP), "systems nobody called on stay off");
        check(selected(server, "elements_default") && selected(server, "bestiary"), "their packs load on /reload");
        check(!selected(server, "soul_fire") && !selected(server, "slot_wings"), "other packs stay out");
        ServerPlayer p = FVanilla.fakePlayer(server.overworld(), "plain_quest");
        check(Systems.on(Systems.QUESTS) && usable(server, p, "quests"), "a datapack with a quest turns quests and /quests on");
        check(!Systems.on(Systems.PARTIES) && !usable(server, p, "party") && !usable(server, p, "hire"), "parties and hiring stay off beside it");
        UnifyMap map = Unify.map();
        check(FId.of("minecraft", "emerald").equals(map.target(id("emerald"))), "a plain duplicate emerald is unified");
        check(map.target(id("magic_emerald")) == null, "the magic emerald is not unified");
        check(id("magic_emerald").equals(UnifyHooks.shapelessResult(server, id("infuse"))), "the magic emerald craft still gives the magic emerald");
        check(FId.of("minecraft", "emerald").equals(UnifyHooks.shapelessResult(server, id("make_emerald"))), "the duplicate emerald craft now gives an emerald");
    }
}
