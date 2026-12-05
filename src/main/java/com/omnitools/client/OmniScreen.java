package com.omnitools.client;

import com.omnitools.core.Msg;
import com.omnitools.net.Net;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntUnaryOperator;

/**
 * The OmniTools client screen: a real GUI of its own, drawn from scratch.
 *
 * <p>No chest container, no inventory, no vanilla window. The server sends the panel description
 * and this screen paints a dark card with a soft glow border, an accent header line and recessed
 * slot wells. Clicks travel back as one small packet.</p>
 */
public final class OmniScreen extends Screen {
    private static final int CELL = 20;
    private static final int GAP = 2;
    private static final int PAD = 12;
    private static final int HEADER = 30;
    private static final int FOOTER = 12;
    private static final int RADIUS = 6;

    private static final int TOP = 0xFF121A26;
    private static final int BOTTOM = 0xFF0A0F17;
    private static final int HEADER_BG = 0xFF16202E;
    private static final int BORDER_A = 0xFF3E6FB8;
    private static final int BORDER_B = 0xFF8B5CF6;
    private static final int ACCENT_A = 0xFF4DA3FF;
    private static final int ACCENT_B = 0xFF8B5CF6;
    private static final int WELL = 0xFF0C1119;
    private static final int WELL_DARK = 0xFF04060A;
    private static final int WELL_LIGHT = 0xFF1F2C3E;
    private static final int TEXT = 0xFFEAF0FA;
    private static final int DIM = 0xFF7889A0;
    private static final int FOOT = 0xFF4A5972;

    private final String title;
    private final int rows;
    private final ItemStack[] items;

    private int panelX;
    private int panelY;
    private int panelW;
    private int panelH;

    public OmniScreen(Net.OpenPanel panel) {
        super(Msg.c(panel.title()));
        this.title = panel.title();
        this.rows = Math.max(1, Math.min(6, panel.rows()));
        this.items = new ItemStack[rows * 9];
        for (int i = 0; i < items.length; i++) items[i] = ItemStack.EMPTY;
        for (Net.SlotData slot : panel.slots()) {
            if (slot.index() >= 0 && slot.index() < items.length) {
                items[slot.index()] = slot.toStack();
            }
        }
    }

    @Override
    protected void init() {
        panelW = 9 * CELL + 8 * GAP + 2 * PAD;
        panelH = HEADER + 8 + rows * CELL + (rows - 1) * GAP + FOOTER;
        panelX = (width - panelW) / 2;
        panelY = (height - panelH) / 2;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0xB0040710);

        shape(g, panelX - 3, panelY - 3, panelX + panelW + 3, panelY + panelH + 3, RADIUS + 3, y -> 0x184DA3FF);
        shape(g, panelX - 2, panelY - 2, panelX + panelW + 2, panelY + panelH + 2, RADIUS + 2, y -> 0x2A6A7BFF);
        shape(g, panelX, panelY, panelX + panelW, panelY + panelH, RADIUS, y -> {
            float t = (float) (y - panelY) / Math.max(1, panelH);
            return lerp(BORDER_A, BORDER_B, t);
        });
        shape(g, panelX + 1, panelY + 1, panelX + panelW - 1, panelY + panelH - 1, RADIUS - 1, y -> {
            if (y < panelY + HEADER) return HEADER_BG;
            float t = (float) (y - panelY - HEADER) / Math.max(1, panelH - HEADER);
            return lerp(TOP, BOTTOM, t);
        });

        for (int x = panelX + 2; x < panelX + panelW - 2; x++) {
            float t = (float) (x - panelX) / Math.max(1, panelW);
            g.fill(x, panelY + HEADER, x + 1, panelY + HEADER + 1, lerp(ACCENT_A, ACCENT_B, t));
        }
        g.fill(panelX + 8, panelY + 11, panelX + 11, panelY + 21, ACCENT_A);

        Component heading = Msg.c(title);
        g.drawString(font, heading, panelX + 17, panelY + 11, TEXT, false);

        int hovered = -1;
        for (int i = 0; i < items.length; i++) {
            int cx = cellX(i % 9);
            int cy = cellY(i / 9);
            boolean hover = mouseX >= cx && mouseX < cx + CELL && mouseY >= cy && mouseY < cy + CELL;
            drawWell(g, cx, cy, hover);
            ItemStack stack = items[i];
            if (stack.isEmpty()) continue;
            g.renderItem(stack, cx + 2, cy + 2);
            if (stack.getCount() > 1) {
                g.drawString(font, String.valueOf(stack.getCount()), cx + 12, cy + 9, 0xFFFFFFFF, true);
            }
            if (hover) hovered = i;
        }

