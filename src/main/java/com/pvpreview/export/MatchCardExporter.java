package com.pvpreview.export;

import com.pvpreview.model.FightMetrics;
import com.pvpreview.model.FightRecord;
import com.pvpreview.model.FightResult;
import com.pvpreview.model.HpSample;
import com.pvpreview.model.PvPMode;
import com.pvpreview.tracker.LocalCoachEngine;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Generates a crisp 1200x675 shareable PNG match card (stats, HP graph, Tempo Grade, AI takeaways)
 * saved to screenshots/tempo-*.png. Pure Java2D — works across every MC version & loader.
 */
public final class MatchCardExporter {
    private MatchCardExporter() {}

    public static String computeGrade(FightRecord fight) {
        if (fight == null || fight.metrics == null) return "B";
        FightMetrics m = fight.metrics;
        double score = 55.0;
        if (fight.result == FightResult.WIN) score += 16.0;
        else if (fight.result == FightResult.LOSS) score -= 8.0;
        if (m.hitConfirmRatePct != null) score += (m.hitConfirmRatePct - 55.0) * 0.45;
        if (m.firstHitAdvantagePct != null) score += (m.firstHitAdvantagePct - 50.0) * 0.25;
        if (m.avgAttackCooldownPct != null) score += (m.avgAttackCooldownPct - 80.0) * 0.35;
        if (m.longestComboDealt >= 4) score += 6.0;
        if (score >= 82.0) return "S";
        if (score >= 68.0) return "A";
        if (score >= 52.0) return "B";
        return "C";
    }

    public static Path exportPng(FightRecord fight, Path gameDir) throws Exception {
        return exportPng(fight, gameDir, "screenshots");
    }

    public static Path resolveExportDir(Path gameDir, String setting) {
        String s = setting == null ? "" : setting.trim();
        if (s.isEmpty() || "screenshots".equalsIgnoreCase(s)) {
            return gameDir.resolve("screenshots");
        }
        String home = System.getProperty("user.home", "");
        if (!home.isEmpty()) {
            if ("desktop".equalsIgnoreCase(s)) return Path.of(home, "Desktop");
            if ("downloads".equalsIgnoreCase(s)) return Path.of(home, "Downloads");
            if ("pictures".equalsIgnoreCase(s)) return Path.of(home, "Pictures");
        }
        try {
            return Path.of(s);
        } catch (Exception ignored) {
            return gameDir.resolve("screenshots");
        }
    }

    public static String exportDirLabel(String setting) {
        String s = setting == null ? "" : setting.trim();
        if (s.isEmpty() || "screenshots".equalsIgnoreCase(s)) return "Screenshots";
        if ("desktop".equalsIgnoreCase(s)) return "Desktop";
        if ("downloads".equalsIgnoreCase(s)) return "Downloads";
        if ("pictures".equalsIgnoreCase(s)) return "Pictures";
        try {
            Path fn = Path.of(s).getFileName();
            return fn != null ? fn.toString() : "Custom";
        } catch (Exception ignored) {
            return "Custom";
        }
    }

