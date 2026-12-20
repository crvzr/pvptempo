package com.pvpreview.coach;

import com.pvpreview.model.CoachMessage;
import com.pvpreview.model.CombatEvent;
import com.pvpreview.model.CombatEventType;
import com.pvpreview.model.ExchangeRecord;
import com.pvpreview.model.FightMetrics;
import com.pvpreview.model.FightRecord;
import com.pvpreview.model.PvPMode;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Builds deep, plain-English causal match context and pro-level coaching prompts for Gemini.
 * Intentionally avoids camelCase variable names so the model never echoes robotic telemetry jargon.
 */
public final class CoachPromptBuilder {
    private CoachPromptBuilder() {
    }

    public static final String REVIEW_INSTRUCTIONS = """
            You are an HT1-level Minecraft PvP coach reviewing a player's duel.
            Write like a sharp, honest human coach — zero fluff, zero stat-reading.
            Strict rules:
            - NEVER just recap stats ("you landed 60% of swings" or "you threw 4 pots"). Every single point MUST diagnose WHY a play worked or failed and give the exact mechanical fix.
            - Tailor feedback specifically to the mode played:
              * NethPot / DiaPot: judge Strength & Speed buff uptime (did they forget to re-pot Strength/Speed?), pot HP threshold (panic potting under 3 hearts vs overhealing), and whether they got hit mid-pot because they didn't create space first.
              * SpearMace: diagnose the EXACT reason stun slams failed (touched ground before mace swing, slammed into raised shield without axe-stunning first, slow axe-to-mace swap, low fall height, or missed hitbox mid-air).
              * Cart (HT/LT): diagnose rail-to-cart-to-bow ignition speed (did they fire the bow too slowly >450ms or over-draw their bow, or leave carts unignited?).
              * Crystal: diagnose obsidian-to-crystal-to-pop speed and totem restock speed (were they exposed too long after a pop?).
              * Sword / Axe / UHC / SMP: diagnose shield-disable punish speed, rising-jump swings instead of falling crits, W-tap sprint resets, and predictable strafing.
            - NEVER use variable names, camelCase, underscores, markdown bolding, emojis, or greetings.
            - Keep the whole response crisp and punchy (under 125 words).
            - Reply in EXACTLY this plain-text format:
            WELL:
            - <1 concise sentence on a specific mechanical strength that actually won trades>
            - <1 concise sentence on another real mechanical strength>
            BETTER:
            - <1 concise sentence diagnosing the #1 mistake with WHY it happened + exact fix>
            - <1 concise sentence diagnosing the #2 mode-specific mistake + exact fix>
            - <1 concise sentence with a subtle mechanical habit or timing tweak for next game>
            """;

    public static final String CHAT_INSTRUCTIONS = """
            You are an HT1-level Minecraft PvP coach answering a player's follow-up question about their duel.
            Write like a real high-tier player — direct, mechanical, plain English (2 to 4 short sentences, under 90 words).
            Strict rules:
            - Answer yes/no and improvement questions directly in the first sentence ("Yes, you have — ..." or "Not quite yet — ..."), then explain why using early-vs-recent trends in plain human terms. If the player asks about a specific mode (like Sword), use ALL-MODE PROGRESSION for that mode instead of talking about the currently selected match.
            - Explain WHY something happened and give the exact mechanical fix (timing, hotbar swap, spacing, buff discipline, bow release, or aim adjustment).
            - NEVER repeat raw stats without explaining the cause.
            - NEVER use variable names, camelCase, underscores, markdown formatting, or AI filler ("Great question!", "Based on the data").
            - Ground every answer in the fight details below. If something wasn't recorded, say so plainly.
            """;

