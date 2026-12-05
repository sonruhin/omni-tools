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
import java.util.Comparator;
import java.util.List;
import java.util.function.IntUnaryOperator;

/**
 * OmniTools' own client menu.
 *
 * <p>A real screen, not a borrowed chest window: a compact dark glass card with a header, a grid of
 * wide action cards (icon, name, one line of description) and a footer with paging and a close
 * button. The server only sends slot data; the drawing, layout and paging all happen here.</p>
 */
public final class OmniScreen extends Screen {
    private static final int PAD = 14;
    private static final int HEADER = 34;
    private static final int FOOTER = 22;
    private static final int GAP = 4;
    private static final int CARD_H = 28;
    private static final int RADIUS = 8;

    private static final int TOP = 0xFF141C2A;
    private static final int BOTTOM = 0xFF0A0E16;
    private static final int HEADER_BG = 0xFF192334;
    private static final int BORDER_A = 0xFF3C6FD0;
    private static final int BORDER_B = 0xFF9B5CF6;
    private static final int ACCENT_A = 0xFF4DA3FF;
    private static final int ACCENT_B = 0xFF8B5CF6;
    private static final int CARD = 0xFF111A27;
    private static final int CARD_HOVER = 0xFF1B283A;
    private static final int WELL = 0xFF070B12;
    private static final int TEXT = 0xFFEDF3FC;
    private static final int DIM = 0xFF8C9CB4;
    private static final int FOOT = 0xFF56637A;

    private record Entry(int slot, ItemStack stack, String label, String sub) {}

    private final String title;
    private final List<Entry> entries = new ArrayList<>();

    private int columns = 3;
    private int cardW = 158;
    private int rowsPerPage = 4;
    private int pages = 1;
    private int page;

    private int panelX;
    private int panelY;
    private int panelW;
    private int panelH;
    private int rowsOnPage;

    private int prevX, prevY, nextX, nextY, closeX, closeY;

    public OmniScreen(Net.OpenPanel panel) {
        super(Msg.c(panel.title()));
        this.title = panel.title();
        List<Entry> found = new ArrayList<>();
        for (Net.SlotData slot : panel.slots()) {
            ItemStack stack = slot.toStack();
            if (stack.isEmpty()) continue;
            String sub = "";
            ItemLore lore = stack.get(DataComponents.LORE);
            if (lore != null) {
                for (Component line : lore.lines()) {
                    String plain = Msg.strip(Msg.legacy(line));
                    if (!plain.isBlank()) {
                        sub = plain;
                        break;
                    }
                }
            }
            found.add(new Entry(slot.index(), stack, Msg.strip(Msg.legacy(stack.getHoverName())), sub));
        }
        found.sort(Comparator.comparingInt(Entry::slot));
        entries.addAll(found);
    }

    @Override
    protected void init() {
        int maxW = Math.max(300, width - 48);
        columns = 3;
        cardW = (maxW - PAD * 2 - 2 * GAP) / 3;
        if (cardW < 148) {
            columns = 2;
            cardW = (maxW - PAD * 2 - GAP) / 2;
        }
        cardW = Math.max(132, Math.min(cardW, 184));
        panelW = PAD * 2 + columns * cardW + (columns - 1) * GAP;

        int perRow = columns;
        int contentMax = Math.max(CARD_H, height - 24 - HEADER - FOOTER);
        rowsPerPage = Math.max(1, (contentMax + GAP) / (CARD_H + GAP));
        pages = Math.max(1, (entries.size() + perRow * rowsPerPage - 1) / (perRow * rowsPerPage));
        if (page >= pages) page = pages - 1;
        if (page < 0) page = 0;
        layout();
    }

    private void layout() {
        int perPage = columns * rowsPerPage;
        int left = Math.max(0, entries.size() - page * perPage);
        int count = Math.min(perPage, left);
        rowsOnPage = Math.max(1, (count + columns - 1) / columns);
        panelH = HEADER + 8 + rowsOnPage * CARD_H + (rowsOnPage - 1) * GAP + 10 + FOOTER;
        panelX = (width - panelW) / 2;
        panelY = (height - panelH) / 2;

        nextX = panelX + panelW - PAD - 30;
        nextY = panelY + panelH - FOOTER - 2;
        prevX = nextX - 46;
        prevY = nextY;
        closeX = panelX + panelW - PAD - 28;
        closeY = panelY + 9;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0xC0060A12);

        shape(g, panelX - 3, panelY - 3, panelX + panelW + 3, panelY + panelH + 3, RADIUS + 3, y -> 0x1A4DA3FF);
        shape(g, panelX - 2, panelY - 2, panelX + panelW + 2, panelY + panelH + 2, RADIUS + 2, y -> 0x2C6A7BFF);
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

        g.fill(panelX + 16, panelY + 12, panelX + 19, panelY + 24, ACCENT_A);
        g.drawString(font, Msg.c(title), panelX + 26, panelY + 13, TEXT, false);
        drawClose(g, mouseX, mouseY);

        int perPage = columns * rowsPerPage;
        int first = page * perPage;
        int hovered = -1;
        for (int i = 0; i < perPage; i++) {
            int index = first + i;
            if (index >= entries.size()) break;
            int col = i % columns;
            int row = i / columns;
            int x = cardX(col);
            int y = cardY(row);
            boolean hover = inside(mouseX, mouseY, x, y, cardW, CARD_H);
            drawCard(g, x, y, entries.get(index), hover);
            if (hover) hovered = index;
        }
        if (entries.isEmpty()) {
            String none = "Nothing to show here";
            g.drawString(font, none, panelX + (panelW - font.width(none)) / 2, cardY(0) + 10, DIM, false);
        }

