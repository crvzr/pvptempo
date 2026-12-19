package com.pvpreview.tracker;

import com.pvpreview.model.CombatEvent;
import com.pvpreview.model.CombatEventType;
import com.pvpreview.model.FightMetrics;
import com.pvpreview.model.FightRecord;
import com.pvpreview.model.FightResult;

import java.util.Locale;

/**
 * Chess.com-style move annotations (!! Brilliant, ! Great, ? Mistake, ?? Blunder)
 * and overall fight accuracy score derived purely from verified local combat telemetry.
 */
public final class MoveAnnotator {

    public enum Grade {
        BRILLIANT("!!", "Brilliant", 0xFF26C2A3),
        GREAT("!", "Great", 0xFF5C8BB0),
        MISTAKE("?", "Mistake", 0xFFE6912C),
        BLUNDER("??", "Blunder", 0xFFCA3431);

        public final String glyph;
        public final String label;
        public final int color;

        Grade(String glyph, String label, int color) {
            this.glyph = glyph;
            this.label = label;
            this.color = color;
        }
    }

    public record MatchSummary(int accuracyPct, int brilliant, int great, int mistake, int blunder) {
        public boolean hasAnyBadges() {
            return brilliant > 0 || great > 0 || mistake > 0 || blunder > 0;
        }
    }

    private MoveAnnotator() {}

    /**
     * Annotates only key turning points so badges feel earned rather than noisy.
     * Returns null for ordinary swings/events.
     */
    public static Grade annotateEvent(FightRecord fight, CombatEvent ev) {
        if (ev == null || ev.type == null) return null;
        String detail = ev.detail != null ? ev.detail.toLowerCase(Locale.ROOT) : "";
        FightMetrics m = fight != null ? fight.metrics : null;

        switch (ev.type) {
            case FIGHT_END -> {
                if (fight != null && fight.result == FightResult.WIN && m != null
                        && m.lowestSelfHp > 0.0 && m.lowestSelfHp <= 4.0) {
                    return Grade.BRILLIANT; // Won at <= 2 hearts clutch
                }
                return null;
            }
            case STUN_SLAM -> {
                if (!ev.byOpponent) {
                    if (ev.fallHeight != null && ev.fallHeight >= 6.0) return Grade.BRILLIANT;
                    return Grade.GREAT;
                }
                return null;
            }
            case STUN_SLAM_MISS -> {
                if (!ev.byOpponent) {
                    if (detail.contains("shield") || detail.contains("ground")) return Grade.BLUNDER;
                    return Grade.MISTAKE;
                }
                return null;
            }
            case MACE_SMASH -> {
                if (!ev.byOpponent) {
                    if (ev.fallHeight != null && ev.fallHeight >= 8.0) return Grade.BRILLIANT;
                    if (ev.fallHeight != null && ev.fallHeight >= 4.0) return Grade.GREAT;
                }
                return null;
            }
            case CART_DETONATE, CRYSTAL_DETONATE, ANCHOR_DETONATE -> {
                if (!ev.byOpponent) {
                    if (ev.confirmLatencyMs != null && ev.confirmLatencyMs > 0 && ev.confirmLatencyMs <= 380) {
                        return Grade.BRILLIANT;
                    }
                    return Grade.GREAT;
                }
                return null;
            }
            case TOTEM_POP -> {
                if (ev.byOpponent) {
                    if (ev.hpBefore != null && ev.hpBefore <= 6.0) return Grade.BRILLIANT;
                    return Grade.GREAT;
                }
                return null;
            }
            case SHIELD_DISABLE -> {
                if (!ev.byOpponent) return Grade.GREAT;
                return Grade.MISTAKE;
            }
            case POTION -> {
                if (!ev.byOpponent && detail.contains("panic")) return Grade.BLUNDER;
                return null;
            }
            case MISS -> {
                if (!ev.byOpponent && ev.distance != null && ev.distance > 3.7) return Grade.MISTAKE;
                return null;
            }
            default -> {
                return null;
            }
        }
    }

    /**
     * Computes a Chess.com-style 15–99% match accuracy score + badge counts.
     */
    public static MatchSummary summarize(FightRecord fight) {
        if (fight == null || fight.metrics == null) {
            return new MatchSummary(0, 0, 0, 0, 0);
        }
        int brilliant = 0, great = 0, mistake = 0, blunder = 0;
        if (fight.events != null) {
            for (CombatEvent ev : fight.events) {
                Grade g = annotateEvent(fight, ev);
                if (g == null) continue;
                switch (g) {
                    case BRILLIANT -> brilliant++;
                    case GREAT -> great++;
                    case MISTAKE -> mistake++;
                    case BLUNDER -> blunder++;
                }
            }
        }

        FightMetrics m = fight.metrics;
        double score = 62.0;

        // Hit confirmation contribution (0..22 pts)
        if (m.hitConfirmRatePct != null) {
            score += Math.max(-18.0, Math.min(22.0, (m.hitConfirmRatePct - 45.0) * 0.55));
        }
        // Ideal spacing contribution (-8..+10 pts)
        if (m.idealRangePct != null) {
            score += Math.max(-8.0, Math.min(10.0, (m.idealRangePct - 45.0) * 0.25));
        }
        // Trade win ratio (-10..+10 pts)
        int totalEx = m.exchangesWon + m.exchangesLost;
        if (totalEx > 0) {
            double winShare = (double) m.exchangesWon / totalEx;
            score += (winShare - 0.5) * 20.0;
        }
        // Reward brilliant/great plays, penalize mistakes/blunders
        score += Math.min(10.0, brilliant * 4.0 + great * 1.8);
        score -= Math.min(28.0, mistake * 3.5 + blunder * 8.5);
        if (fight.result == FightResult.WIN) score += 3.0;

        int acc = (int) Math.round(Math.max(15.0, Math.min(99.0, score)));
        return new MatchSummary(acc, brilliant, great, mistake, blunder);
    }
}