    /**
     * Plain-English causal summary of the match so Gemini coaches on mechanics rather than reciting numbers.
     */
    public static String buildMatchContext(FightRecord fight) {
        if (fight == null) return "No match data available.";
        FightMetrics m = fight.metrics != null ? fight.metrics : new FightMetrics();
        PvPMode mode = fight.mode != null ? fight.mode : PvPMode.DUEL;

        StringBuilder sb = new StringBuilder();
        com.pvpreview.config.ModConfig cfg = com.pvpreview.PvPReviewClient.getConfig();
        if (cfg != null && cfg.activeTrainingTactic != null && !cfg.activeTrainingTactic.isBlank()) {
            com.pvpreview.tactics.TacticCatalog.Tactic focus = com.pvpreview.tactics.TacticCatalog.byId(cfg.activeTrainingTactic);
            if (focus != null && com.pvpreview.tactics.TacticCatalog.appliesToMode(focus, mode)) {
                sb.append("PLAYER FIGHT FOCUS:\n");
                sb.append("- The player is focusing on: ").append(focus.name()).append(" (").append(focus.modes()).append(")\n");
                sb.append("- Goal: ").append(focus.summary()).append("\n");
                sb.append("- Review the match normally across WELL and BETTER, AND include one dedicated, punchy 1-line bullet in WELL or BETTER specifically grading how they did on ")
                        .append(focus.name()).append(".\n\n");
            }
        }
        sb.append("FIGHT SUMMARY:\n");
        sb.append(String.format(Locale.ROOT,
                "- Mode: %s | Opponent: %s | Result: %s | Length: %s\n",
                mode.getDisplayName(), safe(fight.opponentName), fight.result.getLabel().toLowerCase(Locale.ROOT), fight.formattedDuration()));
        sb.append(String.format(Locale.ROOT,
                "- Ending health: player %s HP, opponent %s HP\n",
                fmt1(fight.finalSelfHp), fmt1(fight.finalOppHp)));

        // Omit raw hit rate in shield/bait modes (Axe, SMP, Crystal, Creeper) so AI never criticises shield baits as bad aim
        boolean isShieldOrExplosiveMode = (mode == PvPMode.AXE || mode == PvPMode.SMP
                || mode == PvPMode.CRYSTAL || mode == PvPMode.CREEPER);
        if (isShieldOrExplosiveMode) {
            sb.append(String.format(Locale.ROOT,
                    "- Melee swings: %d landed, %d crits (%s), %d W-tap sprint resets (%s)\n",
                    m.confirmedHits, m.critHits, fmtPct(m.critRatePct),
                    m.sprintResetHits, fmtPct(m.sprintResetRatePct)));
        } else {
            sb.append(String.format(Locale.ROOT,
                    "- Swings: %d total, %d landed, %d missed (hit rate: %s), %d crits (%s), %d W-tap sprint resets (%s)\n",
                    m.totalSwings, m.confirmedHits, m.confirmedMisses, fmtPct(m.hitConfirmRatePct),
                    m.critHits, fmtPct(m.critRatePct), m.sprintResetHits, fmtPct(m.sprintResetRatePct)));
        }
        sb.append(String.format(Locale.ROOT,
                "- Damage and combos: dealt %s HP, took %s HP, best combo %d hits (opponent's best %d hits)\n",
                fmt1(m.totalDamageDealt), fmt1(m.totalDamageTaken), m.longestComboDealt, m.longestComboTaken));
        sb.append(String.format(Locale.ROOT,
                "- Trades: %d total (won %d, lost %d, tied %d), got first hit %s of the time, avg hit distance %s blocks\n",
                m.totalExchanges, m.exchangesWon, m.exchangesLost, m.exchangesEven,
                fmtPct(m.firstHitAdvantagePct), fmt2(m.avgAttackDistance)));
        // Only surface strafe repetition when genuinely extreme AND losing trades (prevents generic "mix up strafes" spam)
        if (m.maxRepeatedStrafeExchanges >= 4 && m.exchangesLost > m.exchangesWon && m.repeatedStrafeSide != null) {
            sb.append(String.format(Locale.ROOT,
                    "- Predictable strafe pattern: repeated %s strafe %d trades in a row while losing trades\n",
                    m.repeatedStrafeSide.toLowerCase(Locale.ROOT), m.maxRepeatedStrafeExchanges));
        }
        sb.append(String.format(Locale.ROOT,
                "- Defense and shields: took %d hits, lowest health %s HP, popped %d own totems vs %d enemy totems, blocked %d hits, broke enemy shield %d times (avg follow-up hit %s, wasted %d shield stuns with 0 follow-up hits), own shield broken %d times\n",
                m.hitsTaken, fmt1(m.lowestSelfHp), m.selfTotemsPopped, m.oppTotemsPopped,
                m.shieldBlocks, m.shieldDisablesDealt, fmtMs(m.avgShieldDisableFollowupMs), m.wastedShieldDisables,
                m.shieldDisablesTaken));

        // Mode-strict utility & buff diagnostics (NEVER send Strength/Speed/potions in Sword/Axe/UHC!)
        boolean isPotMode = (mode == PvPMode.NETHPOT || mode == PvPMode.DIAPOT);
        boolean isBuffMode = isPotMode || mode == PvPMode.SPEARMACE || mode == PvPMode.MACE || mode == PvPMode.CREEPER;
        if (isPotMode) {
            sb.append(String.format(Locale.ROOT,
                    "- Heal pot timing and utility: %d heal splash pots (%d buff splash pots Strength/Speed, NOT health), avg %s HP at heal throw, %d panic pots under 3 hearts, %d overheal pots above 7.5 hearts, %d thrown too close under 3.5 blocks, punished/hit %d times right during a heal pot throw; avg enemy distance %s blocks; %d gapples, %d pearls, %d XP bottles\n",
                    m.healPotsThrown > 0 ? m.healPotsThrown : m.potionsThrown,
                    m.buffPotsThrown, fmt1(m.avgPotSelfHp), m.panicPots, m.overhealPots,
                    m.riskyClosePots, m.hitsTakenDuringPot, fmt1(m.avgPotOppDistance),
                    m.gapplesEaten, m.pearlsThrown, m.xpBottlesThrown));
        } else if (isBuffMode && (m.buffPotsThrown > 0 || m.potionsThrown > 0 || m.gapplesEaten > 0 || m.pearlsThrown > 0)) {
            sb.append(String.format(Locale.ROOT,
                    "- Buff pots and utility: %d buff splash pots (Strength/Speed — NOT health/healing pots, 0 heal pots), %d gapples, %d pearls\n",
                    m.buffPotsThrown > 0 ? m.buffPotsThrown : m.potionsThrown,
                    m.gapplesEaten, m.pearlsThrown));
        } else if (m.gapplesEaten > 0 || m.pearlsThrown > 0 || m.cobwebsPlaced > 0 || m.bucketsUsed > 0) {
            sb.append(String.format(Locale.ROOT,
                    "- Utility used: %d golden apples, %d pearls, %d cobwebs, %d buckets\n",
                    m.gapplesEaten, m.pearlsThrown, m.cobwebsPlaced, m.bucketsUsed));
        }
        if (isBuffMode && (m.strengthUptimePct != null || m.speedUptimePct != null)) {
            sb.append(String.format(Locale.ROOT,
                    "- Buff discipline: Strength active %s of fight (spent %.0fs fighting without Strength, took %d hits while missing Strength); Speed active %s of fight (spent %.0fs without Speed)\n",
                    fmtPct(m.strengthUptimePct), m.secondsWithoutStrength, m.hitsTakenWithoutStrength,
                    fmtPct(m.speedUptimePct), m.secondsWithoutSpeed));
        }

        // SpearMace / Mace Root-Cause Stun Slam Diagnostics
        if (mode == PvPMode.SPEARMACE || mode == PvPMode.MACE) {
            sb.append(String.format(Locale.ROOT,
                    "- %s plays: landed %d of %d mace smashes (avg fall %s blocks, max %s blocks), stun slams %d landed / %d missed (%d attempts), avg axe-to-mace swap %s; stun slam failure breakdown: %d touched ground before mace swing, %d slammed into raised shield without axe stun, %d missed hitbox mid-air, %d swap too slow/no follow-up, %d didn't register (i-frames/late), %d low fall height (<2.5b); %d wind charges, %d spear pokes, %d spear charges, %d spear-to-mace swaps\n",
                    mode.getDisplayName(), m.maceSmashConfirmed, m.maceSmashes, fmt1(m.avgMaceFallHeight), fmt1(m.maxMaceFallHeight),
                    m.stunSlamsLanded, m.stunSlamsMissed, m.stunSlamAttempts, fmtMs(m.avgAxeToMaceSwapMs),
                    m.stunSlamFailGrounded, m.maceSmashesBlocked, m.stunSlamFailWhiffed, m.stunSlamFailTooSlow,
                    m.stunSlamFailNoReg, m.stunSlamFailLowFall,
                    m.windChargesUsed, m.spearThrusts, m.spearCharges, m.spearToMaceSwaps));
        }

        // Crystal PvP Cadence & Totem Restock Diagnostics (STRICTLY Crystal only!)
        if (mode == PvPMode.CRYSTAL) {
            sb.append(String.format(Locale.ROOT,
                    "- Crystal and totem plays: %d crystals placed, %d exploded (avg obby-to-crystal %s, avg crystal-to-pop %s), %d obsidian placed, %d anchors used; avg totem restock %s (%d slow restocks over 600ms)\n",
                    m.crystalsPlaced, m.crystalsDetonated, fmtMs(m.avgObbyToCrystalMs), fmtMs(m.avgCrystalToPopMs),
                    m.obsidianPlaced, m.anchorsDetonated, fmtMs(m.avgTotemRestockMs), m.slowTotemRestocks));
        }

        // Creeper PvP Diagnostics (STRICTLY Creeper only!)
        if (mode == PvPMode.CREEPER) {
            sb.append(String.format(Locale.ROOT,
                    "- Creeper plays: %d creeper spawn eggs placed\n",
                    m.creeperEggsUsed));
        }

        // Cart PvP Ignition Timing Diagnostics (STRICTLY Cart only!)
        if (mode == PvPMode.CART_HT || mode == PvPMode.CART_LT) {
            sb.append(String.format(Locale.ROOT,
                    "- Cart plays: %d rails placed, %d TNT minecarts placed, %d exploded, %d bow/crossbow shots; timing: avg rail-to-cart %s, avg cart-to-bow release %s (%d slow bow releases over 450ms, %d unignited carts with no shot within 1.8s, avg bow draw %s)\n",
                    m.railsPlaced, m.tntCartsPlaced, m.tntCartsDetonated, m.projectilesFired,
                    fmtMs(m.avgRailToCartMs), fmtMs(m.avgCartToBowMs), m.slowCartBowShots,
                    m.unignitedCarts, fmtMs(m.avgBowDrawMs)));
        }

        if (fight.exchanges != null && !fight.exchanges.isEmpty()) {
            sb.append("TRADES:\n");
            int limit = Math.min(8, fight.exchanges.size());
            for (int i = 0; i < limit; i++) {
                ExchangeRecord ex = fight.exchanges.get(i);
                sb.append(String.format(Locale.ROOT,
                        "- Trade %d (%ds to %ds): %s got first hit, landed %d vs took %d hits, mostly strafed %s, avg distance %s blocks -> %s won\n",
                        ex.index, ex.startMs / 1000, ex.endMs / 1000,
                        ex.openingHitByUs == null ? "unknown" : (ex.openingHitByUs ? "player" : "opponent"),
                        ex.hitsDealt, ex.hitsTaken,
                        ex.dominantStrafe != null ? ex.dominantStrafe.toLowerCase(Locale.ROOT) : "mixed",
                        fmt2(ex.avgDistance),
                        "YOU".equals(ex.winner) ? "player" : ("OPP".equals(ex.winner) ? "opponent" : "nobody")));
            }
        }

        appendTurningPointContext(sb, fight);

        if (fight.events != null && !fight.events.isEmpty()) {
            sb.append("KEY TURNING POINTS:\n");
            List<CombatEvent> highSignal = new ArrayList<>();
            List<CombatEvent> other = new ArrayList<>();
            for (CombatEvent ev : fight.events) {
                if (isHighSignalEvent(ev)) highSignal.add(ev);
                else other.add(ev);
            }
            int added = 0;
            for (CombatEvent ev : highSignal) {
                if (added >= 12) break;
                appendEventLine(sb, ev);
                added++;
            }
            if (added < 12 && !other.isEmpty()) {
                int remaining = 12 - added;
                int step = Math.max(1, other.size() / remaining);
                for (int i = 0; i < other.size() && added < 12; i += step) {
                    appendEventLine(sb, other.get(i));
                    added++;
                }
            }
        }

        if (com.pvpreview.PvPReviewClient.getStorage() != null) {
            List<FightRecord> allMatches = com.pvpreview.PvPReviewClient.getStorage().getAllMatches();
            appendRecurringLeaksContext(sb, fight, allMatches);
            String memory = com.pvpreview.PvPReviewClient.getStorage().buildPlayerMemoryContext(fight);
            if (memory != null && !memory.isBlank()) {
                sb.append(memory);
            }
            String tierBench = com.pvpreview.tactics.TierEstimator.buildBenchmarkAndRoutineContext(allMatches, mode);
            if (tierBench != null && !tierBench.isBlank()) {
                sb.append("\n").append(tierBench);
            }
        }

        return sb.toString();
    }

