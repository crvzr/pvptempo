package com.pvpreview.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.pvpreview.PvPReviewClient;
import com.pvpreview.coach.GeminiCoachService;
import com.pvpreview.config.ModConfig;
import com.pvpreview.cosmetics.TempoCosmeticsManager;
import com.pvpreview.export.MatchCardExporter;
import com.pvpreview.model.CoachMessage;
import com.pvpreview.model.CombatEvent;
import com.pvpreview.model.CombatEventType;
import com.pvpreview.model.ExchangeRecord;
import com.pvpreview.model.FightMetrics;
import com.pvpreview.model.FightRecord;
import com.pvpreview.model.FightResult;
import com.pvpreview.model.HpSample;
import com.pvpreview.model.PvPMode;
import com.pvpreview.storage.FightStorage;
import com.pvpreview.tracker.LocalCoachEngine;
import com.pvpreview.update.UpdateChecker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Fullscreen, clean Minecraft-styled PvP Review screen.
 * - Tab 1 (Overview): Simple blue (good) & white (to improve) bullet points + Coach chatbot.
 * - Tab 2 (Data): All deep PvPInsight metrics (Combat, Movement, Items, Timeline, Opponents).
 */
public class PvPReviewScreen extends Screen {
    private static final String[] TIMELINE_FILTERS = {"ALL", "HITS", "DAMAGE", "EXCHANGES", "ITEMS", "MODE"};

    private final Screen parent;
    private final List<FightRecord> displayedMatches = new ArrayList<>();
    private FightRecord selectedMatch;
    private FightRecord compareTarget;
    private ReviewTab activeTab = ReviewTab.OVERVIEW;
    private ReviewTab.DataSection dataSection = ReviewTab.DataSection.COMBAT;
    private String timelineFilter = "ALL";
    private String opponentFilter = null;

    // Scroll offsets
    private int sidebarScroll = 0;
    private int sidebarMaxScroll = 0;
    private int bulletsScroll = 0;
    private int bulletsMaxScroll = 0;
    private int dataScroll = 0;
    private int dataMaxScroll = 0;
    private int chatScroll = 0;
    private int chatMaxScroll = 0;
    private boolean scrollChatToBottom = false;

    // Coach state
    private EditBox coachInput;
    private boolean sessionChatMode = false;
    private boolean reviewLoading = false;
    private boolean chatLoading = false;
    private boolean trialLoading = false;
    private String trialStatusMsg = "";
    private String reviewError = "";
    private boolean dismissedWelcome = false;
    private long copiedUntilMs = 0L;
    private long pngSavedUntilMs = 0L;
    private final java.util.Set<String> autoReviewedIds = new java.util.HashSet<>();

    // Replay tab state
    private boolean replayPlaying = false;
    private double replayTimeMs = 0.0;
    private double pendingReplaySeekMs = -1.0;
    private long replayLastTickMs = 0L;
    private double replaySpeed = 1.0;
    private static final net.minecraft.resources.Identifier POV_TEX_ID =
            net.minecraft.resources.Identifier.fromNamespaceAndPath("pvpreview", "pov_replay_frame");
    private String loadedPovFightId = null;
    private com.pvpreview.clip.ClipRecorderService.PovReplayClip loadedPovClip = null;
    private int loadedPovFrameIdx = -1;
    private net.minecraft.client.renderer.texture.DynamicTexture povDynTex = null;
    private int povTexW = 0;
    private int povTexH = 0;
    private boolean replayPreferPov = true;

    // Settings & Cosmetics modal state
    private static boolean reopenKillEffectsNextOpen = false;
    private static String reopenKillEffectId = null;
    private boolean showSettings = false;
    private boolean showCapes = false;
    private int cosmeticsTab = 0; // 0 = Capes, 1 = Kill Effects, 2 = Totem Effects
    private String previewTotemEffect = "";
    private int capeTab = 0; // 0 = All, 1 = Pro, 2 = Early Access
    private int capeListScroll = 0;
    private int capeListMaxScroll = 0;
    private int fxListScroll = 0;
    private int fxListMaxScroll = 0;
    private int settingsScroll = 0;
    private int settingsMaxScroll = 0;
    private String previewCapeId = null;
    private String previewKillEffect = null;
    private boolean previewElytra = false;
    private long capeEquipFlashMs = 0L;
    private long discordClaimAnimStartMs = 0L;
    private boolean discordClaimChecking = false;
    private String discordClaimStatus = "";
    private KeyMapping rebindingKey = null;

    // Fullscreen layout geometry
    private static final float UI_FONT = 0.80f;
    private static final float SIDE_FONT = 0.76f;
    private int topBarH = 22;
    private int footerH = 34;
    private int footerY;
    private int sideW;
    private int contentX, contentY, contentW, contentH;
    private int colX, colW;
    private int bulletsY, bulletsH;
    private int chatX, chatY, chatW, chatH;

