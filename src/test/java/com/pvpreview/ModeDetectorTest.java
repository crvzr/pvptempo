package com.pvpreview;

import com.pvpreview.model.FightMetrics;
import com.pvpreview.model.PvPMode;
import com.pvpreview.tracker.ModeDetector;
import com.pvpreview.tracker.ModeDetector.ChatModeHint;
import com.pvpreview.tracker.ModeDetector.KitProfile;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies deterministic kit recognition across all official MCTiers, SubTiers, mcpvp.club,
 * Minemen Club, PvPHQ, and PvP Legacy loadouts — including SMP vs NethPot separation,
 * DiaSMP vs UHC vs Axe vs Sword, Cart HT vs LT, Creeper, Crystal, Mace, SpearMace,
 * scoreboard/chat hints, and stale-hint contradiction guards.
 */
class ModeDetectorTest {

    // ==================== OFFICIAL MCTIERS / MCPVP.CLUB / SUBTIERS KITS ====================

    @Test
    void recognizesOfficialMcpvpSmpKit_notNethPot() {
        // Exact mcpvp.club/tiertest/smp-kit.png:
        // Netherite armor, 2x Sword, Axe, Shield, 1 Totem, 32 Pearls, 128 Gapples, 64 XP,
        // 27 Splash BUFF pots (12 Strength II, 12 Speed II, 3 Fire Res), ZERO Instant Health pots.
        KitProfile k = new KitProfile();
        k.hasNetheriteArmor = true;
        k.hasSword = true;
        k.hasAxe = true;
        k.hasShield = true;
        k.peakTotems = 1;
        k.hasPearl = true;
        k.peakPearls = 32;
        k.peakGapples = 128;
        k.peakXpBottles = 64;
        k.peakSplashBuffPots = 27;
        k.peakTotalSplashPots = 27;
        k.peakSplashHealPots = 0;

        FightMetrics m = new FightMetrics();
        m.potionsThrown = 10; // Threw 10 buff pots (Strength/Speed/FireRes), 0 heal pots
        m.healPotsThrown = 0;

        assertEquals(PvPMode.SMP, ModeDetector.classify(k, m, null));
    }

    @Test
    void recognizesOfficialMcpvpNethPotKit_notSmp() {
        // Exact mcpvp.club/tiertest/nethop-kit.png:
        // Netherite armor, Sword, NO Shield, NO Axe, NO Pearls, 2 Totems, 64 Gapples, 64 XP,
        // 22 Splash Instant Health II + 5 Strength II + 5 Speed II (32 total splash).
        KitProfile k = new KitProfile();
        k.hasNetheriteArmor = true;
        k.hasSword = true;
        k.peakTotems = 2;
        k.peakGapples = 64;
        k.peakXpBottles = 64;
        k.peakSplashHealPots = 22;
        k.peakSplashBuffPots = 10;
        k.peakTotalSplashPots = 32;

        assertEquals(PvPMode.NETHPOT, ModeDetector.classify(k, new FightMetrics(), null));
    }

    @Test
    void recognizesOfficialDiaPotKit() {
        // Exact mcpvp.club/tiertest/pot-kit.png:
        // Diamond armor, Sword, 26 Splash Instant Health II, 3 Strength II, 3 Speed II, 3 Regen, 5 Steak.
        KitProfile k = new KitProfile();
        k.hasDiamondArmor = true;
        k.hasSword = true;
        k.peakSplashHealPots = 26;
        k.peakSplashBuffPots = 6;
        k.peakSplashRegenPots = 3;
        k.peakTotalSplashPots = 35;

        assertEquals(PvPMode.DIAPOT, ModeDetector.classify(k, new FightMetrics(), null));
    }

    @Test
    void recognizesMinemenNodebuffDiaPotWithPearls() {
        // Minemen Nodebuff: Diamond armor, Sword, 16 Pearls, 26 Splash Heal II, Drinkable/Splash Speed II.
        KitProfile k = new KitProfile();
        k.hasDiamondArmor = true;
        k.hasSword = true;
        k.hasPearl = true;
        k.peakPearls = 16;
        k.peakSplashHealPots = 26;
        k.peakDrinkBuffPots = 4;
        k.peakTotalSplashPots = 26;

        assertEquals(PvPMode.DIAPOT, ModeDetector.classify(k, new FightMetrics(), null));
    }

