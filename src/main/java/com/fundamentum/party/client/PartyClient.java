package com.fundamentum.party.client;

import com.fundamentum.client.Keys;
import com.fundamentum.hud.HudLayers;
import com.fundamentum.party.PartyConfig;
import com.fundamentum.party.PartySync;
import com.fundamentum.port.FNet;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.common.MinecraftForge;

/**
 * Client only: keeps what the server sent for the party tracker (the roster and each member's state), tells the
 * server when the tracker layer is switched on or off, and handles the party key (hold to see every row, scroll the
 * list with the mouse wheel while it is held).
 */
public final class PartyClient {
    private PartyClient() { }

    static volatile PartySync.Roster roster;
    static PartySync.Delta[] state = new PartySync.Delta[0];
    /** The longest downed time seen per member this time down, for the bleed-out strip. */
    static final Map<UUID, Integer> DOWNED_FROM = new HashMap<>();
    static int scroll;
    private static Object connection;
    private static Boolean sent;

    public static void init() {
        PartyHud.init();
        PartySync.clientSink(new PartySync.ClientSink() {
            @Override
            public void roster(PartySync.Roster r) {
                roster = r;
                state = new PartySync.Delta[r.members().size()];
                DOWNED_FROM.clear();
            }

            @Override
            public void state(PartySync.State s) {
                PartySync.Delta[] st = state;
                PartySync.Roster r = roster;
                for (PartySync.Delta d : s.deltas()) {
                    if (d.index() < 0 || d.index() >= st.length) continue;
                    st[d.index()] = d.over(st[d.index()]);
                    if (r != null) {
                        UUID id = r.members().get(d.index()).id();
                        int secs = st[d.index()].downed();
                        if (secs <= 0) DOWNED_FROM.remove(id);
                        else DOWNED_FROM.merge(id, secs, Math::max);
                    }
                }
            }
        });
        MinecraftForge.EVENT_BUS.addListener(PartyClient::tick);
        MinecraftForge.EVENT_BUS.addListener(PartyClient::wheel);
    }

    /** True while the party key is held. */
    static boolean held() {
        return Keys.PARTY.isDown() && Minecraft.getInstance().screen == null;
    }

    private static void tick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        Object conn = mc.getConnection();
        if (mc.player == null || conn == null) {
            if (connection != null) reset();
            return;
        }
        if (conn != connection) {
            reset();
            connection = conn;
        }
        boolean want = HudLayers.enabled(PartyHud.LAYER) && !PartyHud.hidden();
        if (sent == null ? want : sent != want) {
            sent = want;
            try {
                FNet.toServer(new PartySync.HudOn(want));
            } catch (RuntimeException ignored) {
                // a server without Fundamentum
            }
            if (!want) {
                roster = null;
                state = new PartySync.Delta[0];
            }
        }
        if (!held()) scroll = 0;
    }

    private static void wheel(InputEvent.MouseScrollingEvent e) {
        if (!held() || roster == null) return;
        scroll = Math.max(0, scroll - (int) Math.signum(e.getScrollDelta()));
        e.setCanceled(true);
    }

    private static void reset() {
        connection = null;
        sent = null;
        roster = null;
        state = new PartySync.Delta[0];
        DOWNED_FROM.clear();
        scroll = 0;
    }

    static PartyConfig.LargeParty largeParty() {
        return PartyConfig.largeParty.get();
    }
}