    private record HitBox(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private final List<HitBox> hitBoxes = new ArrayList<>();
    private record SelectableLine(String text, int x, int y, int w, int h, float scale, int groupId) {}
    private final List<SelectableLine> selectableLines = new ArrayList<>();
    private int selAnchorLine = -1;
    private int selAnchorChar = 0;
    private int selFocusLine = -1;
    private int selFocusChar = 0;
    private boolean isSelectingText = false;
    private long copiedSelFlashMs = 0L;
    private String lastSelectionMatchId = null;
    private String tacticsCategoryFilter = "All";

    public PvPReviewScreen(Screen parent) {
        super(Component.translatable("screen.pvpreview.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        super.init();
        computeLayout();
        refreshMatches(selectedMatch == null);
        if (needsActivationPrompt()) {
            activeTab = ReviewTab.DATA;
        }
        if (reopenKillEffectsNextOpen) {
            reopenKillEffectsNextOpen = false;
            showCapes = true;
            showSettings = false;
            cosmeticsTab = 1;
            if (reopenKillEffectId != null) {
                previewKillEffect = reopenKillEffectId;
            }
        }

        int inputY = footerY + 11;
        int inputW = Math.max(120, colW - 64);
        coachInput = new EditBox(this.font, colX + 8, inputY + 6, inputW - 16, 12, McTheme.uiText("Ask Coach"));
        coachInput.setBordered(false);
        coachInput.setMaxLength(280);
        coachInput.setTextColor(0xFFFFFFFF);
        coachInput.setHint(McTheme.uiText("Ask anything about this fight..."));
        addRenderableWidget(coachInput);

        ModConfig cfg = PvPReviewClient.getConfig();

        updateWidgetVisibility();
        autoRequestReviewIfNeeded();

        String mcUser = GeminiCoachService.getCurrentMcUsername();
        if (!mcUser.isEmpty()) {
            PvPReviewClient.getCoachService().checkWhitelistAsync(cfg, mcUser).thenAccept(hit -> {
                if (hit) {
                    Minecraft.getInstance().execute(() -> {
                        updateWidgetVisibility();
                        autoRequestReviewIfNeeded();
                    });
                }
            });
        }
    }

    private void computeLayout() {
        sideW = Math.max(94, Math.min(136, (int) (this.width * 0.145)));
        contentX = sideW;
        contentY = topBarH;
        contentW = Math.max(160, this.width - sideW);
        contentH = this.height - topBarH;
        footerY = this.height - footerH;

        // Wide centered reading column on Overview for side-by-side Good / To Improve cards
        int padX = Math.max(8, Math.min(18, contentW / 32));
        colW = Math.min(980, Math.max(160, contentW - padX * 2));
        colX = contentX + (contentW - colW) / 2;
    }

    private boolean isLifetimeActive(ModConfig cfg) {
        if (PvPReviewClient.getCoachService().isWhitelistedLifetime()) return true;
        return cfg != null && cfg.licenseKey != null && cfg.licenseKey.trim().startsWith("LIFE-");
    }

    private boolean needsActivationPrompt() {
        ModConfig cfg = PvPReviewClient.getConfig();
        if (cfg == null) return false;
        if (PvPReviewClient.getCoachService().hasActivePro(cfg)) return false;
        return !cfg.isTrialActive();
    }

    private static String buildTrialEndedLine(ModConfig cfg) {
        if (cfg == null) return "Your 3-day free trial ended. Upgrade at pvptempo.com (auto-unlocks by username).";
        String capeId = cfg.selectedCape != null ? cfg.selectedCape.trim().toLowerCase(Locale.ROOT) : "";
        String capeName = switch (capeId) {
            case "tempo_inferno" -> "Inferno";
            case "tempo_cyber" -> "Pulse";
            case "tempo_glacier" -> "Glacier";
            case "tempo_void" -> "Void";
            case "tempo_sakura" -> "Sakura";
            default -> "";
        };
        String fxId = cfg.killEffect != null ? cfg.killEffect.trim().toLowerCase(Locale.ROOT) : "";
        String fxName = switch (fxId) {
            case "crimson" -> "Crimson";
            case "lightning" -> "Lightning";
            case "gold" -> "Gold";
            case "void" -> "Void";
            case "frostbite" -> "Frostbite";
            case "sakura" -> "Sakura";
            default -> "";
        };
        if (!capeName.isEmpty() && !fxName.isEmpty()) {
            return "Your " + capeName + " cape & " + fxName + " kill effect are paused — keep them + POV Replays for $4/mo.";
        }
        if (!capeName.isEmpty()) {
            return "Your " + capeName + " cape is paused — keep it + POV Replays & Match Breakdown for $4/mo.";
        }
        if (!fxName.isEmpty()) {
            return "Your " + fxName + " kill effect is paused — keep it + POV Replays & Match Breakdown for $4/mo.";
        }
        return "Your 3-day free trial ended. Upgrade at pvptempo.com (auto-unlocks by username).";
    }

    private boolean shouldShowLifetimeCongrats() {
        ModConfig cfg = PvPReviewClient.getConfig();
        if (cfg == null || cfg.seenLifetimeWelcome || showSettings || showCapes) return false;
        return isLifetimeActive(cfg);
    }

    private void updateWidgetVisibility() {
        ModConfig cfg = PvPReviewClient.getConfig();
        boolean modalOpen = showSettings || showCapes;
        boolean congratsBlocking = shouldShowLifetimeCongrats();
        boolean showChat = !modalOpen && !congratsBlocking && activeTab == ReviewTab.OVERVIEW
                && selectedMatch != null && selectedMatch.result != FightResult.LIVE
                && !needsActivationPrompt();
        if (coachInput != null) {
            coachInput.visible = showChat;
            coachInput.active = showChat;
            if (!showChat) coachInput.setFocused(false);
        }
    }

    private void refreshMatches(boolean selectTop) {
        displayedMatches.clear();
        FightRecord live = PvPReviewClient.getTracker().getLiveSnapshot();
        if (live != null) {
            displayedMatches.add(live);
        }
        for (FightRecord r : PvPReviewClient.getStorage().getAllMatches()) {
            if (opponentFilter == null || opponentFilter.equalsIgnoreCase(r.opponentName)) {
                displayedMatches.add(r);
            }
        }
        if (selectTop || selectedMatch == null || !containsMatch(selectedMatch.id)) {
            selectedMatch = displayedMatches.isEmpty() ? null : displayedMatches.get(0);
        } else {
            for (FightRecord r : displayedMatches) {
                if (selectedMatch.id.equals(r.id)) {
                    selectedMatch = r;
                    break;
                }
            }
        }
        reviewError = "";
        updateWidgetVisibility();
    }

    private boolean containsMatch(String id) {
        for (FightRecord r : displayedMatches) {
            if (id != null && id.equals(r.id)) return true;
        }
        return false;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (McTheme.isModern()) {
            this.renderBlurredBackground(g);
        }
        g.fillGradient(0, 0, this.width, this.height, McTheme.canvasTop(), McTheme.canvasBot());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        ModConfig themeCfg = PvPReviewClient.getConfig();
        McTheme.setStyle(themeCfg != null ? themeCfg.uiTheme : "MINECRAFT");
        renderBackground(g, mouseX, mouseY, partialTick);
        hitBoxes.clear();

        if (PvPReviewClient.getTracker().isFightActive()) {
            FightRecord live = PvPReviewClient.getTracker().getLiveSnapshot();
            if (live != null && !displayedMatches.isEmpty() && displayedMatches.get(0).result == FightResult.LIVE) {
                displayedMatches.set(0, live);
                if (selectedMatch != null && selectedMatch.id.equals(live.id)) {
                    selectedMatch = live;
                }
            }
        }

        renderTopBar(g, mouseX, mouseY);
        renderSidebar(g, mouseX, mouseY);
        renderMainArea(g, mouseX, mouseY);

        boolean congratsOpen = shouldShowLifetimeCongrats();
        if (congratsOpen) {
            renderLifetimeCongratsOverlay(g, mouseX, mouseY);
        }

        if (showSettings) {
            renderSettingsModal(g, mouseX, mouseY);
            super.render(g, mouseX, mouseY, partialTick);
        } else if (showCapes) {
            renderCapesModal(g, mouseX, mouseY);
            super.render(g, mouseX, mouseY, partialTick);
        } else {
            super.render(g, mouseX, mouseY, partialTick);
        }
    }

    // ==================== FULLSCREEN TOP BAR ====================
    private void renderTopBar(GuiGraphics g, int mouseX, int mouseY) {
        g.fill(0, 0, this.width, topBarH, McTheme.topBarBg());
        if (McTheme.isMinecraft()) {
            g.fill(0, 0, this.width, 1, 0x44FFFFFF);
        }
        g.fill(0, topBarH - 1, this.width, topBarH, McTheme.divider());

        // Brand (crisp TEMPO slanted-T + strike mark + BETA badge)
        McTheme.drawTempoLogo(g, 8, 6);
        drawScaledText(g, "TEMPO", 25, 8, McTheme.TEXT_WHITE, true, UI_FONT);
        int brandRight = 25 + sw("TEMPO", UI_FONT) + 4;
        if (this.width >= 480) {
            int bx = brandRight + 2;
            int bw = sw("BETA", 0.70f) + 6;
            if (McTheme.isEssential()) {
                g.fill(bx, 6, bx + bw, 16, 0xFF2B2B2B);
                g.renderOutline(bx, 6, bw, 10, 0xFF3E3E3E);
                drawScaledText(g, "BETA", bx + 3, 8, 0xFFB0B0B0, false, 0.70f);
            } else if (McTheme.isModern()) {
                McTheme.drawCleanCard(g, bx, 6, bw, 10, 0x00000000, 0x33FFFFFF);
                drawScaledText(g, "BETA", bx + 3, 8, 0xFFA1A1AA, false, 0.70f);
            } else {
                g.fill(bx, 6, bx + bw, 16, 0x2AE5192B);
                g.renderOutline(bx, 6, bw, 10, 0x99FF5264);
                drawScaledText(g, "BETA", bx + 3, 8, 0xFFFF8894, false, 0.70f);
            }
            brandRight = bx + bw + 4;
        }

        // Clean tabs: Overview | Data | Replay | Tech
        boolean compact = this.width < 560;
        int tabPad = compact ? 5 : 8;
        int tabGap = compact ? 2 : 6;
        int tx = Math.max(sideW + 8, brandRight + 6);
        for (ReviewTab tab : ReviewTab.values()) {
            boolean active = tab == activeTab;
            String lbl = tab.getLabel();
            int tw = sw(lbl, UI_FONT) + tabPad * 2;
            boolean hovered = !showSettings && mouseX >= tx && mouseX < tx + tw && mouseY >= 2 && mouseY < topBarH - 1;

            if (McTheme.isEssential() && (active || hovered)) {
                g.fill(tx, 3, tx + tw, topBarH - 2, active ? 0xFF2A2A2A : 0xFF242424);
            } else if (McTheme.isMinecraft() && (active || hovered)) {
                g.fill(tx + 1, 4, tx + tw - 1, topBarH - 4, active ? 0x26FFFFFF : 0x14FFFFFF);
            }
            int col = active ? McTheme.TEXT_WHITE : (hovered ? McTheme.TEXT_LIGHT : McTheme.TEXT_MUTED);
            drawScaledText(g, lbl, tx + tabPad, 8, col, active, UI_FONT);
            if (active) {
                g.fill(tx + tabPad, topBarH - 2, tx + tw - tabPad, topBarH, McTheme.accent());
            }

            ReviewTab target = tab;
            hitBoxes.add(new HitBox(tx, 2, tw, topBarH - 3, () -> {
                activeTab = target;
                dataScroll = 0;
                updateWidgetVisibility();
            }));
            tx += tw + tabGap;
        }

        // Right controls — clean, grouped, guarded against overlapping tabs
        ModConfig cfg = PvPReviewClient.getConfig();
        String curMcUser = GeminiCoachService.getCurrentMcUsername();
        int rx = this.width - 8;

        int closeW = sw("×", UI_FONT) + 8;
        rx -= closeW;
        drawTextLink(g, rx, 4, closeW, 14, "×", mouseX, mouseY, McTheme.TEXT_MUTED, McTheme.ACCENT_RED_BRIGHT, this::onClose);

        int setW = sw("Settings", UI_FONT) + 6;
        rx -= (setW + 4);
        drawTextLink(g, rx, 4, setW, 14, "Settings", mouseX, mouseY,
                showSettings ? McTheme.TEXT_WHITE : McTheme.TEXT_MUTED, McTheme.TEXT_WHITE, () -> {
                    showSettings = !showSettings;
                    if (showSettings) showCapes = false;
                    rebindingKey = null;
                    if (showSettings) {
                        PvPReviewClient.getCoachService().refreshUsageAsync(PvPReviewClient.getConfig());
                    }
                    updateWidgetVisibility();
                });

        int dcW = sw("Discord", UI_FONT) + 6;
        if (rx - dcW - 4 > tx + 4) {
            rx -= (dcW + 4);
            drawTextLink(g, rx, 4, dcW, 14, "Discord", mouseX, mouseY,
                    McTheme.TEXT_MUTED, McTheme.TEXT_WHITE, () -> openExternalUrl("https://discord.gg/GGhZqAeUzB"));
        }

        // Subtle divider before Cosmetics pill
        int capesW = sw("Cosmetics", UI_FONT) + 14;
        if (rx - capesW - 10 > tx + 4) {
            g.fill(rx - 4, 6, rx - 3, topBarH - 6, McTheme.divider());
            rx -= (capesW + 8);
            boolean hasCosNotif = (cfg != null && !cfg.seenCosmetics)
                    || !TempoCosmeticsManager.hasDiscordAccess(curMcUser);
            drawMinimalButton(g, rx, 4, capesW, 14, "Cosmetics", mouseX, mouseY,
                    showCapes, McTheme.TEXT_WHITE, () -> {
                        showCapes = !showCapes;
                        if (showCapes) {
                            showSettings = false;
                            rebindingKey = null;
                            discordClaimStatus = "";
                            ModConfig c = PvPReviewClient.getConfig();
                            if (c != null) {
                                if (!c.seenCosmetics) {
                                    c.seenCosmetics = true;
                                    c.save();
                                }
                                previewCapeId = c.selectedCape != null ? c.selectedCape : "tempo_obsidian";
                                previewKillEffect = c.killEffect != null ? c.killEffect : "none";
                                TempoCosmeticsManager.refreshAsync(c);
                            }
                        }
                        updateWidgetVisibility();
                    });
            if (hasCosNotif && !showCapes) {
                int dotX = rx + capesW - 3;
                int dotY = 3;
                g.fill(dotX - 1, dotY - 1, dotX + 3, dotY + 3, 0xFF08080A);
                g.fill(dotX, dotY, dotX + 2, dotY + 2, McTheme.accent());
            }
        }

        boolean hasPro = PvPReviewClient.getCoachService().hasActivePro(cfg);
        boolean trialUrgent = !hasPro && cfg != null && cfg.isTrialActive() && cfg.getTrialRemainingMs() < 86_400_000L;
        boolean trialExpired = !hasPro && cfg != null && cfg.isTrialExpired();
        if (trialUrgent) {
            long hrs = Math.max(1L, (cfg.getTrialRemainingMs() + 3_599_999L) / 3_600_000L);
            String uLbl = "Trial " + hrs + "h · Upgrade";
            int uW = sw(uLbl, UI_FONT) + 12;
            if (rx - uW - 4 > tx + 4) {
                rx -= (uW + 4);
                drawMinimalButton(g, rx, 4, uW, 14, uLbl, mouseX, mouseY, true, McTheme.ACCENT_RED_BRIGHT,
                        () -> openExternalUrl("https://pvptempo.com/#pricing"));
            }
        } else if (trialExpired) {
            String uLbl = "Upgrade · $4/mo";
            int uW = sw(uLbl, UI_FONT) + 12;
            if (rx - uW - 4 > tx + 4) {
                rx -= (uW + 4);
                drawMinimalButton(g, rx, 4, uW, 14, uLbl, mouseX, mouseY, true, McTheme.ACCENT_RED_BRIGHT,
                        () -> openExternalUrl("https://pvptempo.com/#pricing"));
            }
        } else {
            String planLabel = PvPReviewClient.getCoachService().getStatusLabel(cfg);
            int planW = sw(planLabel, UI_FONT) + 6;
            if (rx - planW - 4 > tx + 4) {
                rx -= (planW + 4);
                int planColor = hasPro ? McTheme.ACCENT_RED_BRIGHT : McTheme.TEXT_MUTED;
                drawTextLink(g, rx, 4, planW, 14, planLabel, mouseX, mouseY, planColor, McTheme.TEXT_WHITE, () -> {
                    if (needsActivationPrompt()) {
                        openExternalUrl("https://pvptempo.com/#pricing");
                    } else {
                        showSettings = true;
                        updateWidgetVisibility();
                    }
                });
            }
        }

        String latestVer = UpdateChecker.getLatestAvailableVersion();
        if (latestVer != null && !latestVer.isBlank()) {
            String updLbl = "Update v" + latestVer;
            int updW = sw(updLbl, UI_FONT) + 10;
            if (rx - updW - 6 > tx + 4) {
                rx -= (updW + 4);
                drawMinimalButton(g, rx, 4, updW, 14, updLbl, mouseX, mouseY, true, McTheme.GOOD_BLUE,
                        () -> openExternalUrl(UpdateChecker.getDownloadUrl()));
            }
        }

        if (PvPReviewClient.getTracker().isFightActive()) {
            int endW = sw("End", UI_FONT) + 6;
            if (rx - endW - 4 > tx + 4) {
                rx -= (endW + 4);
                drawTextLink(g, rx, 4, endW, 14, "End", mouseX, mouseY, McTheme.TEXT_LIGHT, McTheme.TEXT_WHITE, () -> {
                    PvPReviewClient.getTracker().manualSplitFight(Minecraft.getInstance());
                    refreshMatches(true);
                });
            }
            if (tx + 44 < rx) {
                drawScaledText(g, "● Rec", tx + 4, 8, McTheme.ACCENT_RED_BRIGHT, false, UI_FONT);
            }
        }
    }

    // ==================== LEFT SIDEBAR (MATCH HISTORY) ====================
    private void renderSidebar(GuiGraphics g, int mouseX, int mouseY) {
        g.fill(0, topBarH, sideW, this.height, McTheme.sidebarBg());
        g.fill(sideW - 1, topBarH, sideW, this.height, McTheme.divider());

        int topY = topBarH + 6;
        drawScaledText(g, "Matches", 8, topY, McTheme.TEXT_MUTED, false, SIDE_FONT);

        if (opponentFilter != null) {
            int clearW = 28;
            drawMinimalButton(g, sideW - clearW - 6, topY - 2, clearW, 12, "All", mouseX, mouseY, false, McTheme.GOOD_BLUE, () -> {
                opponentFilter = null;
                refreshMatches(true);
            });
        }

        int listX = 4;
        int listY = topBarH + 18;
        int listW = sideW - 9;
        int listH = this.height - listY - 5;

        int rowH = 24;
        int totalH = displayedMatches.size() * (rowH + 2);
        sidebarMaxScroll = Math.max(0, totalH - listH);
        sidebarScroll = Math.max(0, Math.min(sidebarScroll, sidebarMaxScroll));

        g.enableScissor(0, listY, sideW - 1, this.height - 6);

        if (displayedMatches.isEmpty()) {
            McTheme.drawText(g, font, "No matches yet.", 12, listY + 10, McTheme.TEXT_MUTED, false);
            McTheme.drawText(g, font, "Play a duel to", 12, listY + 24, McTheme.TEXT_DIM, false);
            McTheme.drawText(g, font, "review it here.", 12, listY + 35, McTheme.TEXT_DIM, false);
        } else {
            int y = listY - sidebarScroll;
            for (int i = 0; i < displayedMatches.size(); i++) {
                FightRecord rec = displayedMatches.get(i);
                if (y + rowH >= listY && y <= listY + listH) {
                    boolean selected = selectedMatch != null && rec.id.equals(selectedMatch.id);
                    boolean hovered = !showSettings && mouseX >= listX && mouseX < listX + listW
                            && mouseY >= Math.max(listY, y) && mouseY < Math.min(listY + listH, y + rowH);

                    int cardW = listW - (sidebarMaxScroll > 0 ? 5 : 0);
                    if (selected) {
                        g.fill(listX, y, listX + cardW, y + rowH, 0xFF121216);
                        g.fill(listX, y + 3, listX + 2, y + rowH - 3, McTheme.ACCENT_RED);
                    } else if (hovered) {
                        g.fill(listX, y, listX + cardW, y + rowH, 0xFF0C0C10);
                    }

                    PvPMode mode = rec.mode != null ? rec.mode : PvPMode.DUEL;
                    g.pose().pushMatrix();
                    g.pose().translate(listX + 4, y + 6);
                    g.pose().scale(0.75f, 0.75f);
                    g.renderItem(McTheme.iconForMode(mode), 0, 0);
                    g.pose().popMatrix();

                    String resWord = niceResult(rec.result);
                    int resW = sw(resWord, SIDE_FONT);
                    int rightEdge = listX + cardW - 5;
                    int resCol = rec.result == FightResult.WIN ? McTheme.TEXT_WHITE : McTheme.TEXT_MUTED;
                    drawScaledText(g, resWord, rightEdge - resW, y + 4, resCol, false, SIDE_FONT);

                    String opp = rec.opponentName != null ? rec.opponentName : "Unknown";
                    int nameMax = Math.max(16, (int) (((rightEdge - resW - 3) - (listX + 19)) / SIDE_FONT));
                    drawScaledText(g, McTheme.trimText(font, opp, nameMax),
                            listX + 19, y + 4, selected ? McTheme.TEXT_WHITE : McTheme.TEXT_LIGHT, selected, SIDE_FONT);

                    String subLeft = mode.getDisplayName() + " · " + rec.formattedDuration();
                    String age = rec.result == FightResult.LIVE ? "now" : McTheme.fmtRelativeTime(rec.startedAtEpochMs);
                    int ageW = sw(age, SIDE_FONT);
                    if (hovered && rec.result != FightResult.LIVE) {
                        int dx = rightEdge - 6;
                        int dy = y + 14;
                        boolean delHover = mouseX >= dx - 2 && mouseX < dx + 9 && mouseY >= dy - 1 && mouseY < dy + 9;
                        drawScaledText(g, "x", dx, dy, delHover ? McTheme.REDSTONE : McTheme.TEXT_MUTED, false, SIDE_FONT);
                        FightRecord target = rec;
                        hitBoxes.add(new HitBox(dx - 2, dy - 1, 10, 10, () -> {
                            PvPReviewClient.getStorage().delete(target.id);
                            refreshMatches(true);
                        }));
                    } else {
                        drawScaledText(g, age, rightEdge - ageW, y + 14, McTheme.TEXT_DIM, false, SIDE_FONT);
                    }

                    int subMax = Math.max(16, (int) (((rightEdge - ageW - 4) - (listX + 19)) / SIDE_FONT));
                    drawScaledText(g, McTheme.trimText(font, subLeft, subMax),
                            listX + 19, y + 14, McTheme.TEXT_MUTED, false, SIDE_FONT);

                    int hitTop = Math.max(listY, y);
                    int hitBot = Math.min(listY + listH, y + rowH);
                    if (hitBot > hitTop) {
                        FightRecord target = rec;
                        hitBoxes.add(new HitBox(listX, hitTop, cardW - 16, hitBot - hitTop, () -> {
                            selectedMatch = target;
                            bulletsScroll = 0;
                            dataScroll = 0;
                            chatScroll = 0;
                            reviewError = "";
                            replayPlaying = false;
                            replayTimeMs = 0.0;
                            updateWidgetVisibility();
                            autoRequestReviewIfNeeded();
                        }));
                    }
                }
                y += rowH + 2;
            }
        }
        g.disableScissor();

        if (sidebarMaxScroll > 0) {
            drawScrollbar(g, sideW - 6, listY, listH, sidebarScroll, sidebarMaxScroll);
        }
    }

    // ==================== MAIN AREA ====================
    private void renderMainArea(GuiGraphics g, int mouseX, int mouseY) {
        if (activeTab == ReviewTab.TACTICS) {
            renderTacticsTab(g, mouseX, mouseY);
            return;
        }
        if (activeTab == ReviewTab.DATA
                && (dataSection == ReviewTab.DataSection.OPPONENTS || dataSection == ReviewTab.DataSection.YOUR_STATS)) {
            renderDataTab(g, mouseX, mouseY);
            return;
        }

        if (selectedMatch == null) {
            int cx = contentX + contentW / 2;
            int cy = contentY + contentH / 2 - 26;
            g.drawCenteredString(font, "No matches recorded yet", cx, cy, McTheme.TEXT_WHITE);
            g.drawCenteredString(font, "Finish a duel and press ; to review it.", cx, cy + 15, McTheme.TEXT_MUTED);
            drawMinimalButton(g, cx - 60, cy + 36, 120, 20, "Load Sample Game", mouseX, mouseY, false, McTheme.GOOD_BLUE, () -> {
                FightRecord sample = PvPReviewClient.getStorage().createSampleMatch();
                opponentFilter = null;
                refreshMatches(false);
                selectedMatch = sample;
                dataScroll = 0;
                updateWidgetVisibility();
            });
            return;
        }

        if (selectedMatch.result == FightResult.LIVE) {
            int cx = contentX + contentW / 2;
            int cy = contentY + contentH / 2 - 22;
            g.drawCenteredString(font, "Recording match...", cx, cy, McTheme.REDSTONE);
            g.drawCenteredString(font, "Review unlocks once the match ends.", cx, cy + 15, McTheme.TEXT_LIGHT);
            g.drawCenteredString(font, "Select an older match on the left anytime.", cx, cy + 30, McTheme.TEXT_MUTED);
            return;
        }

        if (activeTab == ReviewTab.OVERVIEW) {
            renderOverviewTab(g, selectedMatch, mouseX, mouseY);
        } else if (activeTab == ReviewTab.REPLAY) {
            renderReplayTab(g, selectedMatch, mouseX, mouseY);
        } else {
            renderDataTab(g, mouseX, mouseY);
        }
    }

    // ==================== TAB 1: OVERVIEW (SIMPLE BLUE/WHITE BULLETS + CHATBOT) ====================
    private void renderOverviewTab(GuiGraphics g, FightRecord fight, int mouseX, int mouseY) {
        selectableLines.clear();
        if (!java.util.Objects.equals(lastSelectionMatchId, fight.id)) {
            lastSelectionMatchId = fight.id;
            clearTextSelection();
        }
        PvPMode mode = fight.mode != null ? fight.mode : PvPMode.DUEL;
        int x = colX;
        int w = colW;

        int viewTop = contentY;
        int viewBottom = footerY;
        int viewH = Math.max(40, viewBottom - viewTop);

        // Pre-measure full page height so scrollChatToBottom & clamping happen BEFORE drawing
        boolean basicPreview = com.pvpreview.coach.GeminiCoachService.TEMP_PREVIEW_BASIC;
        List<String> wellItems = !basicPreview && fight.aiReviewed && !fight.coachWell.isEmpty()
                ? fight.coachWell
                : LocalCoachEngine.analyzeWell(fight);
        List<String> betterItems = !basicPreview && fight.aiReviewed && !fight.coachBetter.isEmpty()
                ? fight.coachBetter
                : LocalCoachEngine.analyzeBetter(fight);

        int gap = 12;
        int halfW = (w - gap) / 2;
        int headerH = 22;
        int colWrapW = Math.max(60, halfW - 24);

        int scaledColWrapW = Math.max(60, (int) (colWrapW / UI_FONT));
        int measuredWell = 10;
        for (String item : wellItems) {
            measuredWell += McTheme.wrapText(font, item, scaledColWrapW).size() * 9 + 5;
        }
        int measuredFix = 10;
        if (!reviewError.isEmpty()) {
            measuredFix += McTheme.wrapText(font, reviewError, scaledColWrapW).size() * 9 + 5;
        }
        for (String item : betterItems) {
            measuredFix += McTheme.wrapText(font, item, scaledColWrapW).size() * 9 + 5;
        }
        // Compact, un-squashed cards showing all advice cleanly as you scroll the whole page
        int cardsH = Math.max(104, headerH + Math.max(measuredWell, measuredFix) + 10);

        List<CoachMessage> activeMessages = getActiveCoachMessages(fight);
        int wrapW = Math.max(80, (int) ((w - 18) / UI_FONT));
        List<List<FormattedCharSequence>> wrappedMessages = new ArrayList<>();
        int chatBlockH = 18;
        if (needsActivationPrompt()) {
            chatBlockH += 64;
        } else if (activeMessages.isEmpty() && !chatLoading) {
            chatBlockH += 42;
        } else {
            for (CoachMessage msg : activeMessages) {
                List<FormattedCharSequence> wrapped = new ArrayList<>();
                for (String rl : msg.text.split("\n")) {
                    if (rl.isEmpty()) wrapped.add(FormattedCharSequence.EMPTY);
                    else wrapped.addAll(McTheme.wrapText(font, rl, wrapW - 6));
                }
                wrappedMessages.add(wrapped);
                chatBlockH += (11 + wrapped.size() * 9) + 8;
            }
            if (chatLoading) chatBlockH += 20;
        }

        int visualHeroH = 38 + 8 + 56 + 10; // 4 stat tiles + interactive mini HP timeline
        int focusBarH = needsActivationPrompt() ? 0 : 26;
        int totalPageH = 16 + 38 + visualHeroH + focusBarH + cardsH + 18 + chatBlockH + 20;
        bulletsMaxScroll = Math.max(0, totalPageH - viewH);
        if (scrollChatToBottom) {
            bulletsScroll = bulletsMaxScroll;
            scrollChatToBottom = false;
        }
        bulletsScroll = Math.max(0, Math.min(bulletsScroll, bulletsMaxScroll));
        chatMaxScroll = 0;
        chatScroll = 0;

        g.enableScissor(contentX, viewTop, this.width, viewBottom);
        int y = viewTop + 10 - bulletsScroll;

        // Clean match title row (responsive truncation so title never overlaps right links)
        String aiLbl = reviewLoading ? "Thinking..." : (fight.aiReviewed ? "Refresh" : "Ask AI");
        int aiW = McTheme.textWidth(font, aiLbl) + 8;
        boolean isCopied = System.currentTimeMillis() < copiedUntilMs;
        String copyLbl = isCopied ? "Copied" : "Copy";
        int copyW = McTheme.textWidth(font, copyLbl) + 8;
        boolean isPngSaved = System.currentTimeMillis() < pngSavedUntilMs;
        String pngLbl = isPngSaved ? "Saved PNG" : "PNG";
        int pngW = McTheme.textWidth(font, pngLbl) + 8;
        int rightActionsW = aiW + copyW + pngW + 18;

        g.renderItem(McTheme.iconForMode(mode), x, y + 1);
        String resWord = niceResult(fight.result);
        int maxTitleW = Math.max(40, w - 28 - rightActionsW - McTheme.textWidth(font, resWord) - 10);
        String oppTitle = McTheme.trimText(font, "vs " + fight.opponentName, maxTitleW);
        McTheme.drawText(g, font, oppTitle, x + 23, y + 1, McTheme.TEXT_WHITE, true);

        int resCol = fight.result == FightResult.WIN ? McTheme.TEXT_WHITE : McTheme.TEXT_MUTED;
        int resX = x + 23 + McTheme.textWidth(font, oppTitle) + 8;
        McTheme.drawText(g, font, resWord, resX, y + 1, resCol, true);

        H2HStats h2h = computeH2H(fight.opponentName);
        if (h2h != null && h2h.total >= 2) {
            String h2hLbl = "H2H " + h2h.wins + "-" + h2h.losses;
            int h2hX = resX + McTheme.textWidth(font, resWord) + 8;
            int h2hW = McTheme.textWidth(font, h2hLbl) + 8;
            if (h2hX + h2hW < x + w - rightActionsW - 6) {
                int h2hCol = h2h.wins > h2h.losses ? 0xFF4ADE80 : (h2h.losses > h2h.wins ? 0xFFF87171 : McTheme.TEXT_MUTED);
                McTheme.drawText(g, font, h2hLbl, h2hX, y + 1, h2hCol, false);
                final String rivalName = fight.opponentName;
                hitBoxes.add(new HitBox(h2hX, Math.max(viewTop, y), h2hW, 11, () -> {
                    opponentFilter = rivalName.equalsIgnoreCase(opponentFilter) ? null : rivalName;
                    refreshMatches(true);
                }));
            }
        }

        // Mode (clickable to adjust) + Duration + Age
        String modeLabel = mode.getDisplayName();
        int modeW = McTheme.textWidth(font, modeLabel);
        McTheme.drawText(g, font, modeLabel, x + 23, y + 12, McTheme.TEXT_LIGHT, false);
        hitBoxes.add(new HitBox(x + 23, Math.max(viewTop, y + 11), modeW + 4, 11, () -> {
            PvPMode[] modes = PvPMode.values();
            fight.mode = modes[(mode.ordinal() + 1) % modes.length];
            fight.localCoachNotes = LocalCoachEngine.analyze(fight);
            PvPReviewClient.getStorage().save(fight);
        }));
        String metaTail = " · " + fight.formattedDuration() + " · " + McTheme.fmtRelativeTime(fight.startedAtEpochMs);
        McTheme.drawText(g, font, McTheme.trimText(font, metaTail, Math.max(20, w - 26 - modeW)),
                x + 23 + modeW, y + 12, McTheme.TEXT_MUTED, false);

        // Right action: clean borderless PNG + Copy + Ask AI / Refresh
        drawTextLink(g, x + w - aiW, y + 1, aiW, 16, aiLbl, mouseX, mouseY,
                McTheme.ACCENT_RED_BRIGHT, McTheme.TEXT_WHITE, () -> {
                    if (!reviewLoading) triggerAiMatchReview(fight);
                });

        drawTextLink(g, x + w - aiW - copyW - 6, y + 1, copyW, 16, copyLbl, mouseX, mouseY,
                isCopied ? McTheme.TEXT_WHITE : McTheme.TEXT_MUTED, McTheme.TEXT_WHITE, () -> {
                    copyMatchSummary(fight);
                    copiedUntilMs = System.currentTimeMillis() + 2000L;
                });

        drawTextLink(g, x + w - aiW - copyW - pngW - 12, y + 1, pngW, 16, pngLbl, mouseX, mouseY,
                isPngSaved ? McTheme.TEXT_WHITE : McTheme.TEXT_MUTED, McTheme.TEXT_WHITE, () -> {
                    pngSavedUntilMs = System.currentTimeMillis() + 2600L;
                    java.nio.file.Path gameDir = Minecraft.getInstance().gameDirectory.toPath();
                    ModConfig c = PvPReviewClient.getConfig();
                    String exportDir = c != null ? c.pngExportDir : "screenshots";
                    java.util.concurrent.CompletableFuture.runAsync(() -> {
                        try {
                            MatchCardExporter.exportPng(fight, gameDir, exportDir);
                        } catch (Exception ignored) {
                        }
                    });
                });

        // Tiny stat line right under the title + Chess.com-style Accuracy & Move Badges
        com.pvpreview.tracker.MoveAnnotator.MatchSummary gradeSum = com.pvpreview.tracker.MoveAnnotator.summarize(fight);
        int badgesRightX = x + w;
        if (gradeSum.accuracyPct() > 0) {
            int bx = badgesRightX;
            int[][] badgePairs = {
                {gradeSum.blunder(), com.pvpreview.tracker.MoveAnnotator.Grade.BLUNDER.color},
                {gradeSum.mistake(), com.pvpreview.tracker.MoveAnnotator.Grade.MISTAKE.color},
                {gradeSum.great(), com.pvpreview.tracker.MoveAnnotator.Grade.GREAT.color},
                {gradeSum.brilliant(), com.pvpreview.tracker.MoveAnnotator.Grade.BRILLIANT.color},
            };
            String[] badgeGlyphs = {"??", "?", "!", "!!"};
            for (int bi = 0; bi < badgePairs.length; bi++) {
                int cnt = badgePairs[bi][0];
                if (cnt <= 0) continue;
                int col = badgePairs[bi][1];
                String txt = badgeGlyphs[bi] + " " + cnt;
                int tw = McTheme.textWidth(font, txt) + 6;
                bx -= tw + 3;
                g.fill(bx, y + 21, bx + tw, y + 32, (col & 0x00FFFFFF) | 0x26000000);
                g.renderOutline(bx, y + 21, tw, 11, (col & 0x00FFFFFF) | 0x88000000);
                McTheme.drawText(g, font, txt, bx + 3, y + 23, col, true);
            }
            String accTxt = gradeSum.accuracyPct() + "% Acc";
            int accW = McTheme.textWidth(font, accTxt) + 8;
            bx -= accW + 4;
            int accCol = gradeSum.accuracyPct() >= 82 ? 0xFF26C2A3 : (gradeSum.accuracyPct() >= 65 ? McTheme.TEXT_WHITE : 0xFFE6912C);
            g.fill(bx, y + 21, bx + accW, y + 32, 0xFF14141B);
            g.renderOutline(bx, y + 21, accW, 11, (accCol & 0x00FFFFFF) | 0x77000000);
            McTheme.drawText(g, font, accTxt, bx + 4, y + 23, accCol, true);
            badgesRightX = bx - 8;
        }
        String quickLine = buildQuickStatLine(fight);
        int maxQuickW = Math.max(40, badgesRightX - (x + 23));
        McTheme.drawText(g, font, McTheme.trimText(font, quickLine, maxQuickW), x + 23, y + 23, McTheme.TEXT_DIM, false);

        y += 38;
        g.fill(x, y, x + w, y + 1, McTheme.DIVIDER);
        y += 10;

        // ==================== VISUAL FIGHT STORY (HERO) ====================
        // Shown to ALL users (including free/expired) as an instant post-fight teaser!
        FightMetrics fm = fight.metrics != null ? fight.metrics : new FightMetrics();
        int tileGap = 6;
        int tileW = (w - tileGap * 3) / 4;
        int tileH = 38;

        String hitVal = McTheme.fmtPct(fm.hitConfirmRatePct);
        int hitDen = fm.confirmedHits + fm.confirmedMisses;
        String hitSub = hitDen > 0 ? (fm.confirmedHits + "/" + hitDen + " hits") : "—";

        String tradeVal = (fm.exchangesWon + fm.exchangesLost) > 0
                ? (fm.exchangesWon + "W - " + fm.exchangesLost + "L")
                : (fm.longestComboDealt > 0 ? fm.longestComboDealt + "-hit" : "—");
        String tradeSub = fm.longestComboDealt > 0 ? (fm.longestComboDealt + "-hit best") : "exchanges";

        String kitLbl;
        String kitVal;
        String kitSub;
        if (mode == PvPMode.SPEARMACE || mode == PvPMode.MACE) {
            if (fm.stunSlamAttempts > 0) {
                kitLbl = "STUN SLAMS";
                kitVal = fm.stunSlamsLanded + "/" + fm.stunSlamAttempts;
            } else {
                kitLbl = "MACE HITS";
                kitVal = String.valueOf(fm.maceSmashConfirmed);
            }
            kitSub = fm.avgAxeToMaceSwapMs != null ? (Math.round(fm.avgAxeToMaceSwapMs) + "ms swap") : "mace kit";
        } else if (mode == PvPMode.CART_HT || mode == PvPMode.CART_LT) {
            kitLbl = "CARTS";
            kitVal = fm.tntCartsDetonated + "/" + fm.tntCartsPlaced;
            kitSub = fm.tntCartsPlaced > 0 ? "detonated" : "cart kit";
        } else if (mode == PvPMode.NETHPOT || mode == PvPMode.DIAPOT) {
            kitLbl = "POTS";
            kitVal = String.valueOf(fm.potionsThrown);
            kitSub = fm.panicPots + " panic";
        } else if (mode == PvPMode.CRYSTAL) {
            kitLbl = "CRYSTALS";
            kitVal = fm.crystalsDetonated + " pop";
            kitSub = fm.crystalsPlaced + " placed";
        } else {
            kitLbl = "W-TAP";
            kitVal = McTheme.fmtPct(fm.sprintResetRatePct);
            kitSub = fm.critHits + " crits";
        }

        String dmgLbl = "AVG REACH";
        String dmgVal = fm.avgAttackDistance != null ? String.format(Locale.ROOT, "%.2fb", fm.avgAttackDistance) : "—";
        String dmgSub = fm.idealRangePct != null ? String.format(Locale.ROOT, "%.0f%% ideal", fm.idealRangePct) : "hit distance";
        int dmgCol = McTheme.TEXT_WHITE;
        boolean reliableOppDmg = fm.totalDamageDealt != null && fm.totalDamageTaken != null
                && (fm.confirmedHits <= 3 || fm.totalDamageDealt >= 4.0);
        if (reliableOppDmg) {
            dmgLbl = "DMG EDGE";
            double diff = fm.totalDamageDealt - fm.totalDamageTaken;
            dmgVal = String.format(Locale.ROOT, "%+.1f", diff);
            dmgCol = diff > 0.5 ? 0xFF4ADE80 : (diff < -0.5 ? 0xFFF87171 : McTheme.TEXT_WHITE);
            dmgSub = fm.avgAttackDistance != null
                    ? String.format(Locale.ROOT, "%.2fb reach", fm.avgAttackDistance)
                    : "dmg edge";
        }

        renderOverviewStatTile(g, x, y, tileW, tileH, "HIT RATE", hitVal, hitSub, McTheme.TEXT_WHITE);
        renderOverviewStatTile(g, x + (tileW + tileGap), y, tileW, tileH, "TRADES", tradeVal, tradeSub, McTheme.TEXT_WHITE);
        renderOverviewStatTile(g, x + (tileW + tileGap) * 2, y, tileW, tileH, kitLbl, kitVal, kitSub, McTheme.TEXT_WHITE);
        renderOverviewStatTile(g, x + (tileW + tileGap) * 3, y, tileW, tileH, dmgLbl, dmgVal, dmgSub, dmgCol);
        y += tileH + 8;

        // Interactive Mini Fight Timeline + 1-Click Replay Jump
        int tlH = 56;
        McTheme.drawInsetSlot(g, x, y, w, tlH, 0xFF0C0C10);
        drawScaledText(g, "FIGHT TIMELINE", x + 8, y + 5, McTheme.TEXT_DIM, false, 0.78f);
        String watchLbl = needsActivationPrompt() ? "Preview Replay →" : "Watch Replay →";
        int watchW = McTheme.textWidth(font, watchLbl) + 12;
        drawMinimalButton(g, x + w - watchW - 6, y + 3, watchW, 13, watchLbl, mouseX, mouseY, false, McTheme.TEXT_WHITE, () -> {
            activeTab = ReviewTab.REPLAY;
            pendingReplaySeekMs = 0.0;
            updateWidgetVisibility();
        });
        int legX = x + w - watchW - 92;
        if (legX > x + 90) {
            g.fill(legX, y + 7, legX + 4, y + 11, 0xFFFFFFFF);
            drawScaledText(g, "You", legX + 7, y + 5, McTheme.TEXT_MUTED, false, 0.78f);
            g.fill(legX + 34, y + 7, legX + 38, y + 11, 0xFFE5192B);
            drawScaledText(g, "Enemy", legX + 41, y + 5, McTheme.TEXT_MUTED, false, 0.78f);
        }

        int gx = x + 8;
        int gy = y + 19;
        int gw = w - 16;
        int gh = 31;
        renderHpGraph(g, fight.hpSamples, gx, gy, gw, gh);
        long tlMaxMs = Math.max(1L, fight.durationMs);
        List<ReplayKeyMoment> miniKms = extractReplayKeyMoments(fight, tlMaxMs);
        for (ReplayKeyMoment km : miniKms) {
            int kx = gx + (int) Math.round((gw - 2) * Math.min(1.0, Math.max(0.0, km.relMs() / (double) tlMaxMs)));
            g.fill(kx, gy, kx + 1, gy + gh, (km.color() & 0x00FFFFFF) | 0xAA000000);
        }
        int tlClickX = mouseX;
        int tlHitTop = Math.max(viewTop, gy);
        int tlHitBot = Math.min(viewBottom, gy + gh);
        if (tlHitBot > tlHitTop) {
            hitBoxes.add(new HitBox(gx, tlHitTop, gw, tlHitBot - tlHitTop, () -> {
                double frac = Math.max(0.0, Math.min(1.0, (tlClickX - gx) / (double) Math.max(1, gw)));
                activeTab = ReviewTab.REPLAY;
                pendingReplaySeekMs = frac * tlMaxMs;
                updateWidgetVisibility();
            }));
        }
        y += tlH + 10;

        if (needsActivationPrompt()) {
            ModConfig cfg = PvPReviewClient.getConfig();
            boolean expired = cfg != null && cfg.isTrialExpired();
            int mistakeCount = 0;
            if (fight.events != null) {
                for (CombatEvent ev : fight.events) {
                    if (isMistakeEvent(ev)) mistakeCount++;
                }
            }
            int keyCount = miniKms.size() + mistakeCount;
            String head = keyCount > 0
                    ? (keyCount + " key moments & mistakes detected in this fight")
                    : (expired ? "Tempo Pro — Trial Ended" : "Unlock Full Match Breakdown");
            int cardH = 104;
            McTheme.drawInsetSlot(g, x, y, w, cardH, McTheme.cardBg());
            g.fill(x + 1, y + 1, x + 4, y + cardH - 1, McTheme.accent());
            McTheme.drawText(g, font, McTheme.trimText(font, head, w - 28),
                    x + 14, y + 11, McTheme.TEXT_WHITE, true);
            String l1 = expired
                    ? buildTrialEndedLine(cfg)
                    : "Unlock full match breakdowns, POV Replays, Fight Focus & all 6 Pro kill effects ($4/mo).";
            String l2 = "Your stat tiles, fight timeline, Data tab & Discord cosmetics stay free.";
            McTheme.drawText(g, font, McTheme.trimText(font, l1, w - 28), x + 14, y + 27, McTheme.TEXT_LIGHT, false);
            McTheme.drawText(g, font, McTheme.trimText(font, l2, w - 28), x + 14, y + 40, McTheme.TEXT_MUTED, false);

            int btnY = y + 62;
            if (!expired) {
                int trialW = 126;
                drawMinimalButton(g, x + 14, btnY, trialW, 20, trialLoading ? "Activating..." : "Start 3-Day Free Trial",
                        mouseX, mouseY, true, McTheme.GOOD_BLUE, () -> {
                            if (!trialLoading) activateFreeTrial();
                        });
                int proW = 116;
                drawMinimalButton(g, x + 14 + trialW + 8, btnY, proW, 20, "Get Pro ($4/mo)",
                        mouseX, mouseY, false, McTheme.TEXT_WHITE, () -> openExternalUrl("https://pvptempo.com/#pricing"));
                drawMinimalButton(g, x + 14 + trialW + 8 + proW + 8, btnY, 82, 20, "Sync Account",
                        mouseX, mouseY, false, McTheme.TEXT_MUTED, () -> {
                            PvPReviewClient.getCoachService().refreshUsageAsync(PvPReviewClient.getConfig());
                            TempoCosmeticsManager.refreshAsync(PvPReviewClient.getConfig());
                        });
            } else {
                int proW = 136;
                drawMinimalButton(g, x + 14, btnY, proW, 20, "Get Tempo Pro ($4/mo)",
                        mouseX, mouseY, true, McTheme.GOOD_BLUE, () -> openExternalUrl("https://pvptempo.com/#pricing"));
                drawMinimalButton(g, x + 14 + proW + 8, btnY, 86, 20, "Sync Account",
                        mouseX, mouseY, false, McTheme.TEXT_LIGHT, () -> {
                            PvPReviewClient.getCoachService().refreshUsageAsync(PvPReviewClient.getConfig());
                            TempoCosmeticsManager.refreshAsync(PvPReviewClient.getConfig());
                        });
            }
            if (!trialStatusMsg.isEmpty()) {
                McTheme.drawText(g, font, McTheme.trimText(font, trialStatusMsg, w - 28), x + 14, btnY + 24, McTheme.REDSTONE, false);
            }
            g.disableScissor();
            return;
        }

        // Compact Fight Focus selector (only shown when AI Coach is active)
        if (!needsActivationPrompt()) {
            ModConfig focusCfg = PvPReviewClient.getConfig();
            String focusId = (focusCfg != null && focusCfg.activeTrainingTactic != null) ? focusCfg.activeTrainingTactic : "";
            com.pvpreview.tactics.TacticCatalog.Tactic focusT = com.pvpreview.tactics.TacticCatalog.byId(focusId);
            McTheme.drawInsetSlot(g, x, y, w, 20, focusT != null ? 0xFF161116 : 0xFF0E0E12);
            if (focusT != null) {
                g.fill(x + 1, y + 1, x + 3, y + 19, McTheme.accent());
            }
            String focusLbl = focusT != null ? ("Fight Focus: " + focusT.name()) : "Fight Focus: All Mechanics";
            McTheme.drawText(g, font, focusLbl, x + 8, y + 6, focusT != null ? McTheme.TEXT_WHITE : McTheme.TEXT_LIGHT, false);
            int rightCtrlX = x + w - 6;
            if (focusT != null) {
                int clrW = McTheme.textWidth(font, "Clear") + 6;
                rightCtrlX -= clrW;
                drawTextLink(g, rightCtrlX, y + 2, clrW, 16, "Clear", mouseX, mouseY, McTheme.TEXT_MUTED, McTheme.ACCENT_RED_BRIGHT, () -> {
                    if (focusCfg != null) {
                        focusCfg.activeTrainingTactic = "";
                        focusCfg.save();
                        com.pvpreview.tactics.TacticCatalog.resetStreak();
                    }
                });
                rightCtrlX -= 4;
            }
            String pickLbl = focusT != null ? "Change" : "Choose Tech";
            int pickW = Math.max(52, McTheme.textWidth(font, pickLbl) + 14);
            rightCtrlX -= pickW;
            drawMinimalButton(g, rightCtrlX, y + 2, pickW, 16, pickLbl, mouseX, mouseY, focusT != null,
                    focusT != null ? McTheme.ACCENT_RED_BRIGHT : McTheme.TEXT_WHITE, () -> {
                        if (focusCfg == null) return;
                        var list = com.pvpreview.tactics.TacticCatalog.ALL;
                        if (list.isEmpty()) return;
                        int nextIdx = 0;
                        if (focusT != null) {
                            for (int ti = 0; ti < list.size(); ti++) {
                                if (list.get(ti).id().equals(focusT.id())) {
                                    nextIdx = (ti + 1) % (list.size() + 1);
                                    break;
                                }
                            }
                        }
                        focusCfg.activeTrainingTactic = nextIdx >= list.size() ? "" : list.get(nextIdx).id();
                        focusCfg.save();
                        com.pvpreview.tactics.TacticCatalog.resetStreak();
                    });
            y += 26;
        }

        // Full-height side-by-side cards: "What went well" (left) | "What to improve" (right)
        int leftX = x;
        int rightX = x + halfW + gap;
        bulletsY = y;
        bulletsH = cardsH;

        McTheme.drawInsetSlot(g, leftX, bulletsY, halfW, bulletsH, 0xFF101014);
        g.fill(leftX + 1, bulletsY + 1, leftX + halfW - 1, bulletsY + 2, McTheme.TEXT_WHITE);
        McTheme.drawText(g, font, "What went well", leftX + 10, bulletsY + 7, McTheme.TEXT_WHITE, true);
        if (!fight.aiReviewed && !reviewLoading && halfW > 140) {
            String srcTag = "Local";
            McTheme.drawText(g, font, srcTag, leftX + halfW - McTheme.textWidth(font, srcTag) - 8, bulletsY + 7, McTheme.TEXT_DIM, false);
        }
        g.fill(leftX + 8, bulletsY + 20, leftX + halfW - 8, bulletsY + 21, McTheme.DIVIDER);

        McTheme.drawInsetSlot(g, rightX, bulletsY, halfW, bulletsH, 0xFF0C0C0F);
        g.fill(rightX + 1, bulletsY + 1, rightX + halfW - 1, bulletsY + 2, 0xFF52525E);
        McTheme.drawText(g, font, "What to improve", rightX + 10, bulletsY + 7, McTheme.TEXT_LIGHT, true);
        if (!fight.aiReviewed && !reviewLoading && halfW > 140) {
            String srcTag = "Local";
            McTheme.drawText(g, font, srcTag, rightX + halfW - McTheme.textWidth(font, srcTag) - 8, bulletsY + 7, McTheme.TEXT_DIM, false);
        }
        g.fill(rightX + 8, bulletsY + 20, rightX + halfW - 8, bulletsY + 21, McTheme.DIVIDER);

        int wellY = bulletsY + headerH + 5;
        if (reviewLoading) {
            int dots = (int) ((System.currentTimeMillis() / 350L) % 4);
            drawScaledText(g, "Reviewing match" + ".".repeat(dots), leftX + 10, wellY, McTheme.TEXT_MUTED, false, UI_FONT);
        } else {
            for (String item : wellItems) {
                drawScaledText(g, "+", leftX + 10, wellY, McTheme.TEXT_WHITE, false, UI_FONT);
                wellY = drawSelectableWrappedLines(g, item, leftX + 17, wellY, scaledColWrapW, McTheme.TEXT_WHITE, 1);
                wellY += 5;
            }
        }

        int fixY = bulletsY + headerH + 5;
        if (reviewLoading) {
            drawScaledText(g, "Analyzing trades...", rightX + 10, fixY, McTheme.TEXT_DIM, false, UI_FONT);
        } else {
            if (!reviewError.isEmpty()) {
                fixY = drawSelectableWrappedLines(g, reviewError, rightX + 10, fixY, scaledColWrapW, McTheme.TEXT_LIGHT, 2);
                fixY += 5;
            }
            for (String item : betterItems) {
                drawScaledText(g, "-", rightX + 10, fixY, McTheme.TEXT_MUTED, false, UI_FONT);
                fixY = drawSelectableWrappedLines(g, item, rightX + 17, fixY, scaledColWrapW, McTheme.TEXT_LIGHT, 2);
                fixY += 5;
            }
        }

        // Divider + Coach section below cards (scrolls naturally with the whole page)
        int chatSectionY = bulletsY + bulletsH + 10;
        g.fill(x, chatSectionY, x + w, chatSectionY + 1, McTheme.DIVIDER);
        chatSectionY += 10;

        if (needsActivationPrompt()) {
            ModConfig cfg = PvPReviewClient.getConfig();
            boolean expired = cfg.isTrialExpired();
            McTheme.drawText(g, font, expired ? "AI Coach — Trial Ended" : "AI Coach — 3-Day Free Trial",
                    x, chatSectionY + 1, McTheme.TEXT_WHITE, true);
            String desc = expired
                    ? "Your 3-day free trial ended. Get Pro at pvptempo.com (auto-unlocks by username)."
                    : "Start your 3-day free trial or get Pro at pvptempo.com (auto-unlocks by username).";
            McTheme.drawText(g, font, McTheme.trimText(font, desc, w), x, chatSectionY + 15, McTheme.TEXT_MUTED, false);

            int btnY = chatSectionY + 32;
            if (!expired) {
                int trialW = 118;
                drawMinimalButton(g, x, btnY, trialW, 20, trialLoading ? "Activating..." : "Start 3-Day Free Trial",
                        mouseX, mouseY, true, McTheme.GOOD_BLUE, () -> {
                            if (!trialLoading) activateFreeTrial();
                        });
                drawMinimalButton(g, x + trialW + 8, btnY, 108, 20, "Get Pro ($4/mo)",
                        mouseX, mouseY, false, McTheme.TEXT_LIGHT, () -> openExternalUrl("https://pvptempo.com/#pricing"));
            } else {
                int proW = 132;
                drawMinimalButton(g, x, btnY, proW, 20, "Get Pro ($4/mo)",
                        mouseX, mouseY, true, McTheme.GOOD_BLUE, () -> openExternalUrl("https://pvptempo.com/#pricing"));
                drawMinimalButton(g, x + proW + 8, btnY, 88, 20, "Sync Account",
                        mouseX, mouseY, false, McTheme.TEXT_LIGHT, () -> {
                            PvPReviewClient.getCoachService().refreshUsageAsync(PvPReviewClient.getConfig());
                            TempoCosmeticsManager.refreshAsync(PvPReviewClient.getConfig());
                        });
            }
            if (!trialStatusMsg.isEmpty()) {
                McTheme.drawText(g, font, McTheme.trimText(font, trialStatusMsg, w), x, btnY + 26, McTheme.REDSTONE, false);
            }
            g.disableScissor();
            if (bulletsMaxScroll > 0) {
                drawScrollbar(g, this.width - 8, viewTop + 4, viewH - 8, bulletsScroll, bulletsMaxScroll);
            }
            return;
        }

        McTheme.drawText(g, font, "Coach", x, chatSectionY + 1, McTheme.TEXT_MUTED, false);
        int noteX = x + McTheme.textWidth(font, "Coach") + 8;
        String aiNote = chatLoading
                ? "Answering" + ".".repeat((int) ((System.currentTimeMillis() / 350L) % 4))
                : "Beta · pvptempo.com/terms";
        int clearW = activeMessages.isEmpty() ? 0 : McTheme.textWidth(font, "Clear") + 8;
        if (noteX + 60 < x + w - clearW - 6) {
            McTheme.drawText(g, font, McTheme.trimText(font, aiNote, (x + w - clearW - 6) - noteX), noteX, chatSectionY + 1,
                    chatLoading ? McTheme.TEXT_WHITE : McTheme.TEXT_DIM, false);
        }
        if (!activeMessages.isEmpty()) {
            drawTextLink(g, x + w - clearW, chatSectionY - 2, clearW, 14, "Clear", mouseX, mouseY,
                    McTheme.TEXT_DIM, McTheme.ACCENT_RED_BRIGHT, () -> {
                        fight.coachMessages.clear();
                        PvPReviewClient.getStorage().save(fight);
                        bulletsScroll = 0;
                    });
        }
        int cy = chatSectionY + 18;

        if (activeMessages.isEmpty() && !chatLoading) {
            int vsCount = PvPReviewClient.getStorage() != null
                    ? PvPReviewClient.getStorage().countMatchesVsOpponent(fight.opponentName)
                    : 0;
            boolean hasScout = vsCount >= 2 && fight.opponentName != null && !fight.opponentName.isBlank();
            String[] baseQ = suggestedQuestionsForMode(mode, false);
            String[] suggestions = hasScout
                    ? new String[]{baseQ[0], "Session report", "Scout " + fight.opponentName}
                    : new String[]{baseQ[0], "Session report", baseQ[2]};
            Runnable[] actions = new Runnable[]{
                    () -> {
                        if (coachInput != null) {
                            coachInput.setValue(baseQ[0]);
                            sendChatQuestion();
                        }
                    },
                    () -> triggerSessionReport(fight),
                    hasScout
                            ? () -> triggerOpponentScout(fight, vsCount)
                            : () -> {
                                if (coachInput != null) {
                                    coachInput.setValue(baseQ[2]);
                                    sendChatQuestion();
                                }
                            }
            };
            int chipGap = 5;
            boolean rowLayout = w >= 250;
            if (rowLayout) {
                int cols = suggestions.length;
                int cardW = (w - chipGap * (cols - 1)) / cols;
                int cardH = 18;
                for (int i = 0; i < cols; i++) {
                    String q = suggestions[i];
                    int cx = x + i * (cardW + chipGap);
                    boolean hov = mouseX >= cx && mouseX < cx + cardW && mouseY >= cy && mouseY < cy + cardH;
                    int bg = McTheme.isEssential()
                            ? (hov ? 0xFF2F2F2F : 0xFF242424)
                            : (McTheme.isModern()
                                ? (hov ? 0xAA1F263B : 0x7A131826)
                                : (hov ? 0xFF18181F : 0xFF0E0E12));
                    int bdr = hov ? McTheme.accent() : McTheme.cardBorder();
                    int rad = McTheme.isModern() ? 1 : 0;
                    g.fill(cx + rad, cy, cx + cardW - rad, cy + cardH, bg);
                    if (rad > 0) g.fill(cx, cy + rad, cx + cardW, cy + cardH - rad, bg);
                    g.renderOutline(cx, cy, cardW, cardH, bdr);
                    int arrowCol = hov ? McTheme.accent() : McTheme.TEXT_DIM;
                    drawScaledText(g, "›", cx + 6, cy + 5, arrowCol, false, UI_FONT);
                    String trimmed = McTheme.trimText(font, q, Math.max(20, (int) ((cardW - 18) / UI_FONT)));
                    drawScaledText(g, trimmed, cx + 13, cy + 5, hov ? McTheme.TEXT_WHITE : McTheme.TEXT_LIGHT, false, UI_FONT);
                    hitBoxes.add(new HitBox(cx, cy, cardW, cardH, actions[i]));
                }
            } else {
                int sy = cy;
                int cardH = 16;
                for (int i = 0; i < suggestions.length; i++) {
                    String q = suggestions[i];
                    boolean hov = mouseX >= x && mouseX < x + w && mouseY >= sy && mouseY < sy + cardH;
                    int bg = McTheme.isEssential()
                            ? (hov ? 0xFF2F2F2F : 0xFF242424)
                            : (McTheme.isModern()
                                ? (hov ? 0xAA1F263B : 0x7A131826)
                                : (hov ? 0xFF18181F : 0xFF0E0E12));
                    int bdr = hov ? McTheme.accent() : McTheme.cardBorder();
                    g.fill(x, sy, x + w, sy + cardH, bg);
                    g.renderOutline(x, sy, w, cardH, bdr);
                    drawScaledText(g, "›", x + 6, sy + 4, hov ? McTheme.accent() : McTheme.TEXT_DIM, false, UI_FONT);
                    String trimmed = McTheme.trimText(font, q, Math.max(20, (int) ((w - 18) / UI_FONT)));
                    drawScaledText(g, trimmed, x + 13, sy + 4, hov ? McTheme.TEXT_WHITE : McTheme.TEXT_LIGHT, false, UI_FONT);
                    hitBoxes.add(new HitBox(x, sy, w, cardH, actions[i]));
                    sy += cardH + 3;
                }
            }
        } else {
            for (int i = 0; i < activeMessages.size(); i++) {
                CoachMessage msg = activeMessages.get(i);
                List<FormattedCharSequence> wrapped = wrappedMessages.get(i);
                boolean isUser = "user".equals(msg.role);
                boolean isErr = "system".equals(msg.role);
                String speaker = isUser
                        ? ((sessionChatMode && msg.matchContext != null && !msg.matchContext.isBlank())
                            ? "You · " + msg.matchContext : "You")
                        : (isErr ? "Notice" : "Coach");
                int barCol = isUser ? McTheme.TEXT_MUTED : (isErr ? McTheme.REDSTONE : McTheme.TEXT_WHITE);

                int blockH = 11 + wrapped.size() * 9;
                g.fill(x, cy + 1, x + 2, cy + blockH - 1, barCol);
                drawScaledText(g, speaker, x + 7, cy, barCol, false, UI_FONT);

                int ly = cy + 9;
                int bodyCol = isErr ? McTheme.REDSTONE : (isUser ? McTheme.TEXT_LIGHT : McTheme.TEXT_WHITE);
                ly = drawSelectableWrappedLines(g, msg.text != null ? msg.text : "", x + 7, ly, Math.max(40, (int) ((w - 14) / UI_FONT)), bodyCol, 100 + i);
                cy += blockH + 8;
            }

            if (chatLoading) {
                int dots = (int) ((System.currentTimeMillis() / 350L) % 4);
                g.fill(x, cy + 1, x + 2, cy + 14, McTheme.TEXT_WHITE);
                McTheme.drawText(g, font, "Coach is answering" + ".".repeat(dots), x + 8, cy + 2, McTheme.TEXT_WHITE, false);
            }
        }
        g.disableScissor();

        if (hasTextSelection() && !selectableLines.isEmpty()) {
            int[] range = getNormalizedSelectionRange();
            int firstIdx = Math.max(0, Math.min(selectableLines.size() - 1, range[0]));
            SelectableLine anchorLine = selectableLines.get(firstIdx);
            boolean flashed = System.currentTimeMillis() < copiedSelFlashMs;
            String selCopyLbl = flashed ? "Copied!" : "Copy";
            int cw = McTheme.textWidth(font, selCopyLbl) + 12;
            int cx = Math.min(contentX + contentW - cw - 12, Math.max(contentX + 6, anchorLine.x()));
            int cyBtn = Math.max(viewTop + 4, anchorLine.y() - 18);
            drawMinimalButton(g, cx, cyBtn, cw, 15, selCopyLbl, mouseX, mouseY, true, McTheme.accent(), this::copySelectedText);
        }

        if (bulletsMaxScroll > 0) {
            drawScrollbar(g, this.width - 8, viewTop + 4, viewH - 8, bulletsScroll, bulletsMaxScroll);
        }

        // Bottom footer bar
        g.fill(contentX, footerY, this.width, this.height, (McTheme.isModern() || McTheme.isEssential()) ? McTheme.topBarBg() : 0xFF040405);
        g.fill(contentX, footerY, this.width, footerY + 1, McTheme.divider());
        int inW = Math.max(120, colW - 64);
        boolean inFocused = coachInput != null && coachInput.isFocused();
        if (McTheme.isEssential()) {
            g.fill(colX, footerY + 11, colX + inW, footerY + 31, 0xFF141414);
            g.renderOutline(colX, footerY + 11, inW, 20, inFocused ? McTheme.accent() : 0xFF333333);
        } else if (McTheme.isModern()) {
            McTheme.drawCleanCard(g, colX, footerY + 11, inW, 20, 0xCC0D0D0F, inFocused ? 0x44FFFFFF : 0x1EFFFFFF);
        } else {
            g.fill(colX, footerY + 11, colX + inW, footerY + 31, 0xFF0A0A0D);
            g.renderOutline(colX, footerY + 11, inW, 20, inFocused ? 0xFF5A5A66 : 0xFF22222A);
        }
        if (coachInput != null) {
            coachInput.setPosition(colX + 8, footerY + 17);
            coachInput.setWidth(Math.max(96, inW - 16));
        }
        String askBtnLbl = chatLoading ? "..." : "Ask";
        drawMinimalButton(g, colX + colW - 56, footerY + 11, 56, 20, askBtnLbl, mouseX, mouseY, true, McTheme.ACCENT_RED, this::sendChatQuestion);
    }

    private void autoRequestReviewIfNeeded() {
        if (selectedMatch == null || selectedMatch.result == FightResult.LIVE) return;
        if (selectedMatch.aiReviewed || reviewLoading || needsActivationPrompt()) return;
        FightMetrics m = selectedMatch.metrics;
        boolean hasRealCombat = m != null && ((m.confirmedHits + m.hitsTaken) >= 2
                || (m.totalDamageDealt != null && m.totalDamageDealt >= 2.0)
                || (m.totalDamageTaken != null && m.totalDamageTaken >= 2.0)
                || selectedMatch.result == FightResult.WIN || selectedMatch.result == FightResult.LOSS);
        if (!hasRealCombat) return;
        if (selectedMatch.id == null || !autoReviewedIds.add(selectedMatch.id)) return;
        triggerAiMatchReview(selectedMatch);
    }

    private void triggerAiMatchReview(FightRecord fight) {
        if (fight == null || reviewLoading) return;
        reviewLoading = true;
        reviewError = "";
        ModConfig cfg = PvPReviewClient.getConfig();
        PvPReviewClient.getCoachService().requestMatchReview(cfg, fight).whenComplete((res, err) -> {
            Minecraft.getInstance().execute(() -> {
                reviewLoading = false;
                if (err != null || res == null) {
                    reviewError = "Could not reach AI Coach.";
                } else if (res.success()) {
                    fight.coachWell = new ArrayList<>(res.well());
                    fight.coachBetter = new ArrayList<>(res.better());
                    fight.aiReviewed = true;
                    reviewError = "";
                    if (fight.result != FightResult.LIVE) {
                        PvPReviewClient.getStorage().save(fight);
                    }
                } else {
                    reviewError = res.error() != null ? res.error() : "Could not get AI review.";
                }
            });
        });
    }

    private List<CoachMessage> getActiveCoachMessages(FightRecord fight) {
        if (sessionChatMode && PvPReviewClient.getStorage() != null) {
            return PvPReviewClient.getStorage().getSessionChat();
        }
        return fight != null && fight.coachMessages != null ? fight.coachMessages : List.of();
    }

    private void appendActiveCoachMessage(FightRecord fight, CoachMessage msg) {
        if (sessionChatMode && PvPReviewClient.getStorage() != null) {
            PvPReviewClient.getStorage().addSessionMessage(msg);
        } else if (fight != null) {
            fight.coachMessages.add(msg);
            if (fight.result != FightResult.LIVE && PvPReviewClient.getStorage() != null) {
                PvPReviewClient.getStorage().save(fight);
            }
        }
    }

    private void sendChatQuestion() {
        if (selectedMatch == null || coachInput == null || chatLoading) return;
        String q = coachInput.getValue().trim();
        if (q.isEmpty()) return;
        coachInput.setValue("");

        FightRecord fight = selectedMatch;
        String modeName = fight.mode != null ? fight.mode.getDisplayName() : "Duel";
        String opp = (fight.opponentName == null || fight.opponentName.isBlank()) ? "Unknown" : fight.opponentName;
        String matchCtx = modeName + " vs " + opp + " · " + niceResult(fight.result);
        List<CoachMessage> historySnapshot = new ArrayList<>(getActiveCoachMessages(fight));
        appendActiveCoachMessage(fight, new CoachMessage("user", q, System.currentTimeMillis(), matchCtx));
        chatLoading = true;
        scrollChatToBottom = true;

        ModConfig cfg = PvPReviewClient.getConfig();
        PvPReviewClient.getCoachService().askCoach(cfg, fight, historySnapshot, q).whenComplete((reply, err) -> {
            Minecraft.getInstance().execute(() -> {
                chatLoading = false;
                if (err != null || reply == null) {
                    appendActiveCoachMessage(fight, new CoachMessage("system", "Could not reach AI Coach.", System.currentTimeMillis()));
                } else if (reply.success()) {
                    appendActiveCoachMessage(fight, new CoachMessage("assistant", reply.text(), System.currentTimeMillis()));
                } else {
                    appendActiveCoachMessage(fight, new CoachMessage("system", reply.text(), System.currentTimeMillis()));
                }
                scrollChatToBottom = true;
            });
        });
    }

    private void triggerSessionReport(FightRecord fight) {
        if (chatLoading || PvPReviewClient.getStorage() == null) return;
        String ctx = PvPReviewClient.getStorage().buildSessionReportContext(15);
        if (ctx.isEmpty()) {
            appendActiveCoachMessage(fight, new CoachMessage("system", "Play at least 1 finished duel first.", System.currentTimeMillis()));
            scrollChatToBottom = true;
            return;
        }
        appendActiveCoachMessage(fight, new CoachMessage("user", "Session Report (last 15 games)", System.currentTimeMillis()));
        chatLoading = true;
        scrollChatToBottom = true;
        PvPReviewClient.getCoachService().requestSessionReport(PvPReviewClient.getConfig(), fight, ctx).whenComplete((reply, err) ->
                Minecraft.getInstance().execute(() -> {
                    chatLoading = false;
                    if (err != null || reply == null || !reply.success()) {
                        appendActiveCoachMessage(fight, new CoachMessage("system", reply != null ? reply.text() : "Could not generate report.", System.currentTimeMillis()));
                    } else {
                        appendActiveCoachMessage(fight, new CoachMessage("assistant", reply.text(), System.currentTimeMillis()));
                    }
                    scrollChatToBottom = true;
                }));
    }

    private void triggerOpponentScout(FightRecord fight, int vsCount) {
        if (chatLoading || PvPReviewClient.getStorage() == null || fight.opponentName == null) return;
        String opp = fight.opponentName.trim();
        FightStorage.ScoutEntry cached = PvPReviewClient.getStorage().getScoutingReport(opp);
        appendActiveCoachMessage(fight, new CoachMessage("user", "Scout " + opp + " (" + vsCount + " fights)", System.currentTimeMillis()));
        if (cached != null && cached.matchCount == vsCount && cached.report != null && !cached.report.isBlank()) {
            appendActiveCoachMessage(fight, new CoachMessage("assistant", cached.report, System.currentTimeMillis()));
            scrollChatToBottom = true;
            return;
        }
        String ctx = PvPReviewClient.getStorage().buildOpponentScoutContext(opp);
        chatLoading = true;
        scrollChatToBottom = true;
        PvPReviewClient.getCoachService().requestOpponentScout(PvPReviewClient.getConfig(), fight, opp, ctx).whenComplete((reply, err) ->
                Minecraft.getInstance().execute(() -> {
                    chatLoading = false;
                    if (err != null || reply == null || !reply.success()) {
                        appendActiveCoachMessage(fight, new CoachMessage("system", reply != null ? reply.text() : "Could not scout opponent.", System.currentTimeMillis()));
                    } else {
                        PvPReviewClient.getStorage().saveScoutingReport(opp, vsCount, reply.text());
                        appendActiveCoachMessage(fight, new CoachMessage("assistant", reply.text(), System.currentTimeMillis()));
                    }
                    scrollChatToBottom = true;
                }));
    }

    private void renderOverviewStatTile(GuiGraphics g, int tx, int ty, int tw, int th,
                                        String label, String value, String sub, int valueColor) {
        McTheme.drawInsetSlot(g, tx, ty, tw, th, McTheme.cardBg());
        drawScaledText(g, label, tx + 7, ty + 5, McTheme.TEXT_DIM, false, 0.72f);
        McTheme.drawText(g, font, McTheme.trimText(font, value, tw - 14), tx + 7, ty + 14, valueColor, true);
        drawScaledText(g, McTheme.trimText(font, sub, (int) ((tw - 14) / 0.78f)), tx + 7, ty + 27, McTheme.TEXT_MUTED, false, 0.78f);
    }

    // ==================== TAB 3: TACTICAL FIGHT REPLAY (100% PASSIVE POST-MATCH) ====================
    private void renderReplayTab(GuiGraphics g, FightRecord fight, int mouseX, int mouseY) {
        int padX = Math.max(16, Math.min(36, contentW / 16));
        int w = Math.min(760, contentW - padX * 2);
        int x = contentX + (contentW - w) / 2;
        int y = contentY + 12;

        if (fight.id != null && !fight.id.equals(loadedPovFightId)) {
            loadedPovFightId = fight.id;
            loadedPovFrameIdx = -1;
            loadedPovClip = PvPReviewClient.getClipRecorder() != null
                    ? PvPReviewClient.getClipRecorder().loadMatchReplay(fight.id)
                    : null;
            replayTimeMs = 0.0;
            replayPlaying = false;
            replayLastTickMs = 0L;
        }
        boolean replayPreviewMode = needsActivationPrompt();
        boolean hasPov = loadedPovClip != null && !loadedPovClip.frames.isEmpty();

        if (replayPreviewMode && !hasPov) {
            ModConfig cfg = PvPReviewClient.getConfig();
            boolean expired = cfg != null && cfg.isTrialExpired();
            int cardH = 112;
            McTheme.drawInsetSlot(g, x, y, w, cardH, McTheme.cardBg());
            g.fill(x + 1, y + 1, x + 4, y + cardH - 1, McTheme.accent());
            McTheme.drawText(g, font, expired ? "POV Replays & Clips — Trial Ended" : "POV Replays & 30s Clips (Pro)",
                    x + 14, y + 12, McTheme.TEXT_WHITE, true);
            String l1 = expired
                    ? buildTrialEndedLine(cfg)
                    : "Record first-person POV match replays with Key-Moment Jumps and F8 30s .mp4 clips ($4/mo).";
            String l2 = "Get Tempo Pro at pvptempo.com (auto-unlocks by your Minecraft username).";
            McTheme.drawText(g, font, McTheme.trimText(font, l1, w - 28), x + 14, y + 29, McTheme.TEXT_LIGHT, false);
            McTheme.drawText(g, font, McTheme.trimText(font, l2, w - 28), x + 14, y + 42, McTheme.TEXT_MUTED, false);
            int btnY = y + 66;
            if (!expired) {
                int trialW = 126;
                drawMinimalButton(g, x + 14, btnY, trialW, 20, trialLoading ? "Activating..." : "Start 3-Day Free Trial",
                        mouseX, mouseY, true, McTheme.GOOD_BLUE, () -> {
                            if (!trialLoading) activateFreeTrial();
                        });
                int proW = 116;
                drawMinimalButton(g, x + 14 + trialW + 8, btnY, proW, 20, "Get Pro ($4/mo)",
                        mouseX, mouseY, false, McTheme.TEXT_WHITE, () -> openExternalUrl("https://pvptempo.com/#pricing"));
                drawMinimalButton(g, x + 14 + trialW + 8 + proW + 8, btnY, 82, 20, "Sync Account",
                        mouseX, mouseY, false, McTheme.TEXT_MUTED, () -> {
                            PvPReviewClient.getCoachService().refreshUsageAsync(PvPReviewClient.getConfig());
                            TempoCosmeticsManager.refreshAsync(PvPReviewClient.getConfig());
                        });
            } else {
                int proW = 136;
                drawMinimalButton(g, x + 14, btnY, proW, 20, "Get Tempo Pro ($4/mo)",
                        mouseX, mouseY, true, McTheme.GOOD_BLUE, () -> openExternalUrl("https://pvptempo.com/#pricing"));
                drawMinimalButton(g, x + 14 + proW + 8, btnY, 88, 20, "Sync Account",
                        mouseX, mouseY, false, McTheme.TEXT_LIGHT, () -> {
                            PvPReviewClient.getCoachService().refreshUsageAsync(PvPReviewClient.getConfig());
                            TempoCosmeticsManager.refreshAsync(PvPReviewClient.getConfig());
                        });
            }
            return;
        }

        if (pendingReplaySeekMs >= 0.0) {
            replayTimeMs = pendingReplaySeekMs;
            replayPlaying = true;
            replayLastTickMs = System.currentTimeMillis();
            pendingReplaySeekMs = -1.0;
        }

        if (!hasPov) {
            ModConfig cfg = PvPReviewClient.getConfig();
            boolean enabled = cfg != null && cfg.replayRecordingEnabled;
            var qPreset = com.pvpreview.clip.ClipRecorderService.resolvePreset(cfg != null ? cfg.replayQuality : "BALANCED");
            int cx = contentX + contentW / 2;
            int cy = contentY + contentH / 2 - 36;
            g.drawCenteredString(font, "No POV replay recorded for this match", cx, cy, McTheme.TEXT_WHITE);
            String sub = enabled
                    ? "POV recording is ON (" + qPreset.label() + ") — play a new duel or press F8 for a 30s clip."
                    : "POV recording is OFF by default (0% FPS cost). Turn it on to auto-record every match.";
            g.drawCenteredString(font, sub, cx, cy + 16, McTheme.TEXT_MUTED);
            if (cfg != null) {
                int btnW = enabled ? 124 : 134;
                drawMinimalButton(g, cx - btnW - 4, cy + 38, btnW, 20,
                        enabled ? "Disable POV Replays" : "Enable POV Replays", mouseX, mouseY, !enabled,
                        enabled ? McTheme.TEXT_LIGHT : McTheme.TEXT_WHITE, () -> {
                            cfg.replayRecordingEnabled = !cfg.replayRecordingEnabled;
                            cfg.save();
                        });
                drawMinimalButton(g, cx + 4, cy + 38, 124, 20,
                        "Quality: " + qPreset.label(), mouseX, mouseY, false, McTheme.GOOD_BLUE, () -> {
                            cfg.replayQuality = switch (qPreset.id()) {
                                case "LOW" -> "BALANCED";
                                case "BALANCED" -> "HIGH";
                                default -> "LOW";
                            };
                            cfg.save();
                        });
            }
            return;
        }

        long maxTimeMs = loadedPovClip.durationMs();
        double previewLimitMs = replayPreviewMode ? Math.min(maxTimeMs, 5000.0) : maxTimeMs;
        long now = System.currentTimeMillis();
        if (replayPlaying) {
            if (replayLastTickMs > 0) {
                replayTimeMs += (now - replayLastTickMs) * replaySpeed;
                if (replayTimeMs >= previewLimitMs) {
                    replayTimeMs = previewLimitMs;
                    replayPlaying = false;
                }
            }
            replayLastTickMs = now;
        } else {
            replayLastTickMs = 0L;
        }
        replayTimeMs = Math.max(0.0, Math.min(replayTimeMs, previewLimitMs));
        boolean previewLockedNow = replayPreviewMode && replayTimeMs >= Math.max(500.0, previewLimitMs - 30.0);

        String title = "POV Replay · vs " + (fight.opponentName != null ? fight.opponentName : "Opponent");
        McTheme.drawText(g, font, McTheme.trimText(font, title, w - 160), x, y + 4, McTheme.TEXT_WHITE, true);
        String fpsTag = replayPreviewMode ? "5s Preview · Pro unlocks full" : (loadedPovClip.fps + " fps · F8 for 30s clip");
        McTheme.drawText(g, font, fpsTag, x + w - McTheme.textWidth(font, fpsTag), y + 4,
                replayPreviewMode ? McTheme.ACCENT_RED_BRIGHT : McTheme.TEXT_DIM, false);

        List<ReplayKeyMoment> keyMoments = extractReplayKeyMoments(fight, maxTimeMs);
        int arenaY = y + 20;
        int controlsH = keyMoments.isEmpty() ? 52 : 74;
        int arenaH = Math.max(130, (this.height - controlsH - 16) - arenaY);
        McTheme.drawInsetSlot(g, x, arenaY, w, arenaH, 0xFF08080C);

        int pIdx = 0;
        for (int i = 0; i < loadedPovClip.frames.size(); i++) {
            if (loadedPovClip.frames.get(i).relMs() <= replayTimeMs) pIdx = i;
            else break;
        }
        if (pIdx != loadedPovFrameIdx) {
            com.mojang.blaze3d.platform.NativeImage ni = com.pvpreview.clip.ClipRecorderService.decodeFrameToNativeImage(
                    loadedPovClip.frames.get(pIdx).jpeg());
            if (ni != null) {
                povTexW = ni.getWidth();
                povTexH = ni.getHeight();
                if (povDynTex != null) povDynTex.close();
                povDynTex = new net.minecraft.client.renderer.texture.DynamicTexture(() -> "pvpreview_pov", ni);
                Minecraft.getInstance().getTextureManager().register(POV_TEX_ID, povDynTex);
                loadedPovFrameIdx = pIdx;
            }
        }
        if (povDynTex != null && povTexW > 0 && povTexH > 0) {
            double aspect = povTexW / (double) povTexH;
            int availW = w - 4;
            int availH = arenaH - 4;
            int drawW = availW;
            int drawH = (int) Math.round(drawW / aspect);
            if (drawH > availH) {
                drawH = availH;
                drawW = (int) Math.round(drawH * aspect);
            }
            int vx = x + (w - drawW) / 2;
            int vy = arenaY + (arenaH - drawH) / 2;
            g.blit(POV_TEX_ID, vx, vy, vx + drawW, vy + drawH, 0.0f, 1.0f, 0.0f, 1.0f);
        }

        // Active Mistake Callout banner (@blob_fish) with AI Coach context + 1-click "Ask AI"
        CombatEvent activeMistake = findActiveReplayMistake(fight.events, (long) replayTimeMs);
        if (activeMistake != null && !previewLockedNow) {
            String tsStr = formatReplayMs(activeMistake.relMs);
            String aiNote = findMatchingAiMistakeNote(fight, tsStr);
            String mLbl = "! " + tsStr + " · " + (aiNote != null ? aiNote : activeMistake.detail);
            int askW = 46;
            int mW = Math.min(w - askW - 22, McTheme.textWidth(font, mLbl) + 14);
            int mY = arenaY + arenaH - 22;
            g.fill(x + 8, mY, x + 8 + mW, mY + 14, 0xDC22090E);
            g.renderOutline(x + 8, mY, mW, 14, 0xFFE5192B);
            McTheme.drawText(g, font, McTheme.trimText(font, mLbl, mW - 10), x + 14, mY + 3, 0xFFFFC4CC, false);
            final String qPrompt = "At " + tsStr + " in my replay (" + activeMistake.detail + "), what went wrong and what should I do instead?";
            drawMinimalButton(g, x + 12 + mW, mY, askW, 14, "Ask AI", mouseX, mouseY, true, McTheme.TEXT_WHITE, () -> {
                if (replayPreviewMode) {
                    replayTimeMs = previewLimitMs;
                    replayPlaying = false;
                    return;
                }
                activeTab = ReviewTab.OVERVIEW;
                sessionChatMode = false;
                if (coachInput != null) {
                    coachInput.setValue(qPrompt);
                    sendChatQuestion();
                }
                updateWidgetVisibility();
            });
        }

        if (previewLockedNow) {
            ModConfig cfg = PvPReviewClient.getConfig();
            boolean expired = cfg != null && cfg.isTrialExpired();
            g.fill(x + 1, arenaY + 1, x + w - 1, arenaY + arenaH - 1, 0xC807070A);
            int ow = Math.min(w - 32, 390);
            int oh = 94;
            int ox = x + (w - ow) / 2;
            int oy = arenaY + (arenaH - oh) / 2;
            McTheme.drawInsetSlot(g, ox, oy, ow, oh, 0xF2101016);
            g.fill(ox + 1, oy + 1, ox + 4, oy + oh - 1, McTheme.accent());
            McTheme.drawText(g, font, "5s Preview Ended — Unlock Full POV Replay",
                    ox + 14, oy + 11, McTheme.TEXT_WHITE, true);
            String ol1 = expired
                    ? buildTrialEndedLine(cfg)
                    : "Watch full match replays, Key-Moment Jumps & F8 30s .mp4 clips ($4/mo).";
            McTheme.drawText(g, font, McTheme.trimText(font, ol1, ow - 24), ox + 14, oy + 28, McTheme.TEXT_LIGHT, false);
            McTheme.drawText(g, font, "Auto-unlocks in-game by your Minecraft username.",
                    ox + 14, oy + 41, McTheme.TEXT_MUTED, false);
            int obY = oy + 62;
            if (!expired) {
                int tW = 122;
                drawMinimalButton(g, ox + 14, obY, tW, 19, trialLoading ? "Activating..." : "Start 3-Day Free Trial",
                        mouseX, mouseY, true, McTheme.GOOD_BLUE, () -> {
                            if (!trialLoading) activateFreeTrial();
                        });
                drawMinimalButton(g, ox + 14 + tW + 6, obY, 102, 19, "Get Pro ($4/mo)",
                        mouseX, mouseY, false, McTheme.TEXT_WHITE, () -> openExternalUrl("https://pvptempo.com/#pricing"));
                drawMinimalButton(g, ox + 14 + tW + 114, obY, 64, 19, "Replay 5s",
                        mouseX, mouseY, false, McTheme.TEXT_MUTED, () -> {
                            replayTimeMs = 0.0;
                            replayPlaying = true;
                            replayLastTickMs = System.currentTimeMillis();
                        });
            } else {
                int pW = 136;
                drawMinimalButton(g, ox + 14, obY, pW, 19, "Get Tempo Pro ($4/mo)",
                        mouseX, mouseY, true, McTheme.GOOD_BLUE, () -> openExternalUrl("https://pvptempo.com/#pricing"));
                drawMinimalButton(g, ox + 14 + pW + 6, obY, 68, 19, "Replay 5s",
                        mouseX, mouseY, false, McTheme.TEXT_LIGHT, () -> {
                            replayTimeMs = 0.0;
                            replayPlaying = true;
                            replayLastTickMs = System.currentTimeMillis();
                        });
                drawMinimalButton(g, ox + 14 + pW + 80, obY, 74, 19, "Sync",
                        mouseX, mouseY, false, McTheme.TEXT_MUTED, () -> {
                            PvPReviewClient.getCoachService().refreshUsageAsync(PvPReviewClient.getConfig());
                            TempoCosmeticsManager.refreshAsync(PvPReviewClient.getConfig());
                        });
            }
        }

        // Scrubber bar + transport controls
        int ctrlY = arenaY + arenaH + 10;
        int scrubH = 10;
        g.fill(x, ctrlY, x + w, ctrlY + scrubH, 0xFF14141A);
        g.renderOutline(x, ctrlY, w, scrubH, 0xFF262630);
        int fillW = (int) Math.round((w - 2) * (replayTimeMs / Math.max(1L, maxTimeMs)));
        g.fill(x + 1, ctrlY + 1, x + 1 + fillW, ctrlY + scrubH - 1, 0xFFFFFFFF);
        if (replayPreviewMode && maxTimeMs > 5000L) {
            int lockX = x + 1 + (int) Math.round((w - 2) * (5000.0 / maxTimeMs));
            g.fill(lockX, ctrlY + 1, x + w - 1, ctrlY + scrubH - 1, 0xAA0A0A0E);
            g.fill(lockX - 1, ctrlY - 2, lockX + 1, ctrlY + scrubH + 2, McTheme.accent());
        }

        if (fight.events != null) {
            for (CombatEvent ev : fight.events) {
                int exTick = x + 1 + (int) Math.round((w - 2) * Math.min(1.0, Math.max(0.0, ev.relMs / (double) maxTimeMs)));
                if (isMistakeEvent(ev)) {
                    g.fill(exTick - 1, ctrlY - 1, exTick + 1, ctrlY + scrubH + 1, 0xFFE5192B);
                } else {
                    g.fill(exTick, ctrlY + 1, exTick + 1, ctrlY + scrubH - 1, 0x55AAAAAA);
                }
            }
        }
        for (ReplayKeyMoment km : keyMoments) {
            int kxTick = x + 1 + (int) Math.round((w - 2) * Math.min(1.0, Math.max(0.0, km.relMs() / (double) Math.max(1L, maxTimeMs))));
            g.fill(kxTick - 1, ctrlY - 2, kxTick + 1, ctrlY + scrubH + 2, km.color());
        }
        int clickX = mouseX;
        hitBoxes.add(new HitBox(x, ctrlY - 2, w, scrubH + 4, () -> {
            double frac = Math.max(0.0, Math.min(1.0, (clickX - x) / (double) Math.max(1, w)));
            double targetMs = frac * maxTimeMs;
            if (replayPreviewMode && targetMs >= previewLimitMs) {
                replayTimeMs = previewLimitMs;
                replayPlaying = false;
                replayLastTickMs = 0L;
            } else {
                replayTimeMs = targetMs;
                replayLastTickMs = System.currentTimeMillis();
            }
        }));

        int btnY = ctrlY + 18;
        drawMinimalButton(g, x, btnY, 54, 18, replayPlaying ? "Pause" : "Play", mouseX, mouseY, true, McTheme.TEXT_WHITE, () -> {
            if (!replayPlaying && replayTimeMs >= previewLimitMs - 50) replayTimeMs = 0.0;
            replayPlaying = !replayPlaying;
            replayLastTickMs = System.currentTimeMillis();
        });
        String spdLbl = replaySpeed == 0.5 ? "0.5x" : (replaySpeed == 2.0 ? "2x" : "1x");
        drawMinimalButton(g, x + 58, btnY, 40, 18, spdLbl, mouseX, mouseY, false, McTheme.TEXT_WHITE, () -> {
            replaySpeed = replaySpeed == 1.0 ? 0.5 : (replaySpeed == 0.5 ? 2.0 : 1.0);
        });
        drawMinimalButton(g, x + 102, btnY, 52, 18, "Restart", mouseX, mouseY, false, McTheme.TEXT_WHITE, () -> {
            replayTimeMs = 0.0;
            replayPlaying = true;
            replayLastTickMs = System.currentTimeMillis();
        });
        drawMinimalButton(g, x + 158, btnY, 80, 18, "Next Mistake", mouseX, mouseY, false, McTheme.ACCENT_RED_BRIGHT, () -> {
            if (replayPreviewMode) {
                replayTimeMs = previewLimitMs;
                replayPlaying = false;
                return;
            }
            CombatEvent nextM = findNextReplayMistake(fight.events, (long) replayTimeMs);
            if (nextM != null) {
                replayTimeMs = Math.max(0.0, nextM.relMs - 300.0);
                replayPlaying = false;
                replayLastTickMs = 0L;
            }
        });
        drawMinimalButton(g, x + 242, btnY, 68, 18, "Export .mp4", mouseX, mouseY, false, McTheme.GOOD_BLUE, () -> {
            if (replayPreviewMode) {
                replayTimeMs = previewLimitMs;
                replayPlaying = false;
                return;
            }
            if (PvPReviewClient.getClipRecorder() != null) {
                PvPReviewClient.getClipRecorder().exportMatchReplayMp4(Minecraft.getInstance(), fight.id);
            }
        });

        String timeStr = formatReplayMs((long) replayTimeMs) + " / " + formatReplayMs(maxTimeMs);
        McTheme.drawText(g, font, timeStr, x + w - McTheme.textWidth(font, timeStr), btnY + 5, McTheme.TEXT_MUTED, false);

        if (!keyMoments.isEmpty()) {
            int kmY = btnY + 23;
            int kmX = x;
            McTheme.drawText(g, font, "Jump:", kmX, kmY + 4, McTheme.TEXT_DIM, false);
            kmX += McTheme.textWidth(font, "Jump:") + 6;
            for (ReplayKeyMoment km : keyMoments) {
                String lbl = km.label() + " " + formatReplayMs(km.relMs());
                int bw = McTheme.textWidth(font, lbl) + 12;
                if (kmX + bw > x + w) break;
                final long jumpMs = Math.max(0L, km.relMs() - 400L);
                drawMinimalButton(g, kmX, kmY, bw, 15, lbl, mouseX, mouseY, false, km.color(), () -> {
                    if (replayPreviewMode && jumpMs >= previewLimitMs) {
                        replayTimeMs = previewLimitMs;
                        replayPlaying = false;
                        replayLastTickMs = 0L;
                    } else {
                        replayTimeMs = jumpMs;
                        replayPlaying = true;
                        replayLastTickMs = System.currentTimeMillis();
                    }
                });
                kmX += bw + 5;
            }
        }
    }

    private record ReplayKeyMoment(String label, long relMs, int color) {}

    private static List<ReplayKeyMoment> extractReplayKeyMoments(FightRecord fight, long maxTimeMs) {
        List<ReplayKeyMoment> out = new ArrayList<>();
        if (fight == null || maxTimeMs <= 1000L) return out;

        CombatEvent firstHit = null;
        CombatEvent bigPlay = null;
        CombatEvent lowClutch = null;

        if (fight.events != null) {
            for (CombatEvent ev : fight.events) {
                if (ev == null || ev.type == null) continue;
                if (firstHit == null && !ev.byOpponent && (ev.type == CombatEventType.HIT_CONFIRMED
                        || ev.type == CombatEventType.CRIT_HIT || ev.type == CombatEventType.MACE_SMASH
                        || ev.type == CombatEventType.STUN_SLAM || ev.type == CombatEventType.SPEAR_THRUST)) {
                    firstHit = ev;
                }
                if (bigPlay == null && !ev.byOpponent && (ev.type == CombatEventType.STUN_SLAM
                        || ev.type == CombatEventType.MACE_SMASH || ev.type == CombatEventType.CART_DETONATE
                        || ev.type == CombatEventType.CRYSTAL_DETONATE || ev.type == CombatEventType.SHIELD_DISABLE)) {
                    bigPlay = ev;
                }
                if (lowClutch == null && (ev.type == CombatEventType.TOTEM_POP
                        || (ev.type == CombatEventType.DAMAGE_TAKEN && ev.hpAfter != null && ev.hpAfter <= 6.0))) {
                    lowClutch = ev;
                }
            }
        }

        if (firstHit != null) addUniqueKeyMoment(out, "First Hit", firstHit.relMs, McTheme.TEXT_LIGHT);
        if (bigPlay != null) {
            String lbl = switch (bigPlay.type) {
                case STUN_SLAM -> "Stun Slam";
                case MACE_SMASH -> "Mace Smash";
                case CART_DETONATE -> "Cart Pop";
                case CRYSTAL_DETONATE -> "Crystal";
                case SHIELD_DISABLE -> "Shield Break";
                default -> "Key Play";
            };
            addUniqueKeyMoment(out, lbl, bigPlay.relMs, McTheme.TEXT_WHITE);
        }
        if (lowClutch != null) {
            addUniqueKeyMoment(out, lowClutch.type == CombatEventType.TOTEM_POP ? "Totem Pop" : "Low HP", lowClutch.relMs, McTheme.TEXT_LIGHT);
        }
        if (maxTimeMs > 2500L) {
            String endLbl = fight.result == FightResult.WIN ? "Final Kill" : "Finish";
            addUniqueKeyMoment(out, endLbl, Math.max(0L, maxTimeMs - 1600L), McTheme.accent());
        }
        return out;
    }

    private static void addUniqueKeyMoment(List<ReplayKeyMoment> out, String label, long relMs, int color) {
        for (ReplayKeyMoment existing : out) {
            if (Math.abs(existing.relMs() - relMs) < 1000L) return;
        }
        if (out.size() < 4) out.add(new ReplayKeyMoment(label, relMs, color));
    }

    private static String formatReplayMs(long ms) {
        long s = Math.max(0L, ms) / 1000L;
        return String.format(Locale.ROOT, "%d:%02d", s / 60L, s % 60L);
    }

    // ==================== TAB 3: TACTICS & LIVE TRAINER (@Anshpreet + @apollo) ====================
    private void renderTacticsTab(GuiGraphics g, int mouseX, int mouseY) {
        int padX = Math.max(16, Math.min(36, contentW / 16));
        int w = Math.min(740, contentW - padX * 2);
        int x = contentX + (contentW - w) / 2;
        int viewY = contentY + 12;
        int viewH = this.height - viewY - 12;

        ModConfig cfg = PvPReviewClient.getConfig();
        String activeId = (cfg != null && cfg.activeTrainingTactic != null) ? cfg.activeTrainingTactic : "";
        List<FightRecord> allMatches = PvPReviewClient.getStorage().getAllMatches();

        g.enableScissor(contentX + 2, viewY, this.width - 2, this.height - 8);
        int y = viewY - dataScroll;
        int startY = y;

        if (needsActivationPrompt()) {
            boolean expired = cfg != null && cfg.isTrialExpired();
            int cardH = 104;
            McTheme.drawInsetSlot(g, x, y, w, cardH, McTheme.cardBg());
            g.fill(x + 1, y + 1, x + 4, y + cardH - 1, McTheme.accent());
            McTheme.drawText(g, font, expired ? "Tech & Practice Mode — Trial Ended" : "Tech & Practice Mode (Pro)",
                    x + 14, y + 12, McTheme.TEXT_WHITE, true);
            String l1 = "Browse every PvP tech below, or unlock live singleplayer Practice Mode";
            String l2 = "and post-fight AI Fight Focus notes at pvptempo.com (auto-unlocks by username).";
            McTheme.drawText(g, font, McTheme.trimText(font, l1, w - 28), x + 14, y + 29, McTheme.TEXT_LIGHT, false);
            McTheme.drawText(g, font, McTheme.trimText(font, l2, w - 28), x + 14, y + 42, McTheme.TEXT_MUTED, false);
            int btnY = y + 66;
            if (!expired) {
                int trialW = 126;
                drawMinimalButton(g, x + 14, btnY, trialW, 20, trialLoading ? "Activating..." : "Start 3-Day Free Trial",
                        mouseX, mouseY, true, McTheme.GOOD_BLUE, () -> {
                            if (!trialLoading) activateFreeTrial();
                        });
                drawMinimalButton(g, x + 14 + trialW + 8, btnY, 128, 20, "Get Pro (pvptempo.com)",
                        mouseX, mouseY, false, McTheme.TEXT_WHITE, () -> openExternalUrl("https://pvptempo.com/#pricing"));
            } else {
                drawMinimalButton(g, x + 14, btnY, 144, 20, "Get Tempo Pro (pvptempo.com)",
                        mouseX, mouseY, true, McTheme.GOOD_BLUE, () -> openExternalUrl("https://pvptempo.com/#pricing"));
            }
            y += cardH + 10;
        } else {
            // Top Header / Active Practice Mode Banner
            com.pvpreview.tactics.TacticCatalog.Tactic activeT = com.pvpreview.tactics.TacticCatalog.byId(activeId);
            List<String> hdrSubLines = activeT != null
                    ? wrapText(activeT.goalHint() + " · AI reviews focus on this skill · Live chat feedback in singleplayer", w - 96)
                    : wrapText("Pick any tech to read the steps and turn on Practice Mode (live chat feedback in singleplayer + 1-line AI focus notes).", w - 20);
            int hdrH = Math.max(36, 22 + hdrSubLines.size() * 11 + 6);
            McTheme.drawInsetSlot(g, x, y, w, hdrH, 0xFF0E0E12);
            if (activeT != null) {
                g.fill(x + 1, y + 1, x + 4, y + hdrH - 1, McTheme.accent());
                McTheme.drawText(g, font, "Practice Mode: " + activeT.name(), x + 12, y + 7, McTheme.TEXT_WHITE, true);
                int hy = y + 20;
                for (String hl : hdrSubLines) {
                    McTheme.drawText(g, font, hl, x + 12, hy, McTheme.TEXT_MUTED, false);
                    hy += 11;
                }
                if (y + 10 >= viewY && y + 28 <= this.height - 8) {
                    drawMinimalButton(g, x + w - 78, y + 10, 70, 18, "Stop", mouseX, mouseY, true, McTheme.ACCENT_RED_BRIGHT, () -> {
                        cfg.activeTrainingTactic = "";
                        cfg.save();
                        com.pvpreview.tactics.TacticCatalog.resetStreak();
                    });
                }
            } else {
                McTheme.drawText(g, font, "Practice Mode", x + 10, y + 7, McTheme.TEXT_WHITE, true);
                int hy = y + 20;
                for (String hl : hdrSubLines) {
                    McTheme.drawText(g, font, hl, x + 10, hy, McTheme.TEXT_MUTED, false);
                    hy += 11;
                }
            }
            y += hdrH + 8;
        }

        // Category Filter Tabs
        String[][] catTabs = {
                {"All", "All"},
                {"Sword", "Sword"},
                {"Shield", "Shield & Melee"},
                {"Mace", "Mace & SpearMace"},
                {"Cart", "Cart PvP"},
                {"Crystal", "Crystal & Anchor"}
        };
        int tabX = x;
        for (String[] ct : catTabs) {
            String lbl = ct[0];
            String catKey = ct[1];
            int tw = Math.max(46, McTheme.textWidth(font, lbl) + 16);
            boolean sel = catKey.equals(tacticsCategoryFilter);
            if (y + 18 >= viewY && y <= this.height - 8) {
                drawMinimalButton(g, tabX, y, tw, 18, lbl, mouseX, mouseY, sel,
                        sel ? McTheme.ACCENT_RED_BRIGHT : McTheme.TEXT_LIGHT, () -> {
                            tacticsCategoryFilter = catKey;
                            dataScroll = 0;
                        });
            }
            tabX += tw + 5;
        }
        y += 26;

        String lastCat = "";
        for (com.pvpreview.tactics.TacticCatalog.Tactic t : com.pvpreview.tactics.TacticCatalog.ALL) {
            if (!"All".equals(tacticsCategoryFilter) && !t.category().equals(tacticsCategoryFilter)) {
                continue;
            }
            if ("All".equals(tacticsCategoryFilter) && !t.category().equals(lastCat)) {
                if (!lastCat.isEmpty()) y += 6;
                lastCat = t.category();
                if (y + 16 >= viewY && y <= this.height) {
                    String catLabel = lastCat.toUpperCase(Locale.ROOT);
                    McTheme.drawText(g, font, catLabel, x + 2, y + 3, McTheme.ACCENT_RED_BRIGHT, false);
                    int lineX = x + 10 + McTheme.textWidth(font, catLabel);
                    if (lineX < x + w - 4) {
                        g.fill(lineX, y + 7, x + w - 2, y + 8, 0xFF24242E);
                    }
                }
                y += 16;
            }
            boolean training = t.id().equals(activeId);
            String[] stepLines = t.howTo().split("\n");
            int cardH = 38 + stepLines.length * 12 + 8;

            if (y + cardH >= viewY && y <= this.height) {
                McTheme.drawInsetSlot(g, x, y, w, cardH, training ? 0xFF161116 : 0xFF0E0E12);
                if (training) {
                    g.fill(x + 1, y + 1, x + 4, y + cardH - 1, McTheme.accent());
                }
                McTheme.drawText(g, font, t.name(), x + 10, y + 8, McTheme.TEXT_WHITE, true);
                McTheme.drawText(g, font, t.modes(), x + 14 + McTheme.textWidth(font, t.name()), y + 8, McTheme.TEXT_DIM, false);

                String statLine = com.pvpreview.tactics.TacticCatalog.playerStatSummary(t.id(), allMatches);
                McTheme.drawText(g, font, "Your stats: " + statLine, x + 10, y + 21, McTheme.GOOD_BLUE, false);

                if (!needsActivationPrompt() && y + 6 >= viewY && y + 24 <= this.height - 8) {
                    int bW = training ? 72 : 64;
                    drawMinimalButton(g, x + w - bW - 8, y + 6, bW, 17,
                            training ? "Practicing" : "Practice", mouseX, mouseY, training,
                            training ? McTheme.ACCENT_RED_BRIGHT : McTheme.TEXT_WHITE, () -> {
                                if (cfg != null) {
                                    cfg.activeTrainingTactic = training ? "" : t.id();
                                    if (!training && Minecraft.getInstance().isLocalServer()) {
                                        cfg.trackMobsForTesting = true;
                                    }
                                    cfg.save();
                                    com.pvpreview.tactics.TacticCatalog.resetStreak();
                                }
                            });
                }

                int cy = y + 36;
                for (String sl : stepLines) {
                    McTheme.drawText(g, font, sl, x + 12, cy, McTheme.TEXT_LIGHT, false);
                    cy += 12;
                }
            }
            y += cardH + 8;
        }

        g.disableScissor();
        int totalH = (y - startY) + 10;
        dataMaxScroll = Math.max(0, totalH - viewH);
        dataScroll = Math.max(0, Math.min(dataScroll, dataMaxScroll));
        if (dataMaxScroll > 0) {
            drawScrollbar(g, this.width - 6, viewY, viewH, dataScroll, dataMaxScroll);
        }
    }

    private List<String> wrapText(String text, int maxW) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isBlank()) return out;
        String[] words = text.split(" ");
        StringBuilder cur = new StringBuilder();
        for (String w : words) {
            String cand = cur.isEmpty() ? w : (cur + " " + w);
            if (!cur.isEmpty() && McTheme.textWidth(font, cand) > maxW) {
                out.add(cur.toString());
                cur.setLength(0);
                cur.append(w);
            } else {
                if (!cur.isEmpty()) cur.append(' ');
                cur.append(w);
            }
        }
        if (!cur.isEmpty()) out.add(cur.toString());
        return out;
    }

    // ==================== TAB 2: DATA (ALL DEEP STATS) ====================
    private void renderDataTab(GuiGraphics g, int mouseX, int mouseY) {
        int padX = Math.max(16, Math.min(36, contentW / 16));
        int x = contentX + padX;
        int w = Math.min(720, contentW - padX * 2);
        x = contentX + (contentW - w) / 2;

        // Sub-section strip (wraps cleanly onto 2 rows on narrow screens / high GUI scales)
        int subY = contentY + 12;
        int sx = x;
        for (ReviewTab.DataSection sec : ReviewTab.DataSection.values()) {
            boolean active = sec == dataSection;
            int sw = McTheme.textWidth(font, sec.getLabel()) + 14;
            if (sx > x && sx + sw > x + w) {
                sx = x;
                subY += 21;
            }
            drawMinimalButton(g, sx, subY, sw, 17, sec.getLabel(), mouseX, mouseY, active, McTheme.GOOD_BLUE, () -> {
                dataSection = sec;
                dataScroll = 0;
            });
            sx += sw + 5;
        }

        int viewY = subY + 24;
        int viewH = this.height - viewY - 12;

        g.enableScissor(contentX + 2, viewY, this.width - 2, this.height - 8);
        int startY = viewY - dataScroll;
        int endY = switch (dataSection) {
            case COMBAT -> renderCombatData(g, selectedMatch, x, startY, w);
            case MOVEMENT -> renderMovementData(g, selectedMatch, x, startY, w);
            case ITEMS -> renderItemsData(g, selectedMatch, x, startY, w);
            case TIMELINE -> renderTimelineData(g, selectedMatch, x, startY, w, mouseX, mouseY, viewY);
            case OPPONENTS -> renderOpponentsData(g, x, startY, w, mouseX, mouseY, viewY);
            case YOUR_STATS -> renderYourStatsData(g, x, startY, w);
            case COMPARE -> renderCompareData(g, selectedMatch, x, startY, w, mouseX, mouseY);
        };
        g.disableScissor();

        int totalH = (endY - startY) + 10;
        dataMaxScroll = Math.max(0, totalH - viewH);
        dataScroll = Math.max(0, Math.min(dataScroll, dataMaxScroll));
        if (dataMaxScroll > 0) {
            drawScrollbar(g, this.width - 8, viewY, viewH, dataScroll, dataMaxScroll);
        }
    }

    private record H2HStats(int total, int wins, int losses, Double avgHitRate, Double avgDmgDealt, Double avgDmgTaken, String form) {}

    private H2HStats computeH2H(String oppName) {
        if (oppName == null || oppName.isBlank() || "Unknown".equalsIgnoreCase(oppName.trim())) return null;
        var all = PvPReviewClient.getStorage().getAllMatches();
        if (all == null || all.isEmpty()) return null;
        int total = 0, wins = 0, losses = 0;
        double hitSum = 0; int hitN = 0;
        double dealtSum = 0; int dealtN = 0;
        double takenSum = 0; int takenN = 0;
        StringBuilder form = new StringBuilder();
        int formCount = 0;
        for (FightRecord r : all) {
            if (r == null || r.opponentName == null || !oppName.equalsIgnoreCase(r.opponentName.trim())) continue;
            total++;
            if (r.result == FightResult.WIN) {
                wins++;
                if (formCount < 5) { if (formCount > 0) form.append(' '); form.append('W'); formCount++; }
            } else if (r.result == FightResult.LOSS) {
                losses++;
                if (formCount < 5) { if (formCount > 0) form.append(' '); form.append('L'); formCount++; }
            } else if (formCount < 5) {
                if (formCount > 0) form.append(' '); form.append('-'); formCount++;
            }
            if (r.metrics != null) {
                if (r.metrics.hitConfirmRatePct != null) { hitSum += r.metrics.hitConfirmRatePct; hitN++; }
                if (r.metrics.totalDamageDealt != null) { dealtSum += r.metrics.totalDamageDealt; dealtN++; }
                if (r.metrics.totalDamageTaken != null) { takenSum += r.metrics.totalDamageTaken; takenN++; }
            }
        }
        if (total < 2) return null;
        return new H2HStats(total, wins, losses,
                hitN > 0 ? hitSum / hitN : null,
                dealtN > 0 ? dealtSum / dealtN : null,
                takenN > 0 ? takenSum / takenN : null,
                form.toString());
    }

    private int renderCombatData(GuiGraphics g, FightRecord fight, int x, int y, int w) {
        if (fight == null) return y;
        FightMetrics m = fight.metrics;

        H2HStats h2h = computeH2H(fight.opponentName);
        if (h2h != null && h2h.total >= 2) {
            int decided = h2h.wins + h2h.losses;
            String wrStr = decided > 0 ? String.format(Locale.ROOT, "%.0f%% WR", (h2h.wins * 100.0) / decided) : "—";
            y = drawSectionBox(g, x, y, w, "Head-to-Head vs " + fight.opponentName, McTheme.ACCENT_RED_BRIGHT, new String[][]{
                    {"All-time record", h2h.wins + "W - " + h2h.losses + "L (" + wrStr + " · " + h2h.total + " fights)"},
                    {"Avg hit rate vs rival", McTheme.fmtPct(h2h.avgHitRate)},
                    {"Avg damage (dealt / taken)", McTheme.fmt1(h2h.avgDmgDealt) + " / " + McTheme.fmt1(h2h.avgDmgTaken)},
                    {"Recent form (last 5)", h2h.form.isEmpty() ? "—" : h2h.form}
            }) + 8;
        }

        int colW = (w - 10) / 2;

        int ly = drawSectionBox(g, x, y, colW, "Hit Confirmation", McTheme.GOOD_BLUE, new String[][]{
                {"Total swings", String.valueOf(m.totalSwings)},
                {"Hits confirmed", String.valueOf(m.confirmedHits)},
                {"Missed swings", String.valueOf(m.confirmedMisses)},
                {"Unverified swings", String.valueOf(m.unresolvedAttempts)},
                {"Hit rate", McTheme.fmtPct(m.hitConfirmRatePct)},
                {"Confirm delay", McTheme.fmtMs(m.avgConfirmLatencyMs)},
                {"Avg swing charge", McTheme.fmtPct(m.avgAttackCooldownPct)},
                {"Full-charge swings", McTheme.fmtPct(m.fullChargeSwingPct)},
                {"Crits", m.critHits + " (" + McTheme.fmtPct0(m.critRatePct) + ")"},
                {"W-tap resets", m.sprintResetHits + " (" + McTheme.fmtPct0(m.sprintResetRatePct) + ")"}
        });

        int ry = drawSectionBox(g, x + colW + 10, y, colW, "Trades & Combos", McTheme.GOOD_BLUE, new String[][]{
                {"Trades (W/L/Even)", m.exchangesWon + " / " + m.exchangesLost + " / " + m.exchangesEven},
                {"First-hit rate", McTheme.fmtPct(m.firstHitAdvantagePct)},
                {"Best combo", String.valueOf(m.longestComboDealt)},
                {"Worst combo taken", String.valueOf(m.longestComboTaken)},
                {"Avg combo", McTheme.fmt1(m.avgComboLength)},
                {"Damage dealt", McTheme.fmt1(m.totalDamageDealt)},
                {"Damage taken", McTheme.fmt1(m.totalDamageTaken)},
                {"DPS", McTheme.fmt2(m.dpsDealt)},
                {"Shield breaks dealt", String.valueOf(m.shieldDisablesDealt)}
        });

        int nextY = Math.max(ly, ry) + 8;
        String spearLine = m.maceSmashConfirmed + "/" + m.maceSmashes + " smashes · "
                + m.stunSlamsLanded + "/" + m.stunSlamAttempts + " stun slams"
                + (m.maceSmashesBlocked > 0 ? " (" + m.maceSmashesBlocked + " blocked)" : "")
                + (m.avgAxeToMaceSwapMs != null ? " · " + McTheme.fmtMs(m.avgAxeToMaceSwapMs) + " swap" : "")
                + " · " + m.windChargesUsed + " wind · " + m.spearThrusts + " spear";
        String nethLine = (m.strengthUptimePct != null ? "Str " + McTheme.fmtPct0(m.strengthUptimePct) : "Str —")
                + " · " + (m.speedUptimePct != null ? "Spd " + McTheme.fmtPct0(m.speedUptimePct) : "Spd —")
                + " · " + m.panicPots + " panic pots · " + m.hitsTakenDuringPot + " hit mid-pot";
        String crystalLine = m.crystalsPlaced + " placed · " + m.crystalsDetonated + " popped"
                + (m.avgCrystalToPopMs != null ? " (" + McTheme.fmtMs(m.avgCrystalToPopMs) + ")" : "")
                + " · " + m.obsidianPlaced + " obby"
                + (m.avgTotemRestockMs != null ? " · " + McTheme.fmtMs(m.avgTotemRestockMs) + " restock" : "");
        String cartLine = m.railsPlaced + " rails · " + m.tntCartsPlaced + " carts · " + m.tntCartsDetonated + " popped"
                + (m.avgCartToBowMs != null ? " · " + McTheme.fmtMs(m.avgCartToBowMs) + " bow" : "")
                + (m.slowCartBowShots > 0 ? " (" + m.slowCartBowShots + " slow)" : "");

        nextY = drawSectionBox(g, x, nextY, w, "Mode Mechanics", McTheme.TEXT_LIGHT, new String[][]{
                {"SpearMace", spearLine},
                {"NethPot", nethLine},
                {"Crystal", crystalLine},
                {"Cart (LT/HT)", cartLine}
        });
        nextY += 8;

        int rows = Math.max(1, fight.exchanges.size());
        int exH = 30 + rows * 14;
        McTheme.drawInsetSlot(g, x, nextY, w, exH, 0xFF0E0E12);
        McTheme.drawText(g, font, "Trades", x + 8, nextY + 6, McTheme.TEXT_WHITE, true);
        int hy = nextY + 18;
        McTheme.drawText(g, font, "#", x + 8, hy, McTheme.TEXT_DIM, false);
        McTheme.drawText(g, font, "Time", x + 30, hy, McTheme.TEXT_DIM, false);
        McTheme.drawText(g, font, "1st Hit", x + 90, hy, McTheme.TEXT_DIM, false);
        McTheme.drawText(g, font, "Hits", x + 145, hy, McTheme.TEXT_DIM, false);
        McTheme.drawText(g, font, "Strafe", x + 195, hy, McTheme.TEXT_DIM, false);
        McTheme.drawText(g, font, "Dist", x + 260, hy, McTheme.TEXT_DIM, false);
        McTheme.drawText(g, font, "Winner", x + w - 48, hy, McTheme.TEXT_DIM, false);

        int ey = hy + 13;
        if (fight.exchanges.isEmpty()) {
            McTheme.drawText(g, font, "No trades recorded.", x + 8, ey, McTheme.TEXT_MUTED, false);
        } else {
            for (ExchangeRecord ex : fight.exchanges) {
                McTheme.drawText(g, font, "#" + ex.index, x + 8, ey, McTheme.TEXT_LIGHT, false);
                McTheme.drawText(g, font, (ex.startMs / 1000) + "s-" + (ex.endMs / 1000) + "s", x + 30, ey, McTheme.TEXT_MUTED, false);
                String fh = ex.openingHitByUs == null ? "—" : (ex.openingHitByUs ? "You" : "Enemy");
                McTheme.drawText(g, font, fh, x + 90, ey, Boolean.TRUE.equals(ex.openingHitByUs) ? McTheme.GOOD_BLUE : McTheme.TEXT_WHITE, false);
                McTheme.drawText(g, font, ex.hitsDealt + " / " + ex.hitsTaken, x + 145, ey, McTheme.TEXT_WHITE, false);
                McTheme.drawText(g, font, ex.dominantStrafe != null ? ex.dominantStrafe : "—", x + 195, ey, McTheme.TEXT_LIGHT, false);
                McTheme.drawText(g, font, McTheme.fmt2(ex.avgDistance) + "b", x + 260, ey, McTheme.TEXT_LIGHT, false);
                int wCol = "YOU".equals(ex.winner) ? McTheme.GOOD_BLUE : ("OPP".equals(ex.winner) ? McTheme.REDSTONE : McTheme.TEXT_MUTED);
                McTheme.drawText(g, font, "YOU".equals(ex.winner) ? "You" : ("OPP".equals(ex.winner) ? "Enemy" : "Even"), x + w - 48, ey, wCol, false);
                ey += 14;
            }
        }
        return nextY + exH + 8;
    }

    private int renderMovementData(GuiGraphics g, FightRecord fight, int x, int y, int w) {
        if (fight == null) return y;
        FightMetrics m = fight.metrics;
        PvPMode mode = fight.mode != null ? fight.mode : PvPMode.DUEL;
        int colW = (w - 10) / 2;

        int ly = drawSectionBox(g, x, y, colW, "Spacing", McTheme.GOOD_BLUE, new String[][]{
                {"Ideal window", String.format(Locale.ROOT, "%.1f - %.1fb", mode.getIdealMinRange(), mode.getIdealMaxRange())},
                {"Avg hit distance", McTheme.fmt2(m.avgAttackDistance) + "b"},
                {"Closest hit", McTheme.fmt2(m.minHitDistance) + "b"},
                {"Farthest hit", McTheme.fmt2(m.maxHitDistance) + "b"},
                {"In ideal range", McTheme.fmtPct(m.idealRangePct)},
                {"Too close (<1.65b)", String.valueOf(m.overextensions)},
                {"Out-of-reach swings", String.valueOf(m.outOfReachSwings)}
        });

        int ry = drawSectionBox(g, x + colW + 10, y, colW, "Aim & Knockback", McTheme.GOOD_BLUE, new String[][]{
                {"Sprint time", McTheme.fmtPct(m.sprintRatioPct)},
                {"Air / jump time", McTheme.fmtPct(m.jumpRatioPct)},
                {"Crosshair on target", McTheme.fmtPct(m.crosshairOnTargetPct)},
                {"Avg aim offset", m.avgAimOffsetDeg == null ? "—" : McTheme.fmt1(m.avgAimOffsetDeg) + "°"},
                {"Knockbacks taken", String.valueOf(m.knockbacksTaken)},
                {"Avg KB recovery", McTheme.fmtMs(m.avgKbRecoveryMs)},
                {"Avg KB gap", m.avgKbSpacingDelta == null ? "—" : "+" + McTheme.fmt2(m.avgKbSpacingDelta) + "b"}
        });

        int nextY = Math.max(ly, ry) + 8;
        int sbH = 62;
        McTheme.drawInsetSlot(g, x, nextY, w, sbH, 0xFF0E0E12);
        McTheme.drawText(g, font, "Strafe Balance", x + 8, nextY + 6, McTheme.TEXT_WHITE, true);

        double leftPct = m.leftStrafePct != null ? m.leftStrafePct : 0.0;
        double rightPct = m.rightStrafePct != null ? m.rightStrafePct : 0.0;
        double sum = leftPct + rightPct;
        double leftShare = sum > 0.1 ? (leftPct * 100.0 / sum) : 50.0;

        McTheme.drawText(g, font, "Left " + McTheme.fmtPct0(m.leftStrafePct), x + 8, nextY + 20, McTheme.GOOD_BLUE, false);
        String rightLbl = "Right " + McTheme.fmtPct0(m.rightStrafePct);
        McTheme.drawText(g, font, rightLbl, x + w - McTheme.textWidth(font, rightLbl) - 8, nextY + 20, McTheme.TEXT_WHITE, false);

        int barX = x + 8;
        int barY = nextY + 32;
        int barW = w - 16;
        McTheme.drawInsetSlot(g, barX, barY, barW, 8, 0xFF060608);
        int splitX = barX + 1 + (int) Math.round(((barW - 2) * leftShare) / 100.0);
        g.fill(barX + 1, barY + 1, splitX, barY + 7, McTheme.TEXT_WHITE);
        g.fill(splitX, barY + 1, barX + barW - 1, barY + 7, 0xFF52525E);

        String streak = m.maxRepeatedStrafeExchanges >= 3 && m.repeatedStrafeSide != null
                ? "Switches: " + m.strafeSwitches + "  ·  Repeated " + m.repeatedStrafeSide.toLowerCase(Locale.ROOT) + " " + m.maxRepeatedStrafeExchanges + " trades in a row"
                : "Direction switches: " + m.strafeSwitches;
        McTheme.drawText(g, font, streak, x + 8, nextY + 46, McTheme.TEXT_MUTED, false);

        return nextY + sbH + 8;
    }

    private int renderItemsData(GuiGraphics g, FightRecord fight, int x, int y, int w) {
        if (fight == null) return y;
        FightMetrics m = fight.metrics;
        int colW = (w - 10) / 2;

        int ly = drawSectionBox(g, x, y, colW, "Defense & Survival", McTheme.TEXT_LIGHT, new String[][]{
                {"Hits taken", String.valueOf(m.hitsTaken)},
                {"Lowest HP", McTheme.fmt1(m.lowestSelfHp)},
                {"Drops below 4 hearts", String.valueOf(m.timesBelowFourHearts)},
                {"Your totems popped", String.valueOf(m.selfTotemsPopped)},
                {"Enemy totems popped", String.valueOf(m.oppTotemsPopped)},
                {"Shield blocks", String.valueOf(m.shieldBlocks)},
                {"Shield broken", String.valueOf(m.shieldDisablesTaken)},
                {"Lowest armor %", McTheme.fmtPct0(m.lowestArmorDurabilityPct)}
        });

        int ry = drawSectionBox(g, x + colW + 10, y, colW, "Consumables & Utility", McTheme.TEXT_LIGHT, new String[][]{
                {"Splash pots thrown", String.valueOf(m.potionsThrown)},
                {"Avg HP when potting", McTheme.fmt1(m.avgPotSelfHp)},
                {"Panic / Mid-pot hits", m.panicPots + " / " + m.hitsTakenDuringPot},
                {"Strength / Speed", McTheme.fmtPct0(m.strengthUptimePct) + " / " + McTheme.fmtPct0(m.speedUptimePct)},
                {"Totem restock", McTheme.fmtMs(m.avgTotemRestockMs) + (m.slowTotemRestocks > 0 ? " (" + m.slowTotemRestocks + " slow)" : "")},
                {"Golden apples / XP", m.gapplesEaten + " / " + m.xpBottlesThrown},
                {"Ender pearls", String.valueOf(m.pearlsThrown)},
                {"Wind charges", String.valueOf(m.windChargesUsed)},
                {"Bow / Crossbow shots", String.valueOf(m.projectilesFired)},
                {"Cobwebs / Buckets", m.cobwebsPlaced + " / " + m.bucketsUsed}
        });

        return Math.max(ly, ry) + 8;
    }

    private int renderTimelineData(GuiGraphics g, FightRecord fight, int x, int y, int w, int mouseX, int mouseY, int clipTop) {
        if (fight == null) return y;

        int chartH = 78;
        McTheme.drawInsetSlot(g, x, y, w, chartH, 0xFF0E0E12);
        McTheme.drawText(g, font, "Health", x + 8, y + 6, McTheme.TEXT_WHITE, true);
        McTheme.drawText(g, font, "■ You", x + w - 92, y + 6, McTheme.TEXT_WHITE, false);
        McTheme.drawText(g, font, "■ Enemy", x + w - 50, y + 6, McTheme.TEXT_MUTED, false);
        renderHpGraph(g, fight.hpSamples, x + 8, y + 19, w - 16, chartH - 25);
        y += chartH + 10;

        int fx = x;
        for (String filter : TIMELINE_FILTERS) {
            int fw = McTheme.textWidth(font, filter) + 12;
            boolean active = filter.equals(timelineFilter);
            int top = Math.max(clipTop, y);
            int bot = Math.min(this.height - 8, y + 15);
            boolean vis = bot > top;
            drawMinimalButton(g, fx, y, fw, 15, filter, mouseX, mouseY, active, McTheme.GOOD_BLUE, () -> {
                if (vis) {
                    timelineFilter = filter;
                    dataScroll = 0;
                }
            });
            fx += fw + 4;
        }
        y += 20;

        int shown = 0;
        for (CombatEvent ev : fight.events) {
            if (!"ALL".equals(timelineFilter) && !timelineFilter.equals(ev.type.getCategory())) continue;
            g.fill(x, y, x + w, y + 15, (shown % 2 == 0) ? 0xFF0B0B0E : 0xFF0F0F13);
            McTheme.drawText(g, font, ev.formattedTimestamp(), x + 6, y + 3, McTheme.TEXT_MUTED, false);
            McTheme.drawText(g, font, ev.type.getTag(), x + 66, y + 3, ev.type.getColor(), false);
            String detail = ev.detail != null ? ev.detail : "";
            if (ev.distance != null) detail += String.format(Locale.ROOT, " (%.2fb)", ev.distance);
            int dx = x + 158;
            com.pvpreview.tracker.MoveAnnotator.Grade grade = com.pvpreview.tracker.MoveAnnotator.annotateEvent(fight, ev);
            int badgeReserve = 0;
            if (grade != null) {
                String gTxt = grade.glyph + " " + grade.label;
                int gw = McTheme.textWidth(font, gTxt) + 8;
                int gx = x + w - gw - 4;
                g.fill(gx, y + 2, gx + gw, y + 13, (grade.color & 0x00FFFFFF) | 0x2B000000);
                g.renderOutline(gx, y + 2, gw, 11, (grade.color & 0x00FFFFFF) | 0x99000000);
                McTheme.drawText(g, font, gTxt, gx + 4, y + 4, grade.color, true);
                badgeReserve = gw + 10;
            }
            McTheme.drawText(g, font, McTheme.trimText(font, detail, Math.max(40, x + w - 6 - dx - badgeReserve)), dx, y + 3, McTheme.TEXT_LIGHT, false);
            y += 16;
            shown++;
        }
        if (shown == 0) {
            McTheme.drawText(g, font, "No events for this filter.", x + 4, y + 6, McTheme.TEXT_MUTED, false);
            y += 20;
        }
        return y + 8;
    }

    private int renderOpponentsData(GuiGraphics g, int x, int y, int w, int mouseX, int mouseY, int clipTop) {
        List<FightStorage.OpponentSummary> opps = PvPReviewClient.getStorage().getOpponentSummaries();
        g.fill(x, y, x + w, y + 15, 0xFF0E0E12);
        McTheme.drawText(g, font, "Opponent", x + 8, y + 4, McTheme.TEXT_DIM, false);
        McTheme.drawText(g, font, "Mode", x + 140, y + 4, McTheme.TEXT_DIM, false);
        McTheme.drawText(g, font, "W-L-D", x + 220, y + 4, McTheme.TEXT_DIM, false);
        McTheme.drawText(g, font, "Hit%", x + 286, y + 4, McTheme.TEXT_DIM, false);
        McTheme.drawText(g, font, "Dmg +/-", x + w - 56, y + 4, McTheme.TEXT_DIM, false);
        y += 17;

        if (opps.isEmpty()) {
            McTheme.drawText(g, font, "No opponents recorded yet.", x + 8, y + 8, McTheme.TEXT_MUTED, false);
            return y + 24;
        }

        for (FightStorage.OpponentSummary o : opps) {
            int top = Math.max(clipTop, y);
            int bot = Math.min(this.height - 8, y + 18);
            boolean hovered = !showSettings && bot > top && mouseX >= x && mouseX < x + w && mouseY >= top && mouseY < bot;
            g.fill(x, y, x + w, y + 18, hovered ? 0xFF16161C : 0xCC0A0A0D);
            McTheme.drawText(g, font, McTheme.trimText(font, o.opponentName, 126), x + 8, y + 5, McTheme.TEXT_WHITE, false);
            McTheme.drawText(g, font, o.topMode.getDisplayName(), x + 140, y + 5, McTheme.TEXT_LIGHT, false);
            McTheme.drawText(g, font, o.wins + "-" + o.losses + "-" + o.draws, x + 220, y + 5, McTheme.TEXT_LIGHT, false);
            McTheme.drawText(g, font, McTheme.fmtPct0(o.avgHitConfirmPct), x + 286, y + 5, McTheme.GOOD_BLUE, false);
            String diff = o.avgDamageDiff == null ? "—" : String.format(Locale.ROOT, "%+.1f", o.avgDamageDiff);
            int diffCol = o.avgDamageDiff == null ? McTheme.TEXT_DIM : (o.avgDamageDiff >= 0 ? McTheme.GOOD_BLUE : McTheme.REDSTONE);
            McTheme.drawText(g, font, diff, x + w - 56, y + 5, diffCol, false);

            if (bot > top) {
                String targetOpp = o.opponentName;
                hitBoxes.add(new HitBox(x, top, w, bot - top, () -> {
                    opponentFilter = targetOpp;
                    activeTab = ReviewTab.OVERVIEW;
                    refreshMatches(true);
                }));
            }
            y += 20;
        }
        return y + 8;
    }

    private int renderYourStatsData(GuiGraphics g, int x, int y, int w) {
        FightStorage.PlayerStats ps = PvPReviewClient.getStorage().getPlayerStats();
        List<FightRecord> allMatches = PvPReviewClient.getStorage().getAllMatches();
        com.pvpreview.tactics.TierEstimator.TierResult overallTier = com.pvpreview.tactics.TierEstimator.estimateOverall(allMatches);

        // Estimated Mechanical Tier banner (@blob_fish)
        int tierH = 38;
        McTheme.drawInsetSlot(g, x, y, w, tierH, 0xFF0E0E12);
        g.fill(x + 1, y + 1, x + 4, y + tierH - 1, overallTier.color());
        McTheme.drawText(g, font, "Estimated Tier (Mechanics)", x + 12, y + 7, McTheme.TEXT_WHITE, true);
        String tierDesc = overallTier.sampleCount() >= 3
                ? "Mechanics score " + overallTier.score() + "/100 across " + overallTier.sampleCount() + " matches (not an official rank)"
                : "Play at least 3 matches to unlock your mechanical tier estimate (" + overallTier.sampleCount() + "/3)";
        McTheme.drawText(g, font, McTheme.trimText(font, tierDesc, w - 95), x + 12, y + 21, McTheme.TEXT_MUTED, false);
        String badgeLbl = overallTier.label();
        int bw = McTheme.textWidth(font, badgeLbl) + 16;
        g.fill(x + w - bw - 8, y + 10, x + w - 8, y + 28, 0xFF181922);
        g.renderOutline(x + w - bw - 8, y + 10, bw, 18, overallTier.color());
        g.drawCenteredString(font, badgeLbl, x + w - 8 - bw / 2, y + 15, overallTier.color());
        y += tierH + 8;

        int colW = (w - 10) / 2;

        long totalMin = ps.totalDurationMs / 60000L;
        String timeStr = totalMin >= 60 ? (totalMin / 60) + "h " + (totalMin % 60) + "m" : totalMin + "m";

        int ly = drawSectionBox(g, x, y, colW, "Career Summary", McTheme.GOOD_BLUE, new String[][]{
                {"Matches played", String.valueOf(ps.totalMatches)},
                {"Record (W-L-D)", ps.wins + "-" + ps.losses + "-" + ps.draws},
                {"Win rate", McTheme.fmtPct(ps.winRatePct)},
                {"Win streak", ps.currentWinStreak + "W (Best " + ps.bestWinStreak + "W)"},
                {"Favorite mode", ps.favoriteMode.getDisplayName()},
                {"Time fought", timeStr}
        });

        int ry = drawSectionBox(g, x + colW + 10, y, colW, "Career Averages", McTheme.GOOD_BLUE, new String[][]{
                {"Avg hit rate", McTheme.fmtPct(ps.avgHitConfirmPct)},
                {"Avg swing charge", McTheme.fmtPct(ps.avgCooldownPct)},
                {"Avg damage dealt", McTheme.fmt1(ps.avgDamageDealt)},
                {"Best combo", ps.bestCombo + " hits"},
                {"Stun slams / Mace", ps.totalStunSlamsLanded + "/" + ps.totalStunSlamAttempts + " · " + ps.totalMaceSmashesLanded + " smashes"}
        });

        int nextY = Math.max(ly, ry) + 8;

        int modeRows = Math.max(1, ps.modeWld.size());
        int boxH = 30 + modeRows * 15;
        McTheme.drawInsetSlot(g, x, nextY, w, boxH, 0xFF0E0E12);
        McTheme.drawText(g, font, "By Mode", x + 8, nextY + 6, McTheme.TEXT_WHITE, true);
        int my = nextY + 20;
        if (ps.modeWld.isEmpty()) {
            McTheme.drawText(g, font, "Play a match to start tracking your career stats.", x + 8, my, McTheme.TEXT_MUTED, false);
        } else {
            for (var entry : ps.modeWld.entrySet()) {
                PvPMode mode = entry.getKey();
                int[] wld = entry.getValue();
                int total = wld[0] + wld[1] + wld[2];
                int dec = wld[0] + wld[1];
                String wr = dec > 0 ? String.format(Locale.ROOT, "%.0f%% WR", (wld[0] * 100.0) / dec) : "—";
                com.pvpreview.tactics.TierEstimator.TierResult mTier = com.pvpreview.tactics.TierEstimator.estimateForMode(allMatches, mode);
                McTheme.drawText(g, font, mode.getDisplayName(), x + 8, my, mode.getColor(), false);
                McTheme.drawText(g, font, total + " games", x + 115, my, McTheme.TEXT_MUTED, false);
                McTheme.drawText(g, font, wld[0] + "W - " + wld[1] + "L - " + wld[2] + "D", x + 190, my, McTheme.TEXT_LIGHT, false);
                String tLbl = mTier.sampleCount() >= 3 ? mTier.label() : "—";
                McTheme.drawText(g, font, tLbl, x + w - 95, my, mTier.color(), true);
                McTheme.drawText(g, font, wr, x + w - McTheme.textWidth(font, wr) - 8, my, McTheme.GOOD_BLUE, false);
                my += 15;
            }
        }
        return nextY + boxH + 8;
    }

    private int renderCompareData(GuiGraphics g, FightRecord matchA, int x, int y, int w, int mouseX, int mouseY) {
        List<FightRecord> all = PvPReviewClient.getStorage().getAllMatches();
        if (matchA == null || all.size() < 2) {
            McTheme.drawInsetSlot(g, x, y, w, 54, 0xFF0E0E12);
            g.drawCenteredString(font, "Play at least 2 matches to compare side-by-side.", x + w / 2, y + 22, McTheme.TEXT_MUTED);
            return y + 62;
        }
        if (compareTarget == null || compareTarget.id.equals(matchA.id)) {
            for (FightRecord cand : all) {
                if (!cand.id.equals(matchA.id) && cand.mode == matchA.mode) {
                    compareTarget = cand;
                    break;
                }
            }
            if (compareTarget == null || compareTarget.id.equals(matchA.id)) {
                for (FightRecord cand : all) {
                    if (!cand.id.equals(matchA.id)) {
                        compareTarget = cand;
                        break;
                    }
                }
            }
        }
        FightRecord matchB = compareTarget;

        // Top Comparison Selector Bar
        McTheme.drawInsetSlot(g, x, y, w, 28, 0xFF0E0E12);
        String nameA = "Match A: vs " + (matchA.opponentName != null ? matchA.opponentName : "Opp") + " (" + niceResult(matchA.result) + ")";
        String nameB = "Match B: vs " + (matchB.opponentName != null ? matchB.opponentName : "Opp") + " (" + niceResult(matchB.result) + ")";
        McTheme.drawText(g, font, McTheme.trimText(font, nameA, w / 2 - 20), x + 8, y + 10, McTheme.TEXT_WHITE, false);
        int swBtnW = Math.min(w / 2 - 12, Math.max(120, McTheme.textWidth(font, nameB) + 18));
        drawMinimalButton(g, x + w - swBtnW - 6, y + 5, swBtnW, 18,
                McTheme.trimText(font, nameB, swBtnW - 10), mouseX, mouseY, true, McTheme.ACCENT_RED_BRIGHT, () -> {
                    int curIdx = -1;
                    for (int i = 0; i < all.size(); i++) {
                        if (all.get(i).id.equals(matchB.id)) {
                            curIdx = i;
                            break;
                        }
                    }
                    for (int step = 1; step <= all.size(); step++) {
                        FightRecord next = all.get((curIdx + step) % all.size());
                        if (!next.id.equals(matchA.id)) {
                            compareTarget = next;
                            break;
                        }
                    }
                });
        y += 36;

        // Dual Overlaid HP Curve Graph (Match A = White, Match B = Crimson)
        int chartH = 74;
        McTheme.drawInsetSlot(g, x, y, w, chartH, 0xFF0E0E12);
        McTheme.drawText(g, font, "Health Curve Comparison", x + 8, y + 6, McTheme.TEXT_WHITE, true);
        McTheme.drawText(g, font, "■ Match A", x + w - 116, y + 6, McTheme.TEXT_WHITE, false);
        McTheme.drawText(g, font, "■ Match B", x + w - 58, y + 6, McTheme.ACCENT_RED_BRIGHT, false);
        renderDualHpGraph(g, matchA.hpSamples, matchB.hpSamples, x + 8, y + 19, w - 16, chartH - 25);
        y += chartH + 10;

        // Side-by-side stat comparison rows
        FightMetrics a = matchA.metrics != null ? matchA.metrics : new FightMetrics();
        FightMetrics b = matchB.metrics != null ? matchB.metrics : new FightMetrics();
        String[][] rows = {
                {"Hit confirm %", McTheme.fmtPct(a.hitConfirmRatePct), McTheme.fmtPct(b.hitConfirmRatePct), fmtDeltaPct(a.hitConfirmRatePct, b.hitConfirmRatePct)},
                {"Avg reach", a.avgAttackDistance != null ? McTheme.fmt1(a.avgAttackDistance) + "b" : "—", b.avgAttackDistance != null ? McTheme.fmt1(b.avgAttackDistance) + "b" : "—", fmtDeltaNum(a.avgAttackDistance, b.avgAttackDistance, "b", false)},
                {"Ideal range %", McTheme.fmtPct(a.idealRangePct), McTheme.fmtPct(b.idealRangePct), fmtDeltaPct(a.idealRangePct, b.idealRangePct)},
                {"Exchanges won", String.valueOf(a.exchangesWon), String.valueOf(b.exchangesWon), fmtDeltaInt(a.exchangesWon, b.exchangesWon)},
                {"Damage dealt", McTheme.fmt1(a.totalDamageDealt), McTheme.fmt1(b.totalDamageDealt), fmtDeltaNum(a.totalDamageDealt, b.totalDamageDealt, "", true)},
                {"Damage taken", McTheme.fmt1(a.totalDamageTaken), McTheme.fmt1(b.totalDamageTaken), fmtDeltaNum(a.totalDamageTaken, b.totalDamageTaken, "", false)},
                {"Best combo", a.longestComboDealt + " hits", b.longestComboDealt + " hits", fmtDeltaInt(a.longestComboDealt, b.longestComboDealt)},
                {"Healing / Pots", a.potionsThrown + "p / " + a.gapplesEaten + "g", b.potionsThrown + "p / " + b.gapplesEaten + "g", ""}
        };
        int boxH = 26 + rows.length * 16;
        McTheme.drawInsetSlot(g, x, y, w, boxH, 0xFF0E0E12);
        McTheme.drawText(g, font, "Metric", x + 10, y + 7, McTheme.TEXT_MUTED, false);
        McTheme.drawText(g, font, "Match A", x + w / 2 - 40, y + 7, McTheme.TEXT_WHITE, false);
        McTheme.drawText(g, font, "Match B", x + w / 2 + 52, y + 7, McTheme.ACCENT_RED_BRIGHT, false);
        McTheme.drawText(g, font, "Delta (A-B)", x + w - 74, y + 7, McTheme.TEXT_MUTED, false);
        int ry = y + 23;
        for (String[] r : rows) {
            McTheme.drawText(g, font, r[0], x + 10, ry, McTheme.TEXT_LIGHT, false);
            McTheme.drawText(g, font, r[1], x + w / 2 - 40, ry, McTheme.TEXT_WHITE, false);
            McTheme.drawText(g, font, r[2], x + w / 2 + 52, ry, McTheme.TEXT_LIGHT, false);
            int dCol = r[3].startsWith("+") ? 0xFF55FF55 : (r[3].startsWith("-") ? McTheme.ACCENT_RED_BRIGHT : McTheme.TEXT_MUTED);
            McTheme.drawText(g, font, r[3].isEmpty() ? "—" : r[3], x + w - 74, ry, dCol, false);
            ry += 16;
        }
        return y + boxH + 10;
    }

    private void renderDualHpGraph(GuiGraphics g, List<HpSample> sA, List<HpSample> sB, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + 1, 0x22FFFFFF);
        g.fill(x, y + h / 2, x + w, y + h / 2 + 1, 0x16FFFFFF);
        g.fill(x, y + h - 1, x + w, y + h, 0x22FFFFFF);
        double maxHp = 22.0;
        if (sA != null) for (HpSample s : sA) if (s.selfHp != null && s.selfHp > maxHp) maxHp = s.selfHp;
        if (sB != null) for (HpSample s : sB) if (s.selfHp != null && s.selfHp > maxHp) maxHp = s.selfHp;
        drawNormalizedSelfCurve(g, sB, x, y, w, h, maxHp, McTheme.ACCENT_RED_BRIGHT);
        drawNormalizedSelfCurve(g, sA, x, y, w, h, maxHp, McTheme.TEXT_WHITE);
    }

