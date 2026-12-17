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
}
