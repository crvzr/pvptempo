package com.pvpreview.ui;

import com.pvpreview.model.PvPMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;
import java.util.Locale;

/**
 * Authentic Minecraft design language drawing primitives (3D stone/obsidian beveled panels,
 * inset inventory-style slots, MC-formatted color palette, Trust-Mode formatting, and pixel sparklines).
 */
public final class McTheme {
    private McTheme() {
    }

    // Core dark obsidian GUI colors (pure black, white, crimson red)
    public static final int BACKDROP = 0xE6000000;
    public static final int PANEL_BG = 0xFA09090B;
    public static final int PANEL_HEADER = 0xFF050507;
    public static final int PANEL_BORDER_OUTER = 0xFF26262C;
    public static final int PANEL_BEVEL_LIGHT = 0xFF26262C;
    public static final int PANEL_BEVEL_DARK = 0xFF141418;

    public static final int SLOT_BG = 0xFF0A0A0D;
    public static final int SLOT_BG_HOVER = 0xFF121217;
    public static final int SLOT_BG_SELECTED = 0xFF15151B;
    public static final int SLOT_SHADOW = 0xFF1E1E24;
    public static final int SLOT_HIGHLIGHT = 0xFF1E1E24;

    public static final int BTN_BG = 0xFF0E0E12;
    public static final int BTN_HOVER = 0xFF18181F;
    public static final int BTN_ACTIVE = 0xFF2A0D12;
    public static final int BTN_BEVEL_LIGHT = 0xFF2C2C34;
    public static final int BTN_BEVEL_DARK = 0xFF18181E;

    // Fullscreen pure-black & crisp-white monochrome palette (matches Minecraft cleanly)
    public static final int CANVAS_TOP = 0xFF08080A;
    public static final int CANVAS_BOTTOM = 0xFF08080A;
    public static final int TOPBAR_BG = 0xFF08080A;
    public static final int SIDEBAR_BG = 0xFF08080A;
    public static final int DIVIDER = 0xFF1F1F24;
    public static final int ACCENT_RED = 0xFFFFFFFF;
    public static final int ACCENT_RED_BRIGHT = 0xFFFFFFFF;
    public static final int GOOD_BLUE = 0xFFFFFFFF;

    // Crisp monochrome formatting palette
    public static final int TEXT_WHITE = 0xFFFFFFFF;
    public static final int TEXT_LIGHT = 0xFFD4D4DC;
    public static final int TEXT_MUTED = 0xFF8A8A96;
    public static final int TEXT_DIM = 0xFF5A5A66;

    public static final int DIAMOND = 0xFFFFFFFF;
    public static final int EMERALD = 0xFFFFFFFF;
    public static final int REDSTONE = 0xFFA1A1AA;
    public static final int GOLD = 0xFFD4D4DC;
    public static final int YELLOW = 0xFFFFFFFF;
    public static final int AMETHYST = 0xFFD4D4DC;
    public static final int AQUA_DARK = 0xFF71717A;

    // Studio (Minimal v2) neutral monochrome obsidian/zinc palette
    public static final int STUDIO_BG = 0xFF0B0B0C;
    public static final int STUDIO_SURFACE = 0xFF131315;
    public static final int STUDIO_ACTIVE = 0xFF161618;
    public static final int STUDIO_HOVER = 0xFF1A1A1E;
    public static final int STUDIO_BORDER = 0xFF1C1C1F;
    public static final int STUDIO_BORDER_STRONG = 0xFF27272A;
    public static final int STUDIO_TEXT_PRIMARY = 0xFFEDEDEF;
    public static final int STUDIO_TEXT_BRIGHT = 0xFFF4F4F5;
    public static final int STUDIO_TEXT_SECONDARY = 0xFFA1A1AA;
    public static final int STUDIO_TEXT_MUTED = 0xFF71717A;
    public static final int STUDIO_TEXT_DIM = 0xFF52525B;
    public static final int STUDIO_WIN = 0xFF4ADE80;
    public static final int STUDIO_LOSS = 0xFF71717A;
    public static final int STUDIO_ERROR = 0xFFF87171;

    // Semantic accent aliases
    public static final int SEMANTIC_EMERALD = STUDIO_WIN;
    public static final int SEMANTIC_ROSE = STUDIO_ERROR;
    public static final int SEMANTIC_AMBER = 0xFFD4D4D8;
    public static final int SEMANTIC_SKY = 0xFFA1A1AA;
    public static final int SEMANTIC_CRIMSON = 0xFFE5192B;

    public enum Style {
        MINECRAFT,
        MODERN,
        ESSENTIAL,
        STUDIO
    }

    public static volatile Style STYLE = Style.MINECRAFT;

    public static void setStyle(String raw) {
        if ("STUDIO".equalsIgnoreCase(raw) || "SAAS".equalsIgnoreCase(raw)) {
            STYLE = Style.STUDIO;
        } else if ("ESSENTIAL".equalsIgnoreCase(raw) || "MINIMAL".equalsIgnoreCase(raw)) {
            STYLE = Style.ESSENTIAL;
        } else if ("MINECRAFT".equalsIgnoreCase(raw) || "DEFAULT".equalsIgnoreCase(raw)) {
            STYLE = Style.MINECRAFT;
        } else {
            STYLE = Style.MODERN;
        }
    }

