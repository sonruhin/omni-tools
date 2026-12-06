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
 * Client-side OmniTools screen.
 *
 * <p>There is no chest, no container and no shared template. Every panel is classified into a
 * screen family (dashboard, tiles, stack, table, inspector, profile, console, meters, checklist,
 * gallery, tabbed, wizard, wheel) and each family has its own composition, proportions and input
 * model. Palettes, header style, background pattern, corner radius and panel size are chosen per
 * panel, so two screens never look the same.</p>
 *
 * <p>All hit boxes are recorded while drawing; a click can only land on something that is actually
 * on the screen.</p>
 */
public final class OmniScreen extends Screen {
    private static final int HERO = 0;
    private static final int TILES = 1;
    private static final int STACK = 2;
    private static final int TABLE = 3;
    private static final int SPLIT = 4;
    private static final int DETAIL = 5;
    private static final int CONSOLE = 6;
    private static final int METERS = 7;
    private static final int CHECKLIST = 8;
    private static final int GALLERY = 9;
    private static final int TABBED = 10;
    private static final int WIZARD = 11;
    private static final int WHEEL = 12;

    private static final int R_ACTION = 0;
    private static final int R_TOGGLE = 1;
    private static final int R_STAT = 2;
    private static final int R_BACK = 3;
    private static final int R_CLOSE = 4;
    private static final int R_NEXT = 5;
    private static final int R_PREV = 6;

    private record Entry(int slot, ItemStack stack, String label, List<String> lore, String model,
                         int role, boolean on, String item) {}

    private record Hit(int x, int y, int w, int h, int slot) {
        boolean contains(int mx, int my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    private record Palette(int bgTop, int bgBottom, int panel, int panel2, int card, int cardHover,
                           int accent, int accent2, int text, int dim, int line) {}

    private static final Palette[] PALETTES = {
            new Palette(0xFF070A12, 0xFF0D1020, 0xFF121725, 0xFF0D1220, 0xFF18202F, 0xFF223047,
                    0xFF7C5CFF, 0xFFA78BFA, 0xFFEDF0F7, 0xFF8A94A8, 0xFF253044),
            new Palette(0xFF04100F, 0xFF081A1B, 0xFF0D2023, 0xFF0A1A1D, 0xFF123033, 0xFF1B4448,
                    0xFF2DD4BF, 0xFF7DF3E3, 0xFFE8F6F5, 0xFF7FA6A5, 0xFF1D3B3C),
            new Palette(0xFF120D04, 0xFF1D1508, 0xFF231A0C, 0xFF1A1309, 0xFF2C2112, 0xFF3D2E19,
                    0xFFF5A524, 0xFFFFD479, 0xFFF7EFE2, 0xFFA99880, 0xFF3A2D1B),
            new Palette(0xFF060D18, 0xFF0B1728, 0xFF101F33, 0xFF0C1929, 0xFF18293F, 0xFF223A57,
                    0xFF4EA1FF, 0xFF8CC8FF, 0xFFEAF2FC, 0xFF8398B2, 0xFF223750),
            new Palette(0xFF120608, 0xFF1E0A0D, 0xFF261013, 0xFF1C0C0F, 0xFF32171B, 0xFF482126,
                    0xFFF4545B, 0xFFFF9AA0, 0xFFFAEDEE, 0xFFAF8A8C, 0xFF3D2024),
            new Palette(0xFF06120B, 0xFF0A1C12, 0xFF0E2418, 0xFF0B1E14, 0xFF163021, 0xFF1E402C,
                    0xFF3FD97F, 0xFF86F0B0, 0xFFEBF7EF, 0xFF83A991, 0xFF1F3B2B),
            new Palette(0xFF120714, 0xFF1D0C22, 0xFF25102B, 0xFF1B0C20, 0xFF2F1836, 0xFF42224C,
                    0xFFE879F9, 0xFFF5B8FF, 0xFFF9EEFB, 0xFFAE8CB4, 0xFF3C2242),
            new Palette(0xFF04101A, 0xFF081A28, 0xFF0C2231, 0xFF091C29, 0xFF102D3F, 0xFF174055,
                    0xFF38BDF8, 0xFF8BE1FF, 0xFFEAF6FD, 0xFF7E9FB2, 0xFF193B4D),
            new Palette(0xFF0C1006, 0xFF151B0A, 0xFF1C240E, 0xFF161D0B, 0xFF263014, 0xFF33401D,
                    0xFFB6E33C, 0xFFD6F57C, 0xFFF4F8E9, 0xFFA2AC86, 0xFF2E3820),
            new Palette(0xFF150D07, 0xFF22150C, 0xFF2A1B10, 0xFF20140C, 0xFF352416, 0xFF47301E,
                    0xFFF0782D, 0xFFFFB47A, 0xFFFAF0E8, 0xFFB2957F, 0xFF3F2C1E)
    };

    private final String rawTitle;
    private final String brand;
    private final String name;
    private final int rows;
    private final List<Entry> entries = new ArrayList<>();
    private final List<Entry> content = new ArrayList<>();
    private final List<Entry> nav = new ArrayList<>();
    private final List<Hit> hits = new ArrayList<>();

    private int kind;
    private int palIndex;
    private int headerMode;
    private int pattern;
    private int radius;
    private Palette pal;

    private int page;
    private int pages = 1;
    private int section;
    private int panelX;
    private int panelY;
    private int panelW;
    private int panelH;

    public OmniScreen(Net.OpenPanel panel) {
        super(Msg.c(panel.title()));
        this.rawTitle = panel.title() == null ? "" : panel.title();
        this.rows = Math.max(1, panel.rows());
        int sep = rawTitle.lastIndexOf('\u00bb');
        this.brand = sep >= 0 ? clean(rawTitle.substring(0, sep)) : "";
        String screen = sep >= 0 ? clean(rawTitle.substring(sep + 1)) : clean(rawTitle);
        this.name = screen.isEmpty() ? clean(rawTitle) : screen;

        for (Net.SlotData slot : panel.slots()) {
            ItemStack stack = slot.toStack();
            if (stack.isEmpty()) continue;
            String label = clean(Msg.strip(Msg.legacy(stack.getHoverName())));
            List<String> lore = new ArrayList<>();
            ItemLore loreComponent = stack.get(DataComponents.LORE);
            if (loreComponent != null) {
                for (Component line : loreComponent.lines()) {
                    lore.add(clean(Msg.strip(Msg.legacy(line))));
                }
            }
            if (label.isBlank() && lore.isEmpty()) continue;
            String model = slot.model().isEmpty() ? "" : slot.model().get(0);
            int role = roleOf(label, lore, model);
            boolean on = role == R_TOGGLE && isOn(lore);
            entries.add(new Entry(slot.index(), stack, label, List.copyOf(lore), model, role, on, slot.item()));
        }
        entries.sort(Comparator.comparingInt(Entry::slot));
        for (Entry e : entries) {
            if (e.role() >= R_BACK) nav.add(e);
            else content.add(e);
        }
        chooseRecipe();
        this.pal = PALETTES[palIndex];
    }

    // ------------------------------------------------------------------ classification

    private static int roleOf(String label, List<String> lore, String model) {
        String m = model == null ? "" : model.toLowerCase(Locale.ROOT);
        String l = label == null ? "" : label.toLowerCase(Locale.ROOT);
        if (m.equals("close") || l.equals("close") || l.equals("exit")) return R_CLOSE;
        if (m.equals("back") || l.equals("back")) return R_BACK;
        if (m.equals("next")) return R_NEXT;
        if (m.equals("prev")) return R_PREV;
        String first = lore.isEmpty() ? "" : lore.get(0).toLowerCase(Locale.ROOT);
        if (m.startsWith("toggle") || first.equals("enabled") || first.equals("disabled")) return R_TOGGLE;
        if (m.equals("info") || m.equals("overview") || m.equals("book")) return R_STAT;
        return R_ACTION;
    }

    private static boolean isOn(List<String> lore) {
        for (String line : lore) {
            if (line.equalsIgnoreCase("Enabled")) return true;
        }
        return false;
    }

    /**
     * One deliberate layout per shipped screen, so no two menus share a composition. Screens the
     * server builds on the fly (a player profile, a crate reward) fall through to the heuristics.
     */
    private static final java.util.Map<String, Integer> STYLES = java.util.Map.ofEntries(
            java.util.Map.entry("main menu", HERO),
            java.util.Map.entry("control center", HERO),
            java.util.Map.entry("you won!", HERO),
            java.util.Map.entry("server info", DETAIL),
            java.util.Map.entry("shop", GALLERY),
            java.util.Map.entry("richest players", TABLE),
            java.util.Map.entry("auction house", TABLE),
            java.util.Map.entry("bounties", TABLE),
            java.util.Map.entry("lucky wheel", WHEEL),
            java.util.Map.entry("warps", TILES),
            java.util.Map.entry("homes", TILES),
            java.util.Map.entry("skills", METERS),
            java.util.Map.entry("daily quests", CHECKLIST),
            java.util.Map.entry("crates", GALLERY),
            java.util.Map.entry("battle pass", GALLERY),
            java.util.Map.entry("king of the hill", SPLIT),
            java.util.Map.entry("kits", TILES),
            java.util.Map.entry("duels", TABLE),
            java.util.Map.entry("clans", SPLIT),
            java.util.Map.entry("combat stats", METERS),
            java.util.Map.entry("mailbox", STACK),
            java.util.Map.entry("friends", TABLE),
            java.util.Map.entry("your claims", TILES),
            java.util.Map.entry("modules", CHECKLIST),
            java.util.Map.entry("resource pack", WIZARD),
            java.util.Map.entry("acoustic engine", SPLIT),
            java.util.Map.entry("font studio", WIZARD),
            java.util.Map.entry("players", TABLE),
            java.util.Map.entry("audit log", CONSOLE),
            java.util.Map.entry("performance", METERS),
            java.util.Map.entry("economy", SPLIT),
            java.util.Map.entry("combat", CHECKLIST),
            java.util.Map.entry("anti-cheat", CHECKLIST),
            java.util.Map.entry("worlds", TILES),
            java.util.Map.entry("lobby", CHECKLIST),
            java.util.Map.entry("holiday", GALLERY),
            java.util.Map.entry("claims & bounties", TILES),
            java.util.Map.entry("more systems", TABBED),
            java.util.Map.entry("ranks & perms", STACK),
            java.util.Map.entry("signs & triggers", TILES),
            java.util.Map.entry("npcs & holograms", TILES),
            java.util.Map.entry("premium / smp", WIZARD),
            java.util.Map.entry("arenas", TILES),
            java.util.Map.entry("ender chest", GALLERY),
            java.util.Map.entry("events & schedules", CONSOLE),
            java.util.Map.entry("advent calendar", GALLERY)
    );

    private void chooseRecipe() {
        String n = name.toLowerCase(Locale.ROOT);
        int toggles = 0;
        int stats = 0;
        int actions = 0;
        int heads = 0;
        for (Entry e : content) {
            if (e.role() == R_TOGGLE) toggles++;
            else if (e.role() == R_STAT) stats++;
            else actions++;
            if (e.item().toLowerCase(Locale.ROOT).contains("player_head")) heads++;
        }
        int h = Math.floorMod(rawTitle.hashCode(), 1000);

        Integer fixed = STYLES.get(n);
        if (fixed != null) kind = fixed;
        else if (n.contains("you won")) kind = HERO;
        else if (n.contains("opening") && n.contains("crate")) kind = GALLERY;
        else if (n.contains("lucky wheel")) kind = WHEEL;
        else if (n.contains("audit")) kind = CONSOLE;
        else if (n.contains("performance") || n.contains("combat stats")) kind = METERS;
        else if (n.contains("anti-cheat") || n.contains("anticheat")) kind = CHECKLIST;
        else if (n.contains("lobby") || n.contains("modules")) kind = CHECKLIST;
        else if (n.contains("more systems")) kind = TABBED;
        else if (n.contains("font studio") || n.contains("resource pack")) kind = WIZARD;
        else if (n.contains("richest")) kind = TABLE;
        else if (n.contains("crates") || n.contains("battle pass") || n.contains("advent")) kind = GALLERY;
        else if (n.contains("kits") || n.contains("arenas") || n.contains("claims")) kind = TILES;
        else if (n.contains("acoustic")) kind = SPLIT;
        else if (heads >= 1 && content.size() <= 9) kind = DETAIL;
        else if (toggles >= 5) kind = CHECKLIST;
        else if (content.size() <= 4) kind = TILES;
        else if (stats >= 2 && actions <= 3) kind = SPLIT;
        else kind = STACK;

        if (kind == HERO && content.size() <= 2) headerMode = 1;
        else if (kind == HERO) headerMode = 2;
        else if (kind == TABLE || kind == CONSOLE) headerMode = 1;
        else if (kind == WHEEL) headerMode = 3;
        else headerMode = Math.floorMod(h / 13, 4);

        int base;
        if (kind == CHECKLIST) base = n.contains("anti") ? 4 : (n.contains("lobby") ? 7 : 6);
        else if (kind == TABLE) base = 3;
        else if (kind == CONSOLE) base = 1;
        else if (kind == METERS) base = 7;
        else if (kind == WHEEL) base = 2;
        else if (kind == HERO) base = n.contains("control") ? 4 : 0;
        else if (kind == WIZARD) base = 5;
        else if (kind == DETAIL) base = 0;
        else base = Math.floorMod(h / 7, PALETTES.length);
        // three palette slots per family, so two screens of one family still never match
        palIndex = Math.floorMod(base + Math.floorMod(h / 11, 3) * 3, PALETTES.length);

        pattern = Math.floorMod(h / 17, 6);
        radius = kind == HERO ? 12 + Math.floorMod(h / 19, 5) : 4 + Math.floorMod(h / 19, 9);
    }

    // ------------------------------------------------------------------ geometry

    @Override
    protected void init() {
        int prefW;
        int prefH;
        switch (kind) {
            case HERO -> { prefW = 620; prefH = 380; }
            case TILES -> { prefW = 600; prefH = 360; }
            case STACK -> { prefW = 560; prefH = 390; }
            case TABLE -> { prefW = 680; prefH = 400; }
            case SPLIT -> { prefW = 640; prefH = 370; }
            case DETAIL -> { prefW = 560; prefH = 350; }
            case CONSOLE -> { prefW = 680; prefH = 380; }
            case METERS -> { prefW = 600; prefH = 330; }
            case CHECKLIST -> { prefW = 600; prefH = 390; }
            case GALLERY -> { prefW = 640; prefH = 380; }
            case TABBED -> { prefW = 660; prefH = 390; }
            case WIZARD -> { prefW = 580; prefH = 400; }
            case WHEEL -> { prefW = 640; prefH = 400; }
            default -> { prefW = 600; prefH = 380; }
        }
        int vw = Math.floorMod(rawTitle.hashCode() / 3, 36);
        int vh = Math.floorMod(rawTitle.hashCode() / 5, 28);
        panelW = Math.min(prefW + vw, width - 16);
        panelH = Math.min(prefH + vh, height - 16);
        panelW = Math.max(Math.min(280, width - 8), panelW);
        panelH = Math.max(Math.min(190, height - 8), panelH);
        panelX = (width - panelW) / 2;
        panelY = (height - panelH) / 2;
        pages = Math.max(1, pages);
        if (page >= pages) page = pages - 1;
        if (page < 0) page = 0;
    }

    private int bodyTop() { return panelY + (headerMode == 2 ? 46 : 44); }
    private int bodyBottom() { return panelY + panelH - 32; }

    // ------------------------------------------------------------------ render

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        hits.clear();
        drawBackdrop(g);
        drawPanel(g);
        drawHeader(g, mouseX, mouseY);
        switch (kind) {
            case HERO -> renderHero(g, mouseX, mouseY);
            case TILES -> renderTiles(g, mouseX, mouseY);
            case STACK -> renderStack(g, mouseX, mouseY);
            case TABLE -> renderTable(g, mouseX, mouseY);
            case SPLIT -> renderSplit(g, mouseX, mouseY);
            case DETAIL -> renderDetail(g, mouseX, mouseY);
            case CONSOLE -> renderConsole(g, mouseX, mouseY);
            case METERS -> renderMeters(g, mouseX, mouseY);
            case CHECKLIST -> renderChecklist(g, mouseX, mouseY);
            case GALLERY -> renderGallery(g, mouseX, mouseY);
            case TABBED -> renderTabbed(g, mouseX, mouseY);
            case WIZARD -> renderWizard(g, mouseX, mouseY);
            case WHEEL -> renderWheel(g, mouseX, mouseY);
            default -> renderStack(g, mouseX, mouseY);
        }
        drawFooter(g, mouseX, mouseY);
        drawTooltip(g, mouseX, mouseY);
    }

