package com.omnitools.client;

import com.omnitools.core.Msg;
import com.omnitools.net.Net;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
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
import java.util.Locale;
import java.util.function.IntUnaryOperator;

/**
 * Client-side OmniTools menu renderer.
 *
 * <p>Deliberately not a chest/container: every panel is drawn as its own screen. Layout, palette,
 * density and component arrangement are chosen per panel so screens don't look copy-pasted. Hit
 * boxes are recorded during render and resolved on click, so visuals and input always match.</p>
 */
public final class OmniScreen extends Screen {
    private enum Layout { DASHBOARD, GRID, SPLIT, LIST }

    private record Entry(int slot, ItemStack stack, String label, String sub, boolean action) {}
    private record Hit(int x, int y, int w, int h, int slot) {
        boolean contains(int mx, int my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }
    private record Palette(int bg, int panel, int panel2, int card, int cardHover, int accent, int accent2, int text, int dim, int line) {}

    private static final Palette[] PALETTES = {
            new Palette(0xC0080B12, 0xFF141923, 0xFF10141C, 0xFF19202C, 0xFF222C3C, 0xFF7C5CFF, 0xFFA78BFA, 0xFFE8ECF4, 0xFF8B95A7, 0xFF252C3A),
            new Palette(0xC0080F14, 0xFF121C22, 0xFF0E171C, 0xFF17242C, 0xFF20313C, 0xFF2DD4BF, 0xFF5EEAD4, 0xFFE6F1F2, 0xFF86A0A8, 0xFF223038),
            new Palette(0xC00B0D10, 0xFF171A20, 0xFF12151A, 0xFF1C2028, 0xFF262C38, 0xFFF59E0B, 0xFFFCD34D, 0xFFF2F0EA, 0xFFA09A8E, 0xFF2A2D34),
            new Palette(0xC00A0B12, 0xFF161826, 0xFF11131E, 0xFF1C1F32, 0xFF262A42, 0xFF60A5FA, 0xFF93C5FD, 0xFFEAF0FA, 0xFF8A93AA, 0xFF252842),
            new Palette(0xC00C0A0A, 0xFF1C1718, 0xFF161213, 0xFF241D1F, 0xFF302628, 0xFFF87171, 0xFFFCA5A5, 0xFFF5ECEC, 0xFFA89898, 0xFF33292B),
            new Palette(0xC0080D0A, 0xFF141B17, 0xFF101613, 0xFF19231D, 0xFF223029, 0xFF4ADE80, 0xFF86EFAC, 0xFFEAF4EE, 0xFF8EA79A, 0xFF24312A)
    };

    private final String rawTitle;
    private final String title;
    private final String subtitle;
    private final int rows;
    private final List<Entry> entries = new ArrayList<>();
    private final List<Entry> actions = new ArrayList<>();
    private final List<Hit> hits = new ArrayList<>();
    private final Layout layout;
    private final Palette pal;
    private final int radius;

    private int page;
    private int pages = 1;
    private int panelX;
    private int panelY;
    private int panelW;
    private int panelH;

    public OmniScreen(Net.OpenPanel panel) {
        super(Msg.c(panel.title()));
        this.rawTitle = panel.title() == null ? "" : panel.title();
        this.rows = Math.max(1, panel.rows());
        int sep = rawTitle.lastIndexOf('»');
        this.title = sep >= 0 ? rawTitle.substring(0, sep).trim() : rawTitle;
        this.subtitle = sep >= 0 ? rawTitle.substring(sep + 1).trim() : "";

        for (Net.SlotData slot : panel.slots()) {
            ItemStack stack = slot.toStack();
            if (stack.isEmpty()) continue;
            String sub = firstLore(stack);
            String label = plain(stack.getHoverName());
            boolean action = isActionSlot(slot.index()) || isNavName(label);
            Entry e = new Entry(slot.index(), stack, label, sub, action);
            entries.add(e);
            if (action) actions.add(e);
        }
        entries.sort(Comparator.comparingInt(Entry::slot));
        actions.sort(Comparator.comparingInt(Entry::slot));

        this.layout = pickLayout(rawTitle, entries, actions);
        this.pal = pickPalette(rawTitle, layout);
        this.radius = pickRadius(layout, rawTitle);
    }
    private boolean isActionSlot(int slot) {
        // bottom row / nav-style slots in legacy panel model
        if (slot >= (rows - 1) * 9) return true;
        return false;
    }