    @Test
    void recognizesOfficialDiaSmpKit_notUhcOrDiaPot() {
        // Exact subtiers.net/rankings/diamond_smp/info:
        // Diamond armor, Sword, Axe, Pickaxe, Shield, 1 Totem, 21 Splash Buff Pots (15 Str II, 3 Spd I, 3 Fire Res),
        // 128 Gapples, 64 Oak Logs, 48 Cobwebs, 4 Water Buckets, 64 XP, 12 Pearls, 3 Chorus Fruit, 0 Heal Pots.
        KitProfile k = new KitProfile();
        k.hasDiamondArmor = true;
        k.hasSword = true;
        k.hasAxe = true;
        k.hasPickaxe = true;
        k.hasShield = true;
        k.peakTotems = 1;
        k.peakSplashBuffPots = 21;
        k.peakTotalSplashPots = 21;
        k.peakGapples = 128;
        k.hasBlocks = true;
        k.hasCobweb = true;
        k.hasWaterBucket = true;
        k.peakXpBottles = 64;
        k.hasPearl = true;
        k.peakPearls = 12;
        k.hasChorusFruit = true;

        assertEquals(PvPMode.SMP, ModeDetector.classify(k, new FightMetrics(), null));
    }

    @Test
    void recognizesOpenWorldSmpWithFewEmergencyHealPots() {
        // Survival/Lifesteal SMP carrying Shield + Axe + Pearls + Totems + 4 emergency heal pots
        KitProfile k = new KitProfile();
        k.hasNetheriteArmor = true;
        k.hasSword = true;
        k.hasAxe = true;
        k.hasShield = true;
        k.hasPearl = true;
        k.peakPearls = 16;
        k.peakTotems = 4;
        k.peakGapples = 64;
        k.peakXpBottles = 64;
        k.peakSplashHealPots = 4;
        k.peakSplashBuffPots = 8;
        k.peakTotalSplashPots = 12;

        assertEquals(PvPMode.SMP, ModeDetector.classify(k, new FightMetrics(), null));
    }

    @Test
    void recognizesShieldlessSmpKit() {
        // Custom shieldless SMP: Netherite, Sword, Axe, Pearls, Totem, XP, 20 Splash Buff pots (0 Heal)
        KitProfile k = new KitProfile();
        k.hasNetheriteArmor = true;
        k.hasSword = true;
        k.hasAxe = true;
        k.hasPearl = true;
        k.peakPearls = 32;
        k.peakTotems = 1;
        k.peakXpBottles = 64;
        k.peakSplashBuffPots = 20;
        k.peakTotalSplashPots = 20;

        assertEquals(PvPMode.SMP, ModeDetector.classify(k, new FightMetrics(), null));
    }

    @Test
    void recognizesOfficialUhcKit_notSmpOrAxe() {
        // Exact mcpvp.club/tiertest/uhc-kit.png:
        // Diamond armor, Sword, Axe, Pickaxe, Bow, Crossbow, Shield, 8 Gapples, 2 Golden Heads,
        // 4 Water Buckets, 2 Lava Buckets, 128 Planks, 8 Cobwebs, 10 Arrows. 0 Totems, 0 Pearls, 0 Pots.
        KitProfile k = new KitProfile();
        k.hasDiamondArmor = true;
        k.hasSword = true;
        k.hasAxe = true;
        k.hasPickaxe = true;
        k.hasBow = true;
        k.hasCrossbow = true;
        k.hasShield = true;
        k.peakGapples = 8;
        k.hasGoldenHead = true;
        k.hasWaterBucket = true;
        k.hasLavaBucket = true;
        k.hasBlocks = true;
        k.hasCobweb = true;

        assertEquals(PvPMode.UHC, ModeDetector.classify(k, new FightMetrics(), null));
    }

    @Test
    void recognizesOfficialAxeKit_notUhcOrSword() {
        // Exact mcpvp.club/tiertest/axe-kit.png:
        // Diamond armor, Diamond Sword, Diamond Axe, Bow, Crossbow, Shield, 5 Arrows.
        KitProfile k = new KitProfile();
        k.hasDiamondArmor = true;
        k.hasSword = true;
        k.hasAxe = true;
        k.hasBow = true;
        k.hasCrossbow = true;
        k.hasShield = true;

        assertEquals(PvPMode.AXE, ModeDetector.classify(k, new FightMetrics(), null));
    }