    private void drawBackdrop(GuiGraphics g) {
        gradient(g, 0, 0, width, height, pal.bgTop(), pal.bgBottom());
        int soft = withAlpha(pal.accent(), 0x14);
        int softer = withAlpha(pal.line(), 0x22);
        switch (pattern) {
            case 1 -> {
                for (int x = 0; x < width; x += 30) g.fill(x, 0, x + 1, height, soft);
                for (int y = 0; y < height; y += 30) g.fill(0, y, width, y + 1, soft);
            }
            case 2 -> {
                for (int x = 6; x < width; x += 18) {
                    for (int y = 6; y < height; y += 18) g.fill(x, y, x + 1, y + 1, soft);
                }
            }
            case 3 -> {
                for (int i = -height; i < width; i += 26) {
                    for (int y = 0; y < height; y += 3) {
                        int x = i + y;
                        if (x >= 0 && x < width) g.fill(x, y, x + 1, y + 3, soft);
                    }
                }
            }
            case 4 -> {
                for (int y = 1; y < height; y += 4) g.fill(0, y, width, y + 1, softer);
            }
            case 5 -> {
                for (int x = 0; x < width; x += 64) {
                    for (int y = 0; y < height; y += 64) {
                        g.fill(x, y, x + 10, y + 1, soft);
                        g.fill(x, y, x + 1, y + 10, soft);
                    }
                }
            }
            default -> { }
        }
        // soft top glow, so the frame never sits in a flat dead area
        gradient(g, 0, 0, width, Math.max(1, height / 3), withAlpha(pal.accent(), 0x12), 0x00000000);
    }

    private void drawPanel(GuiGraphics g) {
        shape(g, panelX + 5, panelY + 7, panelX + panelW + 5, panelY + panelH + 7, radius, y -> 0x66000000);
        shape(g, panelX, panelY, panelX + panelW, panelY + panelH, radius, y -> pal.line());
        shape(g, panelX + 1, panelY + 1, panelX + panelW - 1, panelY + panelH - 1,
                Math.max(1, radius - 1), y -> pal.panel());
    }