    private static boolean isNavName(String label) {
        String l = label.toLowerCase(Locale.ROOT);
        return l.equals("close") || l.equals("back") || l.equals("next") || l.equals("previous") || l.contains("back") || l.contains("close");
    }

    private static String plain(Component c) {
        return Msg.strip(Msg.legacy(c)).trim();
    }

    private static String firstLore(ItemStack stack) {
        ItemLore lore = stack.get(DataComponents.LORE);
        if (lore == null) return "";
        for (Component line : lore.lines()) {
            String plain = Msg.strip(Msg.legacy(line)).trim();
            if (!plain.isEmpty()) return plain;
        }
        return "";
    }

    private static Layout pickLayout(String title, List<Entry> entries, List<Entry> actions) {
        String t = title.toLowerCase(Locale.ROOT);
        if (containsAny(t, "control center", "omnitools menu", "home", "main")) return Layout.DASHBOARD;
        if (containsAny(t, "module", "modules")) return Layout.GRID;
        if (containsAny(t, "player", "audit", "log", "mail", "bounty", "bounties", "friend", "report")) return Layout.LIST;
        if (containsAny(t, "pack", "resource", "acoustic", "font", "performance", "setting", "config", "combat", "economy", "anti")) return Layout.SPLIT;
        // content-based fallback
        int actionable = 0;
        for (Entry e : entries) if (!e.action()) actionable++;
        if (actionable <= 6) return Layout.SPLIT;
        if (actionable >= 12) return Layout.GRID;
        return Layout.LIST;
    }

    private static boolean containsAny(String t, String... keys) {
        for (String k : keys) if (t.contains(k)) return true;
        return false;
    }

    private static Palette pickPalette(String title, Layout layout) {
        String t = title.toLowerCase(Locale.ROOT);
        int base;
        if (containsAny(t, "combat", "anti", "maintenance", "warn")) base = 4;
        else if (containsAny(t, "economy", "shop", "auction", "coin", "baltop")) base = 2;
        else if (containsAny(t, "pack", "resource", "font", "acoustic")) base = 3;
        else if (containsAny(t, "player", "friend", "mail", "social")) base = 5;
        else if (containsAny(t, "perf", "performance", "audit", "log")) base = 1;
        else base = Math.floorMod(title.hashCode(), PALETTES.length);
        // nudge by hash so same-category screens still differ
        int nudge = Math.floorMod(title.hashCode() / 7, 2);
        return PALETTES[(base + nudge) % PALETTES.length];
    }

    private static int pickRadius(Layout layout, String title) {
        int bump = Math.floorMod(title.hashCode(), 4);
        return switch (layout) {
            case DASHBOARD -> 12 + bump;
            case GRID -> 8 + bump;
            case SPLIT -> 6 + bump;
            case LIST -> 4 + (bump % 3);
        };
    }

    private List<Entry> contentEntries() {
        List<Entry> out = new ArrayList<>();
        for (Entry e : entries) if (!e.action()) out.add(e);
        // if panel used no bottom-row actions, treat everything except explicit close/back as content
        if (out.isEmpty()) {
            for (Entry e : entries) out.add(e);
        }
        return out;
    }

    private List<Entry> navEntries() {
        List<Entry> out = new ArrayList<>();
        for (Entry e : entries) if (e.action()) out.add(e);
        return out;
    }
    @Override
    protected void init() {
        int margin = 24;
        int vh = Math.floorMod(rawTitle.hashCode(), 30);
        int vw = Math.floorMod(rawTitle.hashCode() / 3, 40);
        switch (layout) {
            case DASHBOARD -> {
                panelW = clamp(width - margin * 2, 440 + vw, 590);
                panelH = clamp(height - margin * 2, 260 + vh, 360);
            }
            case GRID -> {
                panelW = clamp(width - margin * 2, 430 + vw, 600);
                panelH = clamp(height - margin * 2, 235 + vh, 350);
            }
            case SPLIT -> {
                panelW = clamp(width - margin * 2, 450 + vw, 610);
                panelH = clamp(height - margin * 2, 230 + vh, 340);
            }
            case LIST -> {
                panelW = clamp(width - margin * 2, 420 + vw, 580);
                panelH = clamp(height - margin * 2, 240 + vh, 360);
            }
        }
        panelX = (width - panelW) / 2;
        panelY = (height - panelH) / 2;
        pages = Math.max(1, pages); // recalculated in render/layout helpers
        if (page >= pages) page = Math.max(0, pages - 1);
    }