    /**
     * Finds the single biggest HP-swing windows (worst damage burst taken and best burst dealt)
     * and pairs each with the exact combat events inside that 3-second window so the AI diagnoses
     * the real turning point instead of reciting averages.
     */
    private static void appendTurningPointContext(StringBuilder sb, FightRecord fight) {
        if (fight == null || fight.hpSamples == null || fight.hpSamples.size() < 3) return;
        var samples = fight.hpSamples;

        double worstSelfDrop = 0.0;
        long worstStart = 0, worstEnd = 0;
        double worstFrom = 0, worstTo = 0;

        double bestOppDrop = 0.0;
        long bestStart = 0, bestEnd = 0;
        double bestFrom = 0, bestTo = 0;

        for (int i = 0; i < samples.size(); i++) {
            var a = samples.get(i);
            for (int j = i + 1; j < samples.size(); j++) {
                var b = samples.get(j);
                long dt = b.relMs - a.relMs;
                if (dt > 3500L) break;
                if (dt < 400L) continue;
                if (a.selfHp != null && b.selfHp != null) {
                    double drop = a.selfHp - b.selfHp;
                    if (drop > worstSelfDrop) {
                        worstSelfDrop = drop;
                        worstStart = a.relMs;
                        worstEnd = b.relMs;
                        worstFrom = a.selfHp;
                        worstTo = b.selfHp;
                    }
                }
                if (a.oppHp != null && b.oppHp != null) {
                    double drop = a.oppHp - b.oppHp;
                    if (drop > bestOppDrop) {
                        bestOppDrop = drop;
                        bestStart = a.relMs;
                        bestEnd = b.relMs;
                        bestFrom = a.oppHp;
                        bestTo = b.oppHp;
                    }
                }
            }
        }

        if (worstSelfDrop < 4.0 && bestOppDrop < 4.0) return;
        sb.append("TURNING POINTS:\n");
        if (worstSelfDrop >= 4.0) {
            String evSummary = summarizeEventsInWindow(fight.events, worstStart - 500L, worstEnd + 500L);
            sb.append(String.format(Locale.ROOT,
                    "- WORST MOMENT (%s to %s): player dropped %.1f -> %.1f HP (-%.1f HP)%s\n",
                    fmtTs(worstStart), fmtTs(worstEnd), worstFrom, worstTo, worstSelfDrop,
                    evSummary.isEmpty() ? "" : (" | events: " + evSummary)));
        }
        if (bestOppDrop >= 4.0) {
            String evSummary = summarizeEventsInWindow(fight.events, bestStart - 500L, bestEnd + 500L);
            sb.append(String.format(Locale.ROOT,
                    "- BEST PLAY (%s to %s): opponent dropped %.1f -> %.1f HP (-%.1f HP)%s\n",
                    fmtTs(bestStart), fmtTs(bestEnd), bestFrom, bestTo, bestOppDrop,
                    evSummary.isEmpty() ? "" : (" | events: " + evSummary)));
        }
    }