    private void drawHeader(GuiGraphics g, int mx, int my) {
        int right = panelX + panelW - 16;
        boolean inlineNav = kind == TABLE || kind == CONSOLE || kind == TILES;
        switch (headerMode) {
            case 0 -> {
                g.fill(panelX + 16, panelY + 14, panelX + 20, panelY + 30, pal.accent());
                drawBold(g, name, panelX + 26, panelY + 14, pal.text());
                if (!brand.isEmpty()) drawDim(g, brand.toUpperCase(Locale.ROOT), panelX + 26, panelY + 26, panel.dim());
                if (!inlineNav) drawChip(g, right - 78, panelY + 13, 78, 16, content.size() + " items", pal.accent());
            }
            case 1 -> {
                String top = brand.isEmpty() ? "OMNITOOLS" : brand.toUpperCase(Locale.ROOT);
                drawCentered(g, top, panelX + panelW / 2, panelY + 11, pal.dim(), false);
                drawCentered(g, name, panelX + panelW / 2, panelY + 23, pal.text(), true);
                g.fill(panelX + panelW / 2 - 26, panelY + 36, panelX + panelW / 2 + 26, panelY + 37, pal.accent());
            }
            case 2 -> {
                g.fill(panelX + 2, panelY + 2, panelX + panelW - 2, panelY + 39, pal.panel2());
                g.fill(panelX + 2, panelY + 2, panelX + panelW - 2, panelY + 39, withAlpha(pal.accent(), 0x18));
                g.fill(panelX + 2, panelY + 2, panelX + 6, panelY + 39, pal.accent());
                if (!brand.isEmpty()) drawDim(g, brand.toUpperCase(Locale.ROOT), panelX + 16, panelY + 8, pal.dim());
                drawBold(g, name, panelX + 16, panelY + 19, pal.text());
                drawChip(g, right - 82, panelY + 12, 82, 17, content.size() + " entries", pal.accent());
            }
            default -> {
                shape(g, panelX + 12, panelY + 12, panelX + 58, panelY + 40, 6, y -> pal.accent());
                drawCentered(g, String.valueOf(entries.isEmpty() ? 0 : Math.min(99, entries.size())),
                        panelX + 35, panelY + 20, 0xFF101014, true);
                drawBold(g, name, panelX + 68, panelY + 14, pal.text());
                if (!brand.isEmpty()) drawDim(g, brand.toUpperCase(Locale.ROOT), panelX + 68, panelY + 27, pal.dim());
                if (!inlineNav) drawChip(g, right - 70, panelY + 13, 70, 16, (page + 1) + "/" + Math.max(1, pages), pal.accent());
            }
        }
        if (inlineNav) drawNavInline(g, mx, my, right, panelY + 13);
    }

    private void drawFooter(GuiGraphics g, int mx, int my) {
        int y = panelY + panelH - 24;
        g.fill(panelX + 12, y - 8, panelX + panelW - 12, y - 7, pal.line());
        if (pages > 1) {
            boolean hp = inside(mx, my, panelX + 14, y, 20, 16);
            boolean hn = inside(mx, my, panelX + 64, y, 20, 16);
            drawButton(g, panelX + 14, y, 20, 16, "<", hp, page > 0);
            drawButton(g, panelX + 64, y, 20, 16, ">", hn, page < pages - 1);
            String p = (page + 1) + "/" + pages;
            drawCentered(g, p, panelX + 48, y + 4, pal.dim(), false);
            hits.add(new Hit(panelX + 14, y, 20, 16, -100));
            hits.add(new Hit(panelX + 64, y, 20, 16, -101));
        }
        if (kind == TABLE || kind == CONSOLE || kind == TILES) {
            // nav lives in the header; only add close when the panel has none
            if (!hasClose()) {
                int cw = 52;
                int cx = panelX + panelW - 14 - cw;
                drawButton(g, cx, y, cw, 16, "Close", inside(mx, my, cx, y, cw, 16), true);
                hits.add(new Hit(cx, y, cw, 16, -200));
            }
            return;
        }
        int right = panelX + panelW - 14;
        if (!hasClose()) {
            int cw = 52;
            right -= cw;
            drawButton(g, right, y, cw, 16, "Close", inside(mx, my, right, y, cw, 16), true);
            hits.add(new Hit(right, y, cw, 16, -200));
            right -= 6;
        }
        for (int i = nav.size() - 1; i >= 0; i--) {
            Entry e = nav.get(i);
            int bw = Math.min(96, Math.max(42, font.width(e.label()) + 18));
            right -= bw;
            boolean hov = inside(mx, my, right, y, bw, 16);
            drawButton(g, right, y, bw, 16, e.label(), hov, true);
            hits.add(new Hit(right, y, bw, 16, e.slot()));
            right -= 6;
        }
    }

    private void drawNavInline(GuiGraphics g, int mx, int my, int right, int y) {
        for (int i = nav.size() - 1; i >= 0; i--) {
            Entry e = nav.get(i);
            int bw = Math.min(90, Math.max(38, font.width(e.label()) + 14));
            right -= bw;
            boolean hov = inside(mx, my, right, y, bw, 16);
            drawButton(g, right, y, bw, 16, e.label(), hov, true);
            hits.add(new Hit(right, y, bw, 16, e.slot()));
            right -= 4;
        }
    }

    // ------------------------------------------------------------------ HERO

    private void renderHero(GuiGraphics g, int mx, int my) {
        if (content.isEmpty()) { emptyState(g); return; }
        int top = bodyTop() + 4;
        int bottom = bodyBottom() - 2;
        int leftW = Math.max(150, (panelW - 40) / 2);
        int lx = panelX + 16;
        int lh = bottom - top;

        Entry feature = content.get(0);
        boolean hover = inside(mx, my, lx, top, leftW, lh);
        shape(g, lx, top, lx + leftW, top + lh, Math.max(4, radius - 2), y -> hover ? pal.cardHover() : pal.card());
        g.fill(lx, top + 10, lx + 3, top + lh - 10, pal.accent());
        shape(g, lx + 14, top + 14, lx + 54, top + 54, 8, y -> pal.panel2());
        g.renderItem(feature.stack(), lx + 26, top + 26);
        drawBold(g, fit(feature.label(), leftW - 28), lx + 14, top + 62, pal.text());
        if (!brand.isEmpty()) drawDim(g, brand.toUpperCase(Locale.ROOT), lx + 14, top + 75, pal.dim());
        int ly = top + 92;
        for (String line : feature.lore()) {
            if (ly > top + lh - 34) break;
            drawClipped(g, line, lx + 14, ly, leftW - 26, pal.dim(), false);
            ly += 12;
        }
        int bw = Math.max(90, leftW - 28);
        int by = top + lh - 26;
        boolean bh = inside(mx, my, lx + 14, by, bw, 18);
        drawChipButton(g, lx + 14, by, bw, 18, "OPEN", bh);
        hits.add(new Hit(lx, top, leftW, lh, feature.slot()));

        int rx = lx + leftW + 10;
        int rw = panelX + panelW - 16 - rx;
        List<Entry> rest = content.subList(1, content.size());
        int cols = rw >= 260 ? 2 : 1;
        int gap = 6;
        int cardH = 46;
        int cardW = (rw - gap * (cols - 1)) / cols;
        int perPage = Math.max(1, ((lh + gap) / (cardH + gap)) * cols);
        pages = Math.max(1, (rest.size() + perPage - 1) / perPage);
        page = clamp(page, 0, pages - 1);
        int start = page * perPage;
        for (int i = 0; i < perPage; i++) {
            int idx = start + i;
            if (idx >= rest.size()) break;
            Entry e = rest.get(idx);
            int cx = rx + (i % cols) * (cardW + gap);
            int cy = top + (i / cols) * (cardH + gap);
            if (cy + cardH > bottom) break;
            drawCardRow(g, e, cx, cy, cardW, cardH, inside(mx, my, cx, cy, cardW, cardH));
            hits.add(new Hit(cx, cy, cardW, cardH, e.slot()));
        }
    }

    // ------------------------------------------------------------------ TILES

    private void renderTiles(GuiGraphics g, int mx, int my) {
        if (content.isEmpty()) { emptyState(g); return; }
        int top = bodyTop() + 2;
        int bottom = bodyBottom();
        int cols = panelW >= 560 ? 4 : panelW >= 440 ? 3 : 2;
        int gap = 6;
        int cardW = (panelW - 32 - gap * (cols - 1)) / cols;
        int rowsFit = Math.max(1, (bottom - top + gap) / (52 + gap));
        int perPage = Math.max(1, rowsFit * cols);
        pages = Math.max(1, (content.size() + perPage - 1) / perPage);
        page = clamp(page, 0, pages - 1);
        int start = page * perPage;
        int shown = Math.min(perPage, content.size() - start);
        int usedRows = Math.max(1, (shown + cols - 1) / cols);
        int cardH = Math.max(52, Math.min(84, ((bottom - top) - gap * (usedRows - 1)) / usedRows));
        for (int i = 0; i < shown; i++) {
            Entry e = content.get(start + i);
            int cx = panelX + 16 + (i % cols) * (cardW + gap);
            int cy = top + (i / cols) * (cardH + gap);
            if (cy + cardH > bottom) break;
            boolean hover = inside(mx, my, cx, cy, cardW, cardH);
            shape(g, cx, cy, cx + cardW, cy + cardH, Math.max(3, radius - 2), y -> hover ? pal.cardHover() : pal.card());
            g.fill(cx + 8, cy + 1, cx + cardW - 8, cy + 2, hover ? pal.accent() : pal.line());
            shape(g, cx + 7, cy + 7, cx + 29, cy + 29, 5, y -> pal.panel2());
            g.renderItem(e.stack(), cx + 10, cy + 10);
            drawClipped(g, e.label(), cx + 34, cy + 10, cardW - 42, pal.text(), true);
            if (e.role() == R_TOGGLE) {
                drawSwitch(g, cx + cardW - 36, cy + 9, e.on(), hover);
                drawDim(g, e.on() ? "ENABLED" : "DISABLED", cx + 8, cy + cardH - 13, e.on() ? pal.accent2() : pal.dim());
            } else {
                String value = e.lore().isEmpty() ? "" : e.lore().get(0);
                if (!value.isEmpty()) {
                    drawClipped(g, value, cx + 34, cy + 22, cardW - 42, pal.dim(), false);
                }
                if (e.lore().size() > 1 && cardH >= 68) {
                    drawClipped(g, e.lore().get(1), cx + 8, cy + 34, cardW - 16, withAlpha(pal.dim(), 0xCC), false);
                }
                if (e.role() == R_ACTION) {
                    drawDim(g, "OPEN", cx + 8, cy + cardH - 13, withAlpha(pal.accent2(), 0xCC));
                }
            }
            hits.add(new Hit(cx, cy, cardW, cardH, e.slot()));
        }
    }