    private static int clamp(int v, int min, int max) { return Math.max(min, Math.min(max, v)); }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        hits.clear();
        g.fill(0, 0, width, height, pal.bg());
        // outer frame
        shape(g, panelX - 1, panelY - 1, panelX + panelW + 1, panelY + panelH + 1, radius + 1, y -> pal.line());
        shape(g, panelX, panelY, panelX + panelW, panelY + panelH, radius, y -> pal.panel());
        // accent top strip
        g.fill(panelX + 12, panelY + 6, panelX + panelW - 12, panelY + 8, pal.accent());

        switch (layout) {
            case DASHBOARD -> renderDashboard(g, mouseX, mouseY);
            case GRID -> renderGrid(g, mouseX, mouseY);
            case SPLIT -> renderSplit(g, mouseX, mouseY);
            case LIST -> renderList(g, mouseX, mouseY);
        }

        renderFooter(g, mouseX, mouseY);
        renderTooltip(g, mouseX, mouseY);
    }
    private void renderDashboard(GuiGraphics g, int mx, int my) {
        List<Entry> content = contentEntries();
        List<Entry> nav = navEntries();

        // header
        drawStringBold(g, clean(title), panelX + 18, panelY + 16, pal.text());
        if (!subtitle.isBlank()) drawString(g, clean(subtitle), panelX + 18, panelY + 28, pal.dim());
        drawChip(g, panelX + panelW - 18 - 64, panelY + 14, 64, 16, content.size() + " items", pal.accent());

        // left info column (filled, not empty)
        int infoX = panelX + 14;
        int infoY = panelY + 48;
        int infoW = 132;
        int infoH = panelH - 74;
        shape(g, infoX, infoY, infoX + infoW, infoY + infoH, 8, y -> pal.panel2());
        drawStringBold(g, "Overview", infoX + 10, infoY + 10, pal.text());
        drawString(g, "Quick access", infoX + 10, infoY + 22, pal.dim());
        g.fill(infoX + 10, infoY + 36, infoX + infoW - 10, infoY + 37, pal.line());

        // summary lines
        int ly = infoY + 44;
        drawInfoLine(g, infoX + 10, ly, "Sections", String.valueOf(content.size())); ly += 18;
        drawInfoLine(g, infoX + 10, ly, "Actions", String.valueOf(nav.size())); ly += 18;
        drawInfoLine(g, infoX + 10, ly, "Page", (page + 1) + "/" + Math.max(1, pages)); ly += 18;
        // show first 2 entry names as hints
        int hints = 0;
        for (Entry e : content) {
            if (hints >= 2) break;
            drawString(g, "• " + trimTo(e.label(), 14), infoX + 10, ly, pal.dim());
            ly += 12;
            hints++;
        }

        // nav buttons inside info column bottom
        int navY = infoY + infoH - 10 - (nav.size() * 20);
        for (Entry e : nav) {
            boolean hover = inside(mx, my, infoX + 8, navY, infoW - 16, 18);
            drawButton(g, infoX + 8, navY, infoW - 16, 18, e.label(), hover, true);
            hits.add(new Hit(infoX + 8, navY, infoW - 16, 18, e.slot()));
            navY += 20;
        }

        // right content grid
        int gx = infoX + infoW + 10;
        int gy = panelY + 48;
        int gw = panelX + panelW - gx - 14;
        int gh = panelH - 74;
        int cols = gw >= 260 ? 2 : 1;
        int cardH = 44;
        int gap = 6;
        int cardW = (gw - gap * (cols - 1)) / cols;
        int perPage = Math.max(1, (gh + gap) / (cardH + gap)) * cols;
        pages = Math.max(1, (content.size() + perPage - 1) / perPage);
        page = clamp(page, 0, pages - 1);

        int start = page * perPage;
        for (int i = 0; i < perPage; i++) {
            int idx = start + i;
            if (idx >= content.size()) break;
            Entry e = content.get(idx);
            int col = i % cols;
            int row = i / cols;
            int cx = gx + col * (cardW + gap);
            int cy = gy + row * (cardH + gap);
            if (cy + cardH > gy + gh) break;
            boolean hover = inside(mx, my, cx, cy, cardW, cardH);
            shape(g, cx, cy, cx + cardW, cy + cardH, 7, yy -> hover ? pal.cardHover() : pal.card());
            g.fill(cx, cy + 8, cx + 2, cy + cardH - 8, pal.accent());
            g.renderItem(e.stack(), cx + 10, cy + 14);
            g.enableScissor(cx + 34, cy, cx + cardW - 10, cy + cardH);
            drawStringBold(g, clean(e.label()), cx + 34, cy + 10, pal.text());
            drawString(g, clean(e.sub()), cx + 34, cy + 24, pal.dim());
            g.disableScissor();
            hits.add(new Hit(cx, cy, cardW, cardH, e.slot()));
        }
    }
    private void renderGrid(GuiGraphics g, int mx, int my) {
        List<Entry> content = contentEntries();
        List<Entry> nav = navEntries();

        drawStringBold(g, clean(title), panelX + 16, panelY + 16, pal.text());
        if (!subtitle.isBlank()) drawString(g, clean(subtitle), panelX + 16, panelY + 28, pal.dim());
        drawChip(g, panelX + panelW - 16 - 54, panelY + 14, 54, 16, (page + 1) + "/" + pages, pal.accent());

        int gx = panelX + 14;
        int gy = panelY + 46;
        int gw = panelW - 28;
        int gh = panelH - 76;
        int cols = gw >= 360 ? 3 : 2;
        int cardH = 52;
        int gap = 6;
        int cardW = (gw - gap * (cols - 1)) / cols;
        int perPage = Math.max(1, ((gh + gap) / (cardH + gap)) * cols);
        pages = Math.max(1, (content.size() + perPage - 1) / perPage);
        page = clamp(page, 0, pages - 1);

        int start = page * perPage;
        for (int i = 0; i < perPage; i++) {
            int idx = start + i;
            if (idx >= content.size()) break;
            Entry e = content.get(idx);
            int col = i % cols;
            int row = i / cols;
            int cx = gx + col * (cardW + gap);
            int cy = gy + row * (cardH + gap);
            if (cy + cardH > gy + gh) break;
            boolean hover = inside(mx, my, cx, cy, cardW, cardH);
            shape(g, cx, cy, cx + cardW, cy + cardH, 8, yy -> hover ? pal.cardHover() : pal.card());
            // top accent line
            g.fill(cx + 8, cy + 1, cx + cardW - 8, cy + 2, hover ? pal.accent() : pal.line());
            g.renderItem(e.stack(), cx + 10, cy + 10);
            g.enableScissor(cx + 34, cy, cx + cardW - 8, cy + cardH);
            drawStringBold(g, clean(e.label()), cx + 34, cy + 10, pal.text());
            drawString(g, clean(e.sub()), cx + 34, cy + 24, pal.dim());
            String state = stateTag(e.label());
            if (!state.isEmpty()) drawString(g, state, cx + 34, cy + 38, pal.accent());
            g.disableScissor();
            hits.add(new Hit(cx, cy, cardW, cardH, e.slot()));
        }

        // nav buttons bottom-right inline
        int bx = panelX + panelW - 14;
        for (int i = nav.size() - 1; i >= 0; i--) {
            Entry e = nav.get(i);
            int bw = Math.max(44, font.width(clean(e.label())) + 16);
            bx -= bw;
            boolean hover = inside(mx, my, bx, panelY + panelH - 24, bw, 16);
            drawButton(g, bx, panelY + panelH - 24, bw, 16, e.label(), hover, true);
            hits.add(new Hit(bx, panelY + panelH - 24, bw, 16, e.slot()));
            bx -= 6;
        }
    }
    private void renderSplit(GuiGraphics g, int mx, int my) {
        List<Entry> content = contentEntries();
        List<Entry> nav = navEntries();

        // left info pane (filled)
        int leftW = 150;
        int lx = panelX + 12;
        int ly = panelY + 12;
        int lh = panelH - 24;
        shape(g, lx, ly, lx + leftW, ly + lh, 8, y -> pal.panel2());
        g.fill(lx + 10, ly + 10, lx + 14, ly + 28, pal.accent());
        drawStringBold(g, clean(title), lx + 20, ly + 12, pal.text());
        if (!subtitle.isBlank()) drawString(g, clean(subtitle), lx + 20, ly + 24, pal.dim());
        g.fill(lx + 10, ly + 42, lx + leftW - 10, ly + 43, pal.line());

        drawString(g, "Settings", lx + 10, ly + 52, pal.dim());
        drawStringBold(g, String.valueOf(content.size()), lx + 10, ly + 64, pal.text());
        drawString(g, "entries", lx + 28, ly + 64, pal.dim());
        drawString(g, "Page " + (page + 1) + "/" + Math.max(1, pages), lx + 10, ly + 80, pal.dim());

        // small preview of first few items
        int py = ly + 100;
        int shown = 0;
        for (Entry e : content) {
            if (shown >= 4) break;
            g.renderItem(e.stack(), lx + 10, py);
            drawString(g, trimTo(e.label(), 12), lx + 30, py + 4, pal.dim());
            py += 18;
            shown++;
        }

        // nav buttons at bottom of left pane
        int ny = ly + lh - 10 - nav.size() * 20;
        for (Entry e : nav) {
            boolean hover = inside(mx, my, lx + 8, ny, leftW - 16, 18);
            drawButton(g, lx + 8, ny, leftW - 16, 18, e.label(), hover, true);
            hits.add(new Hit(lx + 8, ny, leftW - 16, 18, e.slot()));
            ny += 20;
        }

        // right content list
        int rx = lx + leftW + 10;
        int ry = panelY + 18;
        int rw = panelX + panelW - rx - 14;
        int rh = panelH - 46;
        int rowH = 30;
        int gap = 4;
        int perPage = Math.max(1, (rh + gap) / (rowH + gap));
        pages = Math.max(1, (content.size() + perPage - 1) / perPage);
        page = clamp(page, 0, pages - 1);

        drawStringBold(g, clean(subtitle.isBlank() ? title : subtitle), rx, ry - 2, pal.text());
        ry += 14;

        int start = page * perPage;
        for (int i = 0; i < perPage; i++) {
            int idx = start + i;
            if (idx >= content.size()) break;
            Entry e = content.get(idx);
            int ey = ry + i * (rowH + gap);
            if (ey + rowH > panelY + panelH - 24) break;
            boolean hover = inside(mx, my, rx, ey, rw, rowH);
            shape(g, rx, ey, rx + rw, ey + rowH, 6, yy -> hover ? pal.cardHover() : pal.card());
            if (hover) g.fill(rx, ey + 6, rx + 2, ey + rowH - 6, pal.accent());
            g.renderItem(e.stack(), rx + 8, ey + 7);
            g.enableScissor(rx + 30, ey, rx + rw - 52, ey + rowH);
            drawStringBold(g, clean(e.label()), rx + 30, ey + 6, pal.text());
            drawString(g, clean(e.sub()), rx + 30, ey + 18, pal.dim());
            g.disableScissor();
            // value/tag on right
            String tag = stateTag(e.label());
            if (tag.isEmpty()) tag = "Open";
            int tw = font.width(tag) + 10;
            drawChip(g, rx + rw - tw - 8, ey + 8, tw, 14, tag, hover ? pal.accent() : pal.line());
            hits.add(new Hit(rx, ey, rw, rowH, e.slot()));
        }
    }
    private void renderList(GuiGraphics g, int mx, int my) {
        List<Entry> content = contentEntries();
        List<Entry> nav = navEntries();

        drawStringBold(g, clean(title), panelX + 16, panelY + 16, pal.text());
        if (!subtitle.isBlank()) drawString(g, clean(subtitle), panelX + 16, panelY + 28, pal.dim());
        drawChip(g, panelX + panelW - 16 - 70, panelY + 14, 70, 16, content.size() + " entries", pal.accent());

        int lx = panelX + 14;
        int ly = panelY + 46;
        int lw = panelW - 28;
        int lh = panelH - 76;
        int rowH = 24;
        int gap = 3;
        int perPage = Math.max(1, (lh + gap) / (rowH + gap));
        pages = Math.max(1, (content.size() + perPage - 1) / perPage);
        page = clamp(page, 0, pages - 1);

        int start = page * perPage;
        for (int i = 0; i < perPage; i++) {
            int idx = start + i;
            if (idx >= content.size()) break;
            Entry e = content.get(idx);
            int ey = ly + i * (rowH + gap);
            if (ey + rowH > panelY + panelH - 24) break;
            boolean hover = inside(mx, my, lx, ey, lw, rowH);
            int bg = hover ? pal.cardHover() : (i % 2 == 0 ? pal.card() : pal.panel2());
            shape(g, lx, ey, lx + lw, ey + rowH, 5, yy -> bg);
            g.fill(lx, ey + 4, lx + 2, ey + rowH - 4, hover ? pal.accent() : pal.line());
            g.renderItem(e.stack(), lx + 8, ey + 4);
            g.enableScissor(lx + 30, ey, lx + lw - 10, ey + rowH);
            drawStringBold(g, clean(e.label()), lx + 30, ey + 3, pal.text());
            String sub = clean(e.sub());
            if (!sub.isEmpty()) {
                int nameW = font.width(clean(e.label()));
                drawString(g, " - " + sub, lx + 32 + nameW, ey + 3, pal.dim());
            }
            g.disableScissor();
            hits.add(new Hit(lx, ey, lw, rowH, e.slot()));
        }

        int bx = panelX + panelW - 14;
        for (int i = nav.size() - 1; i >= 0; i--) {
            Entry e = nav.get(i);
            int bw = Math.max(44, font.width(clean(e.label())) + 16);
            bx -= bw;
            boolean hover = inside(mx, my, bx, panelY + panelH - 24, bw, 16);
            drawButton(g, bx, panelY + panelH - 24, bw, 16, e.label(), hover, true);
            hits.add(new Hit(bx, panelY + panelH - 24, bw, 16, e.slot()));
            bx -= 6;
        }
    }
    private void renderFooter(GuiGraphics g, int mx, int my) {
        // pagination
        if (pages > 1) {
            int y = panelY + panelH - 24;
            boolean hp = inside(mx, my, panelX + 14, y, 20, 16);
            boolean hn = inside(mx, my, panelX + 64, y, 20, 16);
            drawButton(g, panelX + 14, y, 20, 16, "<", hp, page > 0);
            drawButton(g, panelX + 64, y, 20, 16, ">", hn, page < pages - 1);
            String p = (page + 1) + "/" + pages;
            drawString(g, p, panelX + 36 + (24 - font.width(p)) / 2, y + 4, pal.dim());
            hits.add(new Hit(panelX + 14, y, 20, 16, -100)); // prev
            hits.add(new Hit(panelX + 64, y, 20, 16, -101)); // next
        }
        // close always available (skip if a nav close button already rendered)
        boolean hasClose = false;
        for (Entry e : navEntries()) {
            if (clean(e.label()).equalsIgnoreCase("close")) { hasClose = true; break; }
        }
        if (!hasClose) {
            int cw = 46;
            int cx = panelX + panelW - 14 - cw;
            int cy = panelY + panelH - 24;
            boolean hc = inside(mx, my, cx, cy, cw, 16);
            drawButton(g, cx, cy, cw, 16, "Close", hc, true);
            hits.add(new Hit(cx, cy, cw, 16, -200));
        }
    }