    private static void drawNormalizedSelfCurve(GuiGraphics g, List<HpSample> samples, int x, int y, int w, int h, double maxHp, int col) {
        if (samples == null || samples.size() < 2) return;
        int n = samples.size();
        for (int i = 0; i < n - 1; i++) {
            HpSample a = samples.get(i);
            HpSample b = samples.get(i + 1);
            if (a.selfHp == null || b.selfHp == null) continue;
            int x0 = x + 2 + (w - 6) * i / (n - 1);
            int x1 = x + 2 + (w - 6) * (i + 1) / (n - 1);
            int y0 = y + h - 2 - (int) Math.round((Math.min(maxHp, a.selfHp) / maxHp) * (h - 4));
            int y1 = y + h - 2 - (int) Math.round((Math.min(maxHp, b.selfHp) / maxHp) * (h - 4));
            McTheme.drawLine(g, x0, y0, x1, y1, col);
        }
    }

    private static String fmtDeltaPct(Double a, Double b) {
        if (a == null || b == null) return "";
        double d = a - b;
        return String.format(Locale.ROOT, "%+.0f%%", d);
    }

    private static String fmtDeltaNum(Double a, Double b, String unit, boolean higherBetter) {
        if (a == null || b == null) return "";
        double d = a - b;
        return String.format(Locale.ROOT, "%+.1f%s", d, unit);
    }