    // ------------------------------------------------------------------ STACK

    private void renderStack(GuiGraphics g, int mx, int my) {
        if (content.isEmpty()) { emptyState(g); return; }
        int top = bodyTop() + 2;
        int bottom = bodyBottom();
        List<Entry> rows = content;
        Entry banner = null;
        if (!rows.isEmpty() && rows.get(0).role() == R_STAT && rows.get(0).lore().size() >= 2) {
            banner = rows.get(0);
            rows = rows.subList(1, rows.size());
            int bh = 38;
            shape(g, panelX + 16, top, panelX + panelW - 16, top + bh, Math.max(4, radius - 2), y -> pal.panel2());
            g.fill(panelX + 16, top + 6, panelX + 19, top + bh - 6, pal.accent());
            g.renderItem(banner.stack(), panelX + 26, top + 11);
            drawBold(g, banner.label(), panelX + 48, top + 7, pal.text());
            String values = String.join("  \u00b7  ", banner.lore());
            drawClipped(g, values, panelX + 48, top + 20, panelW - 96, pal.dim(), false);
            hits.add(new Hit(panelX + 16, top, panelW - 32, bh, banner.slot()));
            top += bh + 6;
        }
        int gap = 4;
        int perPage = Math.max(1, (bottom - top + gap) / (32 + gap));
        pages = Math.max(1, (rows.size() + perPage - 1) / perPage);
        page = clamp(page, 0, pages - 1);
        int start = page * perPage;
        int shown = Math.min(perPage, rows.size() - start);
        // a short list stretches its rows instead of leaving a dead block at the bottom
        int rowH = shown <= 0 ? 32 : Math.max(32, Math.min(60, ((bottom - top) - gap * (shown - 1)) / shown));
        for (int i = 0; i < shown; i++) {
            Entry e = rows.get(start + i);
            int y = top + i * (rowH + gap);
            if (y + rowH > bottom) break;
            int mid = y + rowH / 2;
            boolean hover = inside(mx, my, panelX + 16, y, panelW - 32, rowH);
            shape(g, panelX + 16, y, panelX + panelW - 16, y + rowH, Math.max(3, radius - 4),
                    yy -> hover ? pal.cardHover() : pal.card());
            g.fill(panelX + 16, y + 6, panelX + 19, y + rowH - 6, hover ? pal.accent() : pal.line());
            shape(g, panelX + 24, mid - 14, panelX + 52, mid + 14, 5, yy -> pal.panel2());
            g.renderItem(e.stack(), panelX + 28, mid - 10);
            drawClipped(g, e.label(), panelX + 60, mid - 11, panelW - 194, pal.text(), true);
            String sub = subLine(e);
            drawClipped(g, sub, panelX + 60, mid + 1, panelW - 194, pal.dim(), false);
            if (e.role() == R_TOGGLE) {
                drawSwitch(g, panelX + panelW - 46, mid - 6, e.on(), hover);
            } else {
                String tag = rowTag(e);
                if (!tag.isEmpty()) {
                    int tw = Math.min(150, font.width(tag) + 14);
                    drawChip(g, panelX + panelW - 26 - tw, mid - 8, tw, 16, tag, hover ? pal.accent() : pal.line());
                }
            }
            hits.add(new Hit(panelX + 16, y, panelW - 32, rowH, e.slot()));
        }
    }

    // ------------------------------------------------------------------ TABLE

    private void renderTable(GuiGraphics g, int mx, int my) {
        if (content.isEmpty()) { emptyState(g); return; }
        int left = panelX + 16;
        int top = bodyTop() + 2;
        int bottom = bodyBottom();
        int width = panelW - 32;

        String key1 = "";
        String key2 = "";
        for (Entry e : content) {
            for (String line : e.lore()) {
                String[] kv = splitKeyValue(line);
                if (kv == null) continue;
                if (key1.isEmpty()) key1 = kv[0];
                else if (!key1.equalsIgnoreCase(kv[0]) && key2.isEmpty()) key2 = kv[0];
            }
            if (!key2.isEmpty()) break;
        }

        int nameW = width - 54 - 70 - 70;
        int col1X = left + 34 + nameW + 8;
        int col2X = col1X + 70;

        g.fill(left, top, left + width, top + 14, withAlpha(pal.panel2(), 0xCC));
        drawDim(g, "#", left + 8, top + 3, pal.dim());
        drawDim(g, "NAME", left + 34, top + 3, pal.dim());
        if (!key1.isEmpty()) drawDim(g, key1.toUpperCase(Locale.ROOT), col1X, top + 3, pal.dim());
        if (!key2.isEmpty()) drawDim(g, key2.toUpperCase(Locale.ROOT), col2X, top + 3, pal.dim());

        int listTop = top + 18;
        int maxRows = Math.max(1, (bottom - listTop) / 15);
        pages = Math.max(1, (content.size() + maxRows - 1) / maxRows);
        page = clamp(page, 0, pages - 1);
        int start = page * maxRows;
        int shown = Math.min(maxRows, content.size() - start);
        int rowH = shown <= 0 ? 15 : Math.max(13, Math.min(20, (bottom - listTop) / shown));

        for (int i = 0; i < shown; i++) {
            Entry e = content.get(start + i);
            int y = listTop + i * rowH;
            boolean hover = inside(mx, my, left, y, width, rowH);
            if (i % 2 == 0) g.fill(left, y, left + width, y + rowH, withAlpha(pal.card(), 0x66));
            if (hover) g.fill(left, y, left + width, y + rowH, withAlpha(pal.accent(), 0x22));
            g.fill(left, y + rowH - 1, left + width, y + rowH, withAlpha(pal.line(), 0x88));
            int rank = start + i + 1;
            int rankColor = rank == 1 ? pal.accent2() : rank == 2 ? pal.text() : rank == 3 ? pal.accent() : pal.dim();
            drawDim(g, String.valueOf(rank), left + 8, y + (rowH - 8) / 2, rankColor);
            g.renderItem(e.stack(), left + 22, y + (rowH - 16) / 2);
            drawClipped(g, e.label(), left + 42, y + (rowH - 8) / 2, nameW - 6, pal.text(), rank <= 3);
            String v1 = findValue(e.lore(), key1);
            String v2 = findValue(e.lore(), key2);
            if (!v1.isEmpty()) drawClipped(g, v1, col1X, y + (rowH - 8) / 2, 66, pal.dim(), false);
            if (!v2.isEmpty()) drawClipped(g, v2, col2X, y + (rowH - 8) / 2, 66, pal.dim(), false);
            hits.add(new Hit(left, y, width, rowH, e.slot()));
        }
    }

    // ------------------------------------------------------------------ SPLIT