    @Test
    void recognizesOfficialSwordKit() {
        // Exact mcpvp.club/tiertest/sword-kit.png: Diamond armor + Diamond Sword only.
        KitProfile k = new KitProfile();
        k.hasDiamondArmor = true;
        k.hasSword = true;

        assertEquals(PvPMode.SWORD, ModeDetector.classify(k, new FightMetrics(), null));
    }

    @Test
    void recognizesOfficialCrystalKit_notSmp() {
        // Exact mcpvp.club/tiertest/vanilla-kit.png:
        // Netherite, Sword, Axe, Pickaxe, Crossbow, Shield, 14 Totems, 112 Pearls, 128 Gapples, 128 XP,
        // 128 Obsidian, 128 Crystals, 64 Anchors, 64 Glowstone.
        KitProfile k = new KitProfile();
        k.hasNetheriteArmor = true;
        k.hasSword = true;
        k.hasAxe = true;
        k.hasPickaxe = true;
        k.hasCrossbow = true;
        k.hasShield = true;
        k.peakTotems = 14;
        k.hasPearl = true;
        k.peakPearls = 112;
        k.peakGapples = 128;
        k.peakXpBottles = 128;
        k.hasBlocks = true;
        k.hasCrystal = true;
        k.hasAnchor = true;

        assertEquals(PvPMode.CRYSTAL, ModeDetector.classify(k, new FightMetrics(), null));
    }

    @Test
    void recognizesOfficialMaceKit_notSmp() {
        // Exact mcpvp.club/tiertest/mace-kit.png:
        // Netherite, Elytra, Sword, Axe, 2 Maces, Shield, 2 Totems, 21 Splash Str/Spd, 64 Pearls, 128 Gapples, 128 Wind Charges.
        KitProfile k = new KitProfile();
        k.hasNetheriteArmor = true;
        k.hasElytra = true;
        k.hasSword = true;
        k.hasAxe = true;
        k.hasMace = true;
        k.hasShield = true;
        k.peakTotems = 2;
        k.peakSplashBuffPots = 21;
        k.peakTotalSplashPots = 21;
        k.hasPearl = true;
        k.peakPearls = 64;
        k.peakGapples = 128;
        k.hasWindCharge = true;

        assertEquals(PvPMode.MACE, ModeDetector.classify(k, new FightMetrics(), null));
    }

    @Test
    void recognizesOfficialSpearMaceKit_overMace() {
        // Official SpearMace (mcpvp.club / pvphq / minemen): Netherite, Spear, Mace, Sword, Axe, Shield, Totem, Wind Charges, Pearls.
        KitProfile k = new KitProfile();
        k.hasNetheriteArmor = true;
        k.hasSpear = true;
        k.hasMace = true;
        k.hasSword = true;
        k.hasAxe = true;
        k.hasShield = true;
        k.peakTotems = 1;
        k.hasWindCharge = true;
        k.hasPearl = true;
        k.peakPearls = 16;
        k.peakGapples = 64;

        assertEquals(PvPMode.SPEARMACE, ModeDetector.classify(k, new FightMetrics(), null));
    }

    @Test
    void recognizesLtCartAndHtCartDistinctly() {
        // LT Cart (SubTiers / Minemen): Netherite, Sword, Bow (NO Crossbow, NO Flint & Steel, NO Elytra), Rails, TNT Carts, Cobwebs, 1 Totem.
        KitProfile lt = new KitProfile();
        lt.hasNetheriteArmor = true;
        lt.hasSword = true;
        lt.hasBow = true;
        lt.hasTntCart = true;
        lt.hasRail = true;
        lt.hasCobweb = true;
        lt.hasPearl = true;
        lt.peakPearls = 64;
        lt.peakTotems = 1;
        lt.peakSplashBuffPots = 6;
        lt.peakTotalSplashPots = 6;

        assertEquals(PvPMode.CART_LT, ModeDetector.classify(lt, new FightMetrics(), null));

        // HT Cart: adds Crossbow + Flint & Steel + Elytra + Fireworks
        KitProfile ht = new KitProfile();
        ht.hasNetheriteArmor = true;
        ht.hasElytra = true;
        ht.hasFireworks = true;
        ht.hasSword = true;
        ht.hasAxe = true;
        ht.hasPickaxe = true;
        ht.hasBow = true;
        ht.hasCrossbow = true;
        ht.hasFlintAndSteel = true;
        ht.hasTntCart = true;
        ht.hasRail = true;
        ht.hasCobweb = true;
        ht.hasPearl = true;
        ht.peakPearls = 80;
        ht.peakTotems = 1;
        ht.peakSplashBuffPots = 5;
        ht.peakTotalSplashPots = 5;

        assertEquals(PvPMode.CART_HT, ModeDetector.classify(ht, new FightMetrics(), null));
    }