    private void renderTooltip(GuiGraphics g, int mx, int my) {
        for (Hit hit : hits) {
            if (hit.slot() < 0) continue;
            if (!hit.contains(mx, my)) continue;
            Entry e = entryBySlot(hit.slot());
            if (e == null) continue;
            List<Component> lines = new ArrayList<>();
            lines.add(e.stack().getHoverName());
            ItemLore lore = e.stack().get(DataComponents.LORE);
            if (lore != null) lines.addAll(lore.lines());
            int tw = 0;
            for (Component line : lines) tw = Math.max(tw, font.width(line));
            int th = lines.size() * 10 + 8;
            int tx = mx + 10;
            int ty = my - 10;
            if (tx + tw + 12 > width) tx = mx - tw - 14;
            if (tx < 2) tx = 2;
            if (ty + th + 4 > height) ty = height - th - 4;
            if (ty < 2) ty = 2;
            g.fill(tx - 2, ty - 2, tx + tw + 8, ty + th, 0xF010141A);
            g.fill(tx - 2, ty - 2, tx + tw + 8, ty - 1, pal.accent());
            int yy = ty + 2;
            for (int i = 0; i < lines.size(); i++) {
                g.drawString(font, lines.get(i), tx, yy, i == 0 ? pal.text() : pal.dim(), false);
                yy += 10;
            }
            return;
        }
    }

