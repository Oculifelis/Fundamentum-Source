package com.fundamentum.system;

import com.fundamentum.element.ElementReactions;
import com.fundamentum.port.FId;
import com.fundamentum.port.FLife;
import com.fundamentum.port.FTags;
import com.fundamentum.unify.UnifyHooks;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.Blocks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The datapack order test, only with {@code -Ppackordertest} (world under run-packordertest): a world's own datapacks
 * must win over Fundamentum's built-in ones. The same file on every version. Three server runs:
 * <ul>
 * <li>{@code runPackOrderFresh} makes a new world that already holds a datapack changing a reaction, the bestiary recipe,
 * two tags and a slot file, and reads back what the server uses. Then a second pack, a system turned on, both packs off
 * again, and an order set by hand with /datapack.</li>
 * <li>{@code runPackOrderAgain} starts that world once more: the order set by hand is still there.</li>
 * <li>{@code runPackOrderOld} starts a world that this test's fresh run made with Fundamentum 2.8.0.2 (put in place by
 * hand): the wrong saved order is corrected, the rest of the player's order and a disabled pack stay.</li>
 * </ul>
 * Stops the server when done. Log lines start with PACKORDER.
 */
public final class PackOrderSelfTest {
    private PackOrderSelfTest() { }

    private static final Logger LOG = LoggerFactory.getLogger("Fundamentum");
    private static final String MODE = System.getProperty("fundamentum.packorder");
    /** The folder of the built-in packs in the jar: packs/ up to 2.8.0.2, datapacks/ after. */
    private static final String FOLDER = PackOrderSelfTest.class.getResource("/datapacks/bestiary/pack.mcmeta") != null ? "datapacks/" : "packs/";
    private static final String OURS = "mod/fundamentum:" + FOLDER;
    private static final String WORLD = "file/a_world", LATE = "file/b_late";
    private static final Path DATAPACKS = Path.of("world", "datapacks");
    private static final Path RESULT = Path.of("packorder-result.txt");
    private static final int GIVE_UP = 2400;

    private record Step(Runnable action, BooleanSupplier done, Runnable check) {}

    private static final List<String> LINES = new ArrayList<>();
    private static final Deque<Step> STEPS = new ArrayDeque<>();
    private static MinecraftServer server;
    private static boolean failed;
    private static int ticks, waited, settle;
    private static Step current;

    public static void init() {
        if (MODE == null) return;
        if (MODE.equals("fresh")) {
            Systems.configSwitch(Systems.slot("mount")).reset();
            Systems.configSwitch(Systems.slot("quiver")).reset();
            try {
                wipe(Path.of("world"));
                writePack("a_world", 7, true);
            } catch (IOException e) {
                throw new IllegalStateException("could not prepare the test world", e);
            }
        }
        FLife.serverTick(PackOrderSelfTest::tick);
    }

    private static void check(boolean ok, String what) {
        if (!ok) failed = true;
        LINES.add(MODE + (ok ? " PASS " : " FAIL ") + what);
        if (ok) LOG.info("PACKORDER {} PASS {}", MODE, what);
        else LOG.error("PACKORDER {} FAIL {}", MODE, what);
    }

    private static void tick(MinecraftServer s) {
        server = s;
        if (++ticks < 40) return;
        try {
            if (ticks == 40) {
                LOG.info("PACKORDER {} order {}", MODE, selected());
                switch (MODE) {
                    case "fresh" -> fresh();
                    case "again" -> again();
                    case "old" -> old();
                    default -> check(false, "unknown mode");
                }
            }
            if (current == null) {
                current = STEPS.poll();
                if (current == null) {
                    finish();
                    return;
                }
                waited = settle = 0;
                current.action().run();
            } else if (current.done().getAsBoolean()) {
                if (++settle < 10) return;
                LOG.info("PACKORDER {} order {}", MODE, selected());
                current.check().run();
                current = null;
            } else if (++waited > GIVE_UP) {
                check(false, "a step never finished, order " + selected());
                finish();
            }
        } catch (Throwable t) {
            LOG.error("PACKORDER threw", t);
            check(false, "threw " + t);
            finish();
        }
    }