        String hint = "ESC";
        g.drawString(font, hint, panelX + panelW - PAD - font.width(hint), panelY + panelH - 12, FOOT, false);

        if (hovered >= 0) drawTooltip(g, mouseX, mouseY, items[hovered]);
    }

    private void drawWell(GuiGraphics g, int x, int y, boolean hover) {
        g.fill(x, y, x + CELL, y + CELL, hover ? 0xFF121C2B : WELL);
        g.fill(x, y, x + CELL, y + 1, WELL_DARK);
        g.fill(x, y, x + 1, y + CELL, WELL_DARK);
        g.fill(x, y + CELL - 1, x + CELL, y + CELL, WELL_LIGHT);
        g.fill(x + CELL - 1, y, x + CELL, y + CELL, WELL_LIGHT);
        if (hover) {
            g.fill(x, y, x + CELL, y + 1, ACCENT_A);
            g.fill(x, y + CELL - 1, x + CELL, y + CELL, ACCENT_A);
            g.fill(x, y, x + 1, y + CELL, ACCENT_A);
            g.fill(x + CELL - 1, y, x + CELL, y + CELL, ACCENT_A);
        }
    }

    private void drawTooltip(GuiGraphics g, int mouseX, int mouseY, ItemStack stack) {
        List<Component> lines = new ArrayList<>();
        lines.add(stack.getHoverName());
        ItemLore lore = stack.get(DataComponents.LORE);
        if (lore != null) lines.addAll(lore.lines());

        int w = 0;
        for (Component line : lines) w = Math.max(w, font.width(line));
        int h = lines.size() * 10 + 8;
        int x = mouseX + 12;
        int y = mouseY - 12;
        if (x + w + 10 > width) x = mouseX - w - 16;
        if (x < 2) x = 2;
        if (y < 4) y = 4;
        if (y + h + 4 > height) y = height - h - 4;

        g.fill(x - 1, y - 1, x + w + 11, y + h + 1, 0xFF2B3A50);
        g.fill(x, y, x + w + 10, y + h, 0xFF0B1019);
        g.fill(x, y, x + w + 10, y + 1, 0xFF4DA3FF);
        int ty = y + 4;
        for (int i = 0; i < lines.size(); i++) {
            g.drawString(font, lines.get(i), x + 5, ty, i == 0 ? TEXT : DIM, false);
            ty += 10;
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == 0) {
            double mouseX = event.x();
            double mouseY = event.y();
            for (int i = 0; i < items.length; i++) {
                int cx = cellX(i % 9);
                int cy = cellY(i / 9);
                if (mouseX >= cx && mouseX < cx + CELL && mouseY >= cy && mouseY < cy + CELL) {
                    if (!items[i].isEmpty()) {
                        ClientPlayNetworking.send(new Net.PanelClick(i));
                        return true;
                    }
                }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public void onClose() {
        ClientPlayNetworking.send(new Net.PanelClosed());
        super.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private int cellX(int column) {
        return panelX + PAD + column * (CELL + GAP);
    }

    private int cellY(int row) {
        return panelY + HEADER + 8 + row * (CELL + GAP);
    }

    /** Fills a rounded rectangle row by row; the colour may change with y. */
    private static void shape(GuiGraphics g, int x0, int y0, int x1, int y1, int radius, IntUnaryOperator colorAt) {
        for (int y = y0; y < y1; y++) {
            int inset = inset(y - y0, y1 - 1 - y, radius);
            g.fill(x0 + inset, y, x1 - inset, y + 1, colorAt.applyAsInt(y));
        }
    }

    private static int inset(int top, int bottom, int radius) {
        int d = Math.min(top, bottom);
        if (d >= radius) return 0;
        double dy = radius - d - 0.5;
        double dx = Math.sqrt(Math.max(0.0, (double) radius * radius - dy * dy));
        return (int) Math.round(radius - dx);
    }

    private static int lerp(int from, int to, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int a = (int) (((from >>> 24) & 0xFF) + ((((to >>> 24) & 0xFF)) - ((from >>> 24) & 0xFF)) * t);
        int r = (int) (((from >> 16) & 0xFF) + ((((to >> 16) & 0xFF)) - ((from >> 16) & 0xFF)) * t);
        int gr = (int) (((from >> 8) & 0xFF) + ((((to >> 8) & 0xFF)) - ((from >> 8) & 0xFF)) * t);
        int b = (int) ((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * t);
        return (a << 24) | (r << 16) | (gr << 8) | b;
    }
}
