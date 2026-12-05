package com.omnitools.client;

import com.omnitools.core.Msg;
import net.minecraft.ChatFormatting;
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
 * The OmniTools client menu: a flat dark click GUI of its own.
 *
 * <p>Not a chest, not a container: a dark rounded card split into a narrow action rail on the left
 * and a list of action rows on the right. Every row is an icon, a bold title and one line of
 * description; clicking a row sends the panel click back to the server. Paging, close and ESC all
 * live here too.</p>
 */
public final class OmniScreen extends Screen {
    private static final int PANEL_W = 624;
    private static final int PANEL_H = 300;
    private static final int RAIL_W = 118;
    private static final int HEADER = 36;
    private static final int FOOTER = 24;
    private static final int ROW_H = 30;
    private static final int ROW_GAP = 3;
    private static final int RADIUS = 10;

    private static final int BG = 0xC0090D12;
    private static final int PANEL = 0xFF14171C;
    private static final int RAIL = 0xFF191C23;
    private static final int DIVIDER = 0xFF242833;
    private static final int ACCENT = 0xFF9254ED;
    private static final int ACCENT_HOVER = 0xFFA066F2;
    private static final int BAR = 0xFF9254ED;
    private static final int ROW = 0xFF171A21;
    private static final int ROW_HOVER = 0xFF1F2330;
    private static final int TEXT = 0xFFCED0DC;
    private static final int DIM = 0xFF7B8090;
    private static final int FINE = 0xFF565B68;

    /** One accent pair per panel: the accent is derived from the panel title, so every panel
     * gets its own glow colour while the layout stays identical. */
    private static final int[][] ACCENTS = {
        {0xFF9254ED, 0xFFA066F2},
        {0xFF4DA3FF, 0xFF8B5CF6},
        {0xFF22D3EE, 0xFF2563EB},
        {0xFF34D399, 0xFF0EA5E9},
        {0xFFB454EF, 0xFF7C3AED},
        {0xFFFB923C, 0xFFEF4444},
    };

    private final String title;
    private final String subtitle;
    private final int rows;
    private final List<Entry> entries = new ArrayList<>();
    private int accent = ACCENTS[0][0];
    private int accentSoft = ACCENTS[0][1];
    private int radius = 8;

    private record Entry(int slot, ItemStack stack, String label, String sub) {}

    private int page;
    private int pages;
    private int rowsPerPage;

    private int panelX;
    private int panelY;
    private int contentX;
    private int contentW;
    private int footerY;

    private int prevX, prevY, nextX, nextY, closeX, closeY;

    public OmniScreen(Net.OpenPanel panel) {
        super(Msg.c(panel.title()));
        this.title = panel.title();
        this.rows = panel.rows();
        int hash = 0;
        for (int i = 0; i < title.length(); i++) hash = (hash * 31 + title.charAt(i)) * 31;
        int ai = Math.abs(hash) % ACCENTS.length;
        accent = ACCENTS[ai][0];
        accentSoft = ACCENTS[ai][1];
        radius = 8 + (Math.abs(hash) % 3) * 3;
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
        int sep = title.lastIndexOf('»');
        subtitle = sep >= 0 ? title.substring(sep + 1).trim() : "";
    }

    @Override
    protected void init() {
        panelX = (width - PANEL_W) / 2;
        panelY = (height - PANEL_H) / 2;
        contentX = panelX + RAIL_W + 16;
        contentW = PANEL_W - RAIL_W - 30;

        int usable = PANEL_H - FOOTER - HEADER - 8;
        rowsPerPage = Math.max(1, (usable + ROW_GAP) / (ROW_H + ROW_GAP));
        pages = Math.max(1, (entries.size() + rowsPerPage - 1) / rowsPerPage);
        if (page >= pages) page = pages - 1;
        if (page < 0) page = 0;
        footerY = panelY + PANEL_H - FOOTER;
        prevX = panelX + 16;
        prevY = footerY + 7;
        nextX = prevX + 46;
        nextY = prevY;
        closeX = panelX + PANEL_W - 58;
        closeY = footerY + 3;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, BG);

        shape(g, panelX, panelY, panelX + PANEL_W, panelY + PANEL_H, radius, y -> PANEL);
        shape(g, panelX, panelY, panelX + RAIL_W, panelY + PANEL_H, radius, y -> RAIL);
        g.fill(panelX + RAIL_W - 1, panelY, panelX + RAIL_W, panelY + PANEL_H, DIVIDER);
        g.fill(panelX + RAIL_W, panelY, panelX + PANEL_W, panelY + PANEL_H, PANEL);

        g.fill(contentX - 1, panelY + HEADER - 1, contentX + contentW, panelY + HEADER, accent);

        g.drawString(font, Msg.c(title, ChatFormatting.BOLD),
                contentX + 12, panelY + 12, TEXT, false);
        if (!subtitle.isBlank()) {
            g.drawString(font, Msg.c(subtitle, ChatFormatting.DARK_GRAY),
                    contentX + 12, panelY + 22, DIM, false);
        }
        String pageLabel = (page + 1) + " / " + pages;
        g.drawString(font, pageLabel, contentX + contentW - font.width(pageLabel) - 12, panelY + 12, DIM, false);

        int first = page * rowsPerPage;
        int hovered = -1;
        for (int i = 0; i < rowsPerPage; i++) {
            int index = first + i;
            if (index >= entries.size()) break;
            if (entries.get(index).slot() >= (rows - 1) * 9) continue; // footer actions live in the rail
            int rowY = panelY + HEADER + 2 + i * (ROW_H + ROW_GAP);
            Entry entry = entries.get(index);
            boolean hover = inside(mouseX, mouseY, contentX, rowY, contentW, ROW_H);
            drawRow(g, contentX, rowY, entry, hover);
            if (hover) hovered = index;
        }
        if (entries.isEmpty()) {
            String none = "Nothing to show here";
            g.drawString(font, none, contentX + (contentW - font.width(none)) / 2, panelY + HEADER + 10, DIM, false);
        }