    private void renderSplit(GuiGraphics g, int mx, int my) {
        if (content.isEmpty()) { emptyState(g); return; }
        int top = bodyTop() + 2;
        int bottom = bodyBottom();
        int leftW = Math.max(160, Math.min(240, (int) (panelW * 0.40)));
        int lx = panelX + 16;
        int lh = bottom - top;
        shape(g, lx, top, lx + leftW, top + lh, Math.max(4, radius - 2), y -> pal.panel2());
        g.fill(lx + 12, top + 14, lx + 16, top + 32, pal.accent());

        Entry feature = content.isEmpty() ? null : content.get(0);
        if (feature != null) {
            shape(g, lx + 14, top + 12, lx + 46, top + 44, 6, y -> pal.card());
            g.renderItem(feature.stack(), lx + 22, top + 20);
            drawClipped(g, feature.label(), lx + 54, top + 14, leftW - 66, pal.text(), true);
            drawDim(g, "details", lx + 54, top + 26, pal.dim());
        }
        g.fill(lx + 12, top + 50, lx + leftW - 12, top + 51, pal.line());

        int ly = top + 58;
        int lines = 0;
        for (Entry e : content) {
            if (e.role() != R_STAT && e.role() != R_TOGGLE) continue;
            for (String line : e.lore()) {
                if (line.equalsIgnoreCase("Enabled") || line.equalsIgnoreCase("Disabled")) continue;
                if (ly > top + lh - 46) break;
                String[] kv = splitKeyValue(line);
                if (kv != null) {
                    drawDim(g, fit(kv[0], 78), lx + 14, ly, pal.dim());
                    drawClipped(g, kv[1], lx + 96, ly, leftW - 110, pal.text(), false);
                } else {
                    drawClipped(g, line, lx + 14, ly, leftW - 28, pal.dim(), false);
                }
                ly += 13;
                if (++lines > 10) break;
            }
            if (ly > top + lh - 46) break;
        }
        if (lines == 0) {
            drawDim(g, "No readouts", lx + 14, ly, pal.dim());
            drawDim(g, content.size() + " controls", lx + 14, ly + 14, pal.dim());
        }
        drawDim(g, "page " + (page + 1) + "/" + Math.max(1, pages), lx + 14, top + lh - 18, pal.dim());

        int rx = lx + leftW + 10;
        int rw = panelX + panelW - 16 - rx;
        List<Entry> rows = new ArrayList<>();
        for (Entry e : content) if (e != feature) rows.add(e);
        int gap = 4;
        int listTop = top + 14;
        int perPage = Math.max(1, (bottom - listTop + gap) / (32 + gap));
        pages = Math.max(1, (rows.size() + perPage - 1) / perPage);
        page = clamp(page, 0, pages - 1);
        int start = page * perPage;
        int shown = Math.min(perPage, rows.size() - start);
        int rowH = shown <= 0 ? 32 : Math.max(32, Math.min(52, ((bottom - listTop) - gap * (shown - 1)) / shown));
        drawDim(g, "CONTROLS", rx, top + 1, pal.dim());
        for (int i = 0; i < shown; i++) {
            Entry e = rows.get(start + i);
            int y = listTop + i * (rowH + gap);
            if (y + rowH > bottom) break;
            int mid = y + rowH / 2;
            boolean hover = inside(mx, my, rx, y, rw, rowH);
            shape(g, rx, y, rx + rw, y + rowH, Math.max(3, radius - 4), yy -> hover ? pal.cardHover() : pal.card());
            g.renderItem(e.stack(), rx + 8, mid - 8);
            drawClipped(g, e.label(), rx + 30, mid - 10, rw - 70, pal.text(), true);
            String sub = subLine(e);
            drawClipped(g, sub, rx + 30, mid + 1, rw - 70, pal.dim(), false);
            if (e.role() == R_TOGGLE) drawSwitch(g, rx + rw - 34, mid - 6, e.on(), hover);
            else {
                String tag = rowTag(e);
                if (!tag.isEmpty()) drawChip(g, rx + rw - 58, mid - 8, 48, 16, tag, hover ? pal.accent() : pal.line());
            }
            hits.add(new Hit(rx, y, rw, rowH, e.slot()));
        }
    }

    // ------------------------------------------------------------------ DETAIL

    private void renderDetail(GuiGraphics g, int mx, int my) {
        int left = panelX + 16;
        int top = bodyTop() + 2;
        int width = panelW - 32;
        if (content.isEmpty()) { emptyState(g); return; }
        Entry head = null;
        for (Entry e : content) {
            if (e.item().toLowerCase(Locale.ROOT).contains("player_head")) { head = e; break; }
        }
        boolean profile = head != null;
        if (head == null) head = content.get(0);
        int bandH = 66;
        shape(g, left, top, left + width, top + bandH, Math.max(4, radius - 2), y -> pal.panel2());
        g.fill(left, top + 8, left + 3, top + bandH - 8, pal.accent());
        shape(g, left + 12, top + 10, left + 58, top + 56, 8, y -> pal.card());
        g.renderItem(head.stack(), left + 27, top + 25);
        drawBold(g, head.label(), left + 68, top + 12, pal.text());
        drawDim(g, profile ? "player profile" : "overview", left + 68, top + 26, pal.dim());
        int px = left + 68;
        int py = top + 40;
        for (String line : head.lore()) {
            String[] kv = splitKeyValue(line);
            String text = kv == null ? line : kv[0] + ": " + kv[1];
            if (text.isBlank()) continue;
            int pw = Math.min(150, font.width(text) + 14);
            if (px + pw > left + width - 10) break;
            drawChip(g, px, py, pw, 15, text, pal.accent());
            px += pw + 6;
        }
        hits.add(new Hit(left, top, width, bandH, head.slot()));

        List<Entry> actions = new ArrayList<>();
        for (Entry e : content) if (e != head) actions.add(e);
        int gridTop = top + bandH + 8;
        int bottom = bodyBottom();
        int cols = width >= 460 ? 4 : 3;
        int gap = 6;
        int cardW = (width - gap * (cols - 1)) / cols;
        int rowsFit = Math.max(1, (bottom - gridTop + gap) / (54 + gap));
        int pagesFit = Math.max(1, rowsFit * cols);
        pages = Math.max(1, (actions.size() + pagesFit - 1) / pagesFit);
        page = clamp(page, 0, pages - 1);
        int start = page * pagesFit;
        int shown = Math.min(pagesFit, actions.size() - start);
        int usedRows = Math.max(1, (shown + cols - 1) / cols);
        int cardH = Math.max(54, Math.min(84, ((bottom - gridTop) - gap * (usedRows - 1)) / usedRows));
        for (int i = 0; i < shown; i++) {
            int idx = start + i;
            if (idx >= actions.size()) break;
            Entry e = actions.get(idx);
            int cx = left + (i % cols) * (cardW + gap);
            int cy = gridTop + (i / cols) * (cardH + gap);
            if (cy + cardH > bottom) break;
            boolean hover = inside(mx, my, cx, cy, cardW, cardH);
            boolean danger = danger(e.label());
            shape(g, cx, cy, cx + cardW, cy + cardH, Math.max(3, radius - 3),
                    y -> hover ? (danger ? 0xFF3A1A1E : pal.cardHover()) : pal.card());
            g.fill(cx + 6, cy + 1, cx + cardW - 6, cy + 2, danger ? pal.accent2() : (hover ? pal.accent() : pal.line()));
            g.renderItem(e.stack(), cx + 8, cy + 8);
            drawClipped(g, e.label(), cx + 30, cy + 9, cardW - 36, danger ? pal.accent2() : pal.text(), true);
            String sub = e.lore().isEmpty() ? "" : e.lore().get(0);
            if (!sub.isEmpty()) drawClipped(g, sub, cx + 8, cy + 32, cardW - 14, pal.dim(), false);
            if (e.role() == R_TOGGLE) drawSwitch(g, cx + cardW - 34, cy + 8, e.on(), hover);
            hits.add(new Hit(cx, cy, cardW, cardH, e.slot()));
        }
    }

    // ------------------------------------------------------------------ CONSOLE

    private void renderConsole(GuiGraphics g, int mx, int my) {
        if (content.isEmpty()) { emptyState(g); return; }
        int left = panelX + 14;
        int top = bodyTop() + 2;
        int bottom = bodyBottom();
        int width = panelW - 28;
        long now = System.currentTimeMillis();
        boolean live = (now / 500) % 2 == 0;
        g.fill(left + 6, top + 6, left + 12, top + 12, live ? pal.accent2() : withAlpha(pal.accent2(), 0x44));
        drawDim(g, "LIVE", left + 16, top + 5, pal.accent2());
        drawDim(g, content.size() + " records", left + width - 62, top + 5, pal.dim());

        int listTop = top + 18;
        int rowH = 26;
        int perPage = Math.max(1, (bottom - listTop) / rowH);
        pages = Math.max(1, (content.size() + perPage - 1) / perPage);
        page = clamp(page, 0, pages - 1);
        int start = page * perPage;
        for (int i = 0; i < perPage; i++) {
            int idx = start + i;
            if (idx >= content.size()) break;
            Entry e = content.get(idx);
            int y = listTop + i * rowH;
            boolean hover = inside(mx, my, left, y, width, rowH);
            if (i % 2 == 0) g.fill(left, y, left + width, y + rowH, withAlpha(pal.card(), 0x55));
            if (hover) g.fill(left, y, left + width, y + rowH, withAlpha(pal.accent(), 0x18));
            String time = e.lore().isEmpty() ? "" : e.lore().get(e.lore().size() - 1);
            int tagW = Math.min(92, Math.max(34, font.width(e.label()) + 12));
            int color = severity(e.label());
            drawChip(g, left + 4, y + 5, tagW, 16, e.label(), color);
            String detail = "";
            if (e.lore().size() >= 2) detail = e.lore().get(0) + "  \u00b7  " + e.lore().get(1);
            else if (!e.lore().isEmpty()) detail = e.lore().get(0);
            drawClipped(g, detail, left + tagW + 12, y + 5, width - tagW - 110, pal.text(), false);
            drawClipped(g, time, left + width - 96, y + 5, 92, pal.dim(), false);
            g.fill(left, y + rowH - 1, left + width, y + rowH, withAlpha(pal.line(), 0x88));
            hits.add(new Hit(left, y, width, rowH, e.slot()));
        }
    }

    // ------------------------------------------------------------------ METERS

