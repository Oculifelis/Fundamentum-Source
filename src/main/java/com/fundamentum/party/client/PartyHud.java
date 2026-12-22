package com.fundamentum.party.client;

import com.fundamentum.client.HudBox;
import com.fundamentum.hud.HudLayout;
import com.fundamentum.hud.client.HudLayerRenderer;
import com.fundamentum.party.PartyConfig;
import com.fundamentum.party.PartySync;
import com.fundamentum.party.PartyView;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Client only: draws the party tracker layer ({@code fundamentum:party}, top left, movable in the HUD editor). Each
 * group gets a header, then one row per member: full rows (name, health bar with the face in its medallion, mana and
 * stamina strips, a compass and two effects) and, past the full-row count, compact one-line rows.
 */
public final class PartyHud {
    public static final ResourceLocation LAYER = ResourceLocation.fromNamespaceAndPath("fundamentum", "party");
    private static final ResourceLocation SHEET = ResourceLocation.fromNamespaceAndPath("fundamentum", "textures/gui/party.png");
    /** Tint for a dead member's face: greyed with a red cast. */
    private static final int DEAD_FACE = 0xFF9A6E6E;
    private static final ResourceLocation DEAD_ICON = ResourceLocation.withDefaultNamespace("hud/heart/hardcore_full");
    private static final int SHEET_W = 256;
    private static final int SHEET_H = 128;
    static final int WIDTH = 162;
    static final int FULL_H = 33;
    static final int COMPACT_H = 12;
    static final int HEADER_H = 12;
    static final int MORE_H = 10;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int GREY = 0xFFA0A0A0;
    private static final int RED = 0xFFFF5555;
    private static final int GOLD = 0xFFE6C83C;
    private static final int PARTY_KIND = 0;
    private static final int COMPANY_KIND = 2;

    /** One line of the list. */
    record Line(Kind kind, int group, int member, int count) { }

    enum Kind { HEADER, FULL, COMPACT, MORE }

    private static final Map<UUID, PlayerSkin> SKINS = new HashMap<>();
    private static List<Line> cached = List.of();
    private static long cachedAt = Long.MIN_VALUE;

    private PartyHud() { }

    static void init() {
        HudLayerRenderer.register(LAYER, 300, true, new HudLayout.Placement(HudBox.Anchor.TOP_LEFT, 4, 4),
            () -> lines().isEmpty() ? 0 : WIDTH, PartyHud::height, PartyHud::draw);
        com.fundamentum.hud.HudLayers.gate(LAYER, () -> !hidden());
        HudLayerRenderer.below(LAYER, com.fundamentum.stat.client.StatClient.LAYER);
    }

    /** True while parties are off on this server. */
    static boolean hidden() {
        return !com.fundamentum.system.Systems.on(com.fundamentum.system.Systems.PARTIES);
    }

    private static int height() {
        int h = 0;
        for (Line l : lines()) h += heightOf(l);
        return h;
    }

    private static int heightOf(Line l) {
        return switch (l.kind()) {
            case HEADER -> HEADER_H;
            case FULL -> FULL_H;
            case COMPACT -> COMPACT_H;
            case MORE -> MORE_H;
        };
    }

    /** The lines to draw, worked out once per frame. */
    static List<Line> lines() {
        long now = System.nanoTime() / 10_000_000L;
        if (now != cachedAt) {
            cachedAt = now;
            cached = build();
        }
        return cached;
    }

