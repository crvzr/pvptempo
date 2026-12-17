package com.pvpreview.ui;

import com.pvpreview.model.PvPMode;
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

    public enum Style {
        MINECRAFT,
        MODERN,
        ESSENTIAL
    }

    public static volatile Style STYLE = Style.MINECRAFT;

    public static void setStyle(String raw) {
        if ("ESSENTIAL".equalsIgnoreCase(raw) || "MINIMAL".equalsIgnoreCase(raw)) {
            STYLE = Style.ESSENTIAL;
        } else if ("MINECRAFT".equalsIgnoreCase(raw) || "DEFAULT".equalsIgnoreCase(raw)) {
            STYLE = Style.MINECRAFT;
        } else {
            STYLE = Style.MODERN;
        }
    }

    public static boolean isMinecraft() { return STYLE == Style.MINECRAFT; }
    public static boolean isModern()    { return STYLE == Style.MODERN; }
    public static boolean isEssential() { return STYLE == Style.ESSENTIAL; }

    // Smooth non-pixel TrueType font (Instrument Sans Medium in assets/pvpreview/font/ui.json)
    private static final FontDescription.Resource UI_FONT_DESC =
            new FontDescription.Resource(Identifier.fromNamespaceAndPath("pvpreview", "ui"));
    public static final net.minecraft.network.chat.Style UI_FONT_STYLE =
            net.minecraft.network.chat.Style.EMPTY.withFont(UI_FONT_DESC);

    public static Component uiText(String text) {
        String safe = text == null ? "" : text;
        return isModern() ? Component.literal(safe).withStyle(UI_FONT_STYLE) : Component.literal(safe);
    }

    public static void drawText(GuiGraphics g, Font font, String text, int x, int y, int color, boolean shadow) {
        if (text == null || text.isEmpty()) return;
        if (isModern()) {
            g.drawString(font, uiText(text), x, y, color, false);
        } else {
            g.drawString(font, text, x, y, color, shadow);
        }
    }

    public static int textWidth(Font font, String text) {
        if (text == null || text.isEmpty()) return 0;
        return isModern() ? font.width(uiText(text)) : font.width(text);
    }

    public static String trimText(Font font, String text, int maxWidth) {
        if (text == null || text.isEmpty() || maxWidth <= 0) return "";
        if (isModern()) {
            return font.getSplitter().plainHeadByWidth(text, maxWidth, UI_FONT_STYLE);
        }
        return font.plainSubstrByWidth(text, maxWidth);
    }

    public static List<FormattedCharSequence> wrapText(Font font, String text, int maxWidth) {
        return font.split(uiText(text), Math.max(16, maxWidth));
    }

    public static void fillRoundedRect(GuiGraphics g, int x, int y, int w, int h, int r, int color) {
        if (w <= 0 || h <= 0) return;
        int rad = Math.min(r, Math.min(w / 2, h / 2));
        if (rad <= 0) {
            g.fill(x, y, x + w, y + h, color);
            return;
        }
        if (rad == 1) {
            g.fill(x + 1, y, x + w - 1, y + h, color);
            g.fill(x, y + 1, x + w, y + h - 1, color);
            return;
        }
        if (rad == 2) {
            g.fill(x + 2, y, x + w - 2, y + h, color);
            g.fill(x + 1, y + 1, x + w - 1, y + h - 1, color);
            g.fill(x, y + 2, x + w, y + h - 2, color);
            return;
        }
        g.fill(x + 3, y, x + w - 3, y + h, color);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, color);
        g.fill(x, y + 3, x + w, y + h - 3, color);
    }

    public static void drawRoundedBorder(GuiGraphics g, int x, int y, int w, int h, int r, int topColor, int sideColor, int botColor) {
        if (w <= 2 || h <= 2) return;
        int rad = Math.min(r, Math.min(w / 2, h / 2));
        g.fill(x + rad, y, x + w - rad, y + 1, topColor);
        g.fill(x + rad, y + h - 1, x + w - rad, y + h, botColor);
        g.fill(x, y + rad, x + 1, y + h - rad, sideColor);
        g.fill(x + w - 1, y + rad, x + w, y + h - rad, sideColor);
        if (rad >= 2) {
            g.fill(x + 1, y + 1, x + 2, y + 2, topColor);
            g.fill(x + w - 2, y + 1, x + w - 1, y + 2, topColor);
            g.fill(x + 1, y + h - 2, x + 2, y + h - 1, botColor);
            g.fill(x + w - 2, y + h - 2, x + w - 1, y + h - 1, botColor);
        }
    }

    public static void drawCleanCard(GuiGraphics g, int x, int y, int w, int h, int bg, int border) {
        if (w <= 2 || h <= 2) return;
        fillRoundedRect(g, x, y, w, h, 2, bg);
        drawRoundedBorder(g, x, y, w, h, 2, border, border, border);
    }

    // Theme-aware dynamic colors:
    // Modern = transparent frosted obsidian glass over native blur + Instrument Sans
    // Minecraft = pixel font + dark glass + crimson accent
    // Essential = 1:1 Essential Mod flat matte charcoal (#181818 / #1E1E1E / #242424) + Essential Blue (#007FFF)
    public static int canvasTop()  { return isEssential() ? 0xF0181818 : (isModern() ? 0x48000000 : 0xC2070709); }
    public static int canvasBot()  { return isEssential() ? 0xF4161616 : (isModern() ? 0x68000000 : 0xD6050507); }
    public static int topBarBg()   { return isEssential() ? 0xFF1E1E1E : (isModern() ? 0x78060608 : 0xDC09090C); }
    public static int sidebarBg()  { return isEssential() ? 0xFF1B1B1B : (isModern() ? 0x52060608 : 0xBA08080A); }
    public static int divider()    { return isEssential() ? 0xFF2E2E2E : (isModern() ? 0x22FFFFFF : 0x24FFFFFF); }
    public static int accent()     { return isEssential() ? 0xFF007FFF : 0xFFE5192B; }
    public static int panelBg()    { return isEssential() ? 0xFF1F1F1F : (isModern() ? 0xAA0A0A0D : 0xE609090C); }
    public static int cardBg()     { return isEssential() ? 0xFF242424 : (isModern() ? 0x660D0D11 : 0x99101014); }
    public static int cardBorder() { return isEssential() ? 0xFF333333 : (isModern() ? 0x22FFFFFF : 0x26FFFFFF); }

    /**
     * Draws a raised panel (Essential flat charcoal vs Modern frosted obsidian vs Minecraft glass).
     */
    public static void drawRaisedPanel(GuiGraphics g, int x, int y, int w, int h, int fillColor) {
        if (w <= 2 || h <= 2) return;
        if (isEssential()) {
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
        if (isEssential()) {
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
     * Draws a toggle switch (Essential flat crisp toggle vs Modern pill vs Minecraft pill).
     */
    public static void drawToggleSwitch(GuiGraphics g, int x, int y, int w, int h, boolean on, boolean hovered) {
        if (isEssential()) {
            int track = on ? (hovered ? 0xFF1C8EFF : 0xFF007FFF) : (hovered ? 0xFF3C3C3C : 0xFF303030);
            int bdr = on ? 0xFF0066CC : 0xFF424242;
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
    public static void drawTempoLogo(GuiGraphics g, int x, int y) {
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