    private static String fmtDeltaInt(int a, int b) {
        int d = a - b;
        return d == 0 ? "0" : String.format(Locale.ROOT, "%+d", d);
    }

    private static boolean isMistakeEvent(CombatEvent ev) {
        if (ev == null || ev.type == null) return false;
        if (ev.type == CombatEventType.MISS || ev.type == CombatEventType.STUN_SLAM_MISS) return true;
        if (ev.detail == null) return false;
        String d = ev.detail.toLowerCase(Locale.ROOT);
        return d.contains("slow ") || d.contains("panic") || d.contains("mid-pot") || d.contains("without firing");
    }

    private static CombatEvent findActiveReplayMistake(List<CombatEvent> events, long tMs) {
        if (events == null) return null;
        CombatEvent best = null;
        long bestDiff = 1400L;
        for (CombatEvent ev : events) {
            if (!isMistakeEvent(ev)) continue;
            long diff = Math.abs(ev.relMs - tMs);
            if (diff <= bestDiff) {
                bestDiff = diff;
                best = ev;
            }
        }
        return best;
    }

    private static CombatEvent findNextReplayMistake(List<CombatEvent> events, long curMs) {
        if (events == null) return null;
        CombatEvent first = null;
        for (CombatEvent ev : events) {
            if (!isMistakeEvent(ev)) continue;
            if (first == null) first = ev;
            if (ev.relMs > curMs + 250L) return ev;
        }
        return first;
    }