    @Test
    void recognizesOfficialCreeperKit_withWindChargedOrHealPots() {
        // Exact subtiers.net/rankings/creeper/info:
        // Chainmail armor, Stone Sword/Axe, Gold Pick, Bow, Crossbow, Shield, 2 Totems, 256 Creeper Eggs,
        // 15 Splash Wind Charged (or Heal), 32 Pearls, 64 Gapples, 32 Cobwebs, 32 TNT, Water Bucket.
        KitProfile k = new KitProfile();
        k.hasChainmailArmor = true;
        k.hasSword = true;
        k.hasAxe = true;
        k.hasPickaxe = true;
        k.hasBow = true;
        k.hasCrossbow = true;
        k.hasShield = true;
        k.peakTotems = 2;
        k.hasCreeperEgg = true;
        k.hasPearl = true;
        k.peakPearls = 32;
        k.peakGapples = 64;
        k.hasCobweb = true;
        k.hasWaterBucket = true;
        k.peakTotalSplashPots = 15;

        assertEquals(PvPMode.CREEPER, ModeDetector.classify(k, new FightMetrics(), null));
    }

    @Test
    void recognizesSubtiersDebuffKitAsDiaPot() {
        // Subtiers Debuff: Leather armor, Wooden sword, Crossbow, Pearls, 20 Splash Debuff + Drinkable Heal + Splash Regen
        KitProfile k = new KitProfile();
        k.hasSword = true;
        k.hasCrossbow = true;
        k.hasPearl = true;
        k.peakPearls = 16;
        k.peakSplashDebuffPots = 20;
        k.peakSplashRegenPots = 3;
        k.peakDrinkHealPots = 3;
        k.peakTotalSplashPots = 23;

        assertEquals(PvPMode.DIAPOT, ModeDetector.classify(k, new FightMetrics(), null));
    }

    // ==================== SCOREBOARD / CHAT HINTS & CONTRADICTION GUARDS ====================

    @Test
    void parsesScoreboardAndChatHintsCleanly() {
        assertEquals(PvPMode.SMP, ModeDetector.parseScoreboardLines(List.of(
                "PVP SERVER", "Kit: Diamond SMP", "Opponent: Steve")));
        assertEquals(PvPMode.NETHPOT, ModeDetector.parseScoreboardLines(List.of(
                "Practice", "§7Mode: §dNethOP", "Ping: 24ms")));
        assertEquals(PvPMode.CART_HT, ModeDetector.parseScoreboardLines(List.of(
                "Ladder: HT Cart - Unranked")));
        // Must NOT match player names or server branding without a Kit/Mode/Ladder label
        assertNull(ModeDetector.parseScoreboardLines(List.of(
                "PVP CLUB", "• SwordMaster", "DonutSMP", "mcpvp.club")));

        ChatModeHint req = ModeDetector.parseChatModeHint(
                "⚔ M4S3 sent you a (First to 1) Diamond SMP duel request!");
        assertNotNull(req);
        assertEquals(PvPMode.SMP, req.mode());
        assertEquals("M4S3", req.opponentName());

        ChatModeHint start = ModeDetector.parseChatModeHint("Starting SpearMace duel against nxro3M");
        assertNotNull(start);
        assertEquals(PvPMode.SPEARMACE, start.mode());
        assertNull(start.opponentName());
    }