        drawFooter(g, mouseX, mouseY);
        if (hovered >= 0) drawTooltip(g, mouseX, mouseY, entries.get(hovered).stack());
    }

    private void drawCard(GuiGraphics g, int x, int y, Entry entry, boolean hover) {
        shape(g, x, y, x + cardW, y + CARD_H, 5, py -> hover ? CARD_HOVER : CARD);
        if (hover) {
            g.fill(x, y + 4, x + 2, y + CARD_H - 4, ACCENT_A);
            g.fill(x + 1, y, x + cardW - 1, y + 1, 0x664DA3FF);
        }
        shape(g, x + 4, y + 3, x + 26, y + 25, 4, py -> WELL);
        g.renderItem(entry.stack(), x + 7, y + 6);

        int textX = x + 31;
        int textW = Math.max(0, cardW - 36);
        g.enableScissor(textX, y, textX + textW, y + CARD_H);
        g.drawString(font, Msg.c(entry.label()), textX, y + 6, TEXT, false);
        if (!entry.sub().isEmpty()) {
            g.drawString(font, Msg.c(entry.sub()), textX, y + 16, DIM, false);
        }
        g.disableScissor();
    }

    private void drawFooter(GuiGraphics g, int mouseX, int mouseY) {
        String hint = "Click a card  ·  ESC to close";
        g.drawString(font, hint, panelX + PAD + 2, panelY + panelH - FOOTER + 4, FOOT, false);

        if (pages > 1) {
            boolean hoverPrev = inside(mouseX, mouseY, prevX, prevY, 22, 16);
            boolean hoverNext = inside(mouseX, mouseY, nextX, nextY, 22, 16);
            drawArrow(g, prevX, prevY, false, hoverPrev, page > 0);
            drawArrow(g, nextX, nextY, true, hoverNext, page < pages - 1);
            String label = (page + 1) + " / " + pages;
            g.drawString(font, label, nextX - 24 + (24 - font.width(label)) / 2, panelY + panelH - FOOTER + 4, DIM, false);
        }
    }

    private void drawArrow(GuiGraphics g, int x, int y, boolean right, boolean hover, boolean enabled) {
        int bg = hover && enabled ? 0xFF22334A : 0xFF111A27;
        shape(g, x, y, x + 22, y + 16, 4, py -> bg);
        int color = enabled ? (hover ? TEXT : DIM) : 0xFF2E3849;
        String glyph = right ? ">" : "<";
        g.drawString(font, glyph, x + (22 - font.width(glyph)) / 2, y + 4, color, false);
    }

    private void drawClose(GuiGraphics g, int mouseX, int mouseY) {
        boolean hover = inside(mouseX, mouseY, closeX, closeY, 22, 22);
        shape(g, closeX, closeY, closeX + 22, closeY + 22, 5, py -> hover ? 0xFF3A1E27 : 0xFF1A2434);
        int c = hover ? 0xFFFF7A90 : DIM;
        g.fill(closeX + 7, closeY + 7, closeX + 8, closeY + 15, c);
        g.fill(closeX + 14, closeY + 7, closeX + 15, closeY + 15, c);
        g.fill(closeX + 8, closeY + 10, closeX + 14, closeY + 11, c);
        g.fill(closeX + 8, closeY + 12, closeX + 14, closeY + 13, c);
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
        if (x + w + 12 > width) x = mouseX - w - 16;
        if (x < 2) x = 2;
        if (y < 4) y = 4;
        if (y + h + 4 > height) y = height - h - 4;

        g.fill(x - 1, y - 1, x + w + 11, y + h + 1, 0xFF2B3A50);
        g.fill(x, y, x + w + 10, y + h, 0xFF0B1019);
        g.fill(x, y, x + w + 10, y + 1, ACCENT_A);
        int ty = y + 4;
        for (int i = 0; i < lines.size(); i++) {
            g.drawString(font, lines.get(i), x + 5, ty, i == 0 ? TEXT : DIM, false);
            ty += 10;
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == 0) {
            int mx = (int) event.x();
            int my = (int) event.y();
            if (inside(mx, my, closeX, closeY, 22, 22)) {
                onClose();
                return true;
            }
            int perPage = columns * rowsPerPage;
            if (pages > 1) {
                if (inside(mx, my, prevX, prevY, 22, 16) && page > 0) {
                    page--;
                    layout();
                    return true;
                }
                if (inside(mx, my, nextX, nextY, 22, 16) && page < pages - 1) {
                    page++;
                    layout();
                    return true;
                }
            }
            for (int i = 0; i < perPage; i++) {
                int index = page * perPage + i;
                if (index >= entries.size()) break;
                int x = cardX(i % columns);
                int y = cardY(i / columns);
                if (inside(mx, my, x, y, cardW, CARD_H)) {
                    ClientPlayNetworking.send(new Net.PanelClick(entries.get(index).slot()));
                    return true;
                }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (pages > 1 && scrollY != 0) {
            int next = scrollY < 0 ? page + 1 : page - 1;
            if (next >= 0 && next < pages) {
                page = next;
                layout();
                return true;
            }
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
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

    private int cardX(int column) {
        return panelX + PAD + column * (cardW + GAP);
    }

    private int cardY(int row) {
        return panelY + HEADER + 8 + row * (CARD_H + GAP);
    }

    private static boolean inside(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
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