        drawRail(g, mouseX, mouseY);

        drawFooter(g, mouseX, mouseY);

        if (hovered >= 0) drawTooltip(g, mouseX, mouseY, entries.get(hovered).stack());
    }

    private void drawRail(GuiGraphics g, int mouseX, int mouseY) {
        int y = panelY + 30;
        int idx = 0;
        for (Entry entry : entries) {
            if (entry.slot() < (rows - 1) * 9) continue;
            boolean hover = inside(mouseX, mouseY, panelX, y, RAIL_W, 24);
            if (hover) g.fill(panelX, y, panelX + RAIL_W, y + 24, 0xFF20242E);
            g.renderItem(entry.stack(), panelX + 11, y + 4);
            g.drawString(font, Msg.c(entry.label(), ChatFormatting.BOLD),
                    panelX + 33, y + 7, hover ? TEXT : DIM, false);
            y += 24;
            idx++;
            if (y > panelY + PANEL_H - FOOTER - 2) break;
        }
    }

    private void drawRow(GuiGraphics g, int x, int y, Entry entry, boolean hover) {
        shape(g, x, y, x + contentW, y + ROW_H, 6, py -> hover ? ROW_HOVER : ROW);
        if (hover) g.fill(x, y + 5, x + 2, y + ROW_H - 5, accent);
        g.renderItem(entry.stack(), x + 9, y + 9);
        g.enableScissor(x + 32, y, x + contentW - 22, y + ROW_H);
        g.drawString(font, Msg.c(entry.label(), ChatFormatting.BOLD),
                x + 32, y + 7, TEXT, false);
        if (!entry.sub().isBlank()) {
            g.drawString(font, Msg.c(entry.sub()), x + 32, y + 19, DIM, false);
        }
        g.disableScissor();
        g.drawString(font, ">", x + contentW - 22, y + 8, hover ? accent : DIM, false);
        g.fill(x, y + ROW_H, x + contentW, y + ROW_H + 1, DIVIDER);
    }

    private void drawFooter(GuiGraphics g, int mouseX, int mouseY) {
        if (pages > 1) {
            boolean hoverPrev = inside(mouseX, mouseY, prevX, prevY, 22, 16);
            boolean hoverNext = inside(mouseX, mouseY, nextX, nextY, 22, 16);
            drawArrow(g, prevX, prevY, false, hoverPrev, page > 0);
            drawArrow(g, nextX, nextY, true, hoverNext, page < pages - 1);
            String label = (page + 1) + " / " + pages;
            g.drawString(font, label, nextX - 22 + (22 - font.width(label)) / 2, footerY + 7, DIM, false);
        }
        boolean hoverClose = inside(mouseX, mouseY, closeX, closeY, 36, 18);
        shape(g, closeX, closeY, closeX + 36, closeY + 18, 5, py -> hoverClose ? accentSoft : 0xFF2A2140);
        g.fill(closeX + 18, closeY, closeX + 19, closeY + 18, 0x33FFFFFF);
        g.drawString(font, "Close", closeX + (36 - font.width("Close")) / 2, closeY + 4, hoverClose ? TEXT : 0xFFD9C9E8, false);
    }

    private void drawArrow(GuiGraphics g, int x, int y, boolean right, boolean hover, boolean enabled) {
        shape(g, x, y, x + 22, y + 16, 4, py -> hover && enabled ? 0xFF232838 : 0xFF191C23);
        int color = enabled ? (hover ? TEXT : DIM) : FINE;
        String glyph = right ? ">" : "<";
        g.drawString(font, glyph, x + (22 - font.width(glyph)) / 2, y + 4, color, false);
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
            int mx = (int) event.x();
            int my = (int) event.y();
            if (inside(mx, my, closeX, closeY, 36, 18)) {
                onClose();
                return true;
            }
            if (pages > 1) {
                if (inside(mx, my, prevX, prevY, 22, 16) && page > 0) {
                    page--;
                    return true;
                }
                if (inside(mx, my, nextX, nextY, 22, 16) && page < pages - 1) {
                    page++;
                    return true;
                }
            }
            int first = page * rowsPerPage;
            for (int i = 0; i < rowsPerPage; i++) {
                int index = first + i;
                if (index >= entries.size()) break;
                if (entries.get(index).slot() >= (rows - 1) * 9) continue; // footer actions live in the rail
                int rowY = panelY + HEADER + 2 + i * (ROW_H + ROW_GAP);
                if (inside(mx, my, contentX, rowY, contentW, ROW_H)) {
                    ClientPlayNetworking.send(new Net.PanelClick(entries.get(index).slot()));
                    return true;
                }
            }
            int ry = panelY + 30;
            for (int i = 0; i < entries.size(); i++) {
                Entry e = entries.get(i);
                if (e.slot() < (rows - 1) * 9) continue;
                if (inside(mx, my, panelX, ry, RAIL_W, 24)) {
                    ClientPlayNetworking.send(new Net.PanelClick(e.slot()));
                    return true;
                }
                ry += 24;
                if (ry > panelY + PANEL_H - FOOTER - 2) break;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (pages > 1 && scrollY != 0) {
            int next = scrollY < 0 ? page + 1 : page - 1;
            if (next >= 0 && next < pages) page = next;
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

    private int railY(int i) {
        return panelY + 30 + i * 24;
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
}