    private static String summarizeEventsInWindow(List<CombatEvent> events, long fromMs, long toMs) {
        if (events == null || events.isEmpty()) return "";
        List<String> parts = new ArrayList<>();
        for (CombatEvent ev : events) {
            if (ev == null || ev.relMs < fromMs || ev.relMs > toMs) continue;
            if (ev.type == CombatEventType.FIGHT_START || ev.type == CombatEventType.FIGHT_END) continue;
            String d = safe(ev.detail);
            if (!d.isEmpty() && !parts.contains(d)) {
                parts.add(d);
                if (parts.size() >= 3) break;
            }
        }
        return String.join("; ", parts);
    }

    /**
     * Detects concrete recurring leaks across the player's last 10 fights in the same mode
     * so the coach calls out real multi-match habits rather than one-off noise.
     */
    private static void appendRecurringLeaksContext(StringBuilder sb, FightRecord current, List<FightRecord> allMatches) {
        if (current == null || allMatches == null || allMatches.size() < 3) return;
        PvPMode mode = current.mode != null ? current.mode : PvPMode.DUEL;
        List<FightRecord> recent = new ArrayList<>();
        for (FightRecord r : allMatches) {
            if (r == null || r.metrics == null || r.mode != mode) continue;
            recent.add(r);
            if (recent.size() >= 10) break;
        }
        int n = recent.size();
        if (n < 3) return;

        int shieldBrokenCount = 0, wastedShieldCount = 0;
        int groundedSlamCount = 0, blockedSlamCount = 0, slowSwapCount = 0;
        int punishedPotCount = 0, lowStrengthCount = 0;
        int slowTotemCount = 0, unignitedCartCount = 0;
        int lostFirstHitCount = 0;

        for (FightRecord r : recent) {
            FightMetrics rm = r.metrics;
            if (rm.shieldDisablesTaken > 0) shieldBrokenCount++;
            if (rm.wastedShieldDisables > 0) wastedShieldCount++;
            if (rm.stunSlamFailGrounded > 0) groundedSlamCount++;
            if (rm.maceSmashesBlocked > 0) blockedSlamCount++;
            if (rm.avgAxeToMaceSwapMs != null && rm.avgAxeToMaceSwapMs > 220.0) slowSwapCount++;
            if (rm.hitsTakenDuringPot > 0) punishedPotCount++;
            if (rm.secondsWithoutStrength >= 8.0) lowStrengthCount++;
            if (rm.slowTotemRestocks > 0) slowTotemCount++;
            if (rm.unignitedCarts > 0 || rm.slowCartBowShots > 0) unignitedCartCount++;
            if (rm.firstHitAdvantagePct != null && rm.firstHitAdvantagePct < 40.0) lostFirstHitCount++;
        }

        List<String> leaks = new ArrayList<>();
        int threshold = Math.max(2, (n + 1) / 2);
        if (shieldBrokenCount >= threshold) leaks.add("Own shield got disabled in " + shieldBrokenCount + "/" + n + " recent " + mode.getDisplayName() + " fights");
        if (wastedShieldCount >= threshold) leaks.add("Broke enemy shield with 0 follow-up hit in " + wastedShieldCount + "/" + n + " recent fights");
        if ((mode == PvPMode.SPEARMACE || mode == PvPMode.MACE) && groundedSlamCount >= threshold) leaks.add("Touched ground before mace swing in " + groundedSlamCount + "/" + n + " recent fights");
        if ((mode == PvPMode.SPEARMACE || mode == PvPMode.MACE) && blockedSlamCount >= threshold) leaks.add("Slammed into raised shield without axe stun in " + blockedSlamCount + "/" + n + " recent fights");
        if ((mode == PvPMode.SPEARMACE || mode == PvPMode.MACE) && slowSwapCount >= threshold) leaks.add("Axe-to-mace swap over 220ms in " + slowSwapCount + "/" + n + " recent fights");
        if ((mode == PvPMode.NETHPOT || mode == PvPMode.DIAPOT) && punishedPotCount >= threshold) leaks.add("Took hits mid-pot in " + punishedPotCount + "/" + n + " recent fights");
        if ((mode == PvPMode.NETHPOT || mode == PvPMode.DIAPOT || mode == PvPMode.SPEARMACE) && lowStrengthCount >= threshold) leaks.add("Fought 8s+ without Strength active in " + lowStrengthCount + "/" + n + " recent fights");
        if (mode == PvPMode.CRYSTAL && slowTotemCount >= threshold) leaks.add("Slow totem restock (>600ms) in " + slowTotemCount + "/" + n + " recent fights");
        if ((mode == PvPMode.CART_HT || mode == PvPMode.CART_LT) && unignitedCartCount >= threshold) leaks.add("Slow/unignited cart bow ignition in " + unignitedCartCount + "/" + n + " recent fights");
        if (lostFirstHitCount >= threshold) leaks.add("Lost first-hit advantage (<40%) in " + lostFirstHitCount + "/" + n + " recent fights");

        if (!leaks.isEmpty()) {
            sb.append("RECURRING HABITS (last ").append(n).append(" ").append(mode.getDisplayName()).append(" fights):\n");
            for (String lk : leaks) {
                sb.append("- ").append(lk).append("\n");
            }
        }
    }

