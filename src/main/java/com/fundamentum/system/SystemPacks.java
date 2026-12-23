package com.fundamentum.system;

import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.repository.RepositorySource;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.AddPackFindersEvent;
import net.neoforged.neoforgespi.language.IModFileInfo;
import net.neoforged.neoforgespi.language.IModInfo;

/**
 * The loader side of {@link Systems}: which installed mods depend on Fundamentum, what their jars ship, and the built-in
 * datapacks that carry each system's data. A system pack is offered only while its system is on; the check runs every
 * time the datapack list is built (world load and /reload), so a switch flipped in the config applies on the next one.
 */
public final class SystemPacks {
    private SystemPacks() { }

    private static volatile List<String> dependents;

    public static void init(IEventBus modBus) {
        Systems.loader(SystemPacks::shipped, SystemPacks::dependents);
        modBus.addListener(SystemPacks::packs);
    }

    private static void packs(AddPackFindersEvent event) {
        if (event.getPackType() != PackType.SERVER_DATA) return;
        add(event, "elements_default", () -> Systems.on(Systems.ELEMENTS));
        add(event, "soul_fire", () -> Systems.on(Systems.SOUL_FIRE));
        add(event, "bestiary", () -> Systems.on(Systems.BESTIARY));
        add(event, "spartan_traits", com.fundamentum.trait.Traits::spartanLoaded);
        for (String slot : Systems.SLOTS) {
            String system = Systems.slot(slot);
            add(event, system, () -> Systems.on(system));
        }
        for (String family : Systems.WEAPON_FAMILIES) {
            String system = Systems.enchantments(family);
            add(event, system, () -> Systems.on(system));
        }
    }

    /**
     * Offers {@code datapacks/<name>} from Fundamentum's jar as "mod/fundamentum:datapacks/<name>" while {@code on} holds,
     * at the bottom of the pack order ({@link PackOrder} says why).
     */
    private static void add(AddPackFindersEvent event, String name, BooleanSupplier on) {
        // NeoForge builds the pack; catch the source it makes and wrap it in the switch
        List<RepositorySource> caught = new ArrayList<>();
        new AddPackFindersEvent(event.getPackType(), caught::add, event.isTrusted()).addPackFinders(
            ResourceLocation.fromNamespaceAndPath("fundamentum", PackOrder.FOLDER + name), PackType.SERVER_DATA,
            Component.translatable("pack.fundamentum." + name), PackSource.BUILT_IN, false, Pack.Position.BOTTOM);
        for (RepositorySource source : caught) {
            event.addRepositorySource(accept -> {
                if (on.getAsBoolean()) source.loadPacks(accept);
            });
        }
    }

    /** The ids of the installed mods that list Fundamentum as a dependency (required or optional). */
    static List<String> dependents() {
        List<String> d = dependents;
        if (d != null) return d;
        List<String> out = new ArrayList<>();
        for (IModInfo mod : ModList.get().getMods()) {
            if (mod.getModId().equals("fundamentum")) continue;
            for (IModInfo.ModVersion dep : mod.getDependencies()) {
                if (dep.getModId().equals("fundamentum")) {
                    out.add(mod.getModId());
                    break;
                }
            }
        }
        dependents = out = List.copyOf(out);
        return out;
    }

    private static volatile Set<String> kinds;

    /** The kinds of Fundamentum data ({@code data/<any>/fundamentum/<kind>/}) the dependents' jars ship and that load with
     * the installed mods; read once. */
    private static Set<String> kinds() {
        Set<String> k = kinds;
        if (k != null) return k;
        List<String> deps = dependents();
        Set<String> out = new HashSet<>();
        for (IModFileInfo f : ModList.get().getModFiles()) {
            if (f.getMods().stream().noneMatch(m -> deps.contains(m.getModId()))) continue;
            try {
                Path data = f.getFile().findResource("data");
                if (!Files.isDirectory(data)) continue;
                try (Stream<Path> spaces = Files.list(data)) {
                    for (Path space : spaces.toList()) {
                        Path ours = space.resolve("fundamentum");
                        if (!Files.isDirectory(ours)) continue;
                        try (Stream<Path> kinds = Files.list(ours)) {
                            for (Path kind : kinds.toList()) {
                                String name = kind.getFileName().toString().replace("/", "");
                                if (!out.contains(name) && loads(kind)) out.add(name);
                            }
                        }
                    }
                }
            } catch (IOException | RuntimeException ignored) {
                // an unreadable jar calls on nothing
            }
        }
        kinds = k = Set.copyOf(out);
        return k;
    }

    /** Whether any file of a kind passes its mod gate, so one shipped only for a missing mod calls on nothing. */
    private static boolean loads(Path kind) throws IOException {
        try (Stream<Path> files = Files.walk(kind)) {
            for (Path file : (Iterable<Path>) files::iterator) {
                if (!file.toString().endsWith(".json")) continue;
                try (java.io.Reader reader = Files.newBufferedReader(file)) {
                    if (com.fundamentum.data.ModGates.passes(com.google.gson.JsonParser.parseReader(reader))) return true;
                } catch (IOException | RuntimeException ignored) {
                    // a broken file loads nothing
                }
            }
        }
        return false;
    }

    /** Whether a dependent's jar has this file; {@code <modid>} in the path stands for each of the jar's mod ids. */
    static boolean shipped(String path) {
        List<String> deps = dependents();
        if (deps.isEmpty()) return false;
        if (path.startsWith(Systems.ANY)) return kinds().contains(path.substring(Systems.ANY.length(), path.length() - 1));
        for (IModFileInfo f : ModList.get().getModFiles()) {
            for (IModInfo mod : f.getMods()) {
                if (!deps.contains(mod.getModId())) continue;
                String p = path.replace("<modid>", mod.getModId());
                try {
                    if (Files.exists(f.getFile().findResource(p.split("/")))) return true;
                } catch (RuntimeException ignored) {
                    // an unreadable jar calls on nothing
                }
            }
        }
        return false;
    }
}
