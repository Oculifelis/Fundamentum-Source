package com.fundamentum.trait;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

/** Puts a second datapack in the test world that patches traittest:t_bonus, turns it on and reloads. */
final class TwoPacks {
    private TwoPacks() { }

    static final String NAME = "traittest_extra";

    private static final String BONUS = """
        { "tiers": [ [ { "type": "bonus_damage", "amount": 7 } ] ] }
        """;

    static CompletableFuture<Void> start(MinecraftServer server, String packMeta) throws IOException {
        Path root = server.getWorldPath(LevelResource.DATAPACK_DIR).resolve(NAME);
        Path dir = root.resolve("data/traittest/fundamentum/traits");
        Files.createDirectories(dir);
        Files.writeString(root.resolve("pack.mcmeta"), packMeta);
        Files.writeString(dir.resolve("t_bonus.json"), BONUS);
        server.getPackRepository().reload();
        List<String> ids = new ArrayList<>(server.getPackRepository().getSelectedIds());
        String id = "file/" + NAME;
        ids.remove(id);
        ids.add(id);
        return server.reloadResources(ids);
    }
}
