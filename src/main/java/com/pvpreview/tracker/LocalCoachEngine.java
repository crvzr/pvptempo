package com.pvpreview.tracker;

import com.pvpreview.model.FightMetrics;
import com.pvpreview.model.FightRecord;
import com.pvpreview.model.PvPMode;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Generates instant, root-cause, mode-specific "what went well" and "what to do better" notes.
 * Used as an immediate preview before/alongside the hosted AI review.
 */
public final class LocalCoachEngine {
    private LocalCoachEngine() {
    }

    public static List<String> analyzeWell(FightRecord fight) {
        List<String> well = new ArrayList<>();
        if (fight == null || fight.metrics == null) return well;
        FightMetrics m = fight.metrics;
        PvPMode mode = fight.mode != null ? fight.mode : PvPMode.DUEL;

        if ((mode == PvPMode.SPEARMACE || mode == PvPMode.MACE) && m.stunSlamsLanded > 0) {
            String swap = m.avgAxeToMaceSwapMs != null
                    ? String.format(Locale.ROOT, " (%.0fms axe-to-mace swap)", m.avgAxeToMaceSwapMs) : "";
            well.add(String.format(Locale.ROOT,
                    "Landed %d/%d stun slam%s cleanly%s.",
                    m.stunSlamsLanded,
                    Math.max(m.stunSlamsLanded, m.stunSlamAttempts),
                    m.stunSlamsLanded == 1 ? "" : "s", swap));
        }

        if ((mode == PvPMode.NETHPOT || mode == PvPMode.DIAPOT)
                && m.strengthUptimePct != null && m.strengthUptimePct >= 88.0) {
            well.add(String.format(Locale.ROOT,
                    "Disciplined buff uptime — kept Strength active %.0f%% of the fight.",
                    m.strengthUptimePct));
        }

        if ((mode == PvPMode.CART_HT || mode == PvPMode.CART_LT)
                && m.avgCartToBowMs != null && m.avgCartToBowMs <= 380.0) {
            well.add(String.format(Locale.ROOT,
                    "Snappy cart ignitions — fired your bow %.0fms after placing the TNT cart.",
                    m.avgCartToBowMs));
        }

        if (mode == PvPMode.CRYSTAL && m.avgTotemRestockMs != null && m.avgTotemRestockMs <= 350.0 && m.selfTotemsPopped > 0) {
            well.add(String.format(Locale.ROOT,
                    "Clean totem restocks (avg %.0fms) — never gave away a free double-pop.",
                    m.avgTotemRestockMs));
        }

        if (m.hitConfirmRatePct != null && (m.confirmedHits + m.confirmedMisses) >= 4 && m.hitConfirmRatePct >= 68.0) {
            well.add(String.format(Locale.ROOT,
                    "Sharp tracking — confirmed %.0f%% of your swings (%d hits).",
                    m.hitConfirmRatePct, m.confirmedHits));
        }

        if (m.firstHitAdvantagePct != null && m.totalExchanges >= 2 && m.firstHitAdvantagePct >= 60.0) {
            well.add(String.format(Locale.ROOT,
                    "Won first-hit priority in %.0f%% of trades, letting you dictate knockback.",
                    m.firstHitAdvantagePct));
        }

        if (m.idealRangePct != null && m.entityAttacks >= 4 && m.idealRangePct >= 65.0) {
            well.add(String.format(Locale.ROOT,
                    "Held spacing cleanly (%.0f%% of swings inside ideal range).",
                    m.idealRangePct));
        }

        if (m.longestComboDealt >= 3) {
            well.add("Chained a " + m.longestComboDealt + "-hit combo without losing range.");
        }

        if (well.isEmpty()) {
            if (m.confirmedHits > 0) {
                well.add("Landed " + m.confirmedHits + " confirmed hits across the duel.");
            } else {
                well.add("Not enough fight data yet — play a fuller duel.");
            }
        }
        return well.size() > 3 ? new ArrayList<>(well.subList(0, 3)) : well;
    }