    private Entry entryBySlot(int slot) {
        for (Entry e : entries) if (e.slot() == slot) return e;
        return null;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() != 0) return super.mouseClicked(event, doubleClick);
        int mx = (int) event.x();
        int my = (int) event.y();
        // iterate topmost-first (last added = footer/buttons usually)
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit hit = hits.get(i);
            if (!hit.contains(mx, my)) continue;
            int slot = hit.slot();
            if (slot == -200) { onClose(); return true; }
            if (slot == -100) { if (page > 0) page--; return true; }
            if (slot == -101) { if (page < pages - 1) page++; return true; }
            if (slot >= 0) {
                ClientPlayNetworking.send(new Net.PanelClick(slot));
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (pages > 1 && scrollY != 0) {
            int next = scrollY < 0 ? page + 1 : page - 1;
            if (next >= 0 && next < pages) { page = next; return true; }
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private boolean suppressClosePacket;

    /** Called when this screen is being replaced by another OmniTools screen/close packet. */
    public void suppressClosePacket() { this.suppressClosePacket = true; }

    @Override
    public void onClose() {
        if (!suppressClosePacket) {
            ClientPlayNetworking.send(new Net.PanelClosed());
        }
        super.onClose();
    }

    @Override
    public boolean isPauseScreen() { return false; }
    private void drawInfoLine(GuiGraphics g, int x, int y, String label, String value) {
        drawString(g, label, x, y, pal.dim());
        int vw = font.width(value);
        drawString(g, value, x + 110 - vw, y, pal.text());
    }

    private void drawChip(GuiGraphics g, int x, int y, int w, int h, String text, int color) {
        shape(g, x, y, x + w, y + h, 4, yy -> 0xFF1A2030);
        g.fill(x, y + h - 1, x + w, y + h, color);
        String t = trimTo(text, Math.max(4, (w - 6) / 6));
        drawString(g, t, x + (w - font.width(t)) / 2, y + (h - 8) / 2, pal.dim());
    }

    private void drawButton(GuiGraphics g, int x, int y, int w, int h, String text, boolean hover, boolean enabled) {
        int bg = !enabled ? 0xFF151922 : (hover ? pal.accent() : 0xFF232938);
        shape(g, x, y, x + w, y + h, 4, yy -> bg);
        int fg = !enabled ? pal.dim() : (hover ? 0xFF101010 : pal.text());
        String t = trimTo(clean(text), Math.max(3, (w - 8) / 6));
        drawString(g, t, x + (w - font.width(t)) / 2, y + (h - 8) / 2, fg);
    }

    private void drawString(GuiGraphics g, String text, int x, int y, int color) {
        if (text == null || text.isEmpty()) return;
        g.drawString(font, Msg.c(text), x, y, color, false);
    }

    private void drawStringBold(GuiGraphics g, String text, int x, int y, int color) {
        if (text == null || text.isEmpty()) return;
        g.drawString(font, Msg.c(text, ChatFormatting.BOLD), x, y, color, false);
    }

    private static String clean(String s) {
        if (s == null) return "";
        return Msg.strip(s).replace("§", "").trim();
    }

    private String trimTo(String s, int maxChars) {
        if (s == null) return "";
        if (maxChars <= 1) return s.isEmpty() ? "" : s.substring(0, 1);
        if (s.length() <= maxChars) return s;
        return s.substring(0, Math.max(1, maxChars - 1)) + "…";
    }

    private static String stateTag(String label) {
        String l = label.toLowerCase(Locale.ROOT);
        if (l.contains("on") || l.contains("enabled")) return "ON";
        if (l.contains("off") || l.contains("disabled")) return "OFF";
        return "";
    }

    private static boolean inside(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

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