    private static List<Line> build() {
        Minecraft mc = Minecraft.getInstance();
        PartySync.Roster r = PartyClient.roster;
        if (r == null || mc.player == null || hidden() || r.members().isEmpty()) return List.of();
        PartySync.Delta[] st = PartyClient.state;
        UUID self = mc.player.getUUID();
        boolean companyFirst = PartyConfig.groupOrder.get() == PartyConfig.GroupOrder.COMPANY_FIRST;
        int groups = r.groups().size();
        Map<UUID, Integer> index = new HashMap<>();
        List<PartyView.Row> rows = new ArrayList<>();
        for (int i = 0; i < r.members().size(); i++) {
            PartySync.MemberInfo m = r.members().get(i);
            PartySync.Delta d = i < st.length ? st[i] : null;
            int flags = d == null ? 0 : d.flags();
            int g = m.group();
            int rank = g;
            if (companyFirst && g < groups) rank = r.groups().get(g).kind() == COMPANY_KIND ? g : g + groups;
            index.put(m.id(), i);
            rows.add(new PartyView.Row(m.id(), m.name(), rank, m.order(), flags, d == null ? 0 : d.health(), distance(d)));
        }
        PartyView.Filter filter = new PartyView.Filter(PartyConfig.showSelf.get(), PartyConfig.showFar.get(),
            PartyConfig.showOtherDimension.get(), PartyConfig.showOffline.get());
        List<PartyView.Row> shown = PartyView.arrange(rows, self, filter, PartyConfig.sort.get());
        if (shown.isEmpty()) return List.of();

        boolean held = PartyClient.held();
        boolean compact = PartyClient.largeParty() == PartyConfig.LargeParty.COMPACT;
        int fullRows = PartyConfig.fullRows.get();
        int cap = held ? Integer.MAX_VALUE : PartyConfig.maxRows.get();
        int skip = 0;
        if (held && !compact) {
            PartyClient.scroll = Math.min(PartyClient.scroll, Math.max(0, shown.size() - PartyConfig.maxRows.get()));
            skip = PartyClient.scroll;
            cap = PartyConfig.maxRows.get();
        }
        List<Line> out = new ArrayList<>();
        int lastGroup = -1;
        int drawn = 0;
        for (int k = skip; k < shown.size(); k++) {
            if (drawn >= cap) {
                out.add(new Line(Kind.MORE, -1, -1, shown.size() - k));
                break;
            }
            PartyView.Row row = shown.get(k);
            int i = index.get(row.id());
            int g = r.members().get(i).group();
            if (g != lastGroup) {
                out.add(new Line(Kind.HEADER, g, -1, countIn(shown, index, r, g)));
                lastGroup = g;
            }
            boolean full = !compact || drawn < fullRows;
            out.add(new Line(full ? Kind.FULL : Kind.COMPACT, g, i, 0));
            drawn++;
        }
        return out;
    }

    private static int countIn(List<PartyView.Row> shown, Map<UUID, Integer> index, PartySync.Roster r, int g) {
        int n = 0;
        for (PartyView.Row row : shown) if (r.members().get(index.get(row.id())).group() == g) n++;
        return n;
    }

