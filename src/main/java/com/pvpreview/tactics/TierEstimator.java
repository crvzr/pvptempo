package com.pvpreview.tactics;

import com.pvpreview.model.FightMetrics;
import com.pvpreview.model.FightRecord;
import com.pvpreview.model.FightResult;
import com.pvpreview.model.PvPMode;

import java.util.ArrayList;
import java.util.List;

/**
 * Estimates a player's mechanical PvP tier (LT5 -> HT1) per kit and overall
 * from verified combat telemetry (hit confirm, swing charge, trade wins, mode execution, and win rate).
 */
public final class TierEstimator {

    public record TierResult(String label, int color, int score, int sampleCount) {}

    private static final String[] TIERS = {
            "LT5", "HT5", "LT4", "HT4", "LT3", "HT3", "LT2", "HT2", "LT1", "HT1"
    };
    private static final int[] TIER_COLORS = {
            0xFF9CA3AF, // LT5
            0xFFD1D5DB, // HT5
            0xFF86EFAC, // LT4
            0xFF4ADE80, // HT4
            0xFF60A5FA, // LT3
            0xFF38BDF8, // HT3
            0xFFC084FC, // LT2
            0xFFE879F9, // HT2
            0xFFFBBF24, // LT1
            0xFFE5192B  // HT1
    };

    private TierEstimator() {}

    public static TierResult estimateOverall(List<FightRecord> allMatches) {
        return estimate(allMatches, null);
    }

    public static TierResult estimateForMode(List<FightRecord> allMatches, PvPMode mode) {
        if (allMatches == null || mode == null) return unranked(0);
        List<FightRecord> filtered = new ArrayList<>();
        for (FightRecord f : allMatches) {
            if (f.mode == mode) filtered.add(f);
        }
        return estimate(filtered, mode);
    }