    private static void finish() {
        LINES.add(MODE + (failed ? " RESULT FAIL" : " RESULT PASS"));
        LOG.info("PACKORDER {} SELFTEST {}", MODE, failed ? "FAIL" : "PASS");
        try {
            Files.write(RESULT, LINES, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (IOException e) {
            LOG.error("PACKORDER could not write the result file", e);
        }
        ticks = Integer.MIN_VALUE;
        server.halt(false);
    }

    // ---- the three runs

    private static void fresh() {
        worldWins("a pack in the folder when the world is made");
        step(() -> {
            write(() -> writePack("b_late", 9, false));
            Systems.configSwitch(Systems.slot("mount")).set(true);
            command("reload");
        }, () -> has(LATE) && has(OURS + "slot_mount"), () -> {
            check(reaction() == 9, "a pack added later wins over ours and the older pack: melt x" + reaction());
            below("slot_mount", "a system turned on in a running world");
        });
        step(() -> command("datapack disable \"" + LATE + "\""), () -> !has(LATE), () -> { });
        step(() -> command("datapack disable \"" + WORLD + "\""), () -> !has(WORLD), () -> {
            check(reaction() == 2, "with no world pack our reaction is used: melt x" + reaction());
            check(recipe().equals("fundamentum:guide_book"), "with no world pack our bestiary recipe is used: " + recipe());
            check(soulFire() && !lashMissing(), "with no world pack our tags are used");
            check(slotFile().isEmpty(), "with no world pack our slot file is used");
        });
        step(() -> command("datapack enable \"" + WORLD + "\""), () -> has(WORLD), () -> worldWins("a pack enabled again"));
        // an order set by hand: the later pack under the first, our bestiary on top, one of our packs off
        step(() -> command("datapack enable \"" + LATE + "\" before \"" + WORLD + "\""), () -> has(LATE),
            () -> check(reaction() == 7, "/datapack enable before: melt x" + reaction()));
        step(() -> command("datapack disable \"" + OURS + "slot_wings\""), () -> !has(OURS + "slot_wings"), () -> { });
        step(() -> command("datapack disable \"" + OURS + "bestiary\""), () -> !has(OURS + "bestiary"), () -> { });
        step(() -> command("datapack enable \"" + OURS + "bestiary\" last"), () -> has(OURS + "bestiary"), () -> {
            check(recipe().equals("fundamentum:guide_book"), "our pack put last by hand wins: " + recipe());
            Systems.configSwitch(Systems.slot("quiver")).set(true);     // for the next start
        });
    }

    private static void again() {
        check(recipe().equals("fundamentum:guide_book") && index(OURS + "bestiary") > index(WORLD), "our pack put last by hand stays there after a restart: " + recipe());
        kept();
        check(reaction() == 7 && soulFireReplaced() && !slotFile().isEmpty(), "the world's pack still wins over the rest");
        below("slot_quiver", "a system turned on before a start");
        below("slot_mount", "a system turned on earlier");
    }

    private static void old() {
        worldWins("an old world with our packs saved on top");
        kept();
        for (String p : List.of("elements_default", "bestiary", "soul_fire", "slot_hook", "slot_mount", "slot_quiver")) below(p, "an old world");
        List<String> left = new ArrayList<>(selected());
        left.addAll(server.getWorldData().getDataConfiguration().dataPacks().getDisabled());
        left.removeIf(p -> !p.startsWith("mod/fundamentum:packs/"));
        check(left.isEmpty(), "no pack is left under its old name " + left);
    }

    /** What the player set by hand for other packs, and the pack they turned off. */
    private static void kept() {
        check(index(LATE) >= 0 && index(LATE) < index(WORLD), "the order set by hand between two world packs is kept");
        check(server.getPackRepository().getAvailableIds().contains(OURS + "slot_wings") && !has(OURS + "slot_wings"), "a pack of ours turned off by hand stays off");
    }

    private static void worldWins(String when) {
        check(reaction() == 7, when + " changes the melt reaction: x" + reaction());
        check(recipe().equals("minecraft:paper"), when + " changes the bestiary recipe: gives " + recipe());
        check(soulFireReplaced(), when + " replaces the soul fire block tag");
        if (resource(ENCHANT_TAG_FILE) != null) check(lashMissing(), when + " replaces an enchantment tag");
        check(!slotFile().isEmpty(), when + " changes a slot file");
        for (String p : List.of("elements_default", "bestiary", "soul_fire", "slot_hook")) below(p, when);
    }

    private static void below(String pack, String when) {
        int ours = index(OURS + pack);
        check(ours >= 0 && ours < index(WORLD), when + ": " + pack + " is on and under the world's pack (" + ours + " of " + index(WORLD) + ")");
    }

    // ---- what the server uses

    private static List<String> selected() {
        return List.copyOf(server.getPackRepository().getSelectedIds());
    }

    private static int index(String pack) {
        return selected().indexOf(pack);
    }

    private static boolean has(String pack) {
        return index(pack) >= 0;
    }

    private static float reaction() {
        for (var e : ElementReactions.all()) {
            if (e.getKey().toString().equals("fundamentum:melt")) return e.getValue().damage().multiplier();
        }
        return -1;
    }

    private static String recipe() {
        return String.valueOf(UnifyHooks.shapelessResult(server, FId.of("fundamentum", "bestiary")));
    }

    private static boolean soulFire() {
        return Blocks.SOUL_FIRE.defaultBlockState().is(FTags.block(FId.of("fundamentum", "soul_fire_sources")));
    }

    private static boolean soulFireReplaced() {
        return !soulFire() && Blocks.TORCH.defaultBlockState().is(FTags.block(FId.of("fundamentum", "soul_fire_sources")));
    }

    private static boolean lashMissing() {
        if (resource(ENCHANT_TAG_FILE) == null) return false;
        var tag = server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(FTags.of(Registries.ENCHANTMENT, FId.of("minecraft", "in_enchanting_table")));
        var lash = ResourceKey.create(Registries.ENCHANTMENT, FId.of("fundamentum", "lash").vanilla());
        return tag.isPresent() && tag.get().stream().noneMatch(h -> h.is(lash));
    }

    /** The marker the world's pack puts in the hook slot file, or "" (Curios need not be installed). */
    private static String slotFile() {
        var file = server.getResourceManager().getResource(FId.of("fundamentum", "curios/entities/hook.json").vanilla());
        if (file.isEmpty()) return "";
        try (Reader r = file.get().openAsReader()) {
            JsonObject o = JsonParser.parseReader(r).getAsJsonObject();
            return o.has("packordertest") ? o.get("packordertest").getAsString() : "";
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- steps and packs

    private static void step(Runnable action, BooleanSupplier done, Runnable check) {
        STEPS.add(new Step(action, done, check));
    }

    private static void command(String c) {
        LOG.info("PACKORDER {} /{}", MODE, c);
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), c);
    }

    private interface Write {
        void run() throws IOException;
    }

    private static void write(Write w) {
        try {
            w.run();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static final String REACTION_FILE = "elements_default/data/fundamentum/fundamentum/element_reaction/melt.json";
    private static final String SLOT_FILE = "slot_hook/data/fundamentum/curios/entities/hook.json";
    private static final String ENCHANT_TAG_FILE = "enchantments_whips/data/minecraft/tags/enchantment/in_enchanting_table.json";

    private static JsonObject resource(String file) {
        try (InputStream in = PackOrderSelfTest.class.getResourceAsStream("/" + FOLDER + file)) {
            return in == null ? null : JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Copies files of our packs, changed, into world/datapacks/<name>, so each version gets its own format. */
    private static void writePack(String name, float melt, boolean all) throws IOException {
        Path pack = DATAPACKS.resolve(name);
        put(pack, "elements_default/pack.mcmeta", resource("elements_default/pack.mcmeta"));
        JsonObject reaction = resource(REACTION_FILE);
        reaction.getAsJsonObject("damage").addProperty("multiplier", melt);
        put(pack, REACTION_FILE, reaction);
        if (!all) return;
        for (String folder : List.of("recipe", "recipes")) {
            String file = "bestiary/data/fundamentum/" + folder + "/bestiary.json";
            JsonObject recipe = resource(file);
            if (recipe == null) continue;
            JsonObject result = new JsonObject();
            result.addProperty(recipe.getAsJsonObject("result").has("id") ? "id" : "item", "minecraft:paper");
            recipe.add("result", result);
            put(pack, file, recipe);
        }
        for (String folder : List.of("block", "blocks")) {
            String file = "soul_fire/data/fundamentum/tags/" + folder + "/soul_fire_sources.json";
            if (resource(file) != null) put(pack, file, tag("minecraft:torch"));
        }
        if (resource(ENCHANT_TAG_FILE) != null) put(pack, ENCHANT_TAG_FILE, tag("minecraft:sharpness"));
        JsonObject slot = resource(SLOT_FILE);
        slot.addProperty("packordertest", name);
        put(pack, SLOT_FILE, slot);
    }

    private static JsonObject tag(String value) {
        JsonObject tag = new JsonObject();
        tag.addProperty("replace", true);
        JsonArray values = new JsonArray();
        values.add(value);
        tag.add("values", values);
        return tag;
    }

    /** {@code file} starts with the name of the built-in pack it came from, which is left out. */
    private static void put(Path pack, String file, JsonObject content) throws IOException {
        Path to = pack.resolve(file.substring(file.indexOf('/') + 1));
        Files.createDirectories(to.getParent());
        Files.writeString(to, content.toString());
    }

    private static void wipe(Path world) throws IOException {
        if (!Path.of("").toAbsolutePath().endsWith("run-packordertest")) throw new IOException("not in run-packordertest");
        if (!Files.exists(world)) return;
        try (Stream<Path> files = Files.walk(world)) {
            for (Path p : files.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(p);
        }
    }
}