    private static String findMatchingAiMistakeNote(FightRecord fight, String tsStr) {
        if (fight == null || fight.coachBetter == null || tsStr == null) return null;
        for (String b : fight.coachBetter) {
            if (b != null && b.contains(tsStr)) {
                return b.trim();
            }
        }
        return null;
    }

    private String buildQuickStatLine(FightRecord fight) {
        FightMetrics m = fight.metrics != null ? fight.metrics : new FightMetrics();
        PvPMode mode = fight.mode != null ? fight.mode : PvPMode.DUEL;
        List<String> parts = new ArrayList<>();
        if (m.hitConfirmRatePct != null) {
            parts.add(McTheme.fmtPct0(m.hitConfirmRatePct) + " hits");
        } else if (m.confirmedHits > 0) {
            parts.add(m.confirmedHits + " hits");
        }
        if (m.totalDamageDealt != null) {
            parts.add(McTheme.fmt1(m.totalDamageDealt) + " dmg");
        }
        if (m.longestComboDealt > 0) {
            parts.add(m.longestComboDealt + "-hit combo");
        }
        if (mode == PvPMode.SPEARMACE || mode == PvPMode.MACE) {
            if (m.stunSlamAttempts > 0) {
                parts.add(m.stunSlamsLanded + "/" + m.stunSlamAttempts + " stun slams");
            } else if (m.maceSmashes > 0) {
                parts.add(m.maceSmashConfirmed + "/" + m.maceSmashes + " smashes");
            }
        } else if (mode == PvPMode.CRYSTAL && m.crystalsDetonated > 0) {
            parts.add(m.crystalsDetonated + " crystals");
        } else if ((mode == PvPMode.CART_HT || mode == PvPMode.CART_LT) && m.tntCartsPlaced > 0) {
            parts.add(m.tntCartsDetonated + "/" + m.tntCartsPlaced + " carts");
        }
        return parts.isEmpty() ? "No combat stats yet" : String.join(" · ", parts);
    }

    private void copyMatchSummary(FightRecord fight) {
        PvPMode mode = fight.mode != null ? fight.mode : PvPMode.DUEL;
        StringBuilder sb = new StringBuilder();
        sb.append("vs ").append(fight.opponentName)
                .append(" · ").append(mode.getDisplayName())
                .append(" · ").append(niceResult(fight.result))
                .append(" (").append(fight.formattedDuration()).append(")\n");
        sb.append(buildQuickStatLine(fight)).append("\n");
        List<String> well = fight.aiReviewed && !fight.coachWell.isEmpty()
                ? fight.coachWell : LocalCoachEngine.analyzeWell(fight);
        List<String> better = fight.aiReviewed && !fight.coachBetter.isEmpty()
                ? fight.coachBetter : LocalCoachEngine.analyzeBetter(fight);
        for (String w : well) sb.append("+ ").append(w).append("\n");
        for (String b : better) sb.append("- ").append(b).append("\n");
        sb.append("pvptempo.com");
        Minecraft.getInstance().keyboardHandler.setClipboard(sb.toString());
    }

    private void renderHpGraph(GuiGraphics g, List<HpSample> samples, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + 1, 0x22FFFFFF);
        g.fill(x, y + h / 2, x + w, y + h / 2 + 1, 0x16FFFFFF);
        g.fill(x, y + h - 1, x + w, y + h, 0x22FFFFFF);

        if (samples == null || samples.size() < 2) {
            g.drawCenteredString(font, "Not enough health data", x + w / 2, y + h / 2 - 4, McTheme.TEXT_DIM);
            return;
        }

        double maxHp = 22.0;
        for (HpSample s : samples) {
            if (s.selfHp != null && s.selfHp > maxHp) maxHp = s.selfHp;
            if (s.oppHp != null && s.oppHp > maxHp) maxHp = s.oppHp;
        }