    public static Path exportPng(FightRecord fight, Path gameDir, String exportDirSetting) throws Exception {
        int W = 1200, H = 675;
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

        // Background
        g.setColor(new Color(8, 8, 10));
        g.fillRect(0, 0, W, H);
        g.setColor(new Color(28, 28, 34));
        g.setStroke(new BasicStroke(2f));
        g.draw(new RoundRectangle2D.Float(16, 16, W - 32, H - 32, 24, 24));

        // Top Brand Logo (exact Tempo slanted-T + crimson slash)
        drawTempoLogo(g, 52, 44, 1.35f);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 20));
        g.setColor(Color.WHITE);
        g.drawString("TEMPO", 104, 72);

        // Grade Pill top-right
        String grade = computeGrade(fight);
        Color gradeCol = "S".equals(grade) ? new Color(229, 25, 43) : Color.WHITE;
        g.setColor(new Color(18, 18, 22));
        g.fill(new RoundRectangle2D.Float(W - 186, 42, 134, 42, 21, 21));
        g.setColor(new Color(42, 42, 50));
        g.setStroke(new BasicStroke(1.5f));
        g.draw(new RoundRectangle2D.Float(W - 186, 42, 134, 42, 21, 21));
        g.setFont(new Font(Font.MONOSPACED, Font.BOLD, 15));
        g.setColor(new Color(145, 145, 156));
        g.drawString("GRADE", W - 166, 68);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 22));
        g.setColor(gradeCol);
        g.drawString(grade, W - 92, 71);

        // Match Title
        PvPMode mode = fight.mode != null ? fight.mode : PvPMode.DUEL;
        String opp = fight.opponentName != null ? fight.opponentName : "Unknown";
        String resWord = fight.result == FightResult.WIN ? "WIN" : (fight.result == FightResult.LOSS ? "LOSS" : "ENDED");

        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 36));
        g.setColor(Color.WHITE);
        g.drawString("vs " + opp, 52, 136);

        int titleW = g.getFontMetrics().stringWidth("vs " + opp);
        g.setFont(new Font(Font.MONOSPACED, Font.BOLD, 16));
        g.setColor(fight.result == FightResult.WIN ? Color.WHITE : new Color(150, 150, 160));
        g.drawString(resWord, 52 + titleW + 18, 133);

        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 15));
        g.setColor(new Color(135, 135, 145));
        g.drawString(mode.getDisplayName() + "  ·  " + fight.formattedDuration(), 52, 164);

        // 4 KPI Cards
        FightMetrics m = fight.metrics != null ? fight.metrics : new FightMetrics();
        String kpi4Lbl = "DAMAGE";
        String kpi4Val = (m.totalDamageDealt != null && m.totalDamageDealt > 0) ? String.format(Locale.ROOT, "%.1f HP", m.totalDamageDealt) : "—";
        if ((mode == PvPMode.SPEARMACE || mode == PvPMode.MACE) && (m.stunSlamAttempts > 0 || m.maceSmashes > 0)) {
            kpi4Lbl = m.stunSlamAttempts > 0 ? "STUN SLAMS" : "MACE SMASHES";
            kpi4Val = m.stunSlamAttempts > 0
                    ? (m.stunSlamsLanded + "/" + m.stunSlamAttempts)
                    : (m.maceSmashConfirmed + "/" + m.maceSmashes);
        } else if ((mode == PvPMode.NETHPOT || mode == PvPMode.DIAPOT) && m.strengthUptimePct != null) {
            kpi4Lbl = "STR UPTIME";
            kpi4Val = String.format(Locale.ROOT, "%.0f%%", m.strengthUptimePct);
        } else if ((mode == PvPMode.CART_HT || mode == PvPMode.CART_LT) && m.avgCartToBowMs != null) {
            kpi4Lbl = "CART-TO-BOW";
            kpi4Val = String.format(Locale.ROOT, "%.0fms", m.avgCartToBowMs);
        }

        String[][] kpis = {
                {"HIT RATE", m.hitConfirmRatePct != null ? String.format(Locale.ROOT, "%.0f%%", m.hitConfirmRatePct) : "—"},
                {"FIRST HIT", m.firstHitAdvantagePct != null ? String.format(Locale.ROOT, "%.0f%%", m.firstHitAdvantagePct) : "—"},
                {"BEST COMBO", m.longestComboDealt + " hits"},
                {kpi4Lbl, kpi4Val}
        };

        int kpiY = 190, kpiH = 88, kpiGap = 16;
        int kpiW = (W - 104 - kpiGap * 3) / 4;
        for (int i = 0; i < 4; i++) {
            int kx = 52 + i * (kpiW + kpiGap);
            g.setColor(new Color(14, 14, 18));
            g.fill(new RoundRectangle2D.Float(kx, kpiY, kpiW, kpiH, 14, 14));
            g.setColor(new Color(32, 32, 40));
            g.setStroke(new BasicStroke(1.2f));
            g.draw(new RoundRectangle2D.Float(kx, kpiY, kpiW, kpiH, 14, 14));
            g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            g.setColor(new Color(120, 120, 132));
            g.drawString(kpis[i][0], kx + 18, kpiY + 30);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 28));
            g.setColor(Color.WHITE);
            g.drawString(kpis[i][1], kx + 18, kpiY + 68);
        }

        // HP Timeline Graph
        int gX = 52, gY = 300, gW = W - 104, gH = 128;
        g.setColor(new Color(12, 12, 16));
        g.fill(new RoundRectangle2D.Float(gX, gY, gW, gH, 14, 14));
        g.setColor(new Color(30, 30, 38));
        g.draw(new RoundRectangle2D.Float(gX, gY, gW, gH, 14, 14));
        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        g.setColor(new Color(120, 120, 132));
        g.drawString("HP TIMELINE", gX + 16, gY + 24);
        g.setColor(Color.WHITE);
        g.drawString("YOU", gX + gW - 118, gY + 24);
        g.setColor(new Color(130, 130, 145));
        g.drawString("ENEMY", gX + gW - 68, gY + 24);

        List<HpSample> samples = fight.hpSamples;
        if (samples != null && samples.size() >= 2) {
            int pX = gX + 18, pY = gY + 36, pW = gW - 36, pH = gH - 50;
            double maxHp = 24.0;
            for (HpSample s : samples) {
                maxHp = Math.max(maxHp, Math.max(s.selfHp, s.oppHp));
            }
            int n = samples.size();
            g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.setColor(new Color(120, 120, 135));
            for (int i = 1; i < n; i++) {
                int x1 = pX + (int) ((i - 1) * (double) pW / (n - 1));
                int x2 = pX + (int) (i * (double) pW / (n - 1));
                int y1 = pY + pH - (int) (Math.min(1.0, samples.get(i - 1).oppHp / maxHp) * pH);
                int y2 = pY + pH - (int) (Math.min(1.0, samples.get(i).oppHp / maxHp) * pH);
                g.drawLine(x1, y1, x2, y2);
            }
            g.setStroke(new BasicStroke(2.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.setColor(Color.WHITE);
            for (int i = 1; i < n; i++) {
                int x1 = pX + (int) ((i - 1) * (double) pW / (n - 1));
                int x2 = pX + (int) (i * (double) pW / (n - 1));
                int y1 = pY + pH - (int) (Math.min(1.0, samples.get(i - 1).selfHp / maxHp) * pH);
                int y2 = pY + pH - (int) (Math.min(1.0, samples.get(i).selfHp / maxHp) * pH);
                g.drawLine(x1, y1, x2, y2);
            }
        }

        // Bottom side-by-side takeaways
        List<String> well = (fight.aiReviewed && !fight.coachWell.isEmpty())
                ? fight.coachWell : LocalCoachEngine.analyzeWell(fight);
        List<String> better = (fight.aiReviewed && !fight.coachBetter.isEmpty())
                ? fight.coachBetter : LocalCoachEngine.analyzeBetter(fight);

        int bY = 448, bH = 162, bW = (W - 104 - 16) / 2;
        drawTakeawayBox(g, 52, bY, bW, bH, "WHAT WENT WELL", "+", Color.WHITE, well);
        drawTakeawayBox(g, 52 + bW + 16, bY, bW, bH, "WHAT TO IMPROVE", "-", new Color(185, 185, 195), better);

        // Watermark footer
        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        g.setColor(new Color(100, 100, 112));
        g.drawString("pvptempo.com", W - 154, H - 30);

        g.dispose();

        Path shotsDir = resolveExportDir(gameDir, exportDirSetting);
        Files.createDirectories(shotsDir);
        String safeOpp = opp.replaceAll("[^a-zA-Z0-9_-]", "");
        if (safeOpp.isEmpty()) safeOpp = "duel";
        Path outFile = shotsDir.resolve("tempo-" + safeOpp + "-" + System.currentTimeMillis() + ".png");
        ImageIO.write(img, "PNG", outFile.toFile());
        return outFile;
    }

    private static void drawTakeawayBox(Graphics2D g, int x, int y, int w, int h,
                                        String title, String bullet, Color textCol, List<String> items) {
        g.setColor(new Color(14, 14, 18));
        g.fill(new RoundRectangle2D.Float(x, y, w, h, 14, 14));
        g.setColor(new Color(32, 32, 40));
        g.setStroke(new BasicStroke(1.2f));
        g.draw(new RoundRectangle2D.Float(x, y, w, h, 14, 14));

        g.setFont(new Font(Font.MONOSPACED, Font.BOLD, 12));
        g.setColor(new Color(130, 130, 142));
        g.drawString(title, x + 18, y + 26);

        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 15));
        g.setColor(textCol);
        FontMetrics fm = g.getFontMetrics();
        int cy = y + 54;
        int maxItems = Math.min(2, items.size());
        for (int i = 0; i < maxItems; i++) {
            List<String> lines = wrapText(bullet + "  " + items.get(i), fm, w - 36);
            for (int l = 0; l < Math.min(2, lines.size()); l++) {
                if (cy > y + h - 14) break;
                g.drawString(lines.get(l), x + 18, cy);
                cy += 21;
            }
            cy += 8;
        }
    }

    private static List<String> wrapText(String text, FontMetrics fm, int maxW) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String word : text.split("\\s+")) {
            String next = cur.isEmpty() ? word : cur + " " + word;
            if (fm.stringWidth(next) > maxW && !cur.isEmpty()) {
                out.add(cur.toString());
                cur = new StringBuilder(word);
            } else {
                cur = new StringBuilder(next);
            }
        }
        if (!cur.isEmpty()) out.add(cur.toString());
        return out;
    }

    private static void drawTempoLogo(Graphics2D g, int ox, int oy, float s) {
        Polygon top = new Polygon(
                new int[]{ox + Math.round(4 * s), ox + Math.round(24 * s), ox + Math.round(20.5f * s), ox + Math.round(4 * s)},
                new int[]{oy + Math.round(6 * s), oy + Math.round(6 * s), oy + Math.round(11.5f * s), oy + Math.round(11.5f * s)}, 4);
        Polygon stem = new Polygon(
                new int[]{ox + Math.round(12 * s), ox + Math.round(17.5f * s), ox + Math.round(14.5f * s), ox + Math.round(9 * s)},
                new int[]{oy + Math.round(13.5f * s), oy + Math.round(13.5f * s), oy + Math.round(27 * s), oy + Math.round(27 * s)}, 4);
        Polygon slash = new Polygon(
                new int[]{ox + Math.round(24.5f * s), ox + Math.round(29 * s), ox + Math.round(19.5f * s), ox + Math.round(15 * s)},
                new int[]{oy + Math.round(6 * s), oy + Math.round(6 * s), oy + Math.round(27 * s), oy + Math.round(27 * s)}, 4);
        g.setColor(Color.WHITE);
        g.fill(top);
        g.fill(stem);
        g.setColor(new Color(229, 25, 43));
        g.fill(slash);
    }
}