    private static String fmtTs(long ms) {
        long s = Math.max(0L, ms / 1000L);
        return String.format(Locale.ROOT, "%d:%02d", s / 60L, s % 60L);
    }

    private static boolean isHighSignalEvent(CombatEvent ev) {
        if (ev == null) return false;
        if (ev.type == CombatEventType.STUN_SLAM || ev.type == CombatEventType.STUN_SLAM_MISS
                || ev.type == CombatEventType.MACE_SMASH || ev.type == CombatEventType.SPEAR_CHARGE
                || ev.type == CombatEventType.TOTEM_POP || ev.type == CombatEventType.SHIELD_DISABLE) {
            return true;
        }
        String d = ev.detail != null ? ev.detail.toLowerCase(Locale.ROOT) : "";
        return d.contains("strength") || d.contains("panic pot") || d.contains("overheal")
                || d.contains("punished during") || d.contains("slow cart") || d.contains("without firing")
                || d.contains("slow totem") || d.contains("wasted shield") || d.contains("stun slam");
    }

    private static void appendEventLine(StringBuilder sb, CombatEvent ev) {
        sb.append("- at ").append(ev.formattedTimestamp()).append(": ").append(safe(ev.detail));
        if (ev.distance != null) sb.append(String.format(Locale.ROOT, " (%.1f blocks away)", ev.distance));
        sb.append("\n");
    }