    private void renderMeters(GuiGraphics g, int mx, int my) {
        if (content.isEmpty()) { emptyState(g); return; }
        int top = bodyTop() + 2;
        int bottom = bodyBottom();
        int leftW = (int) ((panelW - 32) * 0.56);
        int lx = panelX + 16;
        List<Entry> stats = new ArrayList<>();
        List<Entry> controls = new ArrayList<>();
        for (Entry e : content) {
            if (e.role() == R_STAT || e.lore().size() >= 1 && e.role() != R_ACTION) stats.add(e);
            else controls.add(e);
        }
        if (stats.isEmpty()) {
            for (Entry e : content) if (e.lore().size() >= 2) stats.add(e);
        }

        drawDim(g, "SYSTEM READOUT", lx, top, pal.dim());
        int rowH = Math.min(46, Math.max(28, (bottom - top - 12) / Math.max(1, Math.min(5, stats.size()))));
        int sy = top + 12;
        int shownStats = Math.min(stats.size(), Math.max(1, (bottom - sy) / rowH));
        for (int i = 0; i < shownStats; i++) {
            Entry e = stats.get(i);
            int y = sy + i * rowH;
            drawClipped(g, e.label(), lx, y + 2, leftW - 10, pal.text(), true);
            String value = e.lore().isEmpty() ? "" : e.lore().get(0);
            drawClipped(g, value, lx + leftW - 90, y + 2, 90, pal.dim(), false);
            double frac = fraction(e.label(), value, i);
            progress(g, lx, y + 18, leftW - 6, 5, frac, meterColor(frac, i), withAlpha(pal.line(), 0xAA));
            if (e.lore().size() >= 2) {
                drawClipped(g, e.lore().get(1), lx, y + 26, leftW - 6, pal.dim(), false);
            }
            hits.add(new Hit(lx, y, leftW, rowH - 2, e.slot()));
        }

        int rx = lx + leftW + 10;
        int rw = panelX + panelW - 16 - rx;
        drawDim(g, "LIMITERS", rx, top, pal.dim());
        int cy = top + 12;
        int ch = 28;
        for (Entry e : controls) {
            if (cy + ch > bottom) break;
            boolean hover = inside(mx, my, rx, cy, rw, ch);
            shape(g, rx, cy, rx + rw, cy + ch, Math.max(3, radius - 4), yy -> hover ? pal.cardHover() : pal.card());
            g.renderItem(e.stack(), rx + 6, cy + 6);
            drawClipped(g, e.label(), rx + 28, cy + 6, rw - 64, pal.text(), true);
            if (e.role() == R_TOGGLE) drawSwitch(g, rx + rw - 32, cy + 8, e.on(), hover);
            hits.add(new Hit(rx, cy, rw, ch, e.slot()));
            cy += ch + 4;
        }
    }

    // ------------------------------------------------------------------ CHECKLIST

    private void renderChecklist(GuiGraphics g, int mx, int my) {
        if (content.isEmpty()) { emptyState(g); return; }
        int left = panelX + 16;
        int top = bodyTop() + 2;
        int width = panelW - 32;
        int bottom = bodyBottom();

        int on = 0;
        int switches = 0;
        for (Entry e : content) {
            if (e.role() == R_TOGGLE) { switches++; if (e.on()) on++; }
        }
        if (switches > 0) {
            drawDim(g, on + " of " + switches + " enabled", left, top, pal.dim());
            progress(g, left + 92, top + 1, width - 92, 6, switches == 0 ? 0 : (double) on / switches, pal.accent2(), withAlpha(pal.line(), 0xAA));
        } else {
            drawDim(g, content.size() + " options", left, top, pal.dim());
        }

        List<Entry> toggles = new ArrayList<>();
        List<Entry> actions = new ArrayList<>();
        for (Entry e : content) {
            if (e.role() == R_TOGGLE) toggles.add(e);
            else actions.add(e);
        }
        List<Entry> all = new ArrayList<>(toggles);
        all.addAll(actions);
        int listTop = top + 12;
        int rowH = 24;
        int cols = width >= 430 ? 2 : 1;
        int gap = 6;
        int colW = (width - gap * (cols - 1)) / cols;
        int rowsFit = Math.max(1, (bottom - listTop) / (rowH + 3));
        int perPage = Math.max(1, rowsFit * cols);
        pages = Math.max(1, (all.size() + perPage - 1) / perPage);
        page = clamp(page, 0, pages - 1);
        int start = page * perPage;
        for (int i = 0; i < perPage; i++) {
            int idx = start + i;
            if (idx >= all.size()) break;
            Entry e = all.get(idx);
            int col = i / rowsFit;
            int row = i % rowsFit;
            if (col >= cols) break;
            int x = left + col * (colW + gap);
            int y = listTop + row * (rowH + 3);
            if (y + rowH > bottom) break;
            boolean hover = inside(mx, my, x, y, colW, rowH);
            shape(g, x, y, x + colW, y + rowH, Math.max(3, radius - 5), yy -> hover ? pal.cardHover() : pal.card());
            boolean state = e.role() == R_TOGGLE && e.on();
            drawCheck(g, x + 6, y + 6, state, e.role() == R_TOGGLE);
            drawClipped(g, e.label(), x + 24, y + 5, colW - 60, pal.text(), true);
            if (e.role() == R_TOGGLE) drawSwitch(g, x + colW - 34, y + 7, e.on(), hover);
            else drawDim(g, "\u203a", x + colW - 18, y + 5, hover ? pal.accent() : pal.dim());
            String sub = subLine(e);
            if (!sub.isEmpty()) drawClipped(g, sub, x + 24, y + 15, colW - 62, pal.dim(), false);
            hits.add(new Hit(x, y, colW, rowH, e.slot()));
        }
    }

    // ------------------------------------------------------------------ GALLERY

    private void renderGallery(GuiGraphics g, int mx, int my) {
        if (content.isEmpty()) { emptyState(g); return; }
        int left = panelX + 16;
        int top = bodyTop() + 2;
        int width = panelW - 32;
        int bottom = bodyBottom();
        int cols = width >= 480 ? 2 : 1;
        int gap = 8;
        int cardH = 74;
        int cardW = (width - gap * (cols - 1)) / cols;
        int rowsFit = Math.max(1, (bottom - top) / (cardH + gap));
        int perPage = Math.max(1, rowsFit * cols);
        pages = Math.max(1, (content.size() + perPage - 1) / perPage);
        page = clamp(page, 0, pages - 1);
        int start = page * perPage;
        for (int i = 0; i < perPage; i++) {
            int idx = start + i;
            if (idx >= content.size()) break;
            Entry e = content.get(idx);
            int x = left + (i % cols) * (cardW + gap);
            int y = top + (i / cols) * (cardH + gap);
            if (y + cardH > bottom) break;
            boolean hover = inside(mx, my, x, y, cardW, cardH);
            shape(g, x, y, x + cardW, y + cardH, Math.max(4, radius - 2), yy -> hover ? pal.cardHover() : pal.card());
            g.fill(x + 1, y + 1, x + cardW - 1, y + 4, pal.accent());
            shape(g, x + 10, y + 12, x + 42, y + 44, 6, yy -> pal.panel2());
            g.renderItem(e.stack(), x + 18, y + 20);
            drawClipped(g, e.label(), x + 50, y + 12, cardW - 62, pal.text(), true);
            int ly = y + 27;
            for (String line : e.lore()) {
                if (ly > y + 54) break;
                drawClipped(g, line, x + 50, ly, cardW - 62, pal.dim(), false);
                ly += 11;
            }
            int bw = 52;
            boolean bh = inside(mx, my, x + cardW - bw - 8, y + cardH - 20, bw, 14);
            drawChip(g, x + cardW - bw - 8, y + cardH - 20, bw, 14, e.role() == R_TOGGLE ? (e.on() ? "ON" : "OFF") : "OPEN",
                    bh ? pal.accent() : pal.line());
            if (e.role() == R_TOGGLE) drawSwitch(g, x + cardW - 46, y + 10, e.on(), hover);
            hits.add(new Hit(x, y, cardW, cardH, e.slot()));
        }
    }

    // ------------------------------------------------------------------ TABBED

    private void renderTabbed(GuiGraphics g, int mx, int my) {
        if (content.isEmpty()) { emptyState(g); return; }
        int groups = Math.min(4, Math.max(2, (content.size() + 5) / 6));
        int perGroup = (content.size() + groups - 1) / groups;
        section = clamp(section, 0, groups - 1);
        int tabY = bodyTop();
        int tabX = panelX + 16;
        int tabW = (panelW - 32 - (groups - 1) * 4) / groups;
        for (int i = 0; i < groups; i++) {
            Entry first = content.get(Math.min(content.size() - 1, i * perGroup));
            String label = groups == 1 ? "All" : fit(first.label(), tabW - 12);
            boolean active = i == section;
            int x = tabX + i * (tabW + 4);
            int bg = active ? pal.accent() : (inside(mx, my, x, tabY, tabW, 18) ? pal.cardHover() : pal.card());
            shape(g, x, tabY, x + tabW, tabY + 18, 4, yy -> bg);
            drawCentered(g, label, x + tabW / 2, tabY + 5, active ? 0xFF101014 : pal.dim(), active);
            hits.add(new Hit(x, tabY, tabW, 18, -300 - i));
        }

        int top = tabY + 26;
        int bottom = bodyBottom();
        int start = section * perGroup;
        int end = Math.min(content.size(), start + perGroup);
        int cols = panelW >= 540 ? 3 : 2;
        int gap = 6;
        int cardH = 58;
        int cardW = (panelW - 32 - gap * (cols - 1)) / cols;
        for (int i = start; i < end; i++) {
            Entry e = content.get(i);
            int k = i - start;
            int x = panelX + 16 + (k % cols) * (cardW + gap);
            int y = top + (k / cols) * (cardH + gap);
            if (y + cardH > bottom) break;
            boolean hover = inside(mx, my, x, y, cardW, cardH);
            shape(g, x, y, x + cardW, y + cardH, Math.max(3, radius - 3), yy -> hover ? pal.cardHover() : pal.card());
            g.fill(x + 6, y + cardH - 3, x + cardW - 6, y + cardH - 2, hover ? pal.accent() : pal.line());
            g.renderItem(e.stack(), x + 8, y + 8);
            drawClipped(g, e.label(), x + 30, y + 8, cardW - 38, pal.text(), true);
            int ly = y + 22;
            for (String line : e.lore()) {
                if (ly > y + cardH - 12) break;
                drawClipped(g, line, x + 8, ly, cardW - 16, pal.dim(), false);
                ly += 11;
            }
            if (e.role() == R_TOGGLE) drawSwitch(g, x + cardW - 34, y + 8, e.on(), hover);
            hits.add(new Hit(x, y, cardW, cardH, e.slot()));
        }
    }

