package com.fundamentum.faction;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Puts a second datapack in the test world that ships its own copies of factiontest:shared and factiontest:wiped,
 * turns it on and reloads, so the faction loader sees two packs with the same ids.
 */
final class TwoPacks {
    private TwoPacks() { }

    static final String NAME = "factiontest_extra";

    private static final String SHARED = """
        {
          "color": "#222222",
          "members": ["minecraft:evoker"],
          "relations": { "factiontest:lantern": { "type": "ally", "spill": 0 } },
          "ranks": [
            { "id": "b", "min": 100, "attitude": "friendly", "price": 0.5 },
            { "id": "c", "min": 500, "attitude": "defend" }
          ]
        }
        """;

    private static final String WIPED = """
        { "replace": true, "members": ["minecraft:ravager"] }
        """;

    static CompletableFuture<Void> start(MinecraftServer server, String packMeta) throws IOException {
        Path root = server.getWorldPath(LevelResource.DATAPACK_DIR).resolve(NAME);
        Path dir = root.resolve("data/factiontest/fundamentum/factions");
        Files.createDirectories(dir);
        Files.writeString(root.resolve("pack.mcmeta"), packMeta);
        Files.writeString(dir.resolve("shared.json"), SHARED);
        Files.writeString(dir.resolve("wiped.json"), WIPED);
        server.getPackRepository().reload();
        List<String> ids = new ArrayList<>(server.getPackRepository().getSelectedIds());
        String id = "file/" + NAME;
        ids.remove(id);
        ids.add(id);
        return server.reloadResources(ids);
    }
}
