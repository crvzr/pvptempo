package com.pvpreview.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Local JSON configuration for PvP Review, stored at config/pvpreview.json.
 */
public class ModConfig {
    private static final Logger LOGGER = LoggerFactory.getLogger("pvpreview");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static final String DEFAULT_COACH_SERVER_URL = "https://api.pvptempo.com";
    public static final long TRIAL_DURATION_MS = 3L * 24L * 60L * 60L * 1000L;

    public enum CoachBackend {
        HOSTED_PRO("PvP Review Pro"),
        AGY_CLI("Local CLI (Dev)");

        private final String label;

        CoachBackend(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }

        public CoachBackend next() {
            CoachBackend[] vals = values();
            return vals[(ordinal() + 1) % vals.length];
        }
    }

    public CoachBackend coachBackend = CoachBackend.HOSTED_PRO;
    public String licenseKey = "";
    public String installId = "";
    public long trialStartedAtEpochMs = 0L;
    public boolean seenLifetimeWelcome = false;
    public boolean seenCosmetics = false;
    public String selectedCape = "tempo_obsidian";
    public boolean showProBadge = true;
    public String coachServerUrl = DEFAULT_COACH_SERVER_URL;
    public String cliCommand = "agy";
    public String cliModel = "gemini-4-carbon-low";
    public int autoEndSeconds = 45;
    public boolean recordingEnabled = true;
    public java.util.List<String> disabledServers = new java.util.ArrayList<>();
    public boolean trackMobsForTesting = false;
    public boolean showSaveNotice = true;
    public boolean discordRichPresence = true;
    public boolean replayRecordingEnabled = false; // Opt-in OFF by default (0% FPS cost)
    public String replayQuality = "BALANCED"; // LOW, BALANCED, HIGH
    public boolean advancedRecordingSettings = false; // OFF by default
    public int replayResolutionHeight = 480; // 360, 480, 720 (used when advancedRecordingSettings is true)
    public String uiTheme = "STUDIO"; // STUDIO, MINECRAFT, MODERN, ESSENTIAL
    public String killEffect = "none"; // none, crimson, lightning, gold, void, frostbite, sakura, pulse, supernova, tempo_dev_nova
    public String totemEffect = "none"; // independent elemental totem pop effect ID
    public String totemPopEffectMode = "ALL"; // ALL, ENEMY_ONLY, OFF
    public String activeTrainingTactic = ""; // "", "stun_slam", "w_tap", etc.
    public com.pvpreview.tactics.TrainingRoutineManager.TrainingRoutine trainingRoutine = null;
    public String pngExportDir = "screenshots"; // screenshots, desktop, downloads, pictures, or custom path
    public int maxSavedMatches = 200;

    private transient Path configPath;

    public static ModConfig load(Path configDir) {
        Path file = configDir.resolve("pvpreview.json");
        ModConfig cfg = new ModConfig();
        cfg.configPath = file;
        if (Files.exists(file)) {
            try {
                String json = Files.readString(file, StandardCharsets.UTF_8);
                ModConfig loaded = GSON.fromJson(json, ModConfig.class);
                if (loaded != null) {
                    cfg = loaded;
                    cfg.configPath = file;
                    cfg.coachBackend = CoachBackend.HOSTED_PRO;
                    if (cfg.licenseKey == null) cfg.licenseKey = "";
                    if (cfg.installId == null || cfg.installId.isBlank()) {
                        cfg.installId = java.util.UUID.randomUUID().toString();
                    }
                    if (cfg.coachServerUrl == null || cfg.coachServerUrl.isBlank()) {
                        cfg.coachServerUrl = DEFAULT_COACH_SERVER_URL;
                    }
                    if (cfg.cliCommand == null || cfg.cliCommand.isBlank()) cfg.cliCommand = "agy";
                    if (cfg.cliModel == null) cfg.cliModel = "gemini-4-carbon-low";
                    if (cfg.autoEndSeconds < 20) cfg.autoEndSeconds = 45;
                    if (cfg.disabledServers == null) cfg.disabledServers = new java.util.ArrayList<>();
                    if (cfg.uiTheme == null || cfg.uiTheme.isBlank()) cfg.uiTheme = "STUDIO";
                    if (cfg.killEffect == null || cfg.killEffect.isBlank()) cfg.killEffect = "none";
                    if (cfg.totemEffect == null || cfg.totemEffect.isBlank()) cfg.totemEffect = "none";
                    if (cfg.totemPopEffectMode == null || (!"ALL".equals(cfg.totemPopEffectMode)
                            && !"ENEMY_ONLY".equals(cfg.totemPopEffectMode)
                            && !"OFF".equals(cfg.totemPopEffectMode))) {
                        cfg.totemPopEffectMode = "ALL";
                    }
                    if (cfg.pngExportDir == null || cfg.pngExportDir.isBlank()) cfg.pngExportDir = "screenshots";
                    if (cfg.maxSavedMatches < 10) cfg.maxSavedMatches = 200;
                }
            } catch (Exception e) {
                LOGGER.warn("Failed to read pvpreview.json, using defaults: {}", e.getMessage());
            }
        } else {
            cfg.installId = java.util.UUID.randomUUID().toString();
            cfg.save();
        }
        return cfg;
    }

    public boolean hasPaidLicense() {
        return licenseKey != null && !licenseKey.isBlank() && !licenseKey.startsWith("TRIAL-");
    }

    public boolean hasAnyKey() {
        return licenseKey != null && !licenseKey.isBlank();
    }

    public boolean isTrialActive() {
        if (trialStartedAtEpochMs <= 0L) return false;
        return (System.currentTimeMillis() - trialStartedAtEpochMs) < TRIAL_DURATION_MS;
    }

    public boolean isTrialExpired() {
        return trialStartedAtEpochMs > 0L && !isTrialActive() && !hasPaidLicense();
    }

    public long getTrialRemainingMs() {
        if (!isTrialActive()) return 0L;
        return Math.max(0L, TRIAL_DURATION_MS - (System.currentTimeMillis() - trialStartedAtEpochMs));
    }

    public static String normalizeServerKey(String raw) {
        if (raw == null) return "";
        String s = raw.trim().toLowerCase(java.util.Locale.ROOT);
        int colon = s.lastIndexOf(':');
        if (colon > 0 && s.substring(colon + 1).chars().allMatch(Character::isDigit)) {
            s = s.substring(0, colon);
        }
        return s;
    }

    public boolean isServerDisabled(String serverIp) {
        String key = normalizeServerKey(serverIp);
        if (key.isEmpty() || disabledServers == null) return false;
        for (String entry : disabledServers) {
            String e = normalizeServerKey(entry);
            if (!e.isEmpty() && (key.equals(e) || key.endsWith("." + e))) {
                return true;
            }
        }
        return false;
    }

    public boolean toggleServerDisabled(String serverIp) {
        String key = normalizeServerKey(serverIp);
        if (key.isEmpty()) return false;
        if (disabledServers == null) disabledServers = new java.util.ArrayList<>();
        boolean removed = disabledServers.removeIf(e -> key.equals(normalizeServerKey(e)));
        if (!removed) {
            disabledServers.add(key);
        }
        save();
        return !removed;
    }

    public void save() {
        if (configPath == null) return;
        try {
            Files.createDirectories(configPath.getParent());
            Files.writeString(configPath, GSON.toJson(this), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOGGER.warn("Failed to save pvpreview.json: {}", e.getMessage());
        }
    }
}