    private static TierResult estimate(List<FightRecord> matches, PvPMode mode) {
        if (matches == null || matches.size() < 3) {
            return unranked(matches == null ? 0 : matches.size());
        }

        double hitSum = 0, hitW = 0;
        double cdSum = 0, cdW = 0;
        double resetSum = 0, resetW = 0;
        double idealSum = 0, idealW = 0;
        double exWon = 0, exTotal = 0;
        double wins = 0, decided = 0;
        int stunLand = 0, stunAtt = 0;
        int cartDet = 0, cartPlc = 0;
        int panicPots = 0, totalPots = 0;

        int limit = Math.min(25, matches.size());
        for (int i = 0; i < limit; i++) {
            FightRecord f = matches.get(i);
            double fw = fightQualityWeight(f);
            if (f.result == FightResult.WIN) { wins += fw; decided += fw; }
            else if (f.result == FightResult.LOSS) { decided += fw; }

            FightMetrics m = f.metrics;
            if (m == null) continue;
            if (m.hitConfirmRatePct != null) { hitSum += m.hitConfirmRatePct * fw; hitW += fw; }
            if (m.avgAttackCooldownPct != null) { cdSum += m.avgAttackCooldownPct * fw; cdW += fw; }
            if (m.sprintResetRatePct != null) { resetSum += m.sprintResetRatePct * fw; resetW += fw; }
            if (m.idealRangePct != null) { idealSum += m.idealRangePct * fw; idealW += fw; }
            exWon += m.exchangesWon * fw;
            exTotal += (m.exchangesWon + m.exchangesLost) * fw;
            stunLand += m.stunSlamsLanded;
            stunAtt += m.stunSlamAttempts;
            cartDet += m.tntCartsDetonated;
            cartPlc += m.tntCartsPlaced;
            panicPots += m.panicPots;
            totalPots += m.potionsThrown;
        }

        double score = 0.0;
        double weight = 0.0;

        // 1) Hit confirm rate (38% -> 84% maps 0..100)
        if (hitW > 0) {
            double hitAvg = hitSum / hitW;
            score += clamp01((hitAvg - 38.0) / 46.0) * 26.0;
            weight += 26.0;
        }
        // 2) Swing charge discipline (82% -> 99.5%)
        if (cdW > 0) {
            double cdAvg = cdSum / cdW;
            score += clamp01((cdAvg - 82.0) / 17.5) * 8.0;
            weight += 8.0;
        }
        // 3) Exchange win rate (30% -> 78%)
        if (exTotal >= 3.0) {
            double exPct = (exWon * 100.0) / exTotal;
            score += clamp01((exPct - 30.0) / 48.0) * 28.0;
            weight += 28.0;
        }
        // 4) Sprint reset / spacing mechanics
        if (resetW > 0) {
            double rAvg = resetSum / resetW;
            score += clamp01((rAvg - 15.0) / 50.0) * 10.0;
            weight += 10.0;
        }
        if (idealW > 0) {
            double iAvg = idealSum / idealW;
            score += clamp01((iAvg - 18.0) / 44.0) * 6.0;
            weight += 6.0;
        }
        // 5) Mode-specific execution bonus
        if ((mode == PvPMode.SPEARMACE || mode == PvPMode.MACE) && stunAtt >= 2) {
            double stunPct = (stunLand * 100.0) / stunAtt;
            score += clamp01((stunPct - 15.0) / 65.0) * 16.0;
            weight += 16.0;
        } else if ((mode == PvPMode.CART_HT || mode == PvPMode.CART_LT) && cartPlc >= 2) {
            double cartPct = (cartDet * 100.0) / cartPlc;
            score += clamp01((cartPct - 25.0) / 65.0) * 16.0;
            weight += 16.0;
        } else if ((mode == PvPMode.NETHPOT || mode == PvPMode.DIAPOT) && totalPots >= 4) {
            double cleanPotPct = 100.0 - ((panicPots * 100.0) / totalPots);
            score += clamp01((cleanPotPct - 60.0) / 40.0) * 12.0;
            weight += 12.0;
        }
        // 6) Weighted win rate anchor (lowered so casual W/L farming can't overpower mechanics)
        if (decided >= 2.0) {
            double wr = (wins * 100.0) / decided;
            score += clamp01((wr - 30.0) / 58.0) * 18.0;
            weight += 18.0;
        }

        if (weight <= 0.0) return unranked(matches.size());
        int normalized = (int) Math.round(Math.max(0.0, Math.min(100.0, (score / weight) * 100.0)));

        // Non-linear MCTiers-style curve; unverified local estimates cap at HT3 (LT2..HT1 require MCTiers)
        int idx;
        if (normalized >= 62) idx = 5;      // HT3 (local cap)
        else if (normalized >= 52) idx = 4; // LT3
        else if (normalized >= 42) idx = 3; // HT4
        else if (normalized >= 32) idx = 2; // LT4
        else if (normalized >= 20) idx = 1; // HT5
        else idx = 0;                       // LT5

        if (matches.size() < 5) {
            idx = Math.min(idx, 3); // max HT4 under 5 matches
        } else if (matches.size() < 10) {
            idx = Math.min(idx, 4); // max LT3 under 10 matches
        }
        if (decided >= 2.0) {
            double wr = (wins * 100.0) / decided;
            if (wr < 45.0) idx = Math.min(idx, 2);      // max LT4 below 45% WR
            else if (wr < 55.0) idx = Math.min(idx, 3); // max HT4 below 55% WR
            else if (wr < 66.0) idx = Math.min(idx, 4); // max LT3 below 66% WR
        }
        return new TierResult(TIERS[idx], TIER_COLORS[idx], normalized, matches.size());
    }