    public static String buildReviewCliPrompt(FightRecord fight) {
        return REVIEW_INSTRUCTIONS + "\n\n" + buildMatchContext(fight)
                + "\nGive the WELL and BETTER lists for this fight.";
    }

    public static String buildChatCliPrompt(FightRecord fight, List<CoachMessage> history, String userQuestion) {
        StringBuilder sb = new StringBuilder();
        sb.append(CHAT_INSTRUCTIONS).append("\n\n");
        sb.append(buildMatchContext(fight)).append("\n");
        if (history != null && !history.isEmpty()) {
            sb.append("PREVIOUS QUESTIONS:\n");
            int start = Math.max(0, history.size() - 6);
            for (int i = start; i < history.size(); i++) {
                CoachMessage msg = history.get(i);
                if ("system".equals(msg.role)) continue;
                sb.append("user".equals(msg.role) ? "Player: " : "Coach: ").append(msg.text).append("\n");
            }
            sb.append("\n");
        }
        sb.append("Player asks: ").append(userQuestion).append("\n");
        return sb.toString();
    }

    private static String safe(String s) {
        return (s == null || s.isBlank()) ? "unknown" : s;
    }

    private static String fmt1(Double v) {
        return v == null ? "unknown" : String.format(Locale.ROOT, "%.1f", v);
    }

    private static String fmt2(Double v) {
        return v == null ? "unknown" : String.format(Locale.ROOT, "%.2f", v);
    }

    private static String fmtPct(Double v) {
        return v == null ? "unknown" : String.format(Locale.ROOT, "%.0f%%", v);
    }

    private static String fmtMs(Double v) {
        return v == null ? "unknown" : String.format(Locale.ROOT, "%.0fms", v);
    }
}