    public static boolean isMinecraft()   { return STYLE == Style.MINECRAFT; }
    public static boolean isModern()      { return STYLE == Style.MODERN; }
    public static boolean isEssential()   { return STYLE == Style.ESSENTIAL; }
    public static boolean isStudio()      { return STYLE == Style.STUDIO; }
    public static boolean useSmoothFont() { return STYLE == Style.MODERN || STYLE == Style.STUDIO; }

    // Smooth non-pixel TrueType font (Instrument Sans Medium in assets/pvpreview/font/ui.json)
    private static final FontDescription.Resource UI_FONT_DESC =
            new FontDescription.Resource(Identifier.fromNamespaceAndPath("pvpreview", "ui"));
    public static final net.minecraft.network.chat.Style UI_FONT_STYLE =
            net.minecraft.network.chat.Style.EMPTY.withFont(UI_FONT_DESC);

    public static Component uiText(String text) {
        String safe = text == null ? "" : text;
        return useSmoothFont() ? Component.literal(safe).withStyle(UI_FONT_STYLE) : Component.literal(safe);
    }

    public static void drawText(GuiGraphics g, Font font, String text, int x, int y, int color, boolean shadow) {
        if (text == null || text.isEmpty()) return;
        if (useSmoothFont()) {
            g.drawString(font, uiText(text), x, y, color, false);
        } else {
            g.drawString(font, text, x, y, color, shadow);
        }
    }

    public static int textWidth(Font font, String text) {
        if (text == null || text.isEmpty()) return 0;
        return useSmoothFont() ? font.width(uiText(text)) : font.width(text);
    }

    public static String trimText(Font font, String text, int maxWidth) {
        if (text == null || text.isEmpty() || maxWidth <= 0) return "";
        if (useSmoothFont()) {
            return font.getSplitter().plainHeadByWidth(text, maxWidth, UI_FONT_STYLE);
        }
        return font.plainSubstrByWidth(text, maxWidth);
    }

    public static List<FormattedCharSequence> wrapText(Font font, String text, int maxWidth) {
        return font.split(uiText(text), Math.max(16, maxWidth));
    }

