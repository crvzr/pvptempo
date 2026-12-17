package com.pvpreview;

import com.pvpreview.coach.CoachPromptBuilder;
import com.pvpreview.coach.GeminiCoachService;
import com.pvpreview.config.ModConfig;
import com.pvpreview.model.CoachMessage;
import com.pvpreview.model.FightRecord;
import com.pvpreview.model.FightResult;
import com.pvpreview.model.PvPMode;
import com.pvpreview.tracker.LocalCoachEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CoachAndAnalyticsTest {

    @Test
    void localCoachSplitsWellAndBetterCleanly() {
        FightRecord empty = new FightRecord();
        empty.mode = PvPMode.CRYSTAL;
        assertFalse(LocalCoachEngine.analyzeWell(empty).isEmpty());
        assertFalse(LocalCoachEngine.analyzeBetter(empty).isEmpty());

        FightRecord fight = new FightRecord();
        fight.opponentName = "CartMaster";
        fight.mode = PvPMode.CART_HT;
        fight.result = FightResult.LOSS;
        fight.metrics.entityAttacks = 10;
        fight.metrics.confirmedHits = 4;
        fight.metrics.confirmedMisses = 6;
        fight.metrics.hitConfirmRatePct = 40.0;
        fight.metrics.avgAttackCooldownPct = 74.0;
        fight.metrics.maxRepeatedStrafeExchanges = 4;
        fight.metrics.repeatedStrafeSide = "LEFT";
        fight.metrics.tntCartsPlaced = 3;
        fight.metrics.avgCartToBowMs = 620.0;
        fight.metrics.slowCartBowShots = 2;

        List<String> better = LocalCoachEngine.analyzeBetter(fight);
        assertTrue(better.size() <= 3);
        assertTrue(better.stream().anyMatch(n -> n.contains("620ms")));
        assertTrue(better.stream().anyMatch(n -> n.contains("Strafed left")));
        assertTrue(better.stream().anyMatch(n -> n.contains("Swinging early")));

        // Verify NethPot buff discipline & pot timing coaching
        FightRecord neth = new FightRecord();
        neth.mode = PvPMode.NETHPOT;
        neth.metrics.potionsThrown = 5;
        neth.metrics.strengthUptimePct = 45.0;
        neth.metrics.secondsWithoutStrength = 18.0;
        neth.metrics.hitsTakenWithoutStrength = 6;
        neth.metrics.panicPots = 3;
        neth.metrics.hitsTakenDuringPot = 2;
        List<String> nethBetter = LocalCoachEngine.analyzeBetter(neth);
        assertTrue(nethBetter.stream().anyMatch(n -> n.contains("without Strength")));
        assertTrue(nethBetter.stream().anyMatch(n -> n.contains("panic pots")));
        assertTrue(nethBetter.stream().anyMatch(n -> n.contains("mid-pot")));
    }

    @Test
    void promptBuilderUsesPlainEnglishWithoutVariableNames() {
        FightRecord fight = new FightRecord();
        fight.opponentName = "SpearPro";
        fight.mode = PvPMode.SPEARMACE;
        fight.result = FightResult.WIN;
        fight.durationMs = 42_000L;
        fight.metrics.confirmedHits = 12;
        fight.metrics.maceSmashes = 3;
        fight.metrics.maceSmashConfirmed = 2;
        fight.metrics.avgMaceFallHeight = 6.2;
        fight.metrics.spearThrusts = 8;

        String reviewPrompt = CoachPromptBuilder.buildReviewCliPrompt(fight);
        assertTrue(reviewPrompt.contains("SpearMace"));
        assertTrue(reviewPrompt.contains("landed 2 of 3 mace smashes"));
        assertTrue(reviewPrompt.contains("stun slams"));
        assertFalse(reviewPrompt.contains("firstHitAdv="));
        assertFalse(reviewPrompt.contains("confirmRate="));
        assertFalse(reviewPrompt.contains("avgCooldown="));

        // Verify SpearMace stun slam root-cause callouts (landed, grounded fail, and shield-blocked)
        fight.metrics.stunSlamAttempts = 3;
        fight.metrics.stunSlamsLanded = 2;
        fight.metrics.stunSlamsMissed = 1;
        fight.metrics.stunSlamFailGrounded = 1;
        fight.metrics.maceSmashesBlocked = 1;
        assertTrue(LocalCoachEngine.analyzeWell(fight).stream().anyMatch(s -> s.contains("2/3 stun slams")));
        assertTrue(LocalCoachEngine.analyzeBetter(fight).stream().anyMatch(s -> s.contains("touching the ground")));
        assertTrue(LocalCoachEngine.analyzeBetter(fight).stream().anyMatch(s -> s.contains("raised shield")));

        String chatPrompt = CoachPromptBuilder.buildChatCliPrompt(
                fight,
                List.of(new CoachMessage("user", "How was my spacing?", 1000L)),
                "What should I work on next?"
        );
        assertTrue(chatPrompt.contains("What should I work on next?"));
    }

    @Test
    void parsesNestedUsageAgyJsonAndReviewSections() {
        // Exact nested JSON shape emitted by `agy --output-format json`
        String agyStdout = "{\"conversation_id\":\"4efb7d55-de47-4f5f-9a9d-979a66b40c27\","
                + "\"status\":\"SUCCESS\","
                + "\"response\":\"WELL:\\n- Opened both trades first.\\n- Good swing patience.\\n\\nBETTER:\\n- Reset sprint more on hits.\\n- Mix up your strafe side.\","
                + "\"duration_seconds\":3.4,\"num_turns\":1,"
                + "\"usage\":{\"input_tokens\":412,\"output_tokens\":48,\"thinking_tokens\":10,\"cache_read_tokens\":0,\"total_tokens\":470}}";

        String extracted = GeminiCoachService.extractTextFromAgyJson(agyStdout);
        assertNotNull(extracted);
        assertTrue(extracted.startsWith("WELL:"));

        // Also handle diagnostic line before JSON line
        String withPrefix = "[agy] info line\n" + agyStdout;
        assertEquals(extracted, GeminiCoachService.extractTextFromAgyJson(withPrefix));

        GeminiCoachService.MatchReviewResult parsed = GeminiCoachService.parseReviewSections(extracted);
        assertTrue(parsed.success());
        assertEquals(2, parsed.well().size());
        assertEquals(2, parsed.better().size());
        assertEquals("Opened both trades first.", parsed.well().get(0));
        assertEquals("Reset sprint more on hits.", parsed.better().get(0));
    }

    @Test
    void modConfigRoundTripsCleanly(@TempDir Path tempDir) {
        ModConfig cfg = ModConfig.load(tempDir);
        assertEquals(ModConfig.CoachBackend.HOSTED_PRO, cfg.coachBackend);
        cfg.licenseKey = "PVPR-TEST-1234";
        cfg.trackMobsForTesting = true;
        cfg.autoEndSeconds = 45;
        cfg.save();

        ModConfig reloaded = ModConfig.load(tempDir);
        assertEquals(ModConfig.CoachBackend.HOSTED_PRO, reloaded.coachBackend);
        assertEquals("PVPR-TEST-1234", reloaded.licenseKey);
        assertTrue(reloaded.trackMobsForTesting);
        assertEquals(45, reloaded.autoEndSeconds);
    }
}