    public static List<String> analyzeBetter(FightRecord fight) {
        List<String> better = new ArrayList<>();
        if (fight == null || fight.metrics == null) return better;
        FightMetrics m = fight.metrics;
        PvPMode mode = fight.mode != null ? fight.mode : PvPMode.DUEL;

        // 1. NethPot / DiaPot root-cause coaching
        if (mode == PvPMode.NETHPOT || mode == PvPMode.DIAPOT || m.healPotsThrown > 0) {
            if (m.strengthUptimePct != null && m.strengthUptimePct < 75.0 && m.secondsWithoutStrength >= 6.0) {
                better.add(String.format(Locale.ROOT,
                        "Fought %.0fs without Strength (%.0f%% uptime%s) — disengage early to re-pot before taking another trade.",
                        m.secondsWithoutStrength, m.strengthUptimePct,
                        m.hitsTakenWithoutStrength > 0 ? ", took " + m.hitsTakenWithoutStrength + " hits unbuffed" : ""));
            }
            if (m.panicPots >= 2) {
                better.add(String.format(Locale.ROOT,
                        "Waited too long to heal (%d panic pots under 3 hearts) — splash around 4-5 hearts so one crit can't drop you.",
                        m.panicPots));
            }
            if (m.hitsTakenDuringPot >= 1) {
                better.add(String.format(Locale.ROOT,
                        "Got punished %d time%s mid-pot — knock them back or pearl out before looking down to splash.",
                        m.hitsTakenDuringPot, m.hitsTakenDuringPot == 1 ? "" : "s"));
            } else if (m.riskyClosePots >= 2) {
                better.add("Threw " + m.riskyClosePots + " pots under 3.5 blocks — create separation first so you don't heal them or eat free hits.");
            }
            if (m.overhealPots >= 2) {
                better.add("Wasted " + m.overhealPots + " splash pots above 7.5 hearts — save your heal pots for real HP dips.");
            }
        }

        // 2. SpearMace exact stun slam failure causes
        if ((mode == PvPMode.SPEARMACE || mode == PvPMode.MACE) && (m.stunSlamAttempts > 0 || m.maceSmashesBlocked > 0 || m.maceSmashes > 0)) {
            if (m.stunSlamFailGrounded > 0) {
                better.add(String.format(Locale.ROOT,
                        "Failed %d stun slam%s by touching the ground before swinging the mace — swap right as the axe connects while still high.",
                        m.stunSlamFailGrounded, m.stunSlamFailGrounded == 1 ? "" : "s"));
            }
            if (m.maceSmashesBlocked > 0) {
                better.add(String.format(Locale.ROOT,
                        "Slammed straight into their raised shield %d time%s — axe-stun mid-air first before swapping to mace.",
                        m.maceSmashesBlocked, m.maceSmashesBlocked == 1 ? "" : "s"));
            }
            if (m.stunSlamFailWhiffed > 0) {
                better.add(String.format(Locale.ROOT,
                        "Missed %d stun slam mace swing%s mid-air — track their strafe right after the axe KB instead of swinging where they stood.",
                        m.stunSlamFailWhiffed, m.stunSlamFailWhiffed == 1 ? "" : "s"));
            }
            if (m.stunSlamFailTooSlow > 0 || m.stunSlamFailNoReg > 0) {
                int count = m.stunSlamFailTooSlow + m.stunSlamFailNoReg;
                better.add(String.format(Locale.ROOT,
                        "%d stun slam follow-up%s came too late or hit i-frames — keep axe and mace on adjacent hotkeys for a sub-250ms swap.",
                        count, count == 1 ? "" : "s"));
            }
        }

        // 3. Cart PvP exact ignition timing
        if (mode == PvPMode.CART_HT || mode == PvPMode.CART_LT || m.tntCartsPlaced > 0) {
            if (m.slowCartBowShots > 0 || (m.avgCartToBowMs != null && m.avgCartToBowMs > 450.0)) {
                better.add(String.format(Locale.ROOT,
                        "Bow shot after cart place was too slow (avg %s) — tap-fire your Flame bow immediately after placing so they can't step off.",
                        m.avgCartToBowMs != null ? String.format(Locale.ROOT, "%.0fms", m.avgCartToBowMs) : ">450ms"));
            }
            if (m.unignitedCarts > 0) {
                better.add(String.format(Locale.ROOT,
                        "Left %d TNT cart%s unignited — pre-switch to bow right as the cart drops.",
                        m.unignitedCarts, m.unignitedCarts == 1 ? "" : "s"));
            }
        }

        // 4. Crystal PvP totem & cadence
        if (mode == PvPMode.CRYSTAL || m.slowTotemRestocks > 0) {
            if (m.slowTotemRestocks > 0) {
                better.add(String.format(Locale.ROOT,
                        "Slow totem restock %d time%s (avg %s) — offhand a fresh totem before swinging or placing again.",
                        m.slowTotemRestocks, m.slowTotemRestocks == 1 ? "" : "s",
                        m.avgTotemRestockMs != null ? String.format(Locale.ROOT, "%.0fms", m.avgTotemRestockMs) : ">600ms"));
            }
        }

        // 5. Shield punish & crit arc
        if (m.wastedShieldDisables > 0) {
            better.add(String.format(Locale.ROOT,
                    "Broke their shield %d time%s without landing a follow-up — instantly swap to sword and sprint-hit during the 5s cooldown.",
                    m.wastedShieldDisables, m.wastedShieldDisables == 1 ? "" : "s"));
        }
        if (m.risingJumpSwings >= 3) {
            better.add("Swung " + m.risingJumpSwings + " times while jumping UP — wait a split second until you're falling so those hits register as crits.");
        }

        if (m.sprintResetRatePct != null && m.confirmedHits >= 5 && m.sprintResetRatePct < 30.0
                && (mode == PvPMode.SWORD || mode == PvPMode.NETHPOT || mode == PvPMode.DIAPOT || mode == PvPMode.UHC)) {
            better.add("Barely resetting sprint on hits — briefly release W right as you connect so your next hit keeps full knockback.");
        }

        if (m.maxRepeatedStrafeExchanges >= 3 && m.repeatedStrafeSide != null) {
            better.add(String.format(Locale.ROOT,
                    "Strafed %s %d trades in a row — flip direction mid-trade so they can't pre-aim your path.",
                    m.repeatedStrafeSide.toLowerCase(Locale.ROOT), m.maxRepeatedStrafeExchanges));
        }

        if (m.avgAttackCooldownPct != null && m.entityAttacks >= 4 && m.avgAttackCooldownPct < 85.0) {
            better.add(String.format(Locale.ROOT,
                    "Swinging early (avg %.0f%% charge) — wait out the cooldown bar instead of spam-clicking weak hits.",
                    m.avgAttackCooldownPct));
        }

        if (better.isEmpty()) {
            better.add("No major mistakes stood out — click Ask AI for a deeper breakdown.");
        }
        return better.size() > 3 ? new ArrayList<>(better.subList(0, 3)) : better;
    }

    public static List<String> analyze(FightRecord fight) {
        List<String> combined = new ArrayList<>();
        for (String w : analyzeWell(fight)) combined.add("+ " + w);
        for (String b : analyzeBetter(fight)) combined.add("- " + b);
        return combined;
    }
}
