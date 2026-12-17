package com.pvpreview.compat;

import com.pvpreview.PvPReviewClient;
import com.pvpreview.config.ModConfig;
import com.pvpreview.ui.PvPReviewScreen;
import net.minecraft.client.Minecraft;
import org.polyfrost.oneconfig.api.config.v1.Config;
import org.polyfrost.oneconfig.api.config.v1.Tree;
import org.polyfrost.oneconfig.api.config.v1.annotations.Button;
import org.polyfrost.oneconfig.api.config.v1.annotations.Switch;
import org.polyfrost.oneconfig.api.config.v1.annotations.Text;

/**
 * Optional OneConfig settings panel for PvP Review.
 * Uses a Pro License Key (no raw Gemini API key entry).
 */
public class PvPReviewOneConfig extends Config {

    @Text(
            title = "Pro License Key",
            description = "Paste your PvP Tempo Pro license key from pvptempo.com to unlock the AI Coach.",
            placeholder = "PVPR-XXXX-XXXX-XXXX",
            fullWidth = true
    )
    public String licenseKey = "";

    @Switch(
            title = "Post-Match Chat Notice",
            description = "Show a short chat reminder after a match finishes and saves."
    )
    public boolean showSaveNotice = true;

    @Switch(
            title = "Track Mobs (Test Mode)",
            description = "Allow recording fights against mobs in singleplayer for testing."
    )
    public boolean trackMobsForTesting = false;

    @Button(
            title = "Open PvP Tempo",
            text = "Open",
            description = "Open the fullscreen PvP Tempo screen (default keybind: ;)."
    )
    public void openReviewScreen() {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> mc.setScreen(new PvPReviewScreen(mc.screen)));
    }

    public PvPReviewOneConfig() {
        super("pvpreview_oneconfig.json", "assets/pvpreview/icon.png", "PvP Tempo", Category.COMBAT);
    }

    @Override
    protected void onInitialized(Tree tree) {
        super.onInitialized(tree);
        ModConfig cfg = PvPReviewClient.getConfig();
        if (cfg != null) {
            if ((licenseKey == null || licenseKey.isBlank()) && cfg.licenseKey != null && !cfg.licenseKey.isBlank()) {
                licenseKey = cfg.licenseKey;
            }
            syncToModConfig();
        }

        Runnable sync = this::syncToModConfig;
        addCallback("licenseKey", sync);
        addCallback("showSaveNotice", sync);
        addCallback("trackMobsForTesting", sync);
    }

    private void syncToModConfig() {
        ModConfig cfg = PvPReviewClient.getConfig();
        if (cfg == null) return;
        if (licenseKey != null) {
            cfg.licenseKey = licenseKey.trim();
        }
        cfg.showSaveNotice = showSaveNotice;
        cfg.trackMobsForTesting = trackMobsForTesting;
        cfg.save();
    }
}
