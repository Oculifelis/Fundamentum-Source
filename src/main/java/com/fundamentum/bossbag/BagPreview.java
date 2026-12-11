package com.fundamentum.bossbag;

import com.fundamentum.Fundamentum;
import com.fundamentum.port.FId;
import com.fundamentum.port.FLife;
import com.fundamentum.port.FNet;
import com.fundamentum.port.FStreamCodec;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.entity.EntityType;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * What each boss bag holds, worked out on the server from the loot tables the bags roll and sent to every client, because
 * clients have no loot tables. The recipe viewers read it ({@link BagViews}). Sent on login and after every reload.
 */
public final class BagPreview {
    private static final Logger LOG = LoggerFactory.getLogger("fundamentum");
    private static final FId ID = FId.of(Fundamentum.MODID, "bag_preview");

    /** One boss's bag: the boss, the bag item and everything the bag can give (its roll, then what it always holds). */
    public record Page(String boss, String bag, List<BagLoot.Drop> drops) { }

    /** Every bag on the server. */
    public record Sync(List<Page> pages) {
        static final FStreamCodec<Sync> CODEC = FStreamCodec.of((buf, s) -> {
            buf.writeVarInt(s.pages.size());
            for (Page p : s.pages) {
                buf.writeUtf(p.boss);
                buf.writeUtf(p.bag);
                writeDrops(buf, p.drops);
            }
        }, buf -> {
            List<Page> pages = new ArrayList<>();
            for (int i = buf.readVarInt(); i > 0; i--) {
                String boss = buf.readUtf();
                String bag = buf.readUtf();
                List<BagLoot.Drop> drops = readDrops(buf);
                pages.add(new Page(boss, bag, drops));
            }
            return new Sync(pages);
        });
    }

    public static void writeDrops(net.minecraft.network.FriendlyByteBuf buf, List<BagLoot.Drop> drops) {
        buf.writeVarInt(drops.size());
        for (BagLoot.Drop d : drops) {
            buf.writeUtf(d.id());
            buf.writeBoolean(d.tag());
            buf.writeVarInt(d.min());
            buf.writeVarInt(d.max());
            buf.writeFloat(d.chance());
            buf.writeBoolean(d.conditional());
        }
    }

    public static List<BagLoot.Drop> readDrops(net.minecraft.network.FriendlyByteBuf buf) {
        List<BagLoot.Drop> drops = new ArrayList<>();
        for (int j = buf.readVarInt(); j > 0; j--) {
            drops.add(new BagLoot.Drop(buf.readUtf(), buf.readBoolean(), buf.readVarInt(), buf.readVarInt(), buf.readFloat(), buf.readBoolean()));
        }
        return drops;
    }

    private static volatile List<Page> client = List.of();
    private static volatile Runnable onClient = () -> { };
    private static boolean initialised;

    private BagPreview() { }

    public static synchronized void init() {
        if (initialised) return;
        initialised = true;
        FNet.register(ID, Sync.class, Sync.CODEC, FNet.Side.TO_CLIENT, (msg, ctx) -> {
            client = List.copyOf(msg.pages());
            onClient.run();
        });
        FLife.playerLoggedIn(p -> FNet.toPlayer(p, build(p.level().getServer())));
        FLife.dataReloaded(server -> {
            Sync sync = build(server);
            for (ServerPlayer p : server.getPlayerList().getPlayers()) FNet.toPlayer(p, sync);
        });
    }

    /** The pages this client was last sent. */
    public static List<Page> pages() {
        return client;
    }

    /** Runs when the client gets a newer copy. */
    public static void onClient(Runnable r) {
        onClient = r;
    }

    /** Works out every page now, on the server: one for each entity type that has a bag entry. */
    public static Sync build(MinecraftServer server) {
        List<Page> pages = new ArrayList<>();
        ResourceManager resources = server.getResourceManager();
        Map<String, EntityType<?>> sorted = new TreeMap<>();
        for (EntityType<?> t : BuiltInRegistries.ENTITY_TYPE) sorted.put(BuiltInRegistries.ENTITY_TYPE.getKey(t).toString(), t);
        for (Map.Entry<String, EntityType<?>> e : sorted.entrySet()) {
            BagDef def = BossBags.def(e.getValue());
            if (def == null) continue;
            try {
                pages.add(page(resources, e.getKey(), e.getValue(), def));
            } catch (RuntimeException ex) {
                LOG.warn("boss bag preview: {} skipped: {}", e.getKey(), ex.toString());
            }
        }
        return new Sync(pages);
    }

    private static Page page(ResourceManager resources, String boss, EntityType<?> type, BagDef def) {
        List<BagLoot.Drop> drops = new ArrayList<>();
        for (BagDef.Always a : def.always()) {
            if (a.count() > 0) drops.add(new BagLoot.Drop(a.item().toString(), false, a.count(), a.count(), 1F, false));
        }
        ResourceLocation key = def.lootTable() != null ? def.lootTable() : defaultTable(type);
        JsonObject table = key == null ? null : table(resources, key.toString());
        if (table != null) drops.addAll(BagLoot.flatten(table, id -> table(resources, id)));
        return new Page(boss, def.item().toString(), drops);
    }

    private static @Nullable ResourceLocation defaultTable(EntityType<?> type) {
        return type.getDefaultLootTable().location();
    }

    public static @Nullable JsonObject table(ResourceManager resources, String id) {
        FId f = FId.tryOf(id);
        if (f == null) return null;
        ResourceLocation file = ResourceLocation.fromNamespaceAndPath(f.namespace(), "loot_table/" + f.path() + ".json");
        try {
            var res = resources.getResource(file);
            if (res.isEmpty()) return null;
            try (Reader r = res.get().openAsReader()) {
                return JsonParser.parseReader(r).getAsJsonObject();
            }
        } catch (Exception ex) {
            return null;
        }
    }
}
