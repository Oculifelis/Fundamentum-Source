package com.fundamentum.hire.client;

import com.fundamentum.client.Keys;
import com.mojang.blaze3d.platform.InputConstants;
import com.fundamentum.hire.HireOrderMsg;
import com.fundamentum.port.FNet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * The order wheel: opened with the hire order key, it shows the orders around the cursor. Pointing at one and clicking,
 * or letting go of the key while pointing at one, sends it. A quick tap leaves the wheel open for a click; right-click or
 * Escape closes it. Stay and guard use the block that was under the crosshair when the wheel opened;
 * attack uses the entity under it. An order given while looking at one of the player's own hirelings goes to that
 * squad only.
 */
public final class HireWheelScreen extends Screen {
    private static final int RING = 64;
    private static final int DEAD = 14;
    private final BlockPos pos;
    private final int target;

    public HireWheelScreen() {
        super(Component.translatable("fundamentum.hire.wheel"));
        Minecraft mc = Minecraft.getInstance();
        HitResult hit = mc.hitResult;
        Entity looked = hit instanceof EntityHitResult eh ? eh.getEntity() : null;
        this.target = looked == null ? -1 : looked.getId();
        if (looked != null) {
            this.pos = looked.blockPosition();
        } else if (hit instanceof BlockHitResult bh && hit.getType() == HitResult.Type.BLOCK) {
            this.pos = bh.getBlockPos().relative(bh.getDirection());
        } else {
            this.pos = mc.player == null ? BlockPos.ZERO : mc.player.blockPosition();
        }
    }

    /** The wheel slot under the cursor, or -1 in the middle. */
    private int at(double mx, double my) {
        double dx = mx - this.width / 2.0;
        double dy = my - this.height / 2.0;
        if (dx * dx + dy * dy < DEAD * DEAD) return -1;
        int n = HireOrderMsg.WHEEL.size();
        double turn = Math.atan2(dx, -dy) / (Math.PI * 2);
        if (turn < 0) turn += 1;
        return (int) Math.floor(turn * n + 0.5) % n;
    }

    private void pick(int slot) {
        if (slot >= 0) FNet.toServer(new HireOrderMsg(HireOrderMsg.WHEEL.get(slot), this.pos, this.target));
        this.onClose();
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        // the world stays in view behind the wheel
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        int cx = this.width / 2;
        int cy = this.height / 2;
        int hover = at(mouseX, mouseY);
        int n = HireOrderMsg.WHEEL.size();
        for (int i = 0; i < n; i++) {
            double ang = Math.PI * 2 * i / n;
            int x = cx + (int) Math.round(Math.sin(ang) * RING);
            int y = cy - (int) Math.round(Math.cos(ang) * RING);
            Component label = Component.translatable("fundamentum.hire.order." + HireOrderMsg.WHEEL.get(i));
            int w = this.font.width(label);
            boolean on = i == hover;
            g.fill(x - w / 2 - 4, y - 7, x + w / 2 + 4, y + 7, on ? 0xC0306030 : 0xA0000000);
            g.outline(x - w / 2 - 4, y - 7, w + 8, 14, on ? 0xFF80FF80 : 0xFF606060);
            g.text(this.font, label, x - w / 2, y - 4, on ? 0xFFFFFFFF : 0xFFC0C0C0, false);
        }
        g.fill(cx - 2, cy - 2, cx + 2, cy + 2, 0xFFFFFFFF);
        super.extractRenderState(g, mouseX, mouseY, a);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            pick(at(event.x(), event.y()));
            return true;
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT) {
            this.onClose();
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        if (Keys.HIRE_ORDERS.matches(event)) {
            Minecraft mc = Minecraft.getInstance();
            double mx = mc.mouseHandler.xpos() * this.width / mc.getWindow().getScreenWidth();
            double my = mc.mouseHandler.ypos() * this.height / mc.getWindow().getScreenHeight();
            int slot = at(mx, my);
            if (slot >= 0) pick(slot);
            return true;
        }
        return super.keyReleased(event);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