        int n = samples.size();
        for (int i = 0; i < n - 1; i++) {
            HpSample a = samples.get(i);
            HpSample b = samples.get(i + 1);
            int x0 = x + 2 + (w - 6) * i / (n - 1);
            int x1 = x + 2 + (w - 6) * (i + 1) / (n - 1);

            if (a.oppHp != null && b.oppHp != null) {
                int oy0 = y + h - 2 - (int) Math.round((Math.min(maxHp, a.oppHp) / maxHp) * (h - 4));
                int oy1 = y + h - 2 - (int) Math.round((Math.min(maxHp, b.oppHp) / maxHp) * (h - 4));
                McTheme.drawLine(g, x0, oy0, x1, oy1, McTheme.TEXT_MUTED);
            }
            if (a.selfHp != null && b.selfHp != null) {
                int sy0 = y + h - 2 - (int) Math.round((Math.min(maxHp, a.selfHp) / maxHp) * (h - 4));
                int sy1 = y + h - 2 - (int) Math.round((Math.min(maxHp, b.selfHp) / maxHp) * (h - 4));
                McTheme.drawLine(g, x0, sy0, x1, sy1, McTheme.TEXT_WHITE);
            }
        }
    }

    private static String getModVersionLabel() {
        return net.fabricmc.loader.api.FabricLoader.getInstance()
                .getModContainer("pvpreview")
                .map(c -> "v" + c.getMetadata().getVersion().getFriendlyString())
                .orElse("");
    }

    // ==================== SETTINGS MODAL ====================
    private void renderSettingsModal(GuiGraphics g, int mouseX, int mouseY) {
        hitBoxes.clear();
        g.fill(0, 0, this.width, this.height, 0xC4000000);

        ModConfig cfg = PvPReviewClient.getConfig();
        GeminiCoachService coach = PvPReviewClient.getCoachService();
        boolean lifetime = isLifetimeActive(cfg);

        int setW = Math.min(390, this.width - 28);
        int setH = Math.min(316, this.height - 24);
        int setX = (this.width - setW) / 2;
        int setY = Math.max(12, (this.height - setH) / 2);

        McTheme.drawRaisedPanel(g, setX, setY, setW, setH, McTheme.panelBg());
        g.fill(setX + 1, setY + 1, setX + setW - 1, setY + 3, McTheme.accent());

        // Header
        McTheme.drawTempoLogo(g, setX + 12, setY + 10);
        McTheme.drawText(g, font, "Settings", setX + 30, setY + 11, McTheme.TEXT_WHITE, true);
        String modVer = getModVersionLabel();
        if (!modVer.isEmpty()) {
            McTheme.drawText(g, font, modVer, setX + 30 + McTheme.textWidth(font, "Settings") + 6, setY + 11, McTheme.TEXT_DIM, false);
        }
        String status = coach.getStatusLabel(cfg);
        int closeX = setX + setW - 22;
        McTheme.drawText(g, font, status, closeX - McTheme.textWidth(font, status) - 8, setY + 11, McTheme.TEXT_MUTED, false);
        drawTextLink(g, closeX, setY + 7, 16, 16, "×", mouseX, mouseY, McTheme.TEXT_MUTED, McTheme.TEXT_WHITE, () -> {
            rebindingKey = null;
            showSettings = false;
            updateWidgetVisibility();
        });
        g.fill(setX + 1, setY + 27, setX + setW - 1, setY + 28, McTheme.divider());

        // Fixed footer geometry
        int footerH = 42;
        int bodyTop = setY + 32;
        int bodyBot = setY + setH - footerH;
        int bodyH = Math.max(60, bodyBot - bodyTop);

        // Compute total scrollable height
        int totalH = 0;
        totalH += 14; // ACCOUNT header
        if (!lifetime) totalH += 34; // License key box
        totalH += 44 + 8; // Usage card
        totalH += 24 + 4; // Estimated Tier row -> All Kits
        int recRows = 9 + (cfg.advancedRecordingSettings ? 1 : 0);
        totalH += 14 + recRows * 24 + 6; // RECORDING (incl. POV Replays, Quality, Advanced toggle + optional Resolution)
        totalH += 14 + 3 * 24 + 6; // KEYBINDS (3 clear rows)
        totalH += 14 + 42 + 24 + 8; // APPEARANCE (Theme 3-segment bar + Discord RPC)

        settingsMaxScroll = Math.max(0, totalH - bodyH);
        settingsScroll = Math.max(0, Math.min(settingsScroll, settingsMaxScroll));

        int padX = 14;
        int innerX = setX + padX;
        int innerW = setW - padX * 2 - (settingsMaxScroll > 0 ? 6 : 0);

        g.enableScissor(setX + 1, bodyTop, setX + setW - 1, bodyBot);
        int curY = bodyTop - settingsScroll;

        // 1) ACCOUNT
        curY = drawSettingsSectionHeader(g, innerX, curY, "ACCOUNT");
        if (!lifetime) {
            String mcUser = GeminiCoachService.getCurrentMcUsername();
            String accTitle = "Account: " + (mcUser.isEmpty() ? "Minecraft" : mcUser);
            String accSub = "Auto-linked by username · no key needed";
            curY = drawSettingsPillRow(g, innerX, curY, innerW, bodyTop, bodyBot,
                    accTitle, accSub, "Sync Account", false, mouseX, mouseY, () -> {
                        PvPReviewClient.getCoachService().invalidateWhitelistCache();
                        if (!mcUser.isEmpty()) {
                            PvPReviewClient.getCoachService().checkWhitelistAsync(cfg, mcUser).thenAccept(hit ->
                                    Minecraft.getInstance().execute(this::updateWidgetVisibility));
                        }
                        PvPReviewClient.getCoachService().refreshUsageAsync(cfg);
                        TempoCosmeticsManager.refreshAsync(cfg);
                    });
            curY += 4;
        }

        // Usage card
        McTheme.drawInsetSlot(g, innerX, curY, innerW, 42, McTheme.cardBg());
        boolean proPaid = coach.hasActivePro(cfg);
        int limit = coach.getLastMonthlyLimit();
        if (limit <= 0) {
            limit = lifetime ? 2_000_000 : (proPaid ? 1_000_000 : (cfg.isTrialActive() ? 25_000 : 0));
        }
        int used = Math.max(0, coach.getLastTokensUsed());
        String tierTitle = lifetime ? "Monthly AI Usage" : (proPaid ? "Monthly AI Usage" : (cfg.isTrialActive() ? "Free Trial Usage" : "AI Usage"));
        McTheme.drawText(g, font, tierTitle, innerX + 8, curY + 7, McTheme.TEXT_WHITE, false);
        if (limit > 0) {
            String capLbl = formatTokens(used) + " / " + formatTokens(limit);
            McTheme.drawText(g, font, capLbl, innerX + innerW - 8 - McTheme.textWidth(font, capLbl), curY + 7, McTheme.TEXT_LIGHT, false);
            double pct = Math.min(100.0, (used * 100.0) / limit);
            McTheme.drawProgressBar(g, innerX + 8, curY + 20, innerW - 16, 6, pct, McTheme.accent());
            String subLbl = lifetime ? "Lifetime plan · resets monthly"
                    : (proPaid ? "Pro plan · resets monthly" : "3-day trial · 25k tokens");
            drawScaledText(g, subLbl, innerX + 8, curY + 30, McTheme.TEXT_DIM, false, 0.80f);
        } else {
            drawScaledText(g, "Pro: 1M/mo  ·  Lifetime: 2M/mo", innerX + 8, curY + 22, McTheme.TEXT_MUTED, false, 0.82f);
        }
        curY += 50;

        // Estimated Mechanical Tier button -> jumps straight to Data -> Your Stats (all kits)
        com.pvpreview.tactics.TierEstimator.TierResult estTier =
                com.pvpreview.tactics.TierEstimator.estimateOverall(PvPReviewClient.getStorage().getAllMatches());
        String tierBtnLbl = estTier.label() + " · All Kits ->";
        curY = drawSettingsPillRow(g, innerX, curY, innerW, bodyTop, bodyBot,
                "Estimated Tier", "View your estimated tier for every kit",
                tierBtnLbl, estTier.sampleCount() >= 3, mouseX, mouseY, () -> {
                    rebindingKey = null;
                    showSettings = false;
                    activeTab = ReviewTab.DATA;
                    dataSection = ReviewTab.DataSection.YOUR_STATS;
                    dataScroll = 0;
                    updateWidgetVisibility();
                });
        curY += 4;

        // 2) RECORDING
        curY = drawSettingsSectionHeader(g, innerX, curY, "RECORDING");
        curY = drawSettingsToggleRow(g, innerX, curY, innerW, bodyTop, bodyBot,
                "Match Recording", "Auto-record PvP duels in the background",
                cfg.recordingEnabled, mouseX, mouseY, () -> {
                    cfg.recordingEnabled = !cfg.recordingEnabled;
                    cfg.save();
                });

        String srvKey = com.pvpreview.tracker.CombatTracker.currentServerKey(Minecraft.getInstance());
        boolean srvEnabled = !cfg.isServerDisabled(srvKey);
        String srvDesc = (srvKey == null || srvKey.isBlank()) ? "Toggle recording on current server" : "Record fights on " + srvKey;
        curY = drawSettingsToggleRow(g, innerX, curY, innerW, bodyTop, bodyBot,
                "This Server", srvDesc,
                srvEnabled, mouseX, mouseY, () -> cfg.toggleServerDisabled(srvKey));

        curY = drawSettingsPillRow(g, innerX, curY, innerW, bodyTop, bodyBot,
                "Idle Match End", "Auto-save fight after no hits for...",
                cfg.autoEndSeconds <= 0 ? "Off" : (cfg.autoEndSeconds + "s"), false, mouseX, mouseY, () -> {
                    cfg.autoEndSeconds = switch (cfg.autoEndSeconds) {
                        case 30 -> 45;
                        case 45 -> 90;
                        case 90 -> 0;
                        default -> 30;
                    };
                    cfg.save();
                });

        curY = drawSettingsToggleRow(g, innerX, curY, innerW, bodyTop, bodyBot,
                "Chat Save Notice", "Show a chat message when a match saves",
                cfg.showSaveNotice, mouseX, mouseY, () -> {
                    cfg.showSaveNotice = !cfg.showSaveNotice;
                    cfg.save();
                });

        curY = drawSettingsToggleRow(g, innerX, curY, innerW, bodyTop, bodyBot,
                "Mob Testing", "Record fights against mobs (singleplayer test)",
                cfg.trackMobsForTesting, mouseX, mouseY, () -> {
                    cfg.trackMobsForTesting = !cfg.trackMobsForTesting;
                    cfg.save();
                });

        curY = drawSettingsToggleRow(g, innerX, curY, innerW, bodyTop, bodyBot,
                "POV Replays & 30s Clips (Pro)", "Opt-in video capture (OFF by default for 0% FPS impact)",
                cfg.replayRecordingEnabled, mouseX, mouseY, () -> {
                    cfg.replayRecordingEnabled = !cfg.replayRecordingEnabled;
                    cfg.save();
                });

        var qPreset = com.pvpreview.clip.ClipRecorderService.resolvePreset(cfg.replayQuality);
        curY = drawSettingsPillRow(g, innerX, curY, innerW, bodyTop, bodyBot,
                "Replay Quality", "Low = lightest FPS · High = smoothest POV video",
                qPreset.label(), false, mouseX, mouseY, () -> {
                    cfg.replayQuality = switch (qPreset.id()) {
                        case "LOW" -> "BALANCED";
                        case "BALANCED" -> "HIGH";
                        default -> "LOW";
                    };
                    cfg.save();
                });

        curY = drawSettingsToggleRow(g, innerX, curY, innerW, bodyTop, bodyBot,
                "Advanced Recording", "Unlock custom replay resolution (OFF by default)",
                cfg.advancedRecordingSettings, mouseX, mouseY, () -> {
                    cfg.advancedRecordingSettings = !cfg.advancedRecordingSettings;
                    cfg.save();
                });

        if (cfg.advancedRecordingSettings) {
            int resH = (cfg.replayResolutionHeight == 360 || cfg.replayResolutionHeight == 720) ? cfg.replayResolutionHeight : 480;
            curY = drawSettingsPillRow(g, innerX, curY, innerW, bodyTop, bodyBot,
                    "Replay Resolution", "Lower resolution = lighter GPU/FPS impact",
                    resH + "p", false, mouseX, mouseY, () -> {
                        cfg.replayResolutionHeight = switch (resH) {
                            case 360 -> 480;
                            case 480 -> 720;
                            default -> 360;
                        };
                        cfg.save();
                    });
        }

        curY = drawSettingsPillRow(g, innerX, curY, innerW, bodyTop, bodyBot,
                "PNG Save Folder", "Where exported match cards & clips save",
                MatchCardExporter.exportDirLabel(cfg.pngExportDir), false, mouseX, mouseY, () -> {
                    String cur = cfg.pngExportDir == null ? "screenshots" : cfg.pngExportDir.trim().toLowerCase(Locale.ROOT);
                    cfg.pngExportDir = switch (cur) {
                        case "screenshots", "" -> "desktop";
                        case "desktop" -> "downloads";
                        case "downloads" -> "pictures";
                        default -> "screenshots";
                    };
                    cfg.save();
                });
        curY += 6;

        // 3) KEYBINDS
        curY = drawSettingsSectionHeader(g, innerX, curY, "KEYBINDS");
        KeyMapping openKey = PvPReviewClient.getOpenReviewKey();
        KeyMapping splitKey = PvPReviewClient.getSplitFightKey();
        String openKeyVal = (rebindingKey != null && rebindingKey == openKey)
                ? "Press key..."
                : (openKey != null ? openKey.getTranslatedKeyMessage().getString() : ";");
        curY = drawSettingsPillRow(g, innerX, curY, innerW, bodyTop, bodyBot,
                "Open Tempo", "Open or close the match review screen",
                openKeyVal, rebindingKey == openKey, mouseX, mouseY, () ->
                        rebindingKey = (rebindingKey == openKey) ? null : openKey);

        String splitKeyVal = (rebindingKey != null && rebindingKey == splitKey)
                ? "Press key..."
                : (splitKey != null ? splitKey.getTranslatedKeyMessage().getString() : "'");
        curY = drawSettingsPillRow(g, innerX, curY, innerW, bodyTop, bodyBot,
                "Split Fight", "Manually end & save the current match",
                splitKeyVal, rebindingKey == splitKey, mouseX, mouseY, () ->
                        rebindingKey = (rebindingKey == splitKey) ? null : splitKey);

        KeyMapping clipKey = PvPReviewClient.getSaveClipKey();
        String clipKeyVal = (rebindingKey != null && rebindingKey == clipKey)
                ? "Press key..."
                : (clipKey != null ? clipKey.getTranslatedKeyMessage().getString() : "F8");
        curY = drawSettingsPillRow(g, innerX, curY, innerW, bodyTop, bodyBot,
                "Save 30s Clip (Pro)", "Export the last 30s of gameplay as .mp4",
                clipKeyVal, rebindingKey == clipKey, mouseX, mouseY, () ->
                        rebindingKey = (rebindingKey == clipKey) ? null : clipKey);
        curY += 6;

        // 4) APPEARANCE (Default | Modern | Minimal)
        curY = drawSettingsSectionHeader(g, innerX, curY, "APPEARANCE");
        if (curY + 38 >= bodyTop && curY <= bodyBot) {
            drawSettingsRowText(g, innerX, curY, innerW, "Theme", "Choose the menu look & feel");
        }
        int segY = curY + 20;
        if (segY >= bodyTop && segY + 18 <= bodyBot) {
            McTheme.drawInsetSlot(g, innerX, segY - 1, innerW, 20, McTheme.cardBg());
            int sGap = 3;
            int sW = (innerW - 4 - sGap * 2) / 3;
            int sx = innerX + 2;
            drawMinimalButton(g, sx, segY + 1, sW, 16, "Default", mouseX, mouseY, McTheme.isMinecraft(), McTheme.TEXT_WHITE, () -> {
                cfg.uiTheme = "MINECRAFT";
                McTheme.setStyle(cfg.uiTheme);
                cfg.save();
            });
            drawMinimalButton(g, sx + sW + sGap, segY + 1, sW, 16, "Modern", mouseX, mouseY, McTheme.isModern(), McTheme.TEXT_WHITE, () -> {
                cfg.uiTheme = "MODERN";
                McTheme.setStyle(cfg.uiTheme);
                cfg.save();
            });
            drawMinimalButton(g, sx + (sW + sGap) * 2, segY + 1, innerW - 4 - (sW + sGap) * 2, 16, "Minimal", mouseX, mouseY, McTheme.isEssential(), McTheme.TEXT_WHITE, () -> {
                cfg.uiTheme = "ESSENTIAL";
                McTheme.setStyle(cfg.uiTheme);
                cfg.save();
            });
        }
        curY += 42;
        curY = drawSettingsToggleRow(g, innerX, curY, innerW, bodyTop, bodyBot,
                "Discord Rich Presence", "Show active duel & kit on your Discord profile",
                cfg.discordRichPresence, mouseX, mouseY, () -> {
                    cfg.discordRichPresence = !cfg.discordRichPresence;
                    cfg.save();
                });

        g.disableScissor();

        if (settingsMaxScroll > 0) {
            drawScrollbar(g, setX + setW - 6, bodyTop, bodyH, settingsScroll, settingsMaxScroll);
        }

        // Clean fixed footer: Save & Close + subtle links
        g.fill(setX + 1, bodyBot, setX + setW - 1, bodyBot + 1, McTheme.divider());
        int footY = bodyBot + 6;
        int sampleW = 86;
        drawMinimalButton(g, setX + 14, footY, sampleW, 18, "+ Sample", mouseX, mouseY, false, McTheme.TEXT_WHITE, () -> {
            FightRecord sample = PvPReviewClient.getStorage().createSampleMatch();
            opponentFilter = null;
            refreshMatches(false);
            selectedMatch = sample;
            showSettings = false;
            updateWidgetVisibility();
        });

        drawMinimalButton(g, setX + 14 + sampleW + 6, footY, setW - 28 - sampleW - 6, 18,
                "Save & Close",
                mouseX, mouseY, true, McTheme.TEXT_WHITE, () -> {
                    cfg.save();
                    PvPReviewClient.getCoachService().invalidateWhitelistCache();
                    String mcUser = GeminiCoachService.getCurrentMcUsername();
                    if (!mcUser.isEmpty()) {
                        PvPReviewClient.getCoachService().checkWhitelistAsync(cfg, mcUser).thenAccept(hit ->
                                Minecraft.getInstance().execute(this::updateWidgetVisibility));
                    }
                    PvPReviewClient.getCoachService().refreshUsageAsync(cfg);
                    rebindingKey = null;
                    showSettings = false;
                    updateWidgetVisibility();
                });

        int linkY = footY + 21;
        int webW = McTheme.textWidth(font, "pvptempo.com") + 4;
        drawTextLink(g, setX + 12, linkY, webW, 12, "pvptempo.com", mouseX, mouseY,
                McTheme.TEXT_DIM, McTheme.TEXT_WHITE, () -> openExternalUrl("https://pvptempo.com"));
        int discW = McTheme.textWidth(font, "Join Discord") + 6;
        drawTextLink(g, setX + setW - discW - 12, linkY, discW, 12, "Join Discord", mouseX, mouseY,
                McTheme.TEXT_MUTED, McTheme.TEXT_WHITE, () -> openExternalUrl("https://discord.gg/GGhZqAeUzB"));
    }

    private int drawSettingsSectionHeader(GuiGraphics g, int x, int y, String title) {
        int col = McTheme.isMinecraft() ? McTheme.TEXT_DIM : McTheme.accent();
        drawScaledText(g, title, x, y + 2, col, true, 0.78f);
        return y + 14;
    }

    private void drawSettingsRowText(GuiGraphics g, int x, int y, int maxW, String title, String desc) {
        String t = McTheme.trimText(font, title, Math.max(30, maxW));
        McTheme.drawText(g, font, t, x + 2, y + 2, McTheme.TEXT_WHITE, false);
        String d = McTheme.trimText(font, desc, Math.max(30, (int) (maxW / 0.78f)));
        drawScaledText(g, d, x + 2, y + 12, McTheme.TEXT_DIM, false, 0.78f);
    }

    private int drawSettingsToggleRow(GuiGraphics g, int x, int y, int w, int clipTop, int clipBot,
                                      String title, String desc, boolean on, int mouseX, int mouseY, Runnable onToggle) {
        int h = 24;
        if (y + h >= clipTop && y <= clipBot) {
            boolean hovered = mouseX >= x && mouseX < x + w && mouseY >= Math.max(clipTop, y) && mouseY < Math.min(clipBot, y + h);
            if (hovered) {
                g.fill(x, y, x + w, y + h - 2, McTheme.isMinecraft() ? 0x10FFFFFF : 0x18FFFFFF);
            }
            drawSettingsRowText(g, x, y, w - 38, title, desc);
            int sw = 26, sh = 12;
            McTheme.drawToggleSwitch(g, x + w - sw - 2, y + 5, sw, sh, on, hovered);
            int cTop = Math.max(clipTop, y);
            int cBot = Math.min(clipBot, y + h);
            if (cBot > cTop) {
                hitBoxes.add(new HitBox(x, cTop, w, cBot - cTop, onToggle));
            }
        }
        return y + h;
    }

    private int drawSettingsPillRow(GuiGraphics g, int x, int y, int w, int clipTop, int clipBot,
                                    String title, String desc, String pillLbl, boolean active,
                                    int mouseX, int mouseY, Runnable onClick) {
        int h = 24;
        if (y + h >= clipTop && y <= clipBot) {
            drawSettingsRowText(g, x, y, w - 74, title, desc);
            int pw = Math.max(46, Math.min(72, sw(pillLbl, UI_FONT) + 14));
            int px = x + w - pw;
            int py = y + 3;
            if (py >= clipTop && py + 16 <= clipBot) {
                drawMinimalButton(g, px, py, pw, 16, pillLbl, mouseX, mouseY, active, McTheme.TEXT_WHITE, onClick);
            }
        }
        return y + h;
    }

    private static void openExternalUrl(String url) {
        if (url == null || !url.startsWith("https://")) return;
        try {
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            ProcessBuilder pb;
            if (os.contains("win")) {
                pb = new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url);
            } else if (os.contains("mac")) {
                pb = new ProcessBuilder("open", url);
            } else {
                pb = new ProcessBuilder("xdg-open", url);
            }
            pb.start();
        } catch (Exception ignored) {
        }
    }

    // ==================== CAPES LOCKER & COSMETICS MODAL ====================
    private void renderCapesModal(GuiGraphics g, int mouseX, int mouseY) {
        hitBoxes.clear();
        g.fill(0, 0, this.width, this.height, 0xC4000000);

        ModConfig cfg = PvPReviewClient.getConfig();
        String mcUser = GeminiCoachService.getCurrentMcUsername();
        boolean isOwner = TempoCosmeticsManager.isOwner(mcUser);
        boolean lifetime = isLifetimeActive(cfg) || isOwner;
        boolean hasPro = lifetime || PvPReviewClient.getCoachService().hasActivePro(cfg) || (cfg != null && cfg.isTrialActive());
        boolean hasEarlyAccess = lifetime;
        boolean hasDiscord = TempoCosmeticsManager.hasDiscordAccess(mcUser);
        String equipped = (cfg != null && cfg.selectedCape != null) ? cfg.selectedCape : "tempo_obsidian";
        if (previewCapeId == null || (TempoCosmeticsManager.isOwnerCape(previewCapeId) && !isOwner)) {
            previewCapeId = equipped;
        }

        boolean isOff = "none".equals(previewCapeId);
        int[] activePal = TempoCosmeticsManager.capePreviewColors(previewCapeId);
        String fxPreview = (previewKillEffect == null || previewKillEffect.isBlank())
                ? (cfg != null && cfg.killEffect != null ? cfg.killEffect : "none")
                : previewKillEffect;
        int fxAccent = switch (fxPreview.trim().toLowerCase(Locale.ROOT)) {
            case "tempo_dev_nova" -> 0xFFFF1E32;
            case "crimson" -> 0xFFE5192B;
            case "lightning" -> 0xFF38BDF8;
            case "gold" -> 0xFFF59E0B;
            case "void" -> 0xFFA855F7;
            case "frostbite" -> 0xFF7DD3FC;
            case "sakura" -> 0xFFF472B6;
            case "pulse" -> 0xFF5865F2;
            case "supernova" -> 0xFFFF6B00;
            default -> 0xFF71717A;
        };
        int accentCol = (cosmeticsTab == 1 || cosmeticsTab == 2) ? fxAccent : (isOff ? 0xFF71717A : activePal[4]);
        long now = System.currentTimeMillis();
        boolean equipFlash = now < capeEquipFlashMs;

        int modalW = Math.min(436, this.width - 24);
        int modalH = Math.min(278, this.height - 24);
        int mx = (this.width - modalW) / 2;
        int my = Math.max(12, (this.height - modalH) / 2);

        McTheme.drawRaisedPanel(g, mx, my, modalW, modalH, 0xFF09090D);
        g.fill(mx + 1, my + 1, mx + modalW - 1, my + 3, accentCol);

        McTheme.drawTempoLogo(g, mx + 12, my + 10);
        McTheme.drawText(g, font, "Cosmetics", mx + 30, my + 11, McTheme.TEXT_WHITE, true);

        int tabX = mx + 30 + McTheme.textWidth(font, "Cosmetics") + 14;
        String[] cosTabs = {"Capes", "Kill Effects", "Totem Effects"};
        for (int ti = 0; ti < cosTabs.length; ti++) {
            int tw = McTheme.textWidth(font, cosTabs[ti]) + 14;
            boolean activeTab = (cosmeticsTab == ti);
            int idx = ti;
            drawMinimalButton(g, tabX, my + 7, tw, 16, cosTabs[ti], mouseX, mouseY,
                    activeTab, activeTab ? accentCol : McTheme.TEXT_MUTED, () -> {
                        cosmeticsTab = idx;
                    });
            tabX += tw + 5;
        }

        int closeX = mx + modalW - 22;
        drawTextLink(g, closeX, my + 7, 16, 16, "×", mouseX, mouseY, McTheme.TEXT_MUTED, McTheme.TEXT_WHITE, () -> {
            showCapes = false;
            updateWidgetVisibility();
        });

        g.fill(mx + 1, my + 27, mx + modalW - 1, my + 28, McTheme.DIVIDER);

        String gwBanner = TempoCosmeticsManager.getActiveGiveawayBanner();
        int bannerOffset = 0;
        if (gwBanner != null && !gwBanner.isBlank()) {
            int bx = mx + 12;
            int by = my + 31;
            int bw = modalW - 24;
            int bh = 15;
            boolean bHov = mouseX >= bx && mouseX < bx + bw && mouseY >= by && mouseY < by + bh;
            g.fill(bx, by, bx + bw, by + bh, bHov ? 0xFF1E1419 : 0xFF140D11);
            g.renderOutline(bx, by, bw, bh, bHov ? McTheme.accent() : 0x55E5192B);
            g.fill(bx + 1, by + 1, bx + 3, by + bh - 1, McTheme.accent());
            drawScaledText(g, McTheme.trimText(font, gwBanner, (int) ((bw - 14) / 0.85f)),
                    bx + 8, by + 4, bHov ? McTheme.TEXT_WHITE : McTheme.TEXT_LIGHT, false, 0.85f);
            hitBoxes.add(new HitBox(bx, by, bw, bh, () -> openExternalUrl("https://discord.gg/GGhZqAeUzB")));
            bannerOffset = 19;
        }

        if (cosmeticsTab == 1 || cosmeticsTab == 2) {
            renderKillEffectsTab(g, cfg, hasPro, mx, my + bannerOffset, modalW, modalH - bannerOffset, mouseX, mouseY, now, cosmeticsTab == 2);
            return;
        }

        // Left column: Clean grouped cape list (OWNER for crvzr, DISCORD, PRO, EARLY ACCESS, BOOSTER, Off)
        int listX = mx + 12;
        int cardsStartY = my + 34 + bannerOffset;
        int listW = Math.max(146, Math.min(176, (modalW - 36) * 42 / 100));
        int footerReserve = 30;
        int cardsEndY = Math.max(cardsStartY + 40, my + modalH - footerReserve - 4);
        int availListH = cardsEndY - cardsStartY;

        java.util.List<String> rows = new java.util.ArrayList<>();
        if (isOwner) {
            rows.add("#OWNER");
            for (String id : TempoCosmeticsManager.OWNER_CAPE_IDS) rows.add(id);
        }
        rows.add("#DISCORD (FREE)");
        for (String id : TempoCosmeticsManager.DISCORD_CAPE_IDS) rows.add(id);
        rows.add("#PRO");
        for (String id : TempoCosmeticsManager.PRO_CAPE_IDS) rows.add(id);
        rows.add("#EARLY ACCESS");
        for (String id : TempoCosmeticsManager.EARLY_ACCESS_CAPE_IDS) rows.add(id);
        rows.add("#BOOSTER");
        for (String id : TempoCosmeticsManager.BOOSTER_CAPE_IDS) rows.add(id);
        rows.add("none");

        int rowH = 18;
        int headerH = 12;
        int rowGap = 2;
        int totalListH = 0;
        for (String r : rows) {
            totalListH += (r.startsWith("#") ? headerH : rowH) + rowGap;
        }
        capeListMaxScroll = Math.max(0, totalListH - availListH);
        capeListScroll = Math.max(0, Math.min(capeListScroll, capeListMaxScroll));

        int cardW = capeListMaxScroll > 0 ? listW - 5 : listW;
        g.enableScissor(listX, cardsStartY, listX + listW, cardsEndY);
        int curY = cardsStartY - capeListScroll;
        for (String entry : rows) {
            if (entry.startsWith("#")) {
                if (curY + headerH >= cardsStartY && curY <= cardsEndY) {
                    String hdr = entry.substring(1);
                    int hCol = "OWNER".equals(hdr) ? 0xFFE5192B
                            : (hdr.startsWith("DISCORD") ? 0xFF5865F2
                            : ("EARLY ACCESS".equals(hdr) ? 0xFFE8B948
                            : ("BOOSTER".equals(hdr) ? 0xFFFF73FA : McTheme.TEXT_DIM)));
                    McTheme.drawText(g, font, hdr, listX + 2, curY + 3, hCol, false);
                }
                curY += headerH + rowGap;
                continue;
            }

            String cid = entry;
            int ry = curY;
            curY += rowH + rowGap;
            if (ry + rowH < cardsStartY || ry > cardsEndY) continue;

            boolean isSelected = cid.equals(previewCapeId);
            boolean isEquipped = hasPro && cid.equals(equipped);
            boolean hovered = mouseX >= listX && mouseX < listX + cardW
                    && mouseY >= Math.max(cardsStartY, ry) && mouseY < Math.min(cardsEndY, ry + rowH);
            int[] pal = TempoCosmeticsManager.capePreviewColors(cid);
            int rowAccent = "none".equals(cid) ? 0xFF71717A : pal[4];

            int bg = isSelected ? 0xFF171722 : (hovered ? 0xFF111119 : 0xFF0C0C11);
            int border = isSelected ? rowAccent : (hovered ? 0xFF343444 : 0xFF1A1A23);
            g.fill(listX, ry, listX + cardW, ry + rowH, bg);
            g.renderOutline(listX, ry, cardW, rowH, border);
            if (isSelected) {
                g.fill(listX + 1, ry + 1, listX + 3, ry + rowH - 1, rowAccent);
            }

            int textY = ry + (rowH - 8) / 2;
            int textX = listX + 8;
            if (!"none".equals(cid)) {
                int swY = ry + (rowH - 10) / 2;
                g.fill(listX + 7, swY, listX + 13, swY + 10, pal[1]);
                g.fill(listX + 13, swY, listX + 16, swY + 10, pal[4]);
                g.renderOutline(listX + 6, swY - 1, 11, 12, 0xFF383844);
                textX = listX + 22;
            }

            boolean isAnim = TempoCosmeticsManager.isAnimatedCape(cid);
            int rightReserve = (isEquipped ? 14 : 6) + (isAnim ? 26 : 0);
            String lbl = McTheme.trimText(font, TempoCosmeticsManager.capeLabel(cid), Math.max(24, cardW - (textX - listX) - rightReserve));
            McTheme.drawText(g, font, lbl, textX, textY, isSelected ? McTheme.TEXT_WHITE : McTheme.TEXT_LIGHT, isSelected);

            if (isAnim) {
                String animBadge = "ANIM";
                int bx = listX + cardW - McTheme.textWidth(font, animBadge) - (isEquipped ? 15 : 6);
                McTheme.drawText(g, font, animBadge, bx, textY, rowAccent, false);
            }
            if (isEquipped) {
                String tag = "★";
                McTheme.drawText(g, font, tag, listX + cardW - McTheme.textWidth(font, tag) - 5, textY, rowAccent, false);
            }

            int clickTop = Math.max(cardsStartY, ry);
            int clickH = Math.min(cardsEndY, ry + rowH) - clickTop;
            if (clickH > 0) {
                String targetId = cid;
                hitBoxes.add(new HitBox(listX, clickTop, cardW, clickH, () -> previewCapeId = targetId));
            }
        }
        g.disableScissor();

        if (capeListMaxScroll > 0) {
            drawScrollbar(g, listX + listW - 3, cardsStartY, availListH, capeListScroll, capeListMaxScroll);
        }

        // Compact Pro Nametag Badge toggle at bottom of left column
        int badgeY = my + modalH - 28;
        boolean badgeOn = cfg != null && cfg.showProBadge;
        drawMinimalButton(g, listX, badgeY, listW, 18,
                "Nametag Badge: " + (badgeOn ? "ON" : "OFF"),
                mouseX, mouseY, hasPro && badgeOn, McTheme.TEXT_WHITE, () -> {
                    if (!hasPro || cfg == null) return;
                    cfg.showProBadge = !cfg.showProBadge;
                    cfg.save();
                    TempoCosmeticsManager.selectAsync(cfg, cfg.selectedCape, cfg.showProBadge);
                });

        // Right column: Clean Showcase Stage
        int stageX = listX + listW + 12;
        int stageW = mx + modalW - 12 - stageX;
        int stageY = my + 34 + bannerOffset;
        int stageH = modalH - 68 - bannerOffset;
        int stageCX = stageX + stageW / 2;

        int glowTop = isOff ? 0xFF101016 : ((accentCol & 0x00FFFFFF) | 0x28000000);
        g.fill(stageX, stageY, stageX + stageW, stageY + stageH, 0xFF0B0B10);
        g.fillGradient(stageX + 1, stageY + 1, stageX + stageW - 1, stageY + stageH * 2 / 3, glowTop, 0x000B0B10);
        g.renderOutline(stageX, stageY, stageW, stageH, equipFlash ? accentCol : 0xFF22222E);

        // Smooth floating cape preview (Elytra stays native Minecraft model)
        double bob = isOff ? 0.0 : Math.sin(now / 420.0) * 2.2;
        int capePx = Math.max(4, Math.min(7, (stageH - 54) / 16));
        int capeW = 10 * capePx;
        int capeX = stageCX - capeW / 2;
        int capeY = stageY + 14 + (int) Math.round(bob);
        drawCapePreview(g, capeX, capeY, capePx, previewCapeId, now);

        // Style pill + Title + Subtitle at bottom of stage
        int infoY = stageY + stageH - 34;
        String styleTag = TempoCosmeticsManager.capeTag(previewCapeId);
        int tagW = McTheme.textWidth(font, styleTag) + 8;
        String title = TempoCosmeticsManager.capeLabel(previewCapeId);
        int titleW = McTheme.textWidth(font, title);
        int hx = stageCX - (tagW + 6 + titleW) / 2;

        g.fill(hx, infoY, hx + tagW, infoY + 11, (accentCol & 0x00FFFFFF) | 0x33000000);
        g.renderOutline(hx, infoY, tagW, 11, accentCol);
        McTheme.drawText(g, font, styleTag, hx + 4, infoY + 2, accentCol, false);
        McTheme.drawText(g, font, title, hx + tagW + 6, infoY + 2, McTheme.TEXT_WHITE, true);

        // Bottom CTA button
        int btnY = my + modalH - 28;
        boolean needsOwner = TempoCosmeticsManager.isOwnerCape(previewCapeId);
        boolean needsDiscord = TempoCosmeticsManager.isDiscordCape(previewCapeId);
        boolean needsEarly = TempoCosmeticsManager.isEarlyAccessCape(previewCapeId);
        boolean isFreeDefault = "tempo_obsidian".equals(previewCapeId) || "tempo_minimal".equals(previewCapeId) || "none".equals(previewCapeId);
        boolean canEquip = isOwner || isFreeDefault || (needsDiscord && hasDiscord)
                || (hasPro && !needsOwner && !needsDiscord && (!needsEarly || hasEarlyAccess));
        if (needsDiscord && !hasDiscord) {
            String hint = !discordClaimStatus.isEmpty() ? discordClaimStatus : "Run /claim-discord <ign> in Discord";
            int hw = sw(hint, 0.80f);
            drawScaledText(g, hint, stageCX - hw / 2, infoY + 15,
                    !discordClaimStatus.isEmpty() ? 0xFFFCA5A5 : 0xFF9EA6FF, false, 0.80f);
        }
        renderDiscordClaimBurst(g, stageX, stageY, stageW, stageH, now);
        if (canEquip) {
            boolean alreadyEquipped = previewCapeId.equals(equipped);
            String btnLbl;
            if (equipFlash && alreadyEquipped && !isOff) {
                btnLbl = "★ Equipped!";
            } else if (alreadyEquipped) {
                btnLbl = isOff ? "Cape Off" : "Unequip Cape";
            } else {
                btnLbl = isOff ? "Turn Off Cape" : "Equip " + TempoCosmeticsManager.capeLabel(previewCapeId);
            }
            boolean highlight = (!alreadyEquipped && !isOff) || (equipFlash && alreadyEquipped);
            drawMinimalButton(g, stageX, btnY, stageW, 18, btnLbl, mouseX, mouseY, highlight, accentCol, () -> {
                if (cfg == null) return;
                if (alreadyEquipped && !isOff) {
                    cfg.selectedCape = "none";
                } else {
                    cfg.selectedCape = previewCapeId;
                    if (!isOff) capeEquipFlashMs = System.currentTimeMillis() + 1200L;
                }
                cfg.save();
                TempoCosmeticsManager.selectAsync(cfg, cfg.selectedCape, cfg.showProBadge);
            });
        } else if (needsDiscord) {
            int joinW = (stageW - 6) * 54 / 100;
            int claimW = stageW - joinW - 6;
            drawMinimalButton(g, stageX, btnY, joinW, 18, "1. Join Discord",
                    mouseX, mouseY, false, 0xFF5865F2, () -> openExternalUrl("https://discord.gg/GGhZqAeUzB"));
            drawMinimalButton(g, stageX + joinW + 6, btnY, claimW, 18,
                    discordClaimChecking ? "Checking..." : "2. Claim",
                    mouseX, mouseY, true, 0xFF5865F2, () -> triggerDiscordClaimCheck(cfg, false));
        } else if (needsEarly) {
            drawMinimalButton(g, stageX, btnY, stageW, 18, "Early Access · pvptempo.com",
                    mouseX, mouseY, false, accentCol, () -> openExternalUrl("https://pvptempo.com/#pricing"));
        } else {
            boolean canTrial = cfg != null && !cfg.isTrialExpired() && !cfg.isTrialActive();
            String lockLbl = canTrial
                    ? (trialLoading ? "Activating..." : "Start 3-Day Free Trial")
                    : "Get Pro ($4/mo)";
            drawMinimalButton(g, stageX, btnY, stageW, 18, lockLbl,
                    mouseX, mouseY, true, accentCol, () -> {
                        if (canTrial) {
                            if (!trialLoading) activateFreeTrial();
                        } else {
                            openExternalUrl("https://pvptempo.com/#pricing");
                        }
                    });
        }
    }

    private void triggerDiscordClaimCheck(ModConfig cfg, boolean equipPulseFx) {
        if (cfg == null || discordClaimChecking) return;
        discordClaimChecking = true;
        discordClaimStatus = "";
        TempoCosmeticsManager.refreshAsync(cfg).whenComplete((v, err) -> {
            Minecraft mc = Minecraft.getInstance();
            mc.execute(() -> {
                discordClaimChecking = false;
                String mcUser = GeminiCoachService.getCurrentMcUsername();
                if (TempoCosmeticsManager.hasDiscordAccess(mcUser)) {
                    discordClaimAnimStartMs = System.currentTimeMillis();
                    capeEquipFlashMs = discordClaimAnimStartMs + 1500L;
                    discordClaimStatus = "";
                    if (equipPulseFx) {
                        cfg.killEffect = "pulse";
                    } else {
                        cfg.selectedCape = "tempo_discord";
                        TempoCosmeticsManager.selectAsync(cfg, cfg.selectedCape, cfg.showProBadge);
                    }
                    cfg.save();
                    if (mc.player != null) {
                        mc.player.playSound(net.minecraft.sounds.SoundEvents.PLAYER_LEVELUP, 0.55f, 1.25f);
                    }
                } else {
                    discordClaimStatus = "Run /claim-discord " + (mcUser.isEmpty() ? "<ign>" : mcUser) + " in Discord first";
                }
            });
        });
    }

    private void renderDiscordClaimBurst(GuiGraphics g, int sx, int sy, int sw, int sh, long now) {
        long elapsed = now - discordClaimAnimStartMs;
        if (discordClaimAnimStartMs <= 0L || elapsed < 0L || elapsed > 1500L) return;
        double p = elapsed / 1500.0;
        double ease = 1.0 - Math.pow(1.0 - p, 3.0);
        int alpha = (int) Math.round(255 * Math.max(0.0, 1.0 - p));
        if (alpha <= 4) return;

        int cx = sx + sw / 2;
        int cy = sy + sh / 2;
        int maxR = Math.min(sw, sh) / 2 - 4;
        int ringR = (int) Math.round(10 + ease * maxR);
        int ringCol = (alpha << 24) | 0x5865F2;
        int sparkCol = (alpha << 24) | 0xFFFFFF;

        // Expanding radial spark burst
        int sparks = 18;
        for (int i = 0; i < sparks; i++) {
            double ang = (Math.PI * 2.0 * i) / sparks + p * 0.45;
            double r = ringR * (0.72 + (i % 3) * 0.14);
            int px = cx + (int) Math.round(Math.cos(ang) * r);
            int py = cy + (int) Math.round(Math.sin(ang) * r);
            int sz = (i % 2 == 0) ? 3 : 2;
            if (px > sx + 2 && px < sx + sw - 4 && py > sy + 2 && py < sy + sh - 4) {
                g.fill(px, py, px + sz, py + sz, (i % 2 == 0) ? ringCol : sparkCol);
            }
        }
        // Pulsing stage glow border
        g.renderOutline(sx, sy, sw, sh, (Math.min(255, alpha) << 24) | 0x818CF8);

        // Floating CLAIMED badge
        if (elapsed < 1300L) {
            String badge = "★ CLAIMED!";
            int bw = McTheme.textWidth(font, badge) + 14;
            int bx = cx - bw / 2;
            int by = sy + 12 - (int) Math.round(ease * 4);
            int bgA = Math.min(220, alpha);
            g.fill(bx, by, bx + bw, by + 15, (bgA << 24) | 0x1A1E3D);
            g.renderOutline(bx, by, bw, 15, (alpha << 24) | 0x818CF8);
            McTheme.drawText(g, font, badge, bx + 7, by + 4, (alpha << 24) | 0xFFFFFF, true);
        }
    }

    private void renderKillEffectsTab(GuiGraphics g, ModConfig cfg, boolean hasPro, int mx, int my, int modalW, int modalH,
                                      int mouseX, int mouseY, long now, boolean isTotemMode) {
        boolean isOwner = TempoCosmeticsManager.isOwner(GeminiCoachService.getCurrentMcUsername());
        String rawEquipped = isTotemMode
                ? (cfg != null ? cfg.totemEffect : "none")
                : (cfg != null ? cfg.killEffect : "none");
        String equipped = (rawEquipped != null && !rawEquipped.isBlank())
                ? rawEquipped.trim().toLowerCase(Locale.ROOT) : "none";
        String curPreview = isTotemMode ? previewTotemEffect : previewKillEffect;
        if (curPreview == null || curPreview.isBlank()
                || (TempoCosmeticsManager.isOwnerKillEffect(curPreview) && !isOwner)) {
            curPreview = equipped;
            if (isTotemMode) previewTotemEffect = curPreview;
            else previewKillEffect = curPreview;
        }

        String[] fxIds = {"tempo_dev_nova", "pulse", "crimson", "lightning", "gold", "void", "frostbite", "sakura", "supernova", "none"};
        String[] fxNames = {"[dev] Nova", "Pulse", "Crimson", "Lightning", "Gold", "Void", "Frostbite", "Sakura", "Supernova", "Off"};
        int[] fxColors = {0xFFFF1E32, 0xFF5865F2, 0xFFE5192B, 0xFF38BDF8, 0xFFF59E0B, 0xFFA855F7, 0xFF7DD3FC, 0xFFF472B6, 0xFFFF6B00, 0xFF71717A};
        int[] fxSecondary = {0xFF14141B, 0xFFA5B4FC, 0xFFFF6B7A, 0xFFBAE6FD, 0xFFFDE68A, 0xFFD8B4FE, 0xFFF0F9FF, 0xFFFBCFE8, 0xFFFDE047, 0xFF3F3F46};

        int selIdx = fxIds.length - 1;
        for (int i = 0; i < fxIds.length; i++) {
            if (fxIds[i].equals(curPreview)) { selIdx = i; break; }
        }
        String selId = fxIds[selIdx];
        int accentCol = fxColors[selIdx];
        boolean isOff = "none".equals(selId);
        boolean isOwnerFx = TempoCosmeticsManager.isOwnerKillEffect(selId);
        boolean isDiscordFx = TempoCosmeticsManager.isDiscordKillEffect(selId);
        boolean isLimited = TempoCosmeticsManager.isLimitedKillEffect(selId);
        boolean equipFlash = now < capeEquipFlashMs;

        int listX = mx + 12;
        int cardsStartY = my + 34;
        int listW = Math.max(146, Math.min(176, (modalW - 36) * 42 / 100));
        int cardsEndY = isTotemMode ? (my + modalH - 34) : (my + modalH - 12);
        int availListH = Math.max(40, cardsEndY - cardsStartY);

        java.util.List<String> rows = new java.util.ArrayList<>();
        if (isOwner) {
            rows.add("#OWNER");
            for (String id : TempoCosmeticsManager.OWNER_KILL_EFFECT_IDS) rows.add(id);
        }
        rows.add("#DISCORD (FREE)");
        for (String id : TempoCosmeticsManager.DISCORD_KILL_EFFECT_IDS) rows.add(id);
        rows.add("#PRO");
        for (String id : TempoCosmeticsManager.PRO_KILL_EFFECT_IDS) rows.add(id);
        rows.add("#LIMITED");
        for (String id : TempoCosmeticsManager.LIMITED_KILL_EFFECT_IDS) rows.add(id);
        rows.add("none");

        int rowH = 19;
        int headerH = 12;
        int rowGap = 2;
        int totalListH = 0;
        for (String r : rows) totalListH += (r.startsWith("#") ? headerH : rowH) + rowGap;
        fxListMaxScroll = Math.max(0, totalListH - availListH);
        fxListScroll = Math.max(0, Math.min(fxListScroll, fxListMaxScroll));
        int cardW = fxListMaxScroll > 0 ? listW - 5 : listW;

        g.enableScissor(listX, cardsStartY, listX + listW, cardsEndY);
        int curY = cardsStartY - fxListScroll;
        for (String entry : rows) {
            if (entry.startsWith("#")) {
                if (curY + headerH >= cardsStartY && curY <= cardsEndY) {
                    String hdr = entry.substring(1);
                    int hCol = "OWNER".equals(hdr) ? 0xFFE5192B
                            : (hdr.startsWith("DISCORD") ? 0xFF5865F2
                            : ("LIMITED".equals(hdr) ? 0xFFE8B948 : McTheme.TEXT_DIM));
                    McTheme.drawText(g, font, hdr, listX + 2, curY + 3, hCol, false);
                }
                curY += headerH + rowGap;
                continue;
            }
            int idx = fxIds.length - 1;
            for (int k = 0; k < fxIds.length; k++) {
                if (fxIds[k].equals(entry)) { idx = k; break; }
            }
            String fid = fxIds[idx];
            int ry = curY;
            curY += rowH + rowGap;
            if (ry + rowH < cardsStartY || ry > cardsEndY) continue;

            boolean isSelected = fid.equals(curPreview);
            boolean hasRowAccess = TempoCosmeticsManager.hasKillEffectAccess(cfg, fid);
            boolean isEquipped = hasRowAccess && fid.equals(equipped);
            boolean hovered = mouseX >= listX && mouseX < listX + cardW
                    && mouseY >= Math.max(cardsStartY, ry) && mouseY < Math.min(cardsEndY, ry + rowH);
            int rowAccent = fxColors[idx];

            int bg = isSelected ? 0xFF171722 : (hovered ? 0xFF111119 : 0xFF0C0C11);
            int border = isSelected ? rowAccent : (hovered ? 0xFF343444 : 0xFF1A1A23);
            g.fill(listX, ry, listX + cardW, ry + rowH, bg);
            g.renderOutline(listX, ry, cardW, rowH, border);
            if (isSelected) {
                g.fill(listX + 1, ry + 1, listX + 3, ry + rowH - 1, rowAccent);
            }

            int textY = ry + (rowH - 8) / 2;
            int textX = listX + 8;
            if (!"none".equals(fid)) {
                int swY = ry + (rowH - 10) / 2;
                g.fill(listX + 7, swY, listX + 13, swY + 10, fxColors[idx]);
                g.fill(listX + 13, swY, listX + 16, swY + 10, fxSecondary[idx]);
                g.renderOutline(listX + 6, swY - 1, 11, 12, 0xFF383844);
                textX = listX + 22;
            }
            McTheme.drawText(g, font, fxNames[idx], textX, textY, isSelected ? McTheme.TEXT_WHITE : McTheme.TEXT_LIGHT, isSelected);
            if (isEquipped) {
                String tag = "★";
                McTheme.drawText(g, font, tag, listX + cardW - McTheme.textWidth(font, tag) - 5, textY, rowAccent, false);
            }
            int clickTop = Math.max(cardsStartY, ry);
            int clickH = Math.min(cardsEndY, ry + rowH) - clickTop;
            if (clickH > 0) {
                String target = fid;
                hitBoxes.add(new HitBox(listX, clickTop, cardW, clickH, () -> {
                    if (isTotemMode) previewTotemEffect = target;
                    else previewKillEffect = target;
                }));
            }
        }
        g.disableScissor();
        if (fxListMaxScroll > 0) {
            drawScrollbar(g, listX + listW - 3, cardsStartY, availListH, fxListScroll, fxListMaxScroll);
        }

        if (isTotemMode) {
            String popMode = cfg != null && cfg.totemPopEffectMode != null ? cfg.totemPopEffectMode : "ALL";
            String popLbl = "ENEMY_ONLY".equals(popMode) ? "Trigger: Enemy Only" : "Trigger: All Pops";
            drawMinimalButton(g, listX, my + modalH - 28, listW, 18, popLbl, mouseX, mouseY, false,
                    accentCol, () -> {
                        if (cfg == null) return;
                        cfg.totemPopEffectMode = "ENEMY_ONLY".equals(cfg.totemPopEffectMode) ? "ALL" : "ENEMY_ONLY";
                        cfg.save();
                    });
        }

        // Right column: Clean Kill Effect Stage
        int stageX = listX + listW + 12;
        int stageW = mx + modalW - 12 - stageX;
        int stageY = my + 34;
        int stageH = modalH - 68;
        int stageCX = stageX + stageW / 2;

        int glowTop = isOff ? 0xFF101016 : ((accentCol & 0x00FFFFFF) | 0x26000000);
        g.fill(stageX, stageY, stageX + stageW, stageY + stageH, 0xFF0B0B10);
        g.fillGradient(stageX + 1, stageY + 1, stageX + stageW - 1, stageY + stageH * 2 / 3, glowTop, 0x000B0B10);
        g.renderOutline(stageX, stageY, stageW, stageH, equipFlash ? accentCol : 0xFF22222E);

        // Clean centered stage (no fake 2D particle preview — use Test button for real in-world preview)
        String styleTag = isOff ? "OFF" : (isOwnerFx ? "OWNER" : (isDiscordFx ? "DISCORD" : (isLimited ? "LIMITED" : "PRO")));
        int tagW = McTheme.textWidth(font, styleTag) + 8;
        String title = fxNames[selIdx];
        int titleW = McTheme.textWidth(font, title);
        int centerY = stageY + stageH / 2 - 8;
        int hx = stageCX - (tagW + 6 + titleW) / 2;
        g.fill(hx, centerY, hx + tagW, centerY + 11, (accentCol & 0x00FFFFFF) | 0x33000000);
        g.renderOutline(hx, centerY, tagW, 11, accentCol);
        McTheme.drawText(g, font, styleTag, hx + 4, centerY + 2, accentCol, false);
        McTheme.drawText(g, font, title, hx + tagW + 6, centerY + 2, McTheme.TEXT_WHITE, true);
        if (!isOff) {
            g.fill(stageCX - 22, centerY + 18, stageCX + 22, centerY + 20, accentCol);
        }
        boolean canEquip = TempoCosmeticsManager.hasKillEffectAccess(cfg, selId);
        if (isDiscordFx && !canEquip) {
            String h1 = !discordClaimStatus.isEmpty() ? discordClaimStatus : "Run /claim-discord <ign> in Discord";
            String h2 = "then click Claim below to unlock free";
            drawScaledText(g, h1, stageCX - sw(h1, 0.80f) / 2, centerY + 28,
                    !discordClaimStatus.isEmpty() ? 0xFFFCA5A5 : 0xFF9EA6FF, false, 0.80f);
            drawScaledText(g, h2, stageCX - sw(h2, 0.80f) / 2, centerY + 39, McTheme.TEXT_MUTED, false, 0.80f);
        }
        renderDiscordClaimBurst(g, stageX, stageY, stageW, stageH, now);

        // Bottom CTA button (+ Test in World when in a world)
        int btnY = my + modalH - 28;
        boolean canTestInWorld = !isOff && minecraft != null && minecraft.level != null && minecraft.player != null;
        int testW = canTestInWorld ? 56 : 0;
        int equipW = canTestInWorld ? stageW - testW - 5 : stageW;
        if (canEquip) {
            boolean alreadyEquipped = selId.equals(equipped);
            String offLabel = isTotemMode ? "Totem Effect Off" : "Kill Effect Off";
            String turnOffLabel = isTotemMode ? "Turn Off Totem Effect" : "Turn Off Kill Effect";
            String btnLbl = equipFlash && alreadyEquipped && !isOff
                    ? "★ Equipped!"
                    : (alreadyEquipped ? (isOff ? offLabel : "Unequip " + title) : (isOff ? turnOffLabel : "Equip " + title));
            boolean highlight = (!alreadyEquipped && !isOff) || (equipFlash && alreadyEquipped);
            drawMinimalButton(g, stageX, btnY, equipW, 18, btnLbl, mouseX, mouseY, highlight, accentCol, () -> {
                if (cfg == null) return;
                String nextVal = (alreadyEquipped && !isOff) ? "none" : selId;
                if (isTotemMode) cfg.totemEffect = nextVal;
                else cfg.killEffect = nextVal;
                if (!"none".equals(nextVal)) capeEquipFlashMs = System.currentTimeMillis() + 1200L;
                cfg.save();
            });
        } else if (isDiscordFx) {
            int joinW = (equipW - 4) * 55 / 100;
            int claimW = equipW - joinW - 4;
            drawMinimalButton(g, stageX, btnY, joinW, 18, "Join Discord",
                    mouseX, mouseY, false, 0xFF5865F2, () -> openExternalUrl("https://discord.gg/GGhZqAeUzB"));
            drawMinimalButton(g, stageX + joinW + 4, btnY, claimW, 18,
                    discordClaimChecking ? "..." : "Claim",
                    mouseX, mouseY, true, 0xFF5865F2, () -> triggerDiscordClaimCheck(cfg, true));
        } else if (isLimited) {
            drawMinimalButton(g, stageX, btnY, equipW, 18, "Giveaway Exclusive",
                    mouseX, mouseY, false, accentCol, () -> openExternalUrl("https://discord.gg/GGhZqAeUzB"));
        } else {
            boolean canTrial = cfg != null && !cfg.isTrialExpired() && !cfg.isTrialActive();
            String lockLbl = canTrial
                    ? (trialLoading ? "Activating..." : "Start 3-Day Free Trial")
                    : "Get Pro ($4/mo)";
            drawMinimalButton(g, stageX, btnY, equipW, 18, lockLbl,
                    mouseX, mouseY, true, accentCol, () -> {
                        if (canTrial) {
                            if (!trialLoading) activateFreeTrial();
                        } else {
                            openExternalUrl("https://pvptempo.com/#pricing");
                        }
                    });
        }
        if (canTestInWorld) {
            String testLbl = canEquip ? "Test" : "Preview";
            drawMinimalButton(g, stageX + equipW + 5, btnY, testW, 18, testLbl, mouseX, mouseY,
                    !canEquip, accentCol, () -> {
                        if (minecraft != null) {
                            reopenKillEffectsNextOpen = true;
                            reopenKillEffectId = selId;
                            minecraft.setScreen(null);
                            if (isTotemMode) {
                                com.pvpreview.cosmetics.KillEffectEngine.triggerTotemPopPreviewInWorld(minecraft, selId);
                            } else {
                                com.pvpreview.cosmetics.KillEffectEngine.triggerPreviewInWorld(minecraft, selId);
                            }
                        }
                    });
        }
    }

    private void drawCapePreview(GuiGraphics g, int x, int y, int px, String capeId, long now) {
        int w = 10 * px;
        int h = 16 * px;

        g.fill(x + 3, y + 4, x + w + 3, y + h + 4, 0x66000000);

        if ("none".equals(capeId)) {
            g.fill(x, y, x + w, y + h, 0xFF0D0D12);
            g.renderOutline(x, y, w, h, 0xFF282834);
            String none = "No Cape";
            McTheme.drawText(g, font, none, x + (w - McTheme.textWidth(font, none)) / 2, y + (h - 8) / 2, McTheme.TEXT_DIM, false);
            return;
        }

        net.minecraft.resources.Identifier tex = TempoCosmeticsManager.getCapePreviewTextureId(capeId);
        if (tex != null) {
            g.blit(tex, x, y, x + w, y + h, 2.0f / 128.0f, 22.0f / 128.0f, 2.0f / 64.0f, 34.0f / 64.0f);
            g.renderOutline(x - 1, y - 1, w + 2, h + 2, 0xFF2A2A34);
            return;
        }

        int[] pal = TempoCosmeticsManager.capePreviewColors(capeId);
        int bgTop = pal[0], bgBot = pal[1], border = pal[2], tCol = pal[3], slashCol = pal[4], hemCol = pal[5];

        g.fillGradient(x, y, x + w, y + h, bgTop, bgBot);
        if (TempoCosmeticsManager.isAnimatedCape(capeId)) {
            int[] dyn = drawAnimatedCapeBackdrop(g, x + px, y + px, w - px * 2, h - px * 2, px, capeId, now);
            border = dyn[0];
            slashCol = dyn[1];
            hemCol = dyn[2];
        }
        g.fill(x, y, x + w, y + px, border);
        g.fill(x, y, x + px, y + h, border);
        g.fill(x + w - px, y, x + w, y + h, border);
        g.fill(x, y + h - px, x + w, y + h, hemCol);

        // Bold high-contrast DEV header banner at top of Owner (tempo_crown) cape
        if ("tempo_crown".equals(capeId)) {
            int hdrH = Math.max(9, 4 * px);
            g.fill(x + px, y + px, x + w - px, y + hdrH, 0xFF0C0D12);
            g.fill(x + px, y + hdrH, x + w - px, y + hdrH + 1, 0xFFE5192B);
            drawScaledText(g, "DEV", x + (w - sw("DEV", 0.72f)) / 2, y + px + 1, 0xFFFF1E32, false, 0.72f);
        }

        // Clean Precision Cut straight-stem T mark
        g.fill(x + 1 * px, y + 4 * px, x + 7 * px, y + 6 * px, tCol);
        g.fill(x + 3 * px, y + 6 * px, x + 5 * px, y + 13 * px, tCol);

        // Crisp diagonal Tempo slash
        g.fill(x + 8 * px, y + 4 * px, x + 9 * px, y + 7 * px, slashCol);
        g.fill(x + 7 * px, y + 7 * px, x + 8 * px, y + 10 * px, slashCol);
        g.fill(x + 6 * px, y + 10 * px, x + 7 * px, y + 13 * px, slashCol);

        // Subtle periodic fabric sheen sweep (static capes)
        if (!TempoCosmeticsManager.isAnimatedCape(capeId)) {
            double sheenPhase = (now % 2600L) / 2600.0;
            if (sheenPhase < 0.35) {
                int sy = y + (int) ((sheenPhase / 0.35) * (h - px * 2));
                g.fill(x + px, sy, x + w - px, Math.min(y + h - px, sy + px * 2), 0x22FFFFFF);
            }
        }

        g.renderOutline(x - 1, y - 1, w + 2, h + 2, 0xFF2A2A34);
    }

    private int[] drawAnimatedCapeBackdrop(GuiGraphics g, int x, int y, int w, int h, int px, String capeId, long now) {
        double phase = (now % 2400L) / 2400.0;
        double tau = Math.PI * 2.0;
        double th = phase * tau;
        double pulse = 0.5 + 0.5 * Math.sin(th);
        int cell = Math.max(2, px / 2);

        if ("tempo_crown".equals(capeId)) {
            // Alabaster quartz-eye shimmer + pulsing redstone-crimson lower vein & glints
            for (int sy = 0; sy < h; sy += cell) {
                double v = (double) sy / Math.max(1, h);
                for (int sx = 0; sx < w; sx += cell) {
                    double u = (double) sx / Math.max(1, w);
                    double sweep = Math.max(0.0, Math.sin((u * 0.8 + v * 1.1 - phase) * tau));
                    int a = (int) (46 * sweep * sweep);
                    if (a > 3) {
                        g.fill(x + sx, y + sy, Math.min(x + w, x + sx + cell), Math.min(y + h, y + sy + cell), (a << 24) | 0xFFFFFF);
                    }
                }
            }
            int redH = Math.max(cell, (int) (h * (0.20 + 0.08 * pulse)));
            g.fillGradient(x, y + h - redH, x + w, y + h, 0x00E5192B, 0x66E5192B);
            double[][] glints = {{0.20, 0.30, 0.0}, {0.80, 0.38, 0.4}, {0.26, 0.78, 0.7}, {0.76, 0.80, 0.2}};
            for (double[] gl : glints) {
                double tw = Math.pow(0.5 + 0.5 * Math.sin((phase + gl[2]) * tau), 3.0);
                int a = (int) (220 * tw);
                int gx = x + (int) (gl[0] * Math.max(1, w - cell));
                int gy = y + (int) (gl[1] * Math.max(1, h - cell));
                g.fill(gx, gy, Math.min(x + w, gx + cell), Math.min(y + h, gy + cell), (a << 24) | 0xFF384C);
            }
            int sCol = lerpArgb(0xFFDA1224, 0xFFFF3A4E, pulse);
            return new int[]{lerpArgb(0xFF7C808C, 0xFFA2A6B2, pulse), sCol, sCol};
        } else if ("tempo_founder".equals(capeId)) {
            // Pitch obsidian + silky flowing molten gold ribbons + smoothly fading gold dust
            for (int sy = 0; sy < h; sy += cell) {
                double v = (double) sy / Math.max(1, h);
                for (int sx = 0; sx < w; sx += cell) {
                    double u = (double) sx / Math.max(1, w);
                    double g1 = Math.sin((u * 0.9 + v * 1.2 - phase) * tau);
                    double rib1 = Math.pow(Math.max(0.0, (g1 - 0.35) / 0.65), 2.0);
                    double g2 = Math.sin((-u * 0.7 + v * 1.0 - phase + 0.5) * tau);
                    double rib2 = Math.pow(Math.max(0.0, (g2 - 0.45) / 0.55), 2.2);
                    int a = (int) Math.min(180, (rib1 * 135.0 + rib2 * 85.0));
                    if (a > 4) {
                        int col = rib2 > rib1 ? 0xFFE082 : 0xF2B83A;
                        g.fill(x + sx, y + sy, Math.min(x + w, x + sx + cell), Math.min(y + h, y + sy + cell), (a << 24) | col);
                    }
                }
            }
            double[][] dust = {{0.22, 0.20, 1.0}, {0.76, 0.38, 1.0}, {0.46, 0.74, 2.0}, {0.80, 0.78, 1.0}};
            for (double[] d : dust) {
                double ey = (d[1] - phase * d[2]) % 1.0;
                if (ey < 0) ey += 1.0;
                double edgeFade = Math.sin(ey * Math.PI);
                int a = (int) (215 * edgeFade);
                if (a > 6) {
                    int ex = x + (int) (d[0] * Math.max(1, w - cell));
                    int py = y + (int) (ey * Math.max(1, h - cell));
                    g.fill(ex, py, Math.min(x + w, ex + cell), Math.min(y + h, py + cell), (a << 24) | 0xFFE894);
                }
            }
            int gold = lerpArgb(0xFFBA8824, 0xFFF8CC58, pulse);
            int slash = lerpArgb(0xFFEB1C2D, 0xFFFFC63E, pulse * 0.65);
            return new int[]{gold, slash, gold};
        } else if ("tempo_inferno".equals(capeId)) {
            // Smooth undulating molten magma + softly fading rising embers
            for (int sy = 0; sy < h; sy += cell) {
                double v = (double) sy / Math.max(1, h);
                double heat = Math.pow(v, 1.6);
                for (int sx = 0; sx < w; sx += cell) {
                    double u = (double) sx / Math.max(1, w);
                    double w1 = 0.5 + 0.5 * Math.sin((v * 2.0 + phase) * tau + Math.sin(u * tau) * 0.8);
                    double w2 = 0.5 + 0.5 * Math.sin((v * 3.5 + phase * 2.0) * tau - u * 4.0);
                    double magma = Math.min(1.0, (w1 * 0.65 + w2 * 0.35) * (0.20 + 1.15 * heat));
                    int a = (int) (185 * magma * heat);
                    if (a > 4) {
                        int col = lerpArgb(0xFFC31C0C, 0xFFFF911C, magma) & 0x00FFFFFF;
                        g.fill(x + sx, y + sy, Math.min(x + w, x + sx + cell), Math.min(y + h, y + sy + cell), (a << 24) | col);
                    }
                }
            }
            double[][] embers = {{0.18, 0.15, 1.0}, {0.48, 0.52, 2.0}, {0.78, 0.30, 1.0}, {0.32, 0.80, 2.0}, {0.66, 0.72, 1.0}};
            for (double[] e : embers) {
                double ey = (e[1] - phase * e[2]) % 1.0;
                if (ey < 0) ey += 1.0;
                double edgeFade = Math.sin(ey * Math.PI);
                int a = (int) (235 * edgeFade * (0.35 + 0.65 * ey));
                if (a > 6) {
                    int ex = x + (int) ((e[0] + 0.04 * Math.sin((ey * 2.0 + phase) * tau)) * Math.max(1, w - cell));
                    int py = y + (int) (ey * Math.max(1, h - cell));
                    g.fill(ex, py, Math.min(x + w, ex + cell), Math.min(y + h, py + cell), (a << 24) | 0xFFB43C);
                }
            }
            int border = lerpArgb(0xFF8A1E12, 0xFFD03818, pulse);
            int slash = lerpArgb(0xFFFF481A, 0xFFFF9024, pulse);
            int hem = lerpArgb(0xFFFF6E18, 0xFFFFAE28, pulse);
            return new int[]{border, slash, hem};
        } else if ("tempo_cyber".equals(capeId)) {
            // Silky sweeping diagonal cyan & crimson energy waves (exact 1.0 phase loop)
            for (int sy = 0; sy < h; sy += cell) {
                double v = (double) sy / Math.max(1, h);
                for (int sx = 0; sx < w; sx += cell) {
                    double u = (double) sx / Math.max(1, w);
                    double dc = Math.sin((u * 0.7 + v * 1.1 - phase) * tau);
                    double cyan = Math.pow(Math.max(0.0, (dc - 0.45) / 0.55), 1.8);
                    double dr = Math.sin((-u * 0.6 + v * 1.0 - phase + 0.5) * tau);
                    double red = Math.pow(Math.max(0.0, (dr - 0.52) / 0.48), 2.0);
                    int ac = (int) (145 * cyan);
                    int ar = (int) (130 * red);
                    if (ac > 4) {
                        g.fill(x + sx, y + sy, Math.min(x + w, x + sx + cell), Math.min(y + h, y + sy + cell), (ac << 24) | 0x18D8FF);
                    }
                    if (ar > 4) {
                        g.fill(x + sx, y + sy, Math.min(x + w, x + sx + cell), Math.min(y + h, y + sy + cell), (ar << 24) | 0xF01940);
                    }
                }
            }
            return new int[]{
                    lerpArgb(0xFF206E98, 0xFF961C3A, pulse),
                    lerpArgb(0xFF26E1FF, 0xFFFF2A4C, pulse),
                    lerpArgb(0xFFFF2A4C, 0xFF26E1FF, pulse)
            };
        } else if ("tempo_nebula".equals(capeId)) {
            // Smooth undulating ultraviolet & teal aurora silk waves + twinkling stars
            for (int sy = 0; sy < h; sy += cell) {
                double v = (double) sy / Math.max(1, h);
                double sway = Math.sin((v + phase) * tau) * 0.45;
                for (int sx = 0; sx < w; sx += cell) {
                    double u = (double) sx / Math.max(1, w);
                    double r1 = Math.sin((u * 1.2 + sway - phase) * tau);
                    double rib1 = Math.pow(Math.max(0.0, 1.0 - Math.abs(r1) / 0.55), 2.2);
                    double r2 = Math.sin((u * 1.5 - v * 0.9 + phase) * tau + 1.4);
                    double rib2 = Math.pow(Math.max(0.0, 1.0 - Math.abs(r2) / 0.50), 2.4);
                    int a1 = (int) (140 * rib1);
                    int a2 = (int) (115 * rib2);
                    if (a1 > 4) {
                        g.fill(x + sx, y + sy, Math.min(x + w, x + sx + cell), Math.min(y + h, y + sy + cell), (a1 << 24) | 0x9E3EFF);
                    }
                    if (a2 > 4) {
                        g.fill(x + sx, y + sy, Math.min(x + w, x + sx + cell), Math.min(y + h, y + sy + cell), (a2 << 24) | 0x24E1D2);
                    }
                }
            }
            double[][] stars = {{0.18, 0.16, 0.0}, {0.80, 0.22, 0.35}, {0.26, 0.72, 0.65}, {0.74, 0.80, 0.20}};
            for (double[] s : stars) {
                double tw = Math.pow(0.5 + 0.5 * Math.sin((phase + s[2]) * tau), 2.2);
                int a = (int) (240 * tw);
                int sx = x + (int) (s[0] * Math.max(1, w - cell));
                int sy = y + (int) (s[1] * Math.max(1, h - cell));
                g.fill(sx, sy, Math.min(x + w, sx + cell), Math.min(y + h, sy + cell), (a << 24) | 0xEDF2FF);
            }
            return new int[]{
                    lerpArgb(0xFF6230A8, 0xFF2A919E, pulse),
                    lerpArgb(0xFFC46EFF, 0xFF4BF0E1, pulse),
                    lerpArgb(0xFFB45AFF, 0xFF41EBD7, pulse)
            };
        } else {
            // tempo_booster: flowing Nitro pink-magenta diagonal silk wave + sparkling glints
            for (int sy = 0; sy < h; sy += cell) {
                double v = (double) sy / Math.max(1, h);
                for (int sx = 0; sx < w; sx += cell) {
                    double u = (double) sx / Math.max(1, w);
                    double w1 = 0.5 + 0.5 * Math.sin((u * 0.75 + v * 1.15 - phase) * tau);
                    double w2 = 0.5 + 0.5 * Math.sin((-u * 0.5 + v * 0.85 - phase) * tau + 0.8);
                    int a = (int) (25 + 115 * (Math.pow(w1, 2.4) * 0.65 + Math.pow(w2, 3.0) * 0.35));
                    g.fill(x + sx, y + sy, Math.min(x + w, x + sx + cell), Math.min(y + h, y + sy + cell), (a << 24) | 0xFF66F5);
                }
            }
            double[][] glints = {{0.22, 0.24, 0.1}, {0.76, 0.34, 0.45}, {0.30, 0.74, 0.75}, {0.74, 0.78, 0.25}};
            for (double[] gl : glints) {
                double tw = Math.pow(0.5 + 0.5 * Math.sin((phase + gl[2]) * tau), 3.0);
                int a = (int) (245 * tw);
                int gx = x + (int) (gl[0] * Math.max(1, w - cell));
                int gy = y + (int) (gl[1] * Math.max(1, h - cell));
                g.fill(gx, gy, Math.min(x + w, gx + cell), Math.min(y + h, gy + cell), (a << 24) | 0xFFE8FF);
            }
            int sCol = lerpArgb(0xFFFF73FA, 0xFFFFBEFF, pulse);
            return new int[]{lerpArgb(0xFFB948D2, 0xFFF573F8, pulse), sCol, sCol};
        }
    }

    private static int lerpArgb(int c0, int c1, double t) {
        int a0 = (c0 >>> 24) & 0xFF, r0 = (c0 >>> 16) & 0xFF, g0 = (c0 >>> 8) & 0xFF, b0 = c0 & 0xFF;
        int a1 = (c1 >>> 24) & 0xFF, r1 = (c1 >>> 16) & 0xFF, g1 = (c1 >>> 8) & 0xFF, b1 = c1 & 0xFF;
        int a = (int) (a0 + (a1 - a0) * t);
        int r = (int) (r0 + (r1 - r0) * t);
        int g = (int) (g0 + (g1 - g0) * t);
        int b = (int) (b0 + (b1 - b0) * t);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static int hsvToRgb(float h, float s, float v) {
        float hh = (h - (float) Math.floor(h)) * 6.0f;
        int i = (int) Math.floor(hh);
        float f = hh - i;
        float p = v * (1.0f - s);
        float q = v * (1.0f - s * f);
        float t = v * (1.0f - s * (1.0f - f));
        float r, g, b;
        switch (i % 6) {
            case 0 -> { r = v; g = t; b = p; }
            case 1 -> { r = q; g = v; b = p; }
            case 2 -> { r = p; g = v; b = t; }
            case 3 -> { r = p; g = q; b = v; }
            case 4 -> { r = t; g = p; b = v; }
            default -> { r = v; g = p; b = q; }
        }
        return ((int) (r * 255) << 16) | ((int) (g * 255) << 8) | (int) (b * 255);
    }

    private void drawElytraPreview(GuiGraphics g, int cx, int y, int px, String capeId, long now) {
        int wingW = 8 * px;
        int wingH = 15 * px;
        int gap = Math.max(4, px);

        if ("none".equals(capeId)) {
            int lx = cx - wingW - gap / 2;
            int rx = cx + gap / 2;
            g.fill(lx, y + px, lx + wingW, y + wingH, 0xFF0D0D12);
            g.renderOutline(lx, y + px, wingW, wingH - px, 0xFF282834);
            g.fill(rx, y + px, rx + wingW, y + wingH, 0xFF0D0D12);
            g.renderOutline(rx, y + px, wingW, wingH - px, 0xFF282834);
            String none = "Default";
            McTheme.drawText(g, font, none, cx - McTheme.textWidth(font, none) / 2, y + (wingH - 8) / 2, McTheme.TEXT_DIM, false);
            return;
        }

        int[] pal = TempoCosmeticsManager.capePreviewColors(capeId);
        int bgTop = pal[0], bgBot = pal[1], border = pal[2], tCol = pal[3], slashCol = pal[4], hemCol = pal[5];
        double phase = (now % 1300L) / 1300.0;
        double pulse = 0.5 + 0.5 * Math.sin(phase * Math.PI * 2.0);
        int step = Math.max(2, px / 2);

        // Slim vanilla Minecraft Elytra curved silhouette + crisp T/ emblem
        int slimW = 6 * px;
        int rows = Math.max(10, wingH / step);
        for (int side = 0; side < 2; side++) {
            boolean isLeft = (side == 0);
            int innerEdge = isLeft ? (cx - gap / 2) : (cx + gap / 2);

            for (int r = 0; r < rows; r++) {
                double v = (double) r / (rows - 1);
                // Exact slim vanilla wing taper
                double profile = v < 0.16 ? (0.72 + (v / 0.16) * 0.28)
                        : (v < 0.70 ? 1.0 : (1.0 - ((v - 0.70) / 0.30) * 0.30));
                int span = Math.max(step * 2, (int) Math.round(slimW * profile));
                int curve = (int) Math.round(v * px * 1.1);
                int ry = y + r * step;
                int x0 = isLeft ? (innerEdge - span - curve) : (innerEdge + curve);
                int x1 = isLeft ? (innerEdge - (int) (curve * 0.45)) : (innerEdge + span + (int) (curve * 0.45));
                int rowCol = lerpArgb(bgTop, bgBot, v);
                if (TempoCosmeticsManager.isAnimatedCape(capeId)) {
                    double wv = 0.5 + 0.5 * Math.sin((v * 1.4 - phase) * Math.PI * 2.0);
                    rowCol = lerpArgb(rowCol, slashCol, wv * 0.24);
                }

                g.fill(x0 + 2, ry + 3, x1 + 2, ry + step + 3, 0x44000000);
                g.fill(x0, ry, x1, ry + step, rowCol);
                // Contour-hugging rim
                int rim = Math.max(1, px / 3);
                if (r == 0) {
                    g.fill(x0, ry, x1, ry + rim, border);
                } else if (v > 0.88) {
                    g.fill(x0, ry, x1, ry + step, hemCol);
                } else {
                    g.fill(x0, ry, Math.min(x1, x0 + rim), ry + step, border);
                    g.fill(Math.max(x0, x1 - rim), ry, x1, ry + step, border);
                }
            }

            // Crisp T/ emblem centered inside each slim wing
            int midX = isLeft ? (innerEdge - slimW / 2 - (int) (px * 0.75)) : (innerEdge + slimW / 2 + (int) (px * 0.75));
            int emY = y + 5 * px;
            int u = Math.max(2, (px * 2) / 3);
            g.fill(midX - 3 * u, emY, midX + u, emY + u, tCol);
            g.fill(midX - 2 * u, emY + u, midX, emY + 3 * u, tCol);
            g.fill(midX - 2 * u, emY + 3 * u, midX - u, emY + 5 * u, tCol);
            int sCol = TempoCosmeticsManager.isAnimatedCape(capeId) ? lerpArgb(slashCol, hemCol, pulse) : slashCol;
            g.fill(midX + 2 * u, emY, midX + 3 * u, emY + 2 * u, sCol);
            g.fill(midX + u, emY + 2 * u, midX + 2 * u, emY + 5 * u, sCol);
        }
    }

    private static String formatTokens(int n) {
        if (n >= 1_000_000) {
            return String.format(Locale.ROOT, "%.1fM", n / 1_000_000.0);
        }
        if (n >= 1000) {
            return String.format(Locale.ROOT, "%.1fk", n / 1000.0);
        }
        return String.valueOf(n);
    }

    // ==================== LIFETIME WELCOME POPUP ====================
    private void renderLifetimeCongratsOverlay(GuiGraphics g, int mouseX, int mouseY) {
        hitBoxes.clear();
        g.fill(0, 0, this.width, this.height, 0xCC06080D);

        int cardW = Math.min(350, this.width - 36);
        int cardH = 144;
        int cardX = (this.width - cardW) / 2;
        int cardY = Math.max(24, (this.height - cardH) / 2);

        McTheme.drawRaisedPanel(g, cardX, cardY, cardW, cardH, 0xFF09090B);
        g.fill(cardX + 1, cardY + 1, cardX + cardW - 1, cardY + 3, McTheme.ACCENT_RED);

        McTheme.drawTempoLogo(g, cardX + 16, cardY + 15);
        McTheme.drawText(g, font, "TEMPO", cardX + 34, cardY + 16, McTheme.TEXT_LIGHT, false);
        McTheme.drawText(g, font, "LIFETIME", cardX + cardW - McTheme.textWidth(font, "LIFETIME") - 16, cardY + 16, McTheme.GOOD_BLUE, true);

        McTheme.drawText(g, font, "Congrats, you have Lifetime access!", cardX + 18, cardY + 46, McTheme.TEXT_WHITE, true);
        McTheme.drawText(g, font, McTheme.trimText(font, "Your account is whitelisted. AI reviews and", cardW - 36),
                cardX + 18, cardY + 64, McTheme.TEXT_LIGHT, false);
        McTheme.drawText(g, font, McTheme.trimText(font, "post-duel Q&A are unlocked forever.", cardW - 36),
                cardX + 18, cardY + 76, McTheme.TEXT_LIGHT, false);

        drawMinimalButton(g, cardX + 18, cardY + 102, cardW - 36, 22,
                "Continue", mouseX, mouseY, true, McTheme.GOOD_BLUE, () -> {
                    ModConfig cfg = PvPReviewClient.getConfig();
                    if (cfg != null) {
                        cfg.seenLifetimeWelcome = true;
                        cfg.save();
                    }
                    updateWidgetVisibility();
                });
    }

    // ==================== 3-DAY FREE TRIAL / LICENSE ONBOARDING MODAL ====================
    private void renderActivationOverlay(GuiGraphics g, int mouseX, int mouseY) {
        hitBoxes.clear();
        g.fill(0, 0, this.width, this.height, 0xCC06080D);

        int cardW = Math.min(390, this.width - 36);
        int cardH = 196;
        int cardX = (this.width - cardW) / 2;
        int cardY = Math.max(24, (this.height - cardH) / 2);

        McTheme.drawRaisedPanel(g, cardX, cardY, cardW, cardH, 0xFF09090B);
        g.fill(cardX + 1, cardY + 1, cardX + cardW - 1, cardY + 3, McTheme.ACCENT_RED);

        ModConfig cfg = PvPReviewClient.getConfig();
        boolean expired = cfg.isTrialExpired();

        McTheme.drawTempoLogo(g, cardX + 16, cardY + 14);
        McTheme.drawText(g, font, "TEMPO Pro", cardX + 34, cardY + 15, McTheme.TEXT_WHITE, true);
        McTheme.drawText(g, font, "pvptempo.com", cardX + cardW - McTheme.textWidth(font, "pvptempo.com") - 16, cardY + 15, McTheme.GOOD_BLUE, false);

        String headline = expired ? "Your 3-day free trial has ended" : "Start your 3-day free trial";
        McTheme.drawText(g, font, headline, cardX + 18, cardY + 42, McTheme.TEXT_WHITE, true);

        String line1 = expired
                ? "Local match stats stay free forever. Get Pro at pvptempo.com"
                : "Get AI match breakdowns, SpearMace stun slam feedback, and";
        String line2 = expired
                ? "to auto-unlock AI Coach, POV Replays & Capes by username."
                : "post-duel Q&A for 3 days free — no card required.";
        McTheme.drawText(g, font, McTheme.trimText(font, line1, cardW - 36), cardX + 18, cardY + 58, McTheme.TEXT_LIGHT, false);
        McTheme.drawText(g, font, McTheme.trimText(font, line2, cardW - 36), cardX + 18, cardY + 70, McTheme.TEXT_LIGHT, false);

        if (!trialStatusMsg.isEmpty()) {
            McTheme.drawText(g, font, McTheme.trimText(font, trialStatusMsg, cardW - 36), cardX + 18, cardY + 88, McTheme.REDSTONE, false);
        }

        int btnY = cardY + 106;
        if (!expired) {
            drawMinimalButton(g, cardX + 18, btnY, cardW - 36, 22,
                    trialLoading ? "Activating 3-day free trial..." : "Start 3-Day Free Trial",
                    mouseX, mouseY, true, McTheme.GOOD_BLUE, () -> {
                        if (!trialLoading) activateFreeTrial();
                    });
            drawMinimalButton(g, cardX + 18, btnY + 28, cardW - 36, 20,
                    "Get Tempo Pro ($4/mo)",
                    mouseX, mouseY, false, McTheme.TEXT_LIGHT, () -> openExternalUrl("https://pvptempo.com/#pricing"));
        } else {
            drawMinimalButton(g, cardX + 18, btnY, cardW - 36, 22,
                    "Get Tempo Pro ($4/mo)",
                    mouseX, mouseY, true, McTheme.GOOD_BLUE, () -> openExternalUrl("https://pvptempo.com/#pricing"));
            drawMinimalButton(g, cardX + 18, btnY + 28, cardW - 36, 20,
                    "Sync Account",
                    mouseX, mouseY, false, McTheme.TEXT_LIGHT, () -> {
                        PvPReviewClient.getCoachService().refreshUsageAsync(PvPReviewClient.getConfig());
                        TempoCosmeticsManager.refreshAsync(PvPReviewClient.getConfig());
                    });
        }

        String skipLbl = "Continue with free local stats only";
        int skipW = McTheme.textWidth(font, skipLbl) + 12;
        int skipX = cardX + (cardW - skipW) / 2;
        int skipY = cardY + cardH - 24;
        boolean skipHover = mouseX >= skipX && mouseX < skipX + skipW && mouseY >= skipY && mouseY < skipY + 14;
        McTheme.drawText(g, font, skipLbl, skipX + 6, skipY + 3, skipHover ? McTheme.TEXT_WHITE : McTheme.TEXT_MUTED, false);
        hitBoxes.add(new HitBox(skipX, skipY, skipW, 14, () -> {
            dismissedWelcome = true;
            updateWidgetVisibility();
        }));
    }

    private void activateFreeTrial() {
        ModConfig cfg = PvPReviewClient.getConfig();
        if (cfg == null || trialLoading) return;
        trialLoading = true;
        trialStatusMsg = "";

        PvPReviewClient.getCoachService().startFreeTrial(cfg).thenAccept(res -> {
            Minecraft.getInstance().execute(() -> {
                trialLoading = false;
                if (res.success()) {
                    cfg.licenseKey = res.licenseKey();
                    cfg.trialStartedAtEpochMs = System.currentTimeMillis();
                    cfg.save();
                    dismissedWelcome = true;
                    trialStatusMsg = "";
                    updateWidgetVisibility();
                } else {
                    trialStatusMsg = res.message();
                }
            });
        });
    }

    private static String[] suggestedQuestionsForMode(PvPMode mode, boolean hasPriorMatch) {
        String[] base;
        if (mode == null) {
            base = new String[]{"Top #1 fix", "Why did I lose trades?", "Fix my spacing"};
        } else {
            base = switch (mode) {
                case SPEARMACE, MACE -> new String[]{"Why did slams miss?", "Fix my spacing", "Top #1 fix"};
                case NETHPOT, DIAPOT -> new String[]{"Pot timing review", "Did I drop buffs?", "Why did I lose trades?"};
                case CART_HT, CART_LT -> new String[]{"Cart ignition review", "Positional errors", "Top #1 fix"};
                case CRYSTAL -> new String[]{"Totem restock speed", "Pop timing review", "Top #1 fix"};
                case CREEPER -> new String[]{"Creeper spacing", "Positional errors", "Top #1 fix"};
                default -> new String[]{"Why did I lose trades?", "Fix my spacing", "Top #1 fix"};
            };
        }
        if (!hasPriorMatch) return base;
        return new String[]{"Compare vs last match", base[0], base[1]};
    }

    // ==================== CLEAN MINECRAFT WIDGET HELPERS ====================
    private static String niceResult(FightResult res) {
        if (res == null) return "Ended";
        return switch (res) {
            case WIN -> "Win";
            case LOSS -> "Loss";
            case DRAW -> "Draw";
            case LIVE -> "Live";
            case ENDED -> "Ended";
        };
    }

    private void drawScaledText(GuiGraphics g, String text, int x, int y, int color, boolean shadow, float scale) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(scale, scale);
        McTheme.drawText(g, font, text, 0, 0, color, shadow);
        g.pose().popMatrix();
    }

    private void drawScaledSeq(GuiGraphics g, FormattedCharSequence seq, int x, int y, int color, float scale) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(scale, scale);
        g.drawString(font, seq, 0, 0, color, false);
        g.pose().popMatrix();
    }

    private int sw(String text, float scale) {
        return Math.round(McTheme.textWidth(font, text) * scale);
    }

    private void drawTextLink(GuiGraphics g, int x, int y, int w, int h, String label,
                              int mouseX, int mouseY, int color, int hoverColor, Runnable onClick) {
        boolean hovered = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        int tw = sw(label, UI_FONT);
        drawScaledText(g, label, x + (w - tw) / 2, y + (h - 6) / 2, hovered ? hoverColor : color, false, UI_FONT);
        hitBoxes.add(new HitBox(x, y, w, h, onClick));
    }

    private void drawMinimalButton(GuiGraphics g, int x, int y, int w, int h, String label,
                                   int mouseX, int mouseY, boolean active, int accent, Runnable onClick) {
        boolean hovered = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        boolean defaultAccent = (accent == McTheme.TEXT_WHITE || accent == 0xFFFFFFFF);
        if (McTheme.isEssential()) {
            int bg = active
                    ? (hovered ? 0xFFFF2B3E : 0xFFE5192B)
                    : (hovered ? 0xFF383838 : 0xFF2B2B2B);
            int border = active
                    ? 0xFFB81222
                    : (hovered ? 0xFF4C4C4C : 0xFF3C3C3C);
            g.fill(x, y, x + w, y + h, bg);
            g.renderOutline(x, y, w, h, border);
            if (active && h >= 4) {
                g.fill(x + 1, y + 1, x + w - 1, y + 2, 0xFF3DA0FF);
            }
            int textCol = active ? 0xFFFFFFFF : (hovered ? 0xFFFFFFFF : 0xFFDCDCDC);
            String trimmed = McTheme.trimText(font, label, Math.max(8, (int) ((w - 6) / UI_FONT)));
            drawScaledText(g, trimmed, x + (w - sw(trimmed, UI_FONT)) / 2, y + (h - 6) / 2, textCol, false, UI_FONT);
        } else if (McTheme.isModern()) {
            int bg = active
                    ? (defaultAccent ? (hovered ? 0xFFFF2639 : 0xFFE5192B) : (hovered ? 0xFFE8E8EC : 0xFFFFFFFF))
                    : (hovered ? 0xE618181C : 0xCC111113);
            int border = active
                    ? (defaultAccent ? 0x33FF6B78 : 0x44FFFFFF)
                    : (hovered ? 0x38FFFFFF : 0x1EFFFFFF);
            McTheme.drawCleanCard(g, x, y, w, h, bg, border);
            int textCol = active ? (defaultAccent ? 0xFFFFFFFF : 0xFF000000) : (hovered ? McTheme.TEXT_WHITE : McTheme.TEXT_LIGHT);
            String trimmed = McTheme.trimText(font, label, Math.max(8, (int) ((w - 6) / UI_FONT)));
            drawScaledText(g, trimmed, x + (w - sw(trimmed, UI_FONT)) / 2, y + (h - 6) / 2, textCol, false, UI_FONT);
        } else {
            int bg = active
                    ? (defaultAccent ? (hovered ? 0xE6F2293C : 0xD4E5192B) : (hovered ? 0xDDFFFFFF : 0xCCFFFFFF))
                    : (hovered ? 0x42FFFFFF : 0x1EFFFFFF);
            int topRim = active ? 0x66FFFFFF : (hovered ? 0x55FFFFFF : 0x36FFFFFF);
            int botRim = active ? 0x28FFFFFF : 0x1CFFFFFF;
            g.fill(x + 2, y, x + w - 2, y + h, bg);
            g.fill(x + 1, y + 1, x + w - 1, y + h - 1, bg);
            g.fill(x, y + 2, x + w, y + h - 2, bg);
            g.fill(x + 2, y, x + w - 2, y + 1, topRim);
            g.fill(x + 2, y + h - 1, x + w - 2, y + h, botRim);
            int textCol = active ? (defaultAccent ? 0xFFFFFFFF : 0xFF08080A) : (hovered ? McTheme.TEXT_WHITE : McTheme.TEXT_LIGHT);
            String trimmed = McTheme.trimText(font, label, Math.max(8, (int) ((w - 6) / UI_FONT)));
            drawScaledText(g, trimmed, x + (w - sw(trimmed, UI_FONT)) / 2, y + (h - 6) / 2, textCol, defaultAccent && active, UI_FONT);
        }
        hitBoxes.add(new HitBox(x, y, w, h, onClick));
    }

    private int drawSectionBox(GuiGraphics g, int x, int y, int w, String title, int accent, String[][] rows) {
        int h = 22 + rows.length * 12;
        McTheme.drawInsetSlot(g, x, y, w, h, 0xFF0E0E12);
        drawScaledText(g, McTheme.trimText(font, title, (int) ((w - 16) / UI_FONT)), x + 8, y + 6, McTheme.TEXT_WHITE, true, UI_FONT);
        int ry = y + 19;
        for (String[] row : rows) {
            int labelMaxW = Math.max(40, (int) (((w - 20) / 2) / UI_FONT));
            String lbl = McTheme.trimText(font, row[0], labelMaxW);
            drawScaledText(g, lbl, x + 8, ry, McTheme.TEXT_MUTED, false, UI_FONT);
            String rawVal = row[1] != null ? row[1] : "—";
            int valMaxW = Math.max(30, (int) ((w - 20 - sw(lbl, UI_FONT) - 6) / UI_FONT));
            String val = McTheme.trimText(font, rawVal, valMaxW);
            drawScaledText(g, val, x + w - sw(val, UI_FONT) - 8, ry, McTheme.TEXT_WHITE, false, UI_FONT);
            ry += 12;
        }
        return y + h;
    }

    private void drawScrollbar(GuiGraphics g, int x, int y, int h, int scroll, int maxScroll) {
        g.fill(x, y, x + 3, y + h, 0x22FFFFFF);
        int thumbH = Math.max(18, h * h / (h + maxScroll));
        int thumbY = y + (int) Math.round(((h - thumbH) * (double) scroll) / Math.max(1, maxScroll));
        g.fill(x, thumbY, x + 3, thumbY + thumbH, 0x99FFFFFF);
    }

    private void clearTextSelection() {
        selAnchorLine = -1;
        selFocusLine = -1;
        selAnchorChar = 0;
        selFocusChar = 0;
        isSelectingText = false;
    }

    private boolean hasTextSelection() {
        return selAnchorLine >= 0 && selFocusLine >= 0
                && (selAnchorLine != selFocusLine || selAnchorChar != selFocusChar);
    }

    private int[] getNormalizedSelectionRange() {
        if (selAnchorLine < selFocusLine || (selAnchorLine == selFocusLine && selAnchorChar <= selFocusChar)) {
            return new int[]{selAnchorLine, selAnchorChar, selFocusLine, selFocusChar};
        }
        return new int[]{selFocusLine, selFocusChar, selAnchorLine, selAnchorChar};
    }

    private int charOffsetAtX(SelectableLine line, double mouseX) {
        String text = line.text();
        if (text.isEmpty()) return 0;
        double rel = Math.max(0.0, mouseX - line.x());
        if (rel >= line.w()) return text.length();
        int bestIdx = 0;
        double bestDist = rel;
        for (int i = 1; i <= text.length(); i++) {
            double w = sw(text.substring(0, i), line.scale());
            double d = Math.abs(w - rel);
            if (d < bestDist) {
                bestDist = d;
                bestIdx = i;
            }
        }
        return bestIdx;
    }

    private int drawSelectableWrappedLines(GuiGraphics g, String text, int x, int y, int wrapW, int color, int groupId) {
        var style = McTheme.isModern() ? McTheme.UI_FONT_STYLE : net.minecraft.network.chat.Style.EMPTY;
        List<net.minecraft.network.chat.FormattedText> lines = font.getSplitter().splitLines(text == null ? "" : text, Math.max(16, wrapW), style);
        if (lines.isEmpty()) lines = List.of(net.minecraft.network.chat.FormattedText.of(""));
        boolean hasSel = hasTextSelection();
        int[] range = hasSel ? getNormalizedSelectionRange() : null;
        int anchorGroup = (selAnchorLine >= 0 && selAnchorLine < selectableLines.size())
                ? selectableLines.get(selAnchorLine).groupId() : groupId;

        int ly = y;
        for (net.minecraft.network.chat.FormattedText ft : lines) {
            String lineStr = ft.getString();
            int lineW = sw(lineStr, UI_FONT);
            int idx = selectableLines.size();
            selectableLines.add(new SelectableLine(lineStr, x, ly, lineW, 9, UI_FONT, groupId));

            if (hasSel && range != null && groupId == anchorGroup && idx >= range[0] && idx <= range[2]) {
                int sChar = (idx == range[0]) ? Math.max(0, Math.min(lineStr.length(), range[1])) : 0;
                int eChar = (idx == range[2]) ? Math.max(0, Math.min(lineStr.length(), range[3])) : lineStr.length();
                if (eChar > sChar) {
                    int sx = x + sw(lineStr.substring(0, sChar), UI_FONT);
                    int ex = x + sw(lineStr.substring(0, eChar), UI_FONT);
                    g.fill(sx, ly - 1, ex + 1, ly + 8, 0x6638BDF8);
                }
            }
            drawScaledText(g, lineStr, x, ly, color, false, UI_FONT);
            ly += 9;
        }
        return ly;
    }

    private String getSelectedText() {
        if (!hasTextSelection() || selectableLines.isEmpty()) return "";
        int[] r = getNormalizedSelectionRange();
        int sLine = Math.max(0, Math.min(selectableLines.size() - 1, r[0]));
        int eLine = Math.max(0, Math.min(selectableLines.size() - 1, r[2]));
        int anchorGroup = selectableLines.get(Math.max(0, Math.min(selectableLines.size() - 1, selAnchorLine))).groupId();
        StringBuilder sb = new StringBuilder();
        for (int i = sLine; i <= eLine; i++) {
            SelectableLine sl = selectableLines.get(i);
            if (sl.groupId() != anchorGroup) continue;
            String t = sl.text();
            int sc = (i == sLine) ? Math.max(0, Math.min(t.length(), r[1])) : 0;
            int ec = (i == eLine) ? Math.max(0, Math.min(t.length(), r[3])) : t.length();
            if (ec > sc) {
                if (!sb.isEmpty()) sb.append(' ');
                sb.append(t, sc, ec);
            }
        }
        return sb.toString().trim();
    }

    private void copySelectedText() {
        String txt = getSelectedText();
        if (txt.isEmpty() || minecraft == null) return;
        minecraft.keyboardHandler.setClipboard(txt);
        copiedSelFlashMs = System.currentTimeMillis() + 1400L;
    }

    // ==================== INPUT HANDLING (1.21.11) ====================
    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) {
            return true;
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            for (int i = hitBoxes.size() - 1; i >= 0; i--) {
                HitBox hb = hitBoxes.get(i);
                if (hb.contains(event.x(), event.y())) {
                    hb.action().run();
                    return true;
                }
            }
            if (!showSettings && !showCapes && activeTab == ReviewTab.OVERVIEW && !selectableLines.isEmpty()) {
                int hitIdx = -1;
                for (int i = 0; i < selectableLines.size(); i++) {
                    SelectableLine sl = selectableLines.get(i);
                    if (event.x() >= sl.x() - 4 && event.x() <= sl.x() + sl.w() + 12
                            && event.y() >= sl.y() - 2 && event.y() <= sl.y() + sl.h()) {
                        hitIdx = i;
                        break;
                    }
                }
                if (hitIdx >= 0) {
                    SelectableLine sl = selectableLines.get(hitIdx);
                    if (doubleClick) {
                        selAnchorLine = hitIdx;
                        selAnchorChar = 0;
                        selFocusLine = hitIdx;
                        selFocusChar = sl.text().length();
                        isSelectingText = false;
                    } else {
                        int ch = charOffsetAtX(sl, event.x());
                        selAnchorLine = hitIdx;
                        selAnchorChar = ch;
                        selFocusLine = hitIdx;
                        selFocusChar = ch;
                        isSelectingText = true;
                    }
                    return true;
                } else if (hasTextSelection()) {
                    clearTextSelection();
                }
            }
        }
        return false;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (isSelectingText && event.button() == InputConstants.MOUSE_BUTTON_LEFT
                && selAnchorLine >= 0 && selAnchorLine < selectableLines.size()) {
            int anchorGroup = selectableLines.get(selAnchorLine).groupId();
            int bestIdx = selFocusLine >= 0 ? selFocusLine : selAnchorLine;
            double bestDist = Double.MAX_VALUE;
            for (int i = 0; i < selectableLines.size(); i++) {
                SelectableLine sl = selectableLines.get(i);
                if (sl.groupId() != anchorGroup) continue;
                double cyLine = sl.y() + sl.h() * 0.5;
                double dist = Math.abs(event.y() - cyLine);
                if (dist < bestDist) {
                    bestDist = dist;
                    bestIdx = i;
                }
            }
            selFocusLine = bestIdx;
            selFocusChar = charOffsetAtX(selectableLines.get(bestIdx), event.x());
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (isSelectingText && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            isSelectingText = false;
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (showCapes) {
            if (cosmeticsTab == 0 && capeListMaxScroll > 0) {
                int delta = (int) Math.round(-scrollY * 22.0);
                if (delta == 0 && scrollY != 0) delta = scrollY > 0 ? -14 : 14;
                capeListScroll = Math.max(0, Math.min(capeListMaxScroll, capeListScroll + delta));
            } else if ((cosmeticsTab == 1 || cosmeticsTab == 2) && fxListMaxScroll > 0) {
                int delta = (int) Math.round(-scrollY * 22.0);
                if (delta == 0 && scrollY != 0) delta = scrollY > 0 ? -14 : 14;
                fxListScroll = Math.max(0, Math.min(fxListMaxScroll, fxListScroll + delta));
            }
            return true;
        }
        if (showSettings) {
            if (settingsMaxScroll > 0) {
                int delta = (int) Math.round(-scrollY * 22.0);
                if (delta == 0 && scrollY != 0) delta = scrollY > 0 ? -14 : 14;
                settingsScroll = Math.max(0, Math.min(settingsMaxScroll, settingsScroll + delta));
            }
            return true;
        }
        if (shouldShowLifetimeCongrats()) return true;
        int delta = (int) Math.round(-scrollY * 26.0);
        if (delta == 0 && scrollY != 0) delta = scrollY > 0 ? -16 : 16;

        // 1. Left Matches sidebar
        if (mouseX >= 0 && mouseX < sideW && mouseY >= topBarH) {
            sidebarScroll = Math.max(0, Math.min(sidebarMaxScroll, sidebarScroll + delta));
            return true;
        }

        // 2. Overview tab: scroll the whole page cleanly
        if (activeTab == ReviewTab.OVERVIEW && mouseX >= contentX && mouseY >= topBarH) {
            if (bulletsMaxScroll > 0) {
                bulletsScroll = Math.max(0, Math.min(bulletsMaxScroll, bulletsScroll + delta));
            }
            return true;
        }

        // 3. Data & Tactics tabs
        if ((activeTab == ReviewTab.DATA || activeTab == ReviewTab.TACTICS) && mouseX >= contentX && mouseY >= topBarH) {
            dataScroll = Math.max(0, Math.min(dataMaxScroll, dataScroll + delta));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();

        if (showSettings && rebindingKey != null) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                rebindingKey = null;
                return true;
            }
            rebindingKey.setKey(InputConstants.Type.KEYSYM.getOrCreate(key));
            KeyMapping.resetMapping();
            Minecraft.getInstance().options.save();
            rebindingKey = null;
            return true;
        }

        if ((key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)
                && coachInput != null && coachInput.visible
                && (coachInput.isFocused() || !coachInput.getValue().trim().isEmpty())) {
            sendChatQuestion();
            return true;
        }

        if (key == GLFW.GLFW_KEY_ESCAPE) {
            if (showCapes) {
                showCapes = false;
                updateWidgetVisibility();
                return true;
            }
            if (showSettings) {
                rebindingKey = null;
                showSettings = false;
                updateWidgetVisibility();
                return true;
            }
            if (shouldShowLifetimeCongrats()) {
                ModConfig cfg = PvPReviewClient.getConfig();
                if (cfg != null) {
                    cfg.seenLifetimeWelcome = true;
                    cfg.save();
                }
                updateWidgetVisibility();
                return true;
            }
            this.onClose();
            return true;
        }

        if (key == GLFW.GLFW_KEY_C && event.hasControlDown() && hasTextSelection() && !anyEditBoxFocused()) {
            copySelectedText();
            return true;
        }

        if (anyEditBoxFocused()) {
            return super.keyPressed(event);
        }

        // Keyboard scrolling fallback (Up/Down/PageUp/PageDown)
        if (!showSettings && !showCapes && (key == GLFW.GLFW_KEY_DOWN || key == GLFW.GLFW_KEY_UP
                || key == GLFW.GLFW_KEY_PAGE_DOWN || key == GLFW.GLFW_KEY_PAGE_UP)) {
            int step = (key == GLFW.GLFW_KEY_PAGE_DOWN || key == GLFW.GLFW_KEY_PAGE_UP) ? 90 : 28;
            if (key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_PAGE_UP) step = -step;
            if (activeTab == ReviewTab.OVERVIEW) {
                if (bulletsMaxScroll > 0) {
                    bulletsScroll = Math.max(0, Math.min(bulletsMaxScroll, bulletsScroll + step));
                }
            } else {
                dataScroll = Math.max(0, Math.min(dataMaxScroll, dataScroll + step));
            }
            return true;
        }

        KeyMapping openKey = PvPReviewClient.getOpenReviewKey();
        if (openKey != null ? openKey.matches(event) : key == GLFW.GLFW_KEY_SEMICOLON) {
            this.onClose();
            return true;
        }

        return super.keyPressed(event);
    }

    private boolean anyEditBoxFocused() {
        return coachInput != null && coachInput.visible && coachInput.isFocused();
    }

    @Override
    public void onClose() {
        if (povDynTex != null) {
            povDynTex.close();
            povDynTex = null;
        }
        Minecraft.getInstance().setScreen(this.parent);
    }
}