    // ------------------------------------------------------------------ WIZARD

    private void renderWizard(GuiGraphics g, int mx, int my) {
        if (content.isEmpty()) { emptyState(g); return; }
        int left = panelX + 16;
        int top = bodyTop() + 2;
        int width = panelW - 32;
        int bottom = bodyBottom();
        int rowH = 38;
        int gap = 5;
        int perPage = Math.max(1, (bottom - top - 26) / (rowH + gap));
        pages = Math.max(1, (content.size() + perPage - 1) / perPage);
        page = clamp(page, 0, pages - 1);
        int start = page * perPage;
        for (int i = 0; i < perPage; i++) {
            int idx = start + i;
            if (idx >= content.size()) break;
            Entry e = content.get(idx);
            int y = top + i * (rowH + gap);
            if (y + rowH > bottom - 20) break;
            boolean hover = inside(mx, my, left, y, width, rowH);
            shape(g, left, y, left + width, y + rowH, Math.max(3, radius - 3), yy -> hover ? pal.cardHover() : pal.card());
            shape(g, left + 8, y + 7, left + 32, y + 31, 6, yy -> pal.panel2());
            drawCentered(g, String.valueOf(start + i + 1), left + 20, y + 15, pal.accent2(), true);
            drawClipped(g, e.label(), left + 42, y + 6, width - 180, pal.text(), true);
            String sub = subLine(e);
            drawClipped(g, sub, left + 42, y + 19, width - 180, pal.dim(), false);
            String value = e.lore().isEmpty() ? "" : e.lore().get(0);
            if (!value.isEmpty()) {
                int vw = Math.min(108, font.width(value) + 14);
                drawChip(g, left + width - vw - 34, y + 10, vw, 16, value, pal.accent());
            }
            drawDim(g, "\u203a", left + width - 20, y + 14, hover ? pal.accent() : pal.dim());
            hits.add(new Hit(left, y, width, rowH, e.slot()));
        }
        int py = bottom - 16;
        g.fill(left, py - 3, left + width, py - 2, pal.line());
        String sample = "Aa Bb Cc 0123  \u0259 \u011f \u0131 \u015f \u00fc";
        if (!content.isEmpty() && !content.get(0).lore().isEmpty()) sample = content.get(0).lore().get(content.get(0).lore().size() - 1);
        drawDim(g, "preview", left, py, pal.dim());
        drawClipped(g, sample, left + 48, py, width - 52, pal.accent2(), false);
    }

    // ------------------------------------------------------------------ WHEEL

    private void renderWheel(GuiGraphics g, int mx, int my) {
        if (content.isEmpty()) { emptyState(g); return; }
        int top = bodyTop() + 2;
        int bottom = bodyBottom();
        int width = panelW - 32;
        boolean sideList = width >= 480;
        int circleArea = sideList ? (int) (width * 0.58) : width;
        int cx = panelX + 16 + circleArea / 2;
        int cy = top + (bottom - top) / 2;
        int radiusPx = Math.max(52, Math.min((bottom - top) / 2 - 8, circleArea / 2 - 10));

        disc(g, cx, cy, radiusPx, pal.card());
        ring(g, cx, cy, radiusPx, Math.max(2, radiusPx - 3), pal.accent());
        ring(g, cx, cy, radiusPx - 18, 2, withAlpha(pal.accent(), 0x66));

        Entry center = content.get(0);
        shape(g, cx - 22, cy - 22, cx + 22, cy + 22, 10, y -> pal.panel2());
        g.renderItem(center.stack(), cx - 8, cy - 16);
        drawCentered(g, fit(center.label(), 54), cx, cy + 6, pal.text(), true);
        hits.add(new Hit(cx - 28, cy - 28, 56, 56, center.slot()));

        List<Entry> prizes = content.subList(1, content.size());
        int count = Math.min(8, prizes.size());
        for (int i = 0; i < count; i++) {
            double angle = -Math.PI / 2 + (2 * Math.PI * i) / Math.max(1, count);
            int px = (int) Math.round(cx + Math.cos(angle) * (radiusPx - 9)) - 8;
            int py = (int) Math.round(cy + Math.sin(angle) * (radiusPx - 9)) - 8;
            boolean hover = inside(mx, my, px - 4, py - 4, 24, 24);
            shape(g, px - 4, py - 4, px + 20, py + 20, 5, y -> hover ? pal.cardHover() : pal.panel2());
            g.renderItem(prizes.get(i).stack(), px, py);
            hits.add(new Hit(px - 4, py - 4, 24, 24, prizes.get(i).slot()));
        }

        if (sideList) {
            int lx = panelX + 16 + circleArea + 8;
            int lw = panelX + panelW - 16 - lx;
            drawDim(g, "PRIZES", lx, top, pal.dim());
            int y = top + 12;
            for (Entry e : prizes) {
                if (y + 20 > bottom) break;
                boolean hover = inside(mx, my, lx, y, lw, 18);
                if (hover) shape(g, lx, y, lx + lw, y + 18, 4, yy -> pal.cardHover());
                g.renderItem(e.stack(), lx + 2, y + 1);
                drawClipped(g, e.label(), lx + 22, y + 5, lw - 26, hover ? pal.text() : pal.dim(), false);
                hits.add(new Hit(lx, y, lw, 18, e.slot()));
                y += 20;
            }
        } else if (prizes.size() > count) {
            drawDim(g, "+" + (prizes.size() - count) + " more prizes", panelX + 16, bottom - 6, pal.dim());
        }
    }

    // ------------------------------------------------------------------ tooltip / input