    private static float guiScale() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getWindow() != null) {
            return (float) Math.max(1.0, mc.getWindow().getGuiScale());
        }
        return 1.0f;
    }

    private static int withAlpha(int argb, double alphaFactor) {
        int baseA = (argb >>> 24) & 0xFF;
        int a = Math.max(0, Math.min(255, (int) Math.round(baseA * alphaFactor)));
        return (a << 24) | (argb & 0x00FFFFFF);
    }

    /**
     * Draws a crisp 1-physical-pixel (or Retina hairline) horizontal line.
     */
    public static void drawHairlineH(GuiGraphics g, int x, int y, int w, int color) {
        if (w <= 0) return;
        float s = guiScale();
        int px = Math.round(x * s);
        int py = Math.round(y * s);
        int pw = Math.round(w * s);
        int th = Math.max(1, Math.round(s * 0.45f));
        g.pose().pushMatrix();
        g.pose().scale(1.0f / s, 1.0f / s);
        g.fill(px, py, px + pw, py + th, color);
        g.pose().popMatrix();
    }

    /**
     * Draws a crisp 1-physical-pixel (or Retina hairline) vertical line.
     */
    public static void drawHairlineV(GuiGraphics g, int x, int y, int h, int color) {
        if (h <= 0) return;
        float s = guiScale();
        int px = Math.round(x * s);
        int py = Math.round(y * s);
        int ph = Math.round(h * s);
        int th = Math.max(1, Math.round(s * 0.45f));
        g.pose().pushMatrix();
        g.pose().scale(1.0f / s, 1.0f / s);
        g.fill(px, py, px + th, py + ph, color);
        g.pose().popMatrix();
    }

    /**
     * Draws a smooth, anti-aliased rounded rectangle at native physical screen resolution.
     */
    public static void fillRoundedRect(GuiGraphics g, int x, int y, int w, int h, int r, int color) {
        if (w <= 0 || h <= 0 || ((color >>> 24) & 0xFF) == 0) return;
        float s = guiScale();
        int px = Math.round(x * s);
        int py = Math.round(y * s);
        int pw = Math.round(w * s);
        int ph = Math.round(h * s);
        int pr = Math.min(Math.round(r * s), Math.min(pw / 2, ph / 2));
        if (pr <= 0) {
            g.fill(x, y, x + w, y + h, color);
            return;
        }
        g.pose().pushMatrix();
        g.pose().scale(1.0f / s, 1.0f / s);
        // Middle solid body
        if (ph > pr * 2) {
            g.fill(px, py + pr, px + pw, py + ph - pr, color);
        }
        // Top & bottom center spans
        if (pw > pr * 2) {
            g.fill(px + pr, py, px + pw - pr, py + pr, color);
            g.fill(px + pr, py + ph - pr, px + pw - pr, py + ph, color);
        }
        // Anti-aliased scanlines for all 4 corners
        double rf = pr;
        for (int dy = 0; dy < pr; dy++) {
            double cy = rf - dy - 0.5;
            double dxSpan = Math.sqrt(Math.max(0.0, rf * rf - cy * cy));
            double edge = rf - dxSpan;
            int inner = (int) Math.ceil(edge);
            double frac = inner - edge; // coverage of pixel at (inner - 1)
            int topY = py + dy;
            int botY = py + ph - 1 - dy;
            if (inner < pr) {
                g.fill(px + inner, topY, px + pr, topY + 1, color);
                g.fill(px + pw - pr, topY, px + pw - inner, topY + 1, color);
                g.fill(px + inner, botY, px + pr, botY + 1, color);
                g.fill(px + pw - pr, botY, px + pw - inner, botY + 1, color);
            }
            if (frac > 0.04 && inner - 1 >= 0) {
                int aaCol = withAlpha(color, frac);
                int lx = px + inner - 1;
                int rx = px + pw - inner;
                g.fill(lx, topY, lx + 1, topY + 1, aaCol);
                g.fill(rx, topY, rx + 1, topY + 1, aaCol);
                g.fill(lx, botY, lx + 1, botY + 1, aaCol);
                g.fill(rx, botY, rx + 1, botY + 1, aaCol);
            }
        }
        g.pose().popMatrix();
    }

    /**
     * Draws a smooth, anti-aliased rounded border at native physical screen resolution.
     */
    public static void drawRoundedBorder(GuiGraphics g, int x, int y, int w, int h, int r, int topColor, int sideColor, int botColor) {
        if (w <= 2 || h <= 2) return;
        float s = guiScale();
        int px = Math.round(x * s);
        int py = Math.round(y * s);
        int pw = Math.round(w * s);
        int ph = Math.round(h * s);
        int pr = Math.min(Math.round(r * s), Math.min(pw / 2, ph / 2));
        int th = Math.max(1, Math.round(s * 0.45f));
        g.pose().pushMatrix();
        g.pose().scale(1.0f / s, 1.0f / s);
        // Straight edges
        if (pw > pr * 2) {
            g.fill(px + pr, py, px + pw - pr, py + th, topColor);
            g.fill(px + pr, py + ph - th, px + pw - pr, py + ph, botColor);
        }
        if (ph > pr * 2) {
            g.fill(px, py + pr, px + th, py + ph - pr, sideColor);
            g.fill(px + pw - th, py + pr, px + pw, py + ph - pr, sideColor);
        }
        // SDF anti-aliased corner arcs
        if (pr > 0) {
            double outerR = pr;
            double innerR = Math.max(0.0, pr - th);
            for (int dy = 0; dy < pr; dy++) {
                double cy = pr - dy - 0.5;
                int topY = py + dy;
                int botY = py + ph - 1 - dy;
                for (int dx = 0; dx < pr; dx++) {
                    double cx = pr - dx - 0.5;
                    double dist = Math.hypot(cx, cy);
                    if (dist < innerR - 1.0 || dist > outerR + 1.0) continue;
                    double covOut = Math.max(0.0, Math.min(1.0, outerR - dist + 0.5));
                    double covIn = Math.max(0.0, Math.min(1.0, dist - innerR + 0.5));
                    double cov = Math.min(covOut, covIn);
                    if (cov <= 0.04) continue;
                    int tCol = withAlpha(topColor, cov);
                    int bCol = withAlpha(botColor, cov);
                    int lx = px + dx;
                    int rx = px + pw - 1 - dx;
                    g.fill(lx, topY, lx + 1, topY + 1, tCol);
                    g.fill(rx, topY, rx + 1, topY + 1, tCol);
                    g.fill(lx, botY, lx + 1, botY + 1, bCol);
                    g.fill(rx, botY, rx + 1, botY + 1, bCol);
                }
            }
        }
        g.pose().popMatrix();
    }

    public static void drawCleanCard(GuiGraphics g, int x, int y, int w, int h, int bg, int border) {
        drawCleanCard(g, x, y, w, h, 3, bg, border);
    }

    public static void drawCleanCard(GuiGraphics g, int x, int y, int w, int h, int radius, int bg, int border) {
        if (w <= 2 || h <= 2) return;
        fillRoundedRect(g, x, y, w, h, radius, bg);
        drawRoundedBorder(g, x, y, w, h, radius, border, border, border);
    }

    /**
     * Draws a clean monochrome Studio container with crisp 1px border.
     */
    public static void drawStudioCard(GuiGraphics g, int x, int y, int w, int h, int bg, int accentTop) {
        if (w <= 4 || h <= 4) return;
        fillRoundedRect(g, x, y, w, h, 3, bg);
        drawRoundedBorder(g, x, y, w, h, 3, STUDIO_BORDER, STUDIO_BORDER, STUDIO_BORDER);
        if (accentTop != 0) {
            g.fill(x + 3, y, x + w - 3, y + 1, accentTop);
        }
    }

    /**
     * Draws a crisp rounded Studio tag/chip and returns its total width.
     */
    public static int drawStudioPill(GuiGraphics g, Font font, int x, int y, int h, String label,
                                     int bg, int border, int fg, float scale) {
        int tw = Math.round(textWidth(font, label) * scale);
        int pw = tw + 12;
        fillRoundedRect(g, x, y, pw, h, 2, bg);
        drawRoundedBorder(g, x, y, pw, h, 2, border, border, border);
        g.pose().pushMatrix();
        g.pose().translate(x + 6, y + Math.max(1, (h - Math.round(8 * scale)) / 2));
        g.pose().scale(scale, scale);
        drawText(g, font, label, 0, 0, fg, false);
        g.pose().popMatrix();
        return pw;
    }

    // Theme-aware dynamic colors:
    // Studio = Minimal v2 monochrome obsidian/zinc (#0B0B0C / #131315 / #1C1C1F / #EDEDEF)
    // Modern = transparent frosted obsidian glass over native blur + Instrument Sans
    // Minecraft = pixel font + dark glass + crimson accent
    // Essential = 1:1 Essential Mod flat matte charcoal (#181818 / #1E1E1E / #242424) + crimson accent
    public static int canvasTop()  { return isStudio() ? 0xC8060607 : (isEssential() ? 0xF0181818 : (isModern() ? 0x48000000 : 0xC2070709)); }
    public static int canvasBot()  { return isStudio() ? 0xD8060607 : (isEssential() ? 0xF4161616 : (isModern() ? 0x68000000 : 0xD6050507)); }
    public static int topBarBg()   { return isStudio() ? 0xFA0B0B0C : (isEssential() ? 0xFF1E1E1E : (isModern() ? 0x78060608 : 0xDC09090C)); }
    public static int sidebarBg()  { return isStudio() ? 0xFA0B0B0C : (isEssential() ? 0xFF1B1B1B : (isModern() ? 0x52060608 : 0xBA08080A)); }
    public static int divider()    { return isStudio() ? STUDIO_BORDER : (isEssential() ? 0xFF2E2E2E : (isModern() ? 0x22FFFFFF : 0x24FFFFFF)); }
    public static int accent()     { return isStudio() ? STUDIO_TEXT_PRIMARY : 0xFFE5192B; }
    public static int panelBg()    { return isStudio() ? 0xFA111113 : (isEssential() ? 0xFF1F1F1F : (isModern() ? 0xAA0A0A0D : 0xE609090C)); }
    public static int cardBg()     { return isStudio() ? 0xFF111113 : (isEssential() ? 0xFF242424 : (isModern() ? 0x660D0D11 : 0x99101014)); }
    public static int cardBorder() { return isStudio() ? STUDIO_BORDER : (isEssential() ? 0xFF333333 : (isModern() ? 0x22FFFFFF : 0x26FFFFFF)); }

    /**
     * Draws a raised panel (Studio monochrome modal vs Essential flat charcoal vs Modern frosted obsidian vs Minecraft glass).
     */
    public static void drawRaisedPanel(GuiGraphics g, int x, int y, int w, int h, int fillColor) {
        if (w <= 2 || h <= 2) return;
        if (isStudio()) {
            int bg = (fillColor == 0xFF09090B || fillColor == 0xFF09090D || fillColor == panelBg()) ? panelBg() : fillColor;
            fillRoundedRect(g, x + 2, y + 4, w, h, 3, 0x55000000);
            fillRoundedRect(g, x, y, w, h, 3, bg);
            drawRoundedBorder(g, x, y, w, h, 3, STUDIO_BORDER_STRONG, STUDIO_BORDER, STUDIO_BORDER);
        } else if (isEssential()) {
            int bg = (fillColor == 0xFF09090B || fillColor == 0xFF09090D || fillColor == panelBg()) ? panelBg() : fillColor;
            g.fill(x + 2, y + 3, x + w + 2, y + h + 3, 0x44000000);
            g.fill(x, y, x + w, y + h, bg);
            g.renderOutline(x, y, w, h, 0xFF363636);
        } else if (isModern()) {
            int bg = (fillColor == 0xFF09090B || fillColor == 0xFF09090D || fillColor == panelBg()) ? panelBg() : fillColor;
            fillRoundedRect(g, x + 2, y + 4, w, h, 3, 0x38000000);
            fillRoundedRect(g, x, y, w, h, 3, bg);
            drawRoundedBorder(g, x, y, w, h, 3, 0x28FFFFFF, 0x1EFFFFFF, 0x1AFFFFFF);
        } else {
            int bg = (fillColor == 0xFF09090B || fillColor == 0xFF09090D || fillColor == panelBg()) ? panelBg() : fillColor;
            g.fill(x + 3, y + 4, x + w + 3, y + h + 4, 0x55000000);
            g.fill(x + 2, y, x + w - 2, y + h, bg);
            g.fill(x + 1, y + 1, x + w - 1, y + h - 1, bg);
            g.fill(x, y + 2, x + w, y + h - 2, bg);
            g.fill(x + 2, y, x + w - 2, y + 1, 0x4CFFFFFF);
            g.fill(x + 2, y + 1, x + w - 2, y + 2, 0x1AFFFFFF);
            g.fill(x, y + 2, x + 1, y + h - 2, 0x32FFFFFF);
            g.fill(x + w - 1, y + 2, x + w, y + h - 2, 0x22FFFFFF);
            g.fill(x + 2, y + h - 1, x + w - 2, y + h, 0x26FFFFFF);
        }
    }

    public static void drawInsetSlot(GuiGraphics g, int x, int y, int w, int h, int fillColor) {
        if (w <= 2 || h <= 2) return;
        if (isStudio()) {
            boolean standardDark = fillColor == 0xFF0E0E12 || fillColor == 0xFF0E0E14 || fillColor == 0xFF0D0D11
                    || fillColor == 0xFF0A0A0D || fillColor == 0xFF0C0C10 || fillColor == 0xFF08080C
                    || fillColor == 0xFF101014 || fillColor == 0xFF0C0C0F || fillColor == cardBg();
            int bg = standardDark ? cardBg() : fillColor;
            drawStudioCard(g, x, y, w, h, bg, 0);
        } else if (isEssential()) {
            boolean standardDark = fillColor == 0xFF0E0E12 || fillColor == 0xFF0D0D11
                    || fillColor == 0xFF0A0A0D || fillColor == 0xFF0C0C10 || fillColor == 0xFF08080C
                    || fillColor == 0xFF161116 || fillColor == cardBg();
            int bg = standardDark ? cardBg() : fillColor;
            g.fill(x, y, x + w, y + h, bg);
            g.renderOutline(x, y, w, h, cardBorder());
        } else if (isModern()) {
            int bg = (fillColor == 0xFF0E0E12 || fillColor == 0xFF0D0D11 || fillColor == 0xFF0A0A0D || fillColor == cardBg()) ? cardBg() : fillColor;
            drawCleanCard(g, x, y, w, h, bg, 0x1AFFFFFF);
        } else {
            int bg = (fillColor == 0xFF0E0E12 || fillColor == 0xFF0D0D11 || fillColor == 0xFF0A0A0D || fillColor == cardBg()) ? cardBg() : fillColor;
            g.fill(x + 1, y, x + w - 1, y + h, bg);
            g.fill(x, y + 1, x + w, y + h - 1, bg);
            g.fill(x + 1, y, x + w - 1, y + 1, 0x36FFFFFF);
            g.fill(x + 1, y + h - 1, x + w - 1, y + h, 0x1CFFFFFF);
            g.fill(x, y + 1, x + 1, y + h - 1, 0x26FFFFFF);
            g.fill(x + w - 1, y + 1, x + w, y + h - 1, 0x1EFFFFFF);
        }
    }

    /**
     * Draws a toggle switch (Studio / Essential / Modern / Minecraft).
     */
    public static void drawToggleSwitch(GuiGraphics g, int x, int y, int w, int h, boolean on, boolean hovered) {
        if (isStudio()) {
            int track = on ? (hovered ? 0xFFFFFFFF : STUDIO_TEXT_PRIMARY) : (hovered ? STUDIO_HOVER : STUDIO_SURFACE);
            int bdr = on ? STUDIO_TEXT_PRIMARY : STUDIO_BORDER_STRONG;
            drawCleanCard(g, x, y, w, h, track, bdr);
            int knob = Math.max(6, h - 4);
            int kx = on ? (x + w - knob - 2) : (x + 2);
            int ky = y + (h - knob) / 2;
            fillRoundedRect(g, kx, ky, knob, knob, 2, on ? STUDIO_BG : STUDIO_TEXT_SECONDARY);
        } else if (isEssential()) {
            int track = on ? (hovered ? 0xFFFF2B3E : 0xFFE5192B) : (hovered ? 0xFF3C3C3C : 0xFF303030);
            int bdr = on ? 0xFFB81222 : 0xFF424242;
            g.fill(x, y, x + w, y + h, track);
            g.renderOutline(x, y, w, h, bdr);
            int knob = Math.max(6, h - 4);
            int kx = on ? (x + w - knob - 2) : (x + 2);
            int ky = y + (h - knob) / 2;
            g.fill(kx, ky, kx + knob, ky + knob, on ? 0xFFFFFFFF : 0xFFC4C4C4);
        } else if (isModern()) {
            int track = on ? (hovered ? 0xFFFF2639 : 0xFFE5192B) : (hovered ? 0x2EFFFFFF : 0x1AFFFFFF);
            int bdr = on ? 0x44FF5264 : 0x26FFFFFF;
            drawCleanCard(g, x, y, w, h, track, bdr);
            int knob = Math.max(6, h - 4);
            int kx = on ? (x + w - knob - 2) : (x + 2);
            int ky = y + (h - knob) / 2;
            fillRoundedRect(g, kx, ky, knob, knob, 2, 0xFFFFFFFF);
        } else {
            int track = on ? (hovered ? 0xDDF2293C : 0xCCE5192B) : (hovered ? 0x44FFFFFF : 0x24FFFFFF);
            int bdr = on ? 0x88FF7A88 : 0x44FFFFFF;
            g.fill(x + 2, y, x + w - 2, y + h, track);
            g.fill(x, y + 2, x + w, y + h - 2, track);
            g.fill(x + 1, y + 1, x + w - 1, y + h - 1, track);
            g.fill(x + 2, y, x + w - 2, y + 1, bdr);
            g.fill(x + 2, y + h - 1, x + w - 2, y + h, 0x26FFFFFF);
            int knob = Math.max(6, h - 4);
            int kx = on ? (x + w - knob - 2) : (x + 2);
            int ky = y + (h - knob) / 2;
            g.fill(kx, ky, kx + knob, ky + knob, 0xFFFFFFFF);
        }
    }

    /**
     * Draws the crisp TEMPO slanted-T + tempo strike mark at (x, y) (13x10 px).
     */
    /**
     * Draws a crisp, anti-aliased vector Tempo monogram (T/) at native physical screen resolution.
     */
    public static void drawTempoLogoSmooth(GuiGraphics g, int x, int y, float size) {
        float s = guiScale();
        int slashCol = isStudio() ? 0xFFA1A1AA : accent();
        int tCol = isStudio() ? 0xFFFAFAFA : TEXT_WHITE;
        float topH = Math.max(1.4f, size * 0.20f);
        float stemW = Math.max(1.4f, size * 0.22f);
        float tW = size * 0.72f;
        float stemX = x + (tW - stemW) * 0.5f;

        g.pose().pushMatrix();
        g.pose().scale(1.0f / s, 1.0f / s);
        // Clean T top bar & vertical stem in physical pixels
        g.fill(Math.round(x * s), Math.round(y * s),
                Math.round((x + tW) * s), Math.round((y + topH) * s), tCol);
        g.fill(Math.round(stemX * s), Math.round((y + topH) * s),
                Math.round((stemX + stemW) * s), Math.round((y + size) * s), tCol);
        g.pose().popMatrix();

        // Razor-sharp anti-aliased Tempo forward-slash mark
        float slashTopX = x + tW + size * 0.30f;
        float slashBotX = x + tW + size * 0.04f;
        drawSmoothLine(g, slashTopX, y + 0.6f, slashBotX, y + size - 0.6f, Math.max(1.1f, size * 0.14f), slashCol);
    }

    public static void drawTempoLogo(GuiGraphics g, int x, int y) {
        if (useSmoothFont()) {
            drawTempoLogoSmooth(g, x, y, 9.5f);
            return;
        }
        int slash = accent();
        g.fill(x, y, x + 9, y + 2, TEXT_WHITE);
        g.fill(x + 3, y + 2, x + 6, y + 10, TEXT_WHITE);
        g.fill(x + 11, y, x + 13, y + 3, slash);
        g.fill(x + 10, y + 3, x + 12, y + 7, slash);
        g.fill(x + 9, y + 7, x + 11, y + 10, slash);
    }

    /**
     * Draws a Minecraft-styled stone button with optional accent strip.
     */
    public static void drawMcButton(GuiGraphics g, Font font, int x, int y, int w, int h,
                                    String label, boolean hovered, boolean active, int accentColor) {
        int bg = active ? BTN_ACTIVE : (hovered ? BTN_HOVER : BTN_BG);
        g.fill(x, y, x + w, y + h, PANEL_BORDER_OUTER);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, bg);
        g.fill(x + 1, y + 1, x + w - 1, y + 2, active ? accentColor : BTN_BEVEL_LIGHT);
        g.fill(x + 1, y + 1, x + 2, y + h - 1, BTN_BEVEL_LIGHT);
        g.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, BTN_BEVEL_DARK);
        g.fill(x + w - 2, y + 1, x + w - 1, y + h - 1, BTN_BEVEL_DARK);

        int textColor = active ? TEXT_WHITE : (hovered ? YELLOW : TEXT_LIGHT);
        String trimmed = font.plainSubstrByWidth(label, Math.max(8, w - 6));
        int tw = font.width(trimmed);
        g.drawString(font, trimmed, x + (w - tw) / 2, y + (h - 8) / 2 + 1, textColor, true);
    }

    /**
     * Draws a crisp Minecraft pixel progress bar inside an inset groove.
     */
    public static void drawProgressBar(GuiGraphics g, int x, int y, int w, int h, double pct, int fillColor) {
        drawInsetSlot(g, x, y, w, h, 0xFF0D0D11);
        double clamped = Math.max(0.0, Math.min(100.0, pct));
        int fillW = (int) Math.round(((w - 2) * clamped) / 100.0);
        if (fillW > 0) {
            g.fill(x + 1, y + 1, x + 1 + fillW, y + h - 1, fillColor);
            // Subtle top highlight stripe for classic MC XP-bar feel
            if (h >= 5) {
                g.fill(x + 1, y + 1, x + 1 + fillW, y + 2, 0x44FFFFFF);
            }
        }
    }

    /**
     * Draws a compact colored tag pill (e.g. WIN, LOSS, SPMC, CPVP).
     */
    public static void drawBadge(GuiGraphics g, Font font, int x, int y, String text, int fgColor) {
        int w = font.width(text) + 6;
        int bg = (fgColor & 0x00FFFFFF) | 0x33000000;
        g.fill(x, y, x + w, y + 11, bg);
        g.renderOutline(x, y, w, 11, (fgColor & 0x00FFFFFF) | 0x99000000);
        g.drawString(font, text, x + 3, y + 2, fgColor, true);
    }

    /**
     * Draws a crisp 1px Bresenham line (razor-thin vector look for Studio battle graphs).
     */
    public static void drawThinLine(GuiGraphics g, int x0, int y0, int x1, int y1, int color) {
        int dx = Math.abs(x1 - x0);
        int dy = Math.abs(y1 - y0);
        int steps = Math.max(dx, dy);
        if (steps == 0) {
            g.fill(x0, y0, x0 + 1, y0 + 1, color);
            return;
        }
        for (int i = 0; i <= steps; i++) {
            int px = x0 + (x1 - x0) * i / steps;
            int py = y0 + (y1 - y0) * i / steps;
            g.fill(px, py, px + 1, py + 1, color);
        }
    }

    /**
     * Draws a smooth, anti-aliased vector line at native physical screen resolution (zero staircase pixelation).
     */
    public static void drawSmoothLine(GuiGraphics g, float x0, float y0, float x1, float y1, float thicknessGui, int color) {
        if (((color >>> 24) & 0xFF) == 0) return;
        float s = guiScale();
        double px0 = x0 * s;
        double py0 = y0 * s;
        double px1 = x1 * s;
        double py1 = y1 * s;
        double halfW = Math.max(0.65, thicknessGui * s * 0.5);
        double dx = px1 - px0;
        double dy = py1 - py0;
        double lenSq = dx * dx + dy * dy;
        g.pose().pushMatrix();
        g.pose().scale(1.0f / s, 1.0f / s);
        if (lenSq < 0.01) {
            int ix = (int) Math.round(px0);
            int iy = (int) Math.round(py0);
            g.fill(ix, iy, ix + 1, iy + 1, color);
            g.pose().popMatrix();
            return;
        }
        // Fast path for perfectly horizontal segments
        if (Math.abs(dy) < 0.05) {
            int minX = (int) Math.floor(Math.min(px0, px1));
            int maxX = (int) Math.ceil(Math.max(px0, px1));
            int minY = (int) Math.floor(py0 - halfW - 1.0);
            int maxY = (int) Math.ceil(py0 + halfW + 1.0);
            for (int py = minY; py <= maxY; py++) {
                double d = Math.abs((py + 0.5) - py0);
                double cov = Math.max(0.0, Math.min(1.0, halfW + 0.5 - d));
                if (cov > 0.04) {
                    g.fill(minX, py, maxX, py + 1, withAlpha(color, cov));
                }
            }
            g.pose().popMatrix();
            return;
        }
        // Distance-field anti-aliased segment (walk along major axis, shade only within vertical/horizontal cross-section band)
        int band = (int) Math.ceil(halfW * 1.5 + 1.5);
        if (Math.abs(dx) >= Math.abs(dy)) {
            if (px0 > px1) { double tx = px0; px0 = px1; px1 = tx; double ty = py0; py0 = py1; py1 = ty; dx = -dx; dy = -dy; }
            int xStart = (int) Math.floor(px0 - halfW);
            int xEnd = (int) Math.ceil(px1 + halfW);
            for (int px = xStart; px <= xEnd; px++) {
                double t = dx > 1e-6 ? Math.max(0.0, Math.min(1.0, (px + 0.5 - px0) / dx)) : 0.0;
                double cy = py0 + t * dy;
                int yMin = (int) Math.floor(cy) - band;
                int yMax = (int) Math.ceil(cy) + band;
                for (int py = yMin; py <= yMax; py++) {
                    double proj = ((px + 0.5 - px0) * dx + (py + 0.5 - py0) * dy) / lenSq;
                    double cl = Math.max(0.0, Math.min(1.0, proj));
                    double cx2 = px0 + cl * dx;
                    double cy2 = py0 + cl * dy;
                    double dist = Math.hypot((px + 0.5) - cx2, (py + 0.5) - cy2);
                    double cov = Math.max(0.0, Math.min(1.0, halfW + 0.5 - dist));
                    if (cov > 0.05) {
                        g.fill(px, py, px + 1, py + 1, withAlpha(color, cov));
                    }
                }
            }
        } else {
            if (py0 > py1) { double tx = px0; px0 = px1; px1 = tx; double ty = py0; py0 = py1; py1 = ty; dx = -dx; dy = -dy; }
            int yStart = (int) Math.floor(py0 - halfW);
            int yEnd = (int) Math.ceil(py1 + halfW);
            for (int py = yStart; py <= yEnd; py++) {
                double t = dy > 1e-6 ? Math.max(0.0, Math.min(1.0, (py + 0.5 - py0) / dy)) : 0.0;
                double cx = px0 + t * dx;
                int xMin = (int) Math.floor(cx) - band;
                int xMax = (int) Math.ceil(cx) + band;
                for (int px = xMin; px <= xMax; px++) {
                    double proj = ((px + 0.5 - px0) * dx + (py + 0.5 - py0) * dy) / lenSq;
                    double cl = Math.max(0.0, Math.min(1.0, proj));
                    double cx2 = px0 + cl * dx;
                    double cy2 = py0 + cl * dy;
                    double dist = Math.hypot((px + 0.5) - cx2, (py + 0.5) - cy2);
                    double cov = Math.max(0.0, Math.min(1.0, halfW + 0.5 - dist));
                    if (cov > 0.05) {
                        g.fill(px, py, px + 1, py + 1, withAlpha(color, cov));
                    }
                }
            }
        }
        g.pose().popMatrix();
    }

    /**
     * Draws a smooth, anti-aliased filled circle at native physical screen resolution.
     */
    public static void fillSmoothCircle(GuiGraphics g, float cxGui, float cyGui, float radiusGui, int color) {
        if (radiusGui <= 0f || ((color >>> 24) & 0xFF) == 0) return;
        float s = guiScale();
        double cx = cxGui * s;
        double cy = cyGui * s;
        double r = Math.max(1.0, radiusGui * s);
        int x0 = (int) Math.floor(cx - r - 1.0);
        int x1 = (int) Math.ceil(cx + r + 1.0);
        int y0 = (int) Math.floor(cy - r - 1.0);
        int y1 = (int) Math.ceil(cy + r + 1.0);
        g.pose().pushMatrix();
        g.pose().scale(1.0f / s, 1.0f / s);
        for (int py = y0; py <= y1; py++) {
            double dy = (py + 0.5) - cy;
            for (int px = x0; px <= x1; px++) {
                double dx = (px + 0.5) - cx;
                double dist = Math.hypot(dx, dy);
                double cov = Math.max(0.0, Math.min(1.0, r + 0.5 - dist));
                if (cov > 0.05) {
                    g.fill(px, py, px + 1, py + 1, withAlpha(color, cov));
                }
            }
        }
        g.pose().popMatrix();
    }

    /**
     * Draws a pixel line between two points using stepped rectangles (compatible with all GuiGraphics versions).
     */
    public static void drawLine(GuiGraphics g, int x0, int y0, int x1, int y1, int color) {
        int dx = Math.abs(x1 - x0);
        int dy = Math.abs(y1 - y0);
        int steps = Math.max(dx, dy);
        if (steps == 0) {
            g.fill(x0, y0, x0 + 2, y0 + 2, color);
            return;
        }
        for (int i = 0; i <= steps; i++) {
            int px = x0 + (x1 - x0) * i / steps;
            int py = y0 + (y1 - y0) * i / steps;
            g.fill(px, py, px + 2, py + 2, color);
        }
    }

    /**
     * Resolves an authentic Minecraft ItemStack icon for a PvPMode.
     */
    public static ItemStack iconForMode(PvPMode mode) {
        if (mode == null) return new ItemStack(Items.IRON_SWORD);
        Identifier id = Identifier.tryParse(mode.getIconItemId());
        if (id != null && BuiltInRegistries.ITEM.containsKey(id)) {
            Item item = BuiltInRegistries.ITEM.getValue(id);
            if (item != Items.AIR) {
                return new ItemStack(item);
            }
        }
        return new ItemStack(Items.DIAMOND_SWORD);
    }

    // --- Trust Mode Formatting Helpers (null ALWAYS renders as "—") ---

    public static String fmtPct(Double v) {
        return v == null ? "—" : String.format(Locale.ROOT, "%.1f%%", v);
    }

    public static String fmtPct0(Double v) {
        return v == null ? "—" : String.format(Locale.ROOT, "%.0f%%", v);
    }

    public static String fmt1(Double v) {
        return v == null ? "—" : String.format(Locale.ROOT, "%.1f", v);
    }

    public static String fmt2(Double v) {
        return v == null ? "—" : String.format(Locale.ROOT, "%.2f", v);
    }

    public static String fmtMs(Double v) {
        return v == null ? "—" : String.format(Locale.ROOT, "%.0fms", v);
    }

    public static String fmtRelativeTime(long epochMs) {
        long diffSec = Math.max(0, (System.currentTimeMillis() - epochMs) / 1000L);
        if (diffSec < 60) return diffSec + "s ago";
        long mins = diffSec / 60;
        if (mins < 60) return mins + "m ago";
        long hrs = mins / 60;
        if (hrs < 24) return hrs + "h ago";
        return (hrs / 24) + "d ago";
    }
}
