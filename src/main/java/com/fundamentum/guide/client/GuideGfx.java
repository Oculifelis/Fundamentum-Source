package com.fundamentum.guide.client;

import com.fundamentum.port.FId;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.world.item.ItemStack;

/** {@link GuidePaint} on this version's GUI drawing. Client only, per version. */
final class GuideGfx implements GuidePaint {
    private final GuiGraphicsExtractor g;

    GuideGfx(GuiGraphicsExtractor g) {
        this.g = g;
    }

    private FId fontId;

    @Override
    public void font(FId font) {
        this.fontId = font;
    }

    @Override
    public Font font() {
        return Minecraft.getInstance().font;
    }

    @Override
    public void fill(int x0, int y0, int x1, int y1, int argb) {
        this.g.fill(x0, y0, x1, y1, argb);
    }

    @Override
    public void text(Component text, int x, int y, int argb, boolean shadow) {
        this.g.text(font(), styled(text), x, y, argb, shadow);
    }

    private Component styled(Component text) {
        return this.fontId == null ? text : text.copy().withStyle(Style.EMPTY.withFont(new FontDescription.Resource(this.fontId.vanilla())));
    }

    @Override
    public void item(ItemStack stack, int x, int y) {
        this.g.item(stack, x, y);
    }

    @Override
    public void texture(FId texture, int x, int y, int w, int h, int texW, int texH) {
        this.g.blit(GuiPipeline.TEXTURED, texture.vanilla(), x, y, 0, 0, w, h, texW, texH);
    }

    @Override
    public void texture(FId texture, int x, int y, int u, int v, int w, int h, int texW, int texH) {
        this.g.blit(GuiPipeline.TEXTURED, texture.vanilla(), x, y, u, v, w, h, texW, texH);
    }

    @Override
    public void scissor(int x0, int y0, int x1, int y1) {
        this.g.enableScissor(x0, y0, x1, y1);
    }

    @Override
    public void endScissor() {
        this.g.disableScissor();
    }

    @Override
    public void tooltip(Component text, int mx, int my) {
        this.g.setTooltipForNextFrame(font(), text, mx, my);
    }

    @Override
    public void tooltip(ItemStack stack, int mx, int my) {
        this.g.setTooltipForNextFrame(font(), stack, mx, my);
    }

    @Override
    public void push(float tx, float ty, float sx, float sy) {
        this.g.pose().pushMatrix();
        this.g.pose().translate(tx, ty);
        this.g.pose().scale(sx, sy);
    }

    @Override
    public void pop() {
        this.g.pose().popMatrix();
    }

    @Override
    public boolean entity(FId type, int x0, int y0, int x1, int y1, int feet, int mx, int my, float zoom) {
        net.minecraft.world.entity.LivingEntity living = GuideCanvas.entity(type);
        if (living == null) return false;
        float size = Math.max(living.getBbHeight(), living.getBbWidth() * 0.9F);
        int scale = Math.max(4, (int) (Math.min(x1 - x0, y1 - y0) * 0.72F * zoom / Math.max(0.3F, size)));
        // the mob looks at the mouse the game draws with (26.4.1), which is the one mx and my come from
        net.minecraft.client.gui.screens.social.EntityPortraitWidget.extractEntityInInventoryFollowsMouse(this.g, x0, y0, x1, y1, scale, 0.0625F, living);
        return true;
    }

    @Override
    public void resizeCursor() {
        this.g.requestCursor(com.mojang.blaze3d.platform.cursor.CursorTypes.RESIZE_EW);
    }
}