    /** Blocks from the local player, or {@link Double#MAX_VALUE} when unknown or in another dimension. */
    private static double distance(PartySync.Delta d) {
        Minecraft mc = Minecraft.getInstance();
        if (d == null || mc.player == null || (d.flags() & PartyView.POSITION) == 0) return Double.MAX_VALUE;
        if ((d.flags() & PartyView.OTHER_DIMENSION) != 0) return Double.MAX_VALUE;
        double dx = d.x() + 0.5 - mc.player.getX();
        double dz = d.z() + 0.5 - mc.player.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    private static void draw(GuiGraphics g, DeltaTracker delta) {
        PartySync.Roster r = PartyClient.roster;
        if (r == null) return;
        int y = 0;
        for (Line l : lines()) {
            switch (l.kind()) {
                case HEADER -> header(g, r, l, y);
                case FULL -> full(g, r, l.member(), y);
                case COMPACT -> compact(g, r, l.member(), y);
                case MORE -> g.drawString(font(), I18n.get("party.fundamentum.hud.more", l.count()), 2, y + 1, HudLayerRenderer.fade(GREY), true);
            }
            y += heightOf(l);
        }
    }

    private static Font font() {
        return Minecraft.getInstance().font;
    }

    private static void header(GuiGraphics g, PartySync.Roster r, Line l, int y) {
        PartySync.GroupInfo info = r.groups().get(l.group());
        int colour = 0xFF000000 | info.colour();
        int x = 0;
        ResourceLocation emblem = info.emblem().isEmpty() ? null : ResourceLocation.tryParse(info.emblem());
        if (emblem != null) {
            Item item = BuiltInRegistries.ITEM.get(emblem);
            if (item != null && item != Items.AIR) {
                g.pose().pushPose();
                g.pose().translate(0, y, 0);
                g.pose().scale(0.625f, 0.625f, 1f);
                g.renderItem(new ItemStack(item), 0, 0);
                g.pose().popPose();
            } else {
                tint(g, HudLayerRenderer.fade(WHITE));
                g.blitSprite(emblem, 0, y, 10, 10);
                tint(g, WHITE);
            }
            x = 13;
        }
        String title = info.kind() == PARTY_KIND ? I18n.get("party.fundamentum.hud.party", l.count()) : info.title();
        g.drawString(font(), title, x, y + 1, HudLayerRenderer.fade(colour), true);
        if (!info.rank().isEmpty()) {
            g.drawString(font(), rankName(info.rank()), x + font().width(title) + 4, y + 1, HudLayerRenderer.fade(GREY), true);
        }
    }

    /** A rank as players read it: a lang key when one exists, else the id with words capitalised ("honored" is "Honored"). */
    static String rankName(String rank) {
        if (I18n.exists(rank)) return I18n.get(rank);
        StringBuilder sb = new StringBuilder(rank.length());
        boolean up = true;
        for (char c : rank.toCharArray()) {
            if (c == '_') {
                sb.append(' ');
                up = true;
            } else {
                sb.append(up ? Character.toUpperCase(c) : c);
                up = false;
            }
        }
        return sb.toString();
    }

    private static PartySync.Delta delta(int i) {
        PartySync.Delta[] st = PartyClient.state;
        return i < st.length ? st[i] : null;
    }

    private static int fadeFar(int argb, boolean far) {
        int c = HudLayerRenderer.fade(argb);
        if (!far) return c;
        int a = (c >>> 24) * 7 / 10;
        return (a << 24) | (c & 0xFFFFFF);
    }

    private static void full(GuiGraphics g, PartySync.Roster r, int i, int y) {
        PartySync.MemberInfo m = r.members().get(i);
        PartySync.GroupInfo info = r.groups().get(m.group());
        PartySync.Delta d = delta(i);
        int flags = d == null ? 0 : d.flags();
        boolean online = (flags & PartyView.ONLINE) != 0;
        boolean dead = (flags & PartyView.DEAD) != 0;
        boolean downed = (flags & PartyView.DOWNED) != 0;
        boolean far = (flags & (PartyView.FAR | PartyView.OTHER_DIMENSION)) != 0;
        boolean company = info.kind() == COMPANY_KIND;

        String label = label(d, m.id());
        g.drawString(font(), clip(m.name(), Math.min(76, 74 - font().width(label))), 24, y, fadeFar(online ? WHITE : GREY, far), true);
        int labelColour = !online ? GREY : dead || downed ? RED : GREY;
        g.drawString(font(), label, 102 - font().width(label), y, fadeFar(labelColour, far), true);

        int by = y + 4;
        blit(g, 0, by, 0, 0, 104, 24, fadeFar(WHITE, far));
        if (online && !dead && !downed && d != null) {
            int w = 74 * Math.min(255, d.health()) / 255;
            if (w > 0) {
                if (company) blit(g, 24, by, 24, 25, w, 24, fadeFar(0xFF000000 | info.colour(), far));
                else blit(g, 24, by, 105 + 24, 0, w, 24, fadeFar(WHITE, far));
            }
            int a = 74 * Math.min(255, d.absorption()) / 255;
            if (a > 0) blit(g, 24, by, 24, 25, a, 24, fadeFar(0x99000000 | (GOLD & 0xFFFFFF), far));
        } else if (!online && d != null && d.health() > 0) {
            blit(g, 24, by, 24, 25, 74 * Math.min(255, d.health()) / 255, 24, fadeFar(0xFF707070, far));
        }
        int faceColour = !online ? 0xFF808080 : dead ? DEAD_FACE : WHITE;
        tint(g, fadeFar(faceColour, far));
        PlayerFaceRenderer.draw(g, skin(m.id()), 8, by + 8, 8);
        tint(g, WHITE);

        int sy = y + 25;
        if (downed) {
            int from = PartyClient.DOWNED_FROM.getOrDefault(m.id(), d.downed());
            strip(g, 22, sy, 153, 78, 50, 70, from <= 0 ? 0 : d.downed() / (float) from, far);
        } else if (online && !dead && !far && d != null && PartyConfig.showStrips.get()) {
            if ((flags & PartyView.HAS_MANA) != 0) strip(g, 22, sy, 183, 105, 25, 34, d.mana() / 255f, far);
            if ((flags & PartyView.HAS_STAMINA) != 0) strip(g, 60, sy, 0, 105, 25, 34, d.stamina() / 255f, far, 50);
        }

        if (dead) {
            tint(g, HudLayerRenderer.fade(WHITE));
            g.blitSprite(DEAD_ICON, 110, y + 11, 9, 9);
            tint(g, WHITE);
        } else if (online && PartyConfig.showCompass.get() && (flags & PartyView.POSITION) != 0) {
            compass(g, d, 106, y + 7, far);
        }
        if (online && !far && d != null && PartyConfig.showEffects.get()) {
            effect(g, d.effectA(), 124, y + 7, far);
            effect(g, d.effectB(), 142, y + 7, far);
        }
    }

    private static void compact(GuiGraphics g, PartySync.Roster r, int i, int y) {
        PartySync.MemberInfo m = r.members().get(i);
        PartySync.Delta d = delta(i);
        int flags = d == null ? 0 : d.flags();
        boolean online = (flags & PartyView.ONLINE) != 0;
        boolean dead = (flags & PartyView.DEAD) != 0;
        boolean downed = (flags & PartyView.DOWNED) != 0;
        boolean far = (flags & (PartyView.FAR | PartyView.OTHER_DIMENSION)) != 0;
        blit(g, 7, y, 225, 62, 10, 10, fadeFar(WHITE, far));
        int faceColour = !online ? 0xFF808080 : dead ? DEAD_FACE : WHITE;
        tint(g, fadeFar(faceColour, far));
        PlayerFaceRenderer.draw(g, skin(m.id()), 8, y + 1, 8);
        tint(g, WHITE);
        g.drawString(font(), clip(m.name(), 44), 20, y + 1, fadeFar(online ? WHITE : GREY, far), true);
        float health = online && !dead && !downed && d != null ? d.health() / 255f : 0;
        strip(g, 66, y + 3, 45, 0, 62, 40, health, far);
        String label = label(d, m.id());
        g.drawString(font(), clip(label, WIDTH - 114), 114, y + 1, fadeFar(!online ? GREY : dead || downed ? RED : GREY, far), true);
    }

    /** The text right of the name: distance, dimension, Offline, Dead or Downed with its time left. */
    private static String label(PartySync.Delta d, UUID id) {
        int flags = d == null ? 0 : d.flags();
        if ((flags & PartyView.ONLINE) == 0) return I18n.get("party.fundamentum.hud.offline");
        if ((flags & PartyView.DEAD) != 0) return I18n.get("party.fundamentum.hud.dead");
        if ((flags & PartyView.DOWNED) != 0) {
            int s = d.downed();
            return I18n.get("party.fundamentum.hud.downed", s / 60 + ":" + (s % 60 < 10 ? "0" : "") + s % 60);
        }
        if ((flags & PartyView.OTHER_DIMENSION) != 0) return dimension(d.dimension());
        if ((flags & PartyView.POSITION) == 0) return "";
        double dist = distance(d);
        return dist == Double.MAX_VALUE ? "" : I18n.get("party.fundamentum.hud.distance", (int) Math.round(dist));
    }

    private static String dimension(String id) {
        if (id == null || id.isEmpty()) return "";
        ResourceLocation dim = ResourceLocation.tryParse(id);
        if (dim == null) return id;
        String key = "party.fundamentum.dimension." + dim.getNamespace() + "." + dim.getPath();
        return I18n.exists(key) ? I18n.get(key) : dim.getPath().replace('_', ' ');
    }

    private static String clip(String s, int width) {
        Font f = font();
        if (f.width(s) <= width) return s;
        return f.plainSubstrByWidth(s, width - f.width("..")) + "..";
    }

    private static void blit(GuiGraphics g, int x, int y, int u, int v, int w, int h, int colour) {
        tint(g, colour);
        g.blit(SHEET, x, y, u, v, w, h, SHEET_W, SHEET_H);
        tint(g, WHITE);
    }

    /** A thin strip: the empty sprite at (eu, ev) and the fill sprite at (fu, fv), {@code inner} pixels of fill. */
    private static void strip(GuiGraphics g, int x, int y, int fu, int eu, int ev, int inner, float frac, boolean far) {
        strip(g, x, y, fu, eu, ev, inner, frac, far, ev);
    }

    private static void strip(GuiGraphics g, int x, int y, int fu, int eu, int ev, int inner, float frac, boolean far, int fv) {
        int w = inner + 4;
        blit(g, x, y, eu, ev, w, 5, fadeFar(WHITE, far));
        int f = Math.round(inner * Math.max(0, Math.min(1, frac)));
        if (f > 0) blit(g, x + 2, y, fu + 2, fv, f, 5, fadeFar(WHITE, far));
    }

    private static void compass(GuiGraphics g, PartySync.Delta d, int x, int y, boolean far) {
        Minecraft mc = Minecraft.getInstance();
        int frame;
        if ((d.flags() & PartyView.OTHER_DIMENSION) != 0 || mc.player == null) {
            frame = (int) ((mc.level == null ? 0 : mc.level.getGameTime()) % 32);
        } else {
            double dx = d.x() + 0.5 - mc.player.getX();
            double dz = d.z() + 0.5 - mc.player.getZ();
            double turn = 0.5 - (mc.player.getYRot() / 360.0 - 0.25 - Math.atan2(dz, dx) / (2 * Math.PI));
            turn -= Math.floor(turn);
            frame = Math.floorMod((int) Math.round(turn * 32) + 16, 32);
        }
        ResourceLocation tex = ResourceLocation.withDefaultNamespace("textures/item/compass_" + (frame < 10 ? "0" : "") + frame + ".png");
        tint(g, fadeFar(WHITE, far));
        g.blit(tex, x, y, 0, 0, 16, 16, 16, 16);
        tint(g, WHITE);
    }

    private static void effect(GuiGraphics g, String id, int x, int y, boolean far) {
        if (id == null || id.isEmpty()) return;
        ResourceLocation key = ResourceLocation.tryParse(id);
        if (key == null) return;
        MobEffect effect = BuiltInRegistries.MOB_EFFECT.get(key);
        if (effect == null) return;
        Holder<MobEffect> holder = BuiltInRegistries.MOB_EFFECT.wrapAsHolder(effect);
        tint(g, fadeFar(WHITE, far));
        g.blit(x, y, 0, 16, 16, Minecraft.getInstance().getMobEffectTextures().get(holder));
        tint(g, WHITE);
    }

    /** Sets the draw colour for the blits that follow; WHITE resets it. */
    private static void tint(GuiGraphics g, int argb) {
        RenderSystem.enableBlend();
        g.setColor(((argb >> 16) & 0xFF) / 255f, ((argb >> 8) & 0xFF) / 255f, (argb & 0xFF) / 255f, (argb >>> 24) / 255f);
    }

    private static PlayerSkin skin(UUID id) {
        ClientPacketListener conn = Minecraft.getInstance().getConnection();
        PlayerInfo info = conn == null ? null : conn.getPlayerInfo(id);
        if (info != null) {
            PlayerSkin s = info.getSkin();
            SKINS.put(id, s);
            return s;
        }
        PlayerSkin s = SKINS.get(id);
        return s != null ? s : DefaultPlayerSkin.get(id);
    }
}