    private static double fightQualityWeight(FightRecord f) {
        if (f == null) return 0.5;
        double w = 0.85;
        String srv = f.serverAddress != null ? f.serverAddress.toLowerCase() : "";
        if (srv.isEmpty() || srv.contains("singleplayer") || srv.contains("localhost") || srv.contains("127.0.0.1")) {
            w = 0.50;
        } else if (srv.contains("mcpvp") || srv.contains("pvplegacy") || srv.contains("minemen")
                || srv.contains("hoplite") || srv.contains("lunar") || srv.contains("stray")
                || srv.contains("vultex") || srv.contains("donut") || srv.contains("mythic")) {
            w = 1.0;
        }
        // Penalize ultra-short 1-sided stomps / AFKs (<15s and <2 dmg taken)
        FightMetrics m = f.metrics;
        boolean stomp = f.durationMs > 0 && f.durationMs < 15_000L
                && m != null && (m.totalDamageTaken == null || m.totalDamageTaken < 2.0);
        if (stomp) w *= 0.45;
        return w;
    }

    private static TierResult unranked(int count) {
        return new TierResult("Unranked", 0xFF71717A, 0, count);
    }

    private static double clamp01(double v) {
        return Math.max(0.0, Math.min(1.0, v));
    }

    public static String nextTierLabel(String currentLabel) {
        if (currentLabel == null || "Unranked".equalsIgnoreCase(currentLabel)) return "LT5";
        for (int i = 0; i < TIERS.length - 1; i++) {
            if (TIERS[i].equalsIgnoreCase(currentLabel)) return TIERS[i + 1];
        }
        return "HT1";
    }