    @Test
    void rejectsStaleServerHintThatContradictsPhysicalKit() {
        // Player actually has an SMP kit (Netherite, Shield, Axe, Pearls, 27 Buff Pots, 0 Heal Pots),
        // but a stale NethPot hint lingered from the previous match.
        KitProfile smp = new KitProfile();
        smp.hasNetheriteArmor = true;
        smp.hasSword = true;
        smp.hasAxe = true;
        smp.hasShield = true;
        smp.hasPearl = true;
        smp.peakTotems = 1;
        smp.peakSplashBuffPots = 27;
        smp.peakTotalSplashPots = 27;

        assertEquals(PvPMode.SMP, ModeDetector.classify(smp, new FightMetrics(), PvPMode.NETHPOT));
        assertEquals(PvPMode.SMP, ModeDetector.classify(smp, new FightMetrics(), PvPMode.SWORD));
        assertEquals(PvPMode.SMP, ModeDetector.classify(smp, new FightMetrics(), PvPMode.CRYSTAL));

        // Player actually has a NethPot kit (22 Heal Pots, no Shield, no Axe), stale SMP hint must be ignored.
        KitProfile nethpot = new KitProfile();
        nethpot.hasNetheriteArmor = true;
        nethpot.hasSword = true;
        nethpot.peakTotems = 2;
        nethpot.peakXpBottles = 64;
        nethpot.peakSplashHealPots = 22;
        nethpot.peakSplashBuffPots = 10;
        nethpot.peakTotalSplashPots = 32;

        assertEquals(PvPMode.NETHPOT, ModeDetector.classify(nethpot, new FightMetrics(), PvPMode.SMP));
    }

    @Test
    void recognizesCustomSmpWithHeavyHealPotsOrDebuffs_neverNethPot() {
        // Custom SMP kit carrying Shield + Axe + Pearls + 14 Splash Instant Health II pots
        KitProfile healSmp = new KitProfile();
        healSmp.hasNetheriteArmor = true;
        healSmp.hasSword = true;
        healSmp.hasAxe = true;
        healSmp.hasShield = true;
        healSmp.hasPearl = true;
        healSmp.peakPearls = 32;
        healSmp.peakTotems = 2;
        healSmp.peakGapples = 128;
        healSmp.peakXpBottles = 64;
        healSmp.peakSplashHealPots = 14;
        healSmp.peakSplashBuffPots = 12;
        healSmp.peakTotalSplashPots = 26;

        assertEquals(PvPMode.SMP, ModeDetector.classify(healSmp, new FightMetrics(), null));
        // Even with a stale NethPot hint, Shield/Axe/Pearls must reject NETHPOT
        assertEquals(PvPMode.SMP, ModeDetector.classify(healSmp, new FightMetrics(), PvPMode.NETHPOT));

        // Shieldless & Axeless SMP carrying Netherite + Pearls + 12 Heal Pots
        KitProfile pearlSmp = new KitProfile();
        pearlSmp.hasNetheriteArmor = true;
        pearlSmp.hasSword = true;
        pearlSmp.hasPearl = true;
        pearlSmp.peakPearls = 32;
        pearlSmp.peakTotems = 1;
        pearlSmp.peakSplashHealPots = 12;
        pearlSmp.peakTotalSplashPots = 18;
        assertEquals(PvPMode.SMP, ModeDetector.classify(pearlSmp, new FightMetrics(), null));

        // SMP without Shield/Axe/Pearls carrying 27 Buff pots + 1 unlabelled/weakness splash pot (0 Heal)
        KitProfile buffPlusOne = new KitProfile();
        buffPlusOne.hasNetheriteArmor = true;
        buffPlusOne.hasSword = true;
        buffPlusOne.peakTotems = 1;
        buffPlusOne.peakGapples = 128;
        buffPlusOne.peakXpBottles = 64;
        buffPlusOne.peakSplashBuffPots = 27;
        buffPlusOne.peakTotalSplashPots = 28;
        assertEquals(PvPMode.SMP, ModeDetector.classify(buffPlusOne, new FightMetrics(), null));

        // Player chat lines must never inject a server mode hint
        assertNull(ModeDetector.parseChatModeHint("<M4S3> kit: nethpot"));
        assertNull(ModeDetector.parseChatModeHint("M4S3 > mode: nethpot"));
    }
}