    private void drawTooltip(GuiGraphics g, int mx, int my) {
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
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit hit = hits.get(i);
            if (!hit.contains(mx, my)) continue;
            int slot = hit.slot();
            if (slot == -200) { onClose(); return true; }
            if (slot == -100) { if (page > 0) page--; return true; }
            if (slot == -101) { if (page < pages - 1) page++; return true; }
            if (slot <= -300) { section = -300 - slot; return true; }
            if (slot == -999) return true;
            if (slot >= 0) {
                ClientPlayNetworking.send(new Net.PanelClick(slot));
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY == 0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        if (kind == TABBED) {
            int groups = Math.min(4, Math.max(2, (content.size() + 5) / 6));
            int next = section + (scrollY < 0 ? 1 : -1);
            if (next >= 0 && next < groups) { section = next; return true; }
        }
        if (pages > 1) {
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

    // ------------------------------------------------------------------ small helpers

    private boolean hasClose() {
        for (Entry e : nav) if (e.role() == R_CLOSE) return true;
        return false;
    }

    private void emptyState(GuiGraphics g) {
        int x = panelX + 16;
        int y = bodyTop() + 10;
        int w = panelW - 32;
        int h = bodyBottom() - y - 10;
        shape(g, x, y, x + w, y + h, Math.max(4, radius - 2), yy -> pal.panel2());
        drawCentered(g, "Nothing here yet", x + w / 2, y + h / 2 - 10, pal.text(), true);
        drawCentered(g, subtitleHint(), x + w / 2, y + h / 2 + 4, pal.dim(), false);
    }

    private String subtitleHint() {
        if (name.toLowerCase(Locale.ROOT).contains("mail")) return "New mail will appear here";
        if (name.toLowerCase(Locale.ROOT).contains("bount")) return "No open bounties";
        if (name.toLowerCase(Locale.ROOT).contains("friend")) return "Add friends to see them here";
        return "Use /menu to come back later";
    }

    private void drawCardRow(GuiGraphics g, Entry e, int x, int y, int w, int h, boolean hover) {
        shape(g, x, y, x + w, y + h, Math.max(3, radius - 4), yy -> hover ? pal.cardHover() : pal.card());
        g.fill(x, y + 6, x + 2, y + h - 6, hover ? pal.accent() : pal.line());
        g.renderItem(e.stack(), x + 8, y + h / 2 - 8);
        drawClipped(g, e.label(), x + 30, y + 7, w - 38, pal.text(), true);
        String sub = subLine(e);
        if (!sub.isEmpty()) drawClipped(g, sub, x + 30, y + 21, w - 38, pal.dim(), false);
        if (e.role() == R_TOGGLE) drawSwitch(g, x + w - 32, y + 7, e.on(), hover);
    }

    private String subLine(Entry e) {
        for (String line : e.lore()) {
            if (line.equalsIgnoreCase("Enabled") || line.equalsIgnoreCase("Disabled")) continue;
            if (!line.isBlank()) return line;
        }
        return "";
    }

    private String rowTag(Entry e) {
        if (!e.lore().isEmpty()) return fit(e.lore().get(0), 142);
        return e.role() == R_STAT ? "" : "OPEN";
    }

    private static String[] splitKeyValue(String line) {
        if (line == null) return null;
        int at = line.indexOf(':');
        if (at <= 0 || at >= line.length() - 1) return null;
        String k = line.substring(0, at).trim();
        String v = line.substring(at + 1).trim();
        if (k.isEmpty() || v.isEmpty()) return null;
        return new String[]{k, v};
    }

    private static String findValue(List<String> lore, String key) {
        if (key == null || key.isEmpty()) return "";
        for (String line : lore) {
            String[] kv = splitKeyValue(line);
            if (kv != null && kv[0].equalsIgnoreCase(key)) return kv[1];
        }
        return "";
    }

    private static boolean danger(String label) {
        String l = label.toLowerCase(Locale.ROOT);
        return l.contains("kick") || l.contains("ban") || l.contains("clear") || l.contains("delete")
                || l.contains("remove") || l.contains("reset") || l.contains("unclaim");
    }

    private int severity(String label) {
        String l = label.toLowerCase(Locale.ROOT);
        if (l.contains("ban") || l.contains("kick") || l.contains("clear") || l.contains("remove")) return pal.accent2();
        if (l.contains("reload") || l.contains("config")) return 0xFF8CC8FF;
        if (l.contains("toggle") || l.contains("module")) return 0xFFFFD479;
        return pal.accent();
    }

    private static double fraction(String label, String value, int index) {
        String l = label.toLowerCase(Locale.ROOT);
        try {
            if (value.contains("%")) {
                String num = value.substring(0, value.indexOf('%')).replaceAll("[^0-9.\\-]", "");
                if (!num.isEmpty()) return clamp01(Double.parseDouble(num) / 100.0);
            }
            if (l.contains("tps")) {
                String num = value.replaceAll("[^0-9.]", "");
                if (!num.isEmpty()) return clamp01(Double.parseDouble(num) / 20.0);
            }
            if (l.contains("memory")) {
                String[] parts = value.split("/");
                if (parts.length == 2) {
                    double used = parseNum(parts[0]);
                    double max = parseNum(parts[1]);
                    if (max > 0) return clamp01(used / max);
                }
            }
            if (l.contains("tick")) {
                String num = value.replaceAll("[^0-9.]", "");
                if (!num.isEmpty()) return clamp01(Double.parseDouble(num) / 50.0);
            }
            if (value.matches(".*\\d.*")) {
                String num = value.replaceAll("[^0-9.]", "");
                if (!num.isEmpty()) {
                    double v = Double.parseDouble(num);
                    if (v <= 1) return clamp01(v);
                    if (v <= 100) return clamp01(v / 100.0);
                }
            }
        } catch (Throwable ignored) {
        }
        return 0.35 + ((Math.floorMod((label + value).hashCode(), 45)) / 100.0);
    }

    private static double parseNum(String s) {
        String num = s.replaceAll("[^0-9.]", "");
        if (num.isEmpty()) return 0;
        try { return Double.parseDouble(num); } catch (Throwable t) { return 0; }
    }

    private static double clamp01(double v) { return Math.max(0, Math.min(1, v)); }

    private int meterColor(double frac, int index) {
        if (frac < 0.35) return pal.accent2();
        if (frac < 0.7) return pal.accent();
        return index % 2 == 0 ? pal.accent() : pal.accent2();
    }

    private void drawSwitch(GuiGraphics g, int x, int y, boolean on, boolean hover) {
        int w = 26;
        int h = 12;
        int track = on ? pal.accent() : withAlpha(pal.line(), 0xEE);
        shape(g, x, y, x + w, y + h, 6, yy -> hover ? blend(track, 0xFFFFFFFF, 0.12) : track);
        int kx = on ? x + w - 10 : x + 2;
        shape(g, kx, y + 2, kx + 8, y + h - 2, 4, yy -> 0xFFF4F6FA);
    }

    private void drawCheck(GuiGraphics g, int x, int y, boolean on, boolean toggle) {
        shape(g, x, y, x + 12, y + 12, 3, yy -> on ? pal.accent() : pal.line());
        if (on) {
            shape(g, x + 3, y + 3, x + 9, y + 9, 1, yy -> 0xFF101014);
        } else if (!toggle) {
            g.fill(x + 5, y + 3, x + 7, y + 9, withAlpha(pal.dim(), 0xCC));
        }
    }

    private void progress(GuiGraphics g, int x, int y, int w, int h, double frac, int color, int back) {
        shape(g, x, y, x + w, y + h, h / 2, yy -> back);
        int fill = (int) Math.round(w * clamp01(frac));
        if (fill > 1) shape(g, x, y, x + fill, y + h, h / 2, yy -> color);
    }

    private void drawChipButton(GuiGraphics g, int x, int y, int w, int h, String text, boolean hover) {
        shape(g, x, y, x + w, y + h, 4, yy -> hover ? pal.accent() : pal.panel2());
        drawCentered(g, text, x + w / 2, y + (h - 8) / 2, hover ? 0xFF101014 : pal.text(), true);
    }

    private void drawChip(GuiGraphics g, int x, int y, int w, int h, String text, int color) {
        shape(g, x, y, x + w, y + h, 3, yy -> withAlpha(color, 0x2E));
        g.fill(x, y + h - 1, x + w, y + h, color);
        drawClipped(g, text, x + 4, y + (h - 8) / 2, w - 7, pal.dim(), false);
    }

    private void drawButton(GuiGraphics g, int x, int y, int w, int h, String text, boolean hover, boolean enabled) {
        int bg = !enabled ? withAlpha(pal.line(), 0x88) : (hover ? pal.accent() : pal.card);
        shape(g, x, y, x + w, y + h, 4, yy -> bg);
        int fg = !enabled ? pal.dim() : (hover ? 0xFF101014 : pal.text());
        drawCentered(g, fit(text, w - 8), x + w / 2, y + (h - 8) / 2, fg, true);
    }

    private void drawBold(GuiGraphics g, String text, int x, int y, int color) {
        drawClipped(g, text, x, y, Math.max(20, panelX + panelW - 16 - x), color, true);
    }

    private void drawDim(GuiGraphics g, String text, int x, int y, int color) {
        drawClipped(g, text, x, y, Math.max(16, panelX + panelW - 16 - x), color, false);
    }

    private void drawCentered(GuiGraphics g, String text, int cx, int y, int color, boolean bold) {
        if (text == null || text.isEmpty()) return;
        Component c = bold ? Msg.c(text, ChatFormatting.BOLD) : Msg.c(text);
        g.drawString(font, c, cx - font.width(c) / 2, y, color, false);
    }

    private void drawClipped(GuiGraphics g, String text, int x, int y, int maxW, int color, boolean bold) {
        if (text == null || text.isEmpty()) return;
        String t = fit(text, Math.max(4, maxW));
        Component c = bold ? Msg.c(t, ChatFormatting.BOLD) : Msg.c(t);
        g.enableScissor(x, y - 1, x + Math.max(4, maxW), y + 10);
        g.drawString(font, c, x, y, color, false);
        g.disableScissor();
    }

    private String fit(String s, int maxPx) {
        if (s == null) return "";
        if (maxPx <= 4 || font.width(s) <= maxPx) return s;
        String tail = "\u2026";
        int lo = 0;
        int hi = s.length();
        while (lo < hi) {
            int mid = (lo + hi + 1) / 2;
            if (font.width(s.substring(0, mid) + tail) <= maxPx) lo = mid;
            else hi = mid - 1;
        }
        return s.substring(0, lo) + tail;
    }

    private static String clean(String s) {
        if (s == null) return "";
        return Msg.strip(s).replace("\u00a7", "").trim();
    }

    private static boolean inside(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private static int clamp(int v, int min, int max) { return Math.max(min, Math.min(max, v)); }

    private static int withAlpha(int rgb, int alpha) { return (alpha << 24) | (rgb & 0xFFFFFF); }

    private static int blend(int a, int b, double t) {
        int aa = (a >>> 24) & 0xFF, ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int ba = (b >>> 24) & 0xFF, br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        return ((int) (aa + (ba - aa) * t) << 24) | ((int) (ar + (br - ar) * t) << 16)
                | ((int) (ag + (bg - ag) * t) << 8) | (int) (ab + (bb - ab) * t);
    }

    private void gradient(GuiGraphics g, int x0, int y0, int x1, int y1, int top, int bottom) {
        int h = Math.max(1, y1 - y0);
        for (int i = 0; i < h; i++) {
            double t = h <= 1 ? 0 : (double) i / (h - 1);
            g.fill(x0, y0 + i, x1, y0 + i + 1, blend(top, bottom, t));
        }
    }

    private void disc(GuiGraphics g, int cx, int cy, int r, int color) {
        for (int y = -r; y <= r; y++) {
            int w = (int) Math.sqrt(Math.max(0, r * r - y * y));
            g.fill(cx - w, cy + y, cx + w + 1, cy + y + 1, color);
        }
    }

    private void ring(GuiGraphics g, int cx, int cy, int r, int thickness, int color) {
        int inner = Math.max(0, r - thickness);
        for (int y = -r; y <= r; y++) {
            int w = (int) Math.sqrt(Math.max(0, r * r - y * y));
            int wi = (int) Math.sqrt(Math.max(0, inner * inner - y * y));
            if (w > wi) {
                g.fill(cx - w, cy + y, cx - wi + 1, cy + y + 1, color);
                g.fill(cx + wi, cy + y, cx + w + 1, cy + y + 1, color);
            }
        }
    }

    private static void shape(GuiGraphics g, int x0, int y0, int x1, int y1, int radius, IntUnaryOperator colorAt) {
        int r = Math.max(0, radius);
        for (int y = y0; y < y1; y++) {
            int inset = inset(y - y0, y1 - 1 - y, r);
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
