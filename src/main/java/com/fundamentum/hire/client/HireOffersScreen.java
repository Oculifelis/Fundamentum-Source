package com.fundamentum.hire.client;

import com.fundamentum.hire.HireOffersMsg;
import com.fundamentum.port.FId;
import com.fundamentum.port.FVanilla;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * The hire offers screen: one offer at a time with its units, term, the rank it needs and why it is locked, and a Hire
 * button for each cost bundle. Hire sends {@code /hire take <offer> <bundle>}, so the server checks everything again.
 */
public final class HireOffersScreen extends Screen {
    private static final int W = 300;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int GREY = 0xFFA0A0A0;
    private static final int RED = 0xFFFF6060;

    private record Line(Component text, int x, int y, int color) { }

    private final List<HireOffersMsg.Entry> offers;
    private final List<Line> lines = new ArrayList<>();
    private int page;

    public HireOffersScreen(HireOffersMsg msg) {
        super(Component.translatable("fundamentum.hire.offers"));
        this.offers = msg.offers();
    }

    @Override
    protected void init() {
        lines.clear();
        HireOffersMsg.Entry e = offers.get(page);
        int left = (this.width - W) / 2;
        int rows = 4 + e.units().size() + e.costs().size() * 2;
        int y = Math.max(8, this.height / 2 - rows * 6 - 24);
        lines.add(new Line(this.title, this.width / 2 - this.font.width(this.title) / 2, y, WHITE));
        y += 16;
        lines.add(new Line(Component.translatable(e.name()), left, y, WHITE));
        y += 12;
        for (HireOffersMsg.Unit u : e.units()) {
            String n = u.min() == u.max() ? String.valueOf(u.min()) : u.min() + "-" + u.max();
            lines.add(new Line(Component.literal(n + "x ").append(entity(u.entity())), left + 8, y, GREY));
            y += 10;
        }
        lines.add(new Line(term(e.termTicks()), left, y + 2, GREY));
        y += 12;
        if (!e.rank().isEmpty()) {
            lines.add(new Line(Component.translatable("fundamentum.hire.offers.rank", e.rank()), left, y, GREY));
            y += 10;
        }
        boolean locked = !e.locked().isEmpty();
        if (locked) {
            lines.add(new Line(Component.translatable("fundamentum.hire.offers.locked", e.locked()), left, y, RED));
            y += 10;
        }
        y += 6;
        for (int i = 0; i < e.costs().size(); i++) {
            HireOffersMsg.Cost c = e.costs().get(i);
            lines.add(new Line(cost(c), left, y + 6, WHITE));
            final int choice = i;
            Button b = Button.builder(Component.translatable("fundamentum.hire.offers.hire"), x -> hire(e, choice))
                .bounds(left + W - 60, y, 60, 20).build();
            b.active = !locked;
            this.addRenderableWidget(b);
            y += 24;
        }
        y += 6;
        if (offers.size() > 1) {
            Button prev = Button.builder(Component.literal("<"), x -> turn(-1)).bounds(left, y, 20, 20).build();
            Button next = Button.builder(Component.literal(">"), x -> turn(1)).bounds(left + W - 20, y, 20, 20).build();
            prev.active = page > 0;
            next.active = page < offers.size() - 1;
            this.addRenderableWidget(prev);
            this.addRenderableWidget(next);
            Component count = Component.literal((page + 1) + " / " + offers.size());
            lines.add(new Line(count, this.width / 2 - this.font.width(count) / 2, y + 6, GREY));
            y += 24;
        }
        this.addRenderableWidget(Button.builder(Component.translatable("gui.done"), x -> this.onClose())
            .bounds(this.width / 2 - 50, y, 100, 20).build());
    }

    private void turn(int by) {
        page = Math.max(0, Math.min(offers.size() - 1, page + by));
        this.rebuildWidgets();
    }

    private void hire(HireOffersMsg.Entry e, int choice) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.connection.sendCommand("hire take " + e.id() + " " + choice);
        this.onClose();
    }

    private static Component entity(String id) {
        FId f = FId.tryOf(id);
        EntityType<?> t = f == null ? null : FVanilla.entityType(f);
        return t == null ? Component.literal(id) : t.getDescription();
    }

    private static Component term(long ticks) {
        if (ticks <= 0) return Component.translatable("fundamentum.hire.offers.term_none");
        double days = ticks / 24000.0;
        String d = days == Math.floor(days) ? String.valueOf((long) days) : String.format(java.util.Locale.ROOT, "%.1f", days);
        return Component.translatable("fundamentum.hire.offers.term", d);
    }

    private static Component cost(HireOffersMsg.Cost c) {
        MutableComponent out = Component.empty();
        if (!c.name().isEmpty()) out.append(Component.translatable(c.name())).append(": ");
        if (c.parts().isEmpty()) return out.append(Component.translatable("fundamentum.hire.offers.free"));
        for (int i = 0; i < c.parts().size(); i++) {
            if (i > 0) out.append(", ");
            out.append(part(c.parts().get(i)));
        }
        return out;
    }

    private static Component part(HireOffersMsg.Part p) {
        switch (p.kind()) {
            case "item" -> {
                FId f = p.id().startsWith("#") ? null : FId.tryOf(p.id());
                Item item = f == null ? null : FVanilla.item(f);
                Component name = item == null ? Component.literal(p.id()) : new ItemStack(item).getHoverName();
                return Component.literal(p.count() + " ").append(name);
            }
            case "xp" -> {
                return Component.translatable("fundamentum.hire.offers.levels", p.count());
            }
            case "rep" -> {
                return Component.translatable("fundamentum.hire.offers.standing", p.count(), p.id());
            }
            case "favour" -> {
                return Component.translatable("fundamentum.hire.offers.favour", p.count(), p.id());
            }
            default -> {
                return Component.literal(p.count() > 0 ? p.count() + " " + p.kind() : p.kind());
            }
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        super.extractRenderState(g, mouseX, mouseY, a);
        for (Line l : lines) g.text(this.font, l.text(), l.x(), l.y(), l.color(), true);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
