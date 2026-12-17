package com.pvpreview.model;

/**
 * Trust-Mode fight telemetry metrics.
 * Any metric that cannot be backed by verified evidence remains null (displayed as "—").
 */
public class FightMetrics {
    // --- Hit Confirmation & Attacks ---
    public int totalSwings;
    public int entityAttacks;
    public int confirmedHits;
    public int confirmedMisses;
    public int unresolvedAttempts;
    public Double hitConfirmRatePct;       // confirmed / (confirmed + misses) * 100
    public Double avgConfirmLatencyMs;
    public Double avgAttackCooldownPct;
    public Double fullChargeSwingPct;
    public int critHits;
    public Double critRatePct;
    public int sprintResetHits;
    public Double sprintResetRatePct;
    public int shieldDisablesDealt;
    public int shieldDisablesTaken;

    // --- Combos & Exchanges ---
    public int totalExchanges;
    public int exchangesWon;
    public int exchangesLost;
    public int exchangesEven;
    public Double firstHitAdvantagePct;
    public int longestComboDealt;
    public int longestComboTaken;
    public Double avgComboLength;
    public Double totalDamageDealt;
    public Double totalDamageTaken;
    public Double dpsDealt;

    // --- Movement, Spacing & Aim ---
    public Double avgAttackDistance;
    public Double minHitDistance;
    public Double maxHitDistance;
    public Double idealRangePct;
    public int overextensions;
    public int outOfReachSwings;
    public Double sprintRatioPct;
    public Double jumpRatioPct;
    public Double leftStrafePct;
    public Double rightStrafePct;
    public int strafeSwitches;
    public int maxRepeatedStrafeExchanges;
    public String repeatedStrafeSide;
    public int knockbacksTaken;
    public Double avgKbRecoveryMs;
    public Double avgKbSpacingDelta;
    public Double crosshairOnTargetPct;
    public Double avgAimOffsetDeg;

    // --- Defense & Resources ---
    public int hitsTaken;
    public int shieldBlocks;
    public int selfTotemsPopped;
    public int oppTotemsPopped;
    public Double lowestSelfHp;
    public int timesBelowFourHearts;
    public Double lowestArmorDurabilityPct;
    public int potionsThrown;
    public int healPotsThrown;
    public int buffPotsThrown;
    public Double avgPotSelfHp;
    public Double avgPotOppDistance;
    public int riskyClosePots; // thrown while opp < 3.5b
    public int panicPots;      // thrown below 6.0 HP (<3 hearts)
    public int overhealPots;   // thrown above 15.5 HP (>7.5 hearts)
    public int hitsTakenDuringPot; // punished within 700ms of potting
    public Double strengthUptimePct;
    public Double speedUptimePct;
    public double secondsWithoutStrength;
    public double secondsWithoutSpeed;
    public int hitsTakenWithoutStrength;
    public int gapplesEaten;
    public int xpBottlesThrown;
    public int pearlsThrown;
    public int cobwebsPlaced;
    public int bucketsUsed;

    // --- Mode-Specific Modern 1.21.11 Mechanics ---
    // SpearMace
    public int maceSmashes;
    public int maceSmashConfirmed;
    public int maceSmashesBlocked;
    public int stunSlamAttempts;
    public int stunSlamsLanded;
    public int stunSlamsMissed;
    public int stunSlamFailGrounded;
    public int stunSlamFailTooSlow;
    public int stunSlamFailWhiffed;
    public int stunSlamFailNoReg;
    public int stunSlamFailLowFall;
    public Double avgAxeToMaceSwapMs;
    public Double avgMaceFallHeight;
    public Double maxMaceFallHeight;
    public int windChargesUsed;
    public int spearThrusts;
    public int spearCharges;
    public int spearToMaceSwaps;
    // Crystal
    public int crystalsPlaced;
    public int creeperEggsUsed;
    public int crystalsDetonated;
    public int obsidianPlaced;
    public int anchorsDetonated;
    public Double avgObbyToCrystalMs;
    public Double avgCrystalToPopMs;
    public Double avgTotemRestockMs;
    public int slowTotemRestocks;
    // Cart (LT / HT)
    public int railsPlaced;
    public int tntCartsPlaced;
    public int tntCartsDetonated;
    public Double avgRailToCartMs;
    public Double avgCartToBowMs;
    public int slowCartBowShots;
    public int unignitedCarts;
    public Double avgBowDrawMs;
    // Axe / Sword / Crit & Shield Punish
    public Double avgShieldDisableFollowupMs;
    public int wastedShieldDisables;
    public int risingJumpSwings;
    // Ranged
    public int projectilesFired;

    // --- Trust Mode Diagnostics ---
    public boolean opponentHpVerified;
    public int totalTelemetryTicks;

    public FightMetrics() {
    }
}