    /**
     * Builds a concise, grounded comparison of the player's recent stats against LT1/HT1 benchmarks
     * plus matching Tempo Tech practice drills so the AI Coach can generate personalized training routines
     * and explain what's holding the player back from the next tier.
     */
    public static String buildBenchmarkAndRoutineContext(List<FightRecord> allMatches, PvPMode mode) {
        if (allMatches == null || allMatches.isEmpty()) return "";
        PvPMode targetMode = mode != null ? mode : PvPMode.DUEL;
        List<FightRecord> modeMatches = new ArrayList<>();
        for (FightRecord f : allMatches) {
            if (f != null && f.mode == targetMode) modeMatches.add(f);
        }
        List<FightRecord> sample = modeMatches.size() >= 2 ? modeMatches : allMatches;
        TierResult modeTier = estimateForMode(allMatches, targetMode);
        TierResult overallTier = estimateOverall(allMatches);
        TierResult activeTier = !"Unranked".equals(modeTier.label()) ? modeTier : overallTier;

        double hitSum = 0, hitN = 0;
        double cdSum = 0, cdN = 0;
        double resetSum = 0, resetN = 0;
        double idealSum = 0, idealN = 0;
        double firstHitSum = 0, firstHitN = 0;
        int exWon = 0, exTot = 0;
        int stunLand = 0, stunAtt = 0;
        double axeSwapSum = 0, axeSwapN = 0;
        int cartDet = 0, cartPlc = 0;
        double cartBowSum = 0, cartBowN = 0;
        int panicPots = 0, totalPots = 0;
        double strUpSum = 0, strUpN = 0;
        double totemMsSum = 0, totemMsN = 0;

        int limit = Math.min(15, sample.size());
        for (int i = 0; i < limit; i++) {
            FightMetrics m = sample.get(i).metrics;
            if (m == null) continue;
            if (m.hitConfirmRatePct != null) { hitSum += m.hitConfirmRatePct; hitN++; }
            if (m.avgAttackCooldownPct != null) { cdSum += m.avgAttackCooldownPct; cdN++; }
            if (m.sprintResetRatePct != null) { resetSum += m.sprintResetRatePct; resetN++; }
            if (m.idealRangePct != null) { idealSum += m.idealRangePct; idealN++; }
            if (m.firstHitAdvantagePct != null) { firstHitSum += m.firstHitAdvantagePct; firstHitN++; }
            exWon += m.exchangesWon;
            exTot += m.exchangesWon + m.exchangesLost;
            stunLand += m.stunSlamsLanded;
            stunAtt += m.stunSlamAttempts;
            if (m.avgAxeToMaceSwapMs != null) { axeSwapSum += m.avgAxeToMaceSwapMs; axeSwapN++; }
            cartDet += m.tntCartsDetonated;
            cartPlc += m.tntCartsPlaced;
            if (m.avgCartToBowMs != null) { cartBowSum += m.avgCartToBowMs; cartBowN++; }
            panicPots += m.panicPots;
            totalPots += m.potionsThrown;
            if (m.strengthUptimePct != null) { strUpSum += m.strengthUptimePct; strUpN++; }
            if (m.avgTotemRestockMs != null) { totemMsSum += m.avgTotemRestockMs; totemMsN++; }
        }

        StringBuilder sb = new StringBuilder();
        sb.append("TIER & HT1/LT1 BENCHMARK CONTEXT (").append(targetMode.getDisplayName()).append(", last ").append(limit).append(" fights):\n");
        sb.append("- Estimated tier: ").append(activeTier.label())
                .append(" (next tier: ").append(nextTierLabel(activeTier.label()))
                .append(", score ").append(activeTier.score()).append("/100, ").append(activeTier.sampleCount()).append(" fights)\n");

        List<String> gaps = new ArrayList<>();
        if (hitN > 0) {
            double avg = hitSum / hitN;
            sb.append(String.format(java.util.Locale.ROOT, "- Hit confirm rate: %.0f%% (LT1/HT1 benchmark: 74-82%%)\n", avg));
            if (avg < 68) gaps.add(String.format(java.util.Locale.ROOT, "hit confirm %.0f%% vs 74-82%% LT1/HT1", avg));
        }
        if (exTot >= 3) {
            double avg = (exWon * 100.0) / exTot;
            sb.append(String.format(java.util.Locale.ROOT, "- Exchange win rate: %.0f%% (LT1/HT1 benchmark: 68-76%%)\n", avg));
            if (avg < 60) gaps.add(String.format(java.util.Locale.ROOT, "trade win rate %.0f%% vs 68-76%% LT1/HT1", avg));
        }
        if (firstHitN > 0) {
            double avg = firstHitSum / firstHitN;
            sb.append(String.format(java.util.Locale.ROOT, "- First-hit rate: %.0f%% (LT1/HT1 benchmark: 62-72%%)\n", avg));
            if (avg < 54) gaps.add(String.format(java.util.Locale.ROOT, "first-hit rate %.0f%% vs 62-72%% LT1/HT1", avg));
        }
        if (resetN > 0) {
            double avg = resetSum / resetN;
            sb.append(String.format(java.util.Locale.ROOT, "- W-tap / sprint-reset rate: %.0f%% (LT1/HT1 benchmark: 55-68%%)\n", avg));
            if (avg < 45) gaps.add(String.format(java.util.Locale.ROOT, "sprint resets %.0f%% vs 55-68%% LT1/HT1", avg));
        }
        if (idealN > 0) {
            double avg = idealSum / idealN;
            sb.append(String.format(java.util.Locale.ROOT, "- Ideal spacing range: %.0f%% (LT1/HT1 benchmark: 52-65%%)\n", avg));
            if (avg < 45) gaps.add(String.format(java.util.Locale.ROOT, "ideal spacing %.0f%% vs 52-65%% LT1/HT1", avg));
        }
        if (cdN > 0) {
            double avg = cdSum / cdN;
            sb.append(String.format(java.util.Locale.ROOT, "- Swing charge discipline: %.0f%% (LT1/HT1 benchmark: 96-99%%)\n", avg));
            if (avg < 92) gaps.add(String.format(java.util.Locale.ROOT, "swing charge %.0f%% vs 96-99%% LT1/HT1", avg));
        }
        if ((targetMode == PvPMode.SPEARMACE || targetMode == PvPMode.MACE) && (stunAtt > 0 || axeSwapN > 0)) {
            if (stunAtt > 0) {
                double pct = (stunLand * 100.0) / stunAtt;
                sb.append(String.format(java.util.Locale.ROOT, "- Stun slam conversion: %.0f%% (%d/%d) (LT1/HT1 benchmark: 60-75%%)\n", pct, stunLand, stunAtt));
                if (pct < 55) gaps.add(String.format(java.util.Locale.ROOT, "stun slam rate %.0f%% vs 60-75%% LT1/HT1", pct));
            }
            if (axeSwapN > 0) {
                double ms = axeSwapSum / axeSwapN;
                sb.append(String.format(java.util.Locale.ROOT, "- Avg axe-to-mace swap: %.0fms (LT1/HT1 benchmark: <180ms)\n", ms));
                if (ms > 210) gaps.add(String.format(java.util.Locale.ROOT, "axe-to-mace swap %.0fms vs <180ms LT1/HT1", ms));
            }
        } else if ((targetMode == PvPMode.CART_HT || targetMode == PvPMode.CART_LT) && (cartPlc > 0 || cartBowN > 0)) {
            if (cartPlc > 0) {
                double pct = (cartDet * 100.0) / cartPlc;
                sb.append(String.format(java.util.Locale.ROOT, "- Cart detonation rate: %.0f%% (%d/%d) (LT1/HT1 benchmark: 70-85%%)\n", pct, cartDet, cartPlc));
                if (pct < 65) gaps.add(String.format(java.util.Locale.ROOT, "cart detonation %.0f%% vs 70-85%% LT1/HT1", pct));
            }
            if (cartBowN > 0) {
                double ms = cartBowSum / cartBowN;
                sb.append(String.format(java.util.Locale.ROOT, "- Avg cart-to-bow ignition: %.0fms (LT1/HT1 benchmark: <320ms)\n", ms));
                if (ms > 360) gaps.add(String.format(java.util.Locale.ROOT, "cart-to-bow %.0fms vs <320ms LT1/HT1", ms));
            }
        } else if ((targetMode == PvPMode.NETHPOT || targetMode == PvPMode.DIAPOT) && (totalPots > 0 || strUpN > 0)) {
            if (totalPots > 0) {
                double clean = 100.0 - (panicPots * 100.0) / totalPots;
                sb.append(String.format(java.util.Locale.ROOT, "- Clean pot timing: %.0f%% (LT1/HT1 benchmark: 90%%+)\n", clean));
                if (clean < 85) gaps.add(String.format(java.util.Locale.ROOT, "clean pots %.0f%% vs 90%%+ LT1/HT1", clean));
            }
            if (strUpN > 0) {
                double up = strUpSum / strUpN;
                sb.append(String.format(java.util.Locale.ROOT, "- Strength uptime: %.0f%% (LT1/HT1 benchmark: 92%%+)\n", up));
                if (up < 88) gaps.add(String.format(java.util.Locale.ROOT, "strength uptime %.0f%% vs 92%%+ LT1/HT1", up));
            }
        } else if (targetMode == PvPMode.CRYSTAL && totemMsN > 0) {
            double ms = totemMsSum / totemMsN;
            sb.append(String.format(java.util.Locale.ROOT, "- Avg totem restock: %.0fms (LT1/HT1 benchmark: <350ms)\n", ms));
            if (ms > 420) gaps.add(String.format(java.util.Locale.ROOT, "totem restock %.0fms vs <350ms LT1/HT1", ms));
        }

        if (!gaps.isEmpty()) {
            sb.append("- Biggest gaps holding back next tier: ").append(String.join("; ", gaps)).append("\n");
        }

        List<String> drills = new ArrayList<>();
        for (TacticCatalog.Tactic t : TacticCatalog.ALL) {
            if (TacticCatalog.appliesToMode(t, targetMode)) {
                drills.add(t.name());
            }
        }
        if (!drills.isEmpty()) {
            sb.append("- Matching Tempo Practice tab drills: ").append(String.join(", ", drills)).append("\n");
        }
        return sb.toString();
    }
}
