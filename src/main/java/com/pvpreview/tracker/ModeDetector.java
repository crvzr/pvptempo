package com.pvpreview.tracker;

import com.pvpreview.model.FightMetrics;
import com.pvpreview.model.PvPMode;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Classifies the active modern Minecraft PvP mode from:
 * 1) Live server scoreboard / match-start kit labels (guarded against stale/contradictory hints),
 * 2) A monotonic per-fight KitProfile snapshot (so depleted consumables never erase the starting kit),
 * 3) Exact potion-effect separation (Splash Instant Health vs Strength/Speed/FireRes buffs vs Debuffs),
 * 4) Observed combat metrics (spear charges, mace smashes, cart/crystal/anchor/creeper actions).
 *
 * Kit rules are grounded in official MCTiers, SubTiers, mcpvp.club, PvPHQ, Minemen, and PvP Legacy loadouts.
 */
public final class ModeDetector {
    private static final Pattern LABELED_MODE_PATTERN = Pattern.compile(
            "(?i)(?:^|[|\\u2022\\u00b7\\u25b8\\u25ba>\\-\\s])(?:kit|mode|gamemode|game\\s*mode|ladder|queue|duel\\s*kit)\\s*[:\\-]\\s*([a-z0-9_+&\\-\\s]{2,28})");
    private static final Pattern DUEL_REQUEST_PATTERN = Pattern.compile(
            "(?i)(?:^|[^a-z0-9_])([a-z0-9_]{3,16})\\s+sent\\s+you\\s+a\\s+(?:\\([^)]*\\)\\s*)?([a-z0-9_+&\\-\\s]{2,24})\\s+duel\\s+request");
    private static final Pattern STARTING_DUEL_PATTERN = Pattern.compile(
            "(?i)(?:starting|joined|queueing\\s+for|queued\\s+for|match\\s+started\\s*[-:(]?)\\s+(?:a\\s+|an\\s+)?([a-z0-9_+&\\-\\s]{2,24})\\s+(?:duel|match|queue|game)");

    private ModeDetector() {
    }

    public enum PotionKind {
        NONE,
        HEAL,
        REGEN,
        BUFF,
        DEBUFF,
        OTHER
    }

    /**
     * Parsed chat kit hint (optionally tied to a specific opponent from a duel request).
     */
    public record ChatModeHint(PvPMode mode, String opponentName) {}

    /**
     * Monotonic per-fight snapshot of the player's kit.
     * Booleans remain true once observed and counts track the peak seen during the fight,
     * preventing late-fight item depletion (popped totems, broken shield, empty pots) from flipping the mode.
     */
    public static final class KitProfile {
        // Specialty / exclusive kit items
        public boolean hasSpear;
        public boolean hasMace;
        public boolean hasWindCharge;
        public boolean hasCrystal;
        public boolean hasAnchor;
        public boolean hasTntCart;
        public boolean hasRail;
        public boolean hasFlintAndSteel;
        public boolean hasCreeperEgg;
        public boolean hasElytra;
        public boolean hasFireworks;

        // Core weapons & defense
        public boolean hasShield;
        public boolean hasAxe;
        public boolean hasSword;
        public boolean hasBow;
        public boolean hasCrossbow;
        public boolean hasPickaxe;

        // Utility & survival items
        public boolean hasWaterBucket;
        public boolean hasLavaBucket;
        public boolean hasCobweb;
        public boolean hasPearl;
        public boolean hasChorusFruit;
        public boolean hasGoldenHead;
        public boolean hasBlocks;

        // Peak counts across fight snapshots
        public int peakTotems;
        public int peakXpBottles;
        public int peakGapples;
        public int peakPearls;
        public int peakSplashHealPots;
        public int peakSplashRegenPots;
        public int peakSplashBuffPots;
        public int peakSplashDebuffPots;
        public int peakDrinkHealPots;
        public int peakDrinkBuffPots;
        public int peakTotalSplashPots;

        // Armor material
        public boolean hasNetheriteArmor;
        public boolean hasDiamondArmor;
        public boolean hasIronArmor;
        public boolean hasChainmailArmor;

        public void reset() {
            hasSpear = false;
            hasMace = false;
            hasWindCharge = false;
            hasCrystal = false;
            hasAnchor = false;
            hasTntCart = false;
            hasRail = false;
            hasFlintAndSteel = false;
            hasCreeperEgg = false;
            hasElytra = false;
            hasFireworks = false;
            hasShield = false;
            hasAxe = false;
            hasSword = false;
            hasBow = false;
            hasCrossbow = false;
            hasPickaxe = false;
            hasWaterBucket = false;
            hasLavaBucket = false;
            hasCobweb = false;
            hasPearl = false;
            hasChorusFruit = false;
            hasGoldenHead = false;
            hasBlocks = false;
            peakTotems = 0;
            peakXpBottles = 0;
            peakGapples = 0;
            peakPearls = 0;
            peakSplashHealPots = 0;
            peakSplashRegenPots = 0;
            peakSplashBuffPots = 0;
            peakSplashDebuffPots = 0;
            peakDrinkHealPots = 0;
            peakDrinkBuffPots = 0;
            peakTotalSplashPots = 0;
            hasNetheriteArmor = false;
            hasDiamondArmor = false;
            hasIronArmor = false;
            hasChainmailArmor = false;
        }
    }

    /**
     * One-shot convenience method (stateless snapshot). Prefer maintaining a per-fight KitProfile.
     */
    public static PvPMode detect(Player player, FightMetrics m) {
        if (player == null) return PvPMode.DUEL;
        KitProfile profile = new KitProfile();
        observe(player, profile);
        return classify(profile, m, null);
    }

    /**
     * Merges the player's current inventory, offhand, and worn armor into the monotonic KitProfile.
     */
    public static void observe(Player player, KitProfile p) {
        if (player == null || p == null) return;

        int totems = 0;
        int xpBottles = 0;
        int gapples = 0;
        int pearls = 0;
        int splashHeal = 0;
        int splashRegen = 0;
        int splashBuff = 0;
        int splashDebuff = 0;
        int drinkHeal = 0;
        int drinkBuff = 0;
        int totalSplash = 0;

        Inventory inv = player.getInventory();
        int size = inv.getContainerSize();
        for (int i = 0; i < size; i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.isEmpty()) continue;
            String id = itemId(stack);
            int count = stack.getCount();

            observeFlags(stack, id, p);

            if (stack.is(Items.TOTEM_OF_UNDYING)) totems += count;
            else if (stack.is(Items.EXPERIENCE_BOTTLE)) xpBottles += count;
            else if (stack.is(Items.GOLDEN_APPLE) || stack.is(Items.ENCHANTED_GOLDEN_APPLE)) gapples += count;
            else if (stack.is(Items.ENDER_PEARL)) pearls += count;
            else if (stack.is(Items.SPLASH_POTION) || stack.is(Items.LINGERING_POTION)) {
                totalSplash += count;
                PotionKind kind = classifyPotion(stack);
                switch (kind) {
                    case HEAL -> splashHeal += count;
                    case REGEN -> splashRegen += count;
                    case BUFF -> splashBuff += count;
                    case DEBUFF -> splashDebuff += count;
                    default -> {}
                }
            } else if (stack.is(Items.POTION)) {
                PotionKind kind = classifyPotion(stack);
                if (kind == PotionKind.HEAL) drinkHeal += count;
                else if (kind == PotionKind.BUFF) drinkBuff += count;
            }
        }

        // Boolean safety pass on mainhand, offhand, cursor-carried stack, and armor slots
        ItemStack mainhand = player.getMainHandItem();
        if (!mainhand.isEmpty()) {
            observeFlags(mainhand, itemId(mainhand), p);
        }
        ItemStack offhand = player.getOffhandItem();
        if (!offhand.isEmpty()) {
            observeFlags(offhand, itemId(offhand), p);
            if (offhand.is(Items.TOTEM_OF_UNDYING) && totems == 0) totems = offhand.getCount();
            if ((offhand.is(Items.GOLDEN_APPLE) || offhand.is(Items.ENCHANTED_GOLDEN_APPLE)) && gapples == 0) {
                gapples = offhand.getCount();
            }
        }
        if (player.containerMenu != null) {
            ItemStack carried = player.containerMenu.getCarried();
            if (carried != null && !carried.isEmpty()) {
                observeFlags(carried, itemId(carried), p);
            }
        }
        for (EquipmentSlot slot : new EquipmentSlot[]{
                EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack eq = player.getItemBySlot(slot);
            if (!eq.isEmpty()) {
                observeFlags(eq, itemId(eq), p);
            }
        }

        if (totems > p.peakTotems) p.peakTotems = totems;
        if (xpBottles > p.peakXpBottles) p.peakXpBottles = xpBottles;
        if (gapples > p.peakGapples) p.peakGapples = gapples;
        if (pearls > p.peakPearls) p.peakPearls = pearls;
        if (splashHeal > p.peakSplashHealPots) p.peakSplashHealPots = splashHeal;
        if (splashRegen > p.peakSplashRegenPots) p.peakSplashRegenPots = splashRegen;
        if (splashBuff > p.peakSplashBuffPots) p.peakSplashBuffPots = splashBuff;
        if (splashDebuff > p.peakSplashDebuffPots) p.peakSplashDebuffPots = splashDebuff;
        if (drinkHeal > p.peakDrinkHealPots) p.peakDrinkHealPots = drinkHeal;
        if (drinkBuff > p.peakDrinkBuffPots) p.peakDrinkBuffPots = drinkBuff;
        if (totalSplash > p.peakTotalSplashPots) p.peakTotalSplashPots = totalSplash;
    }

    /**
     * Observes a single used/placed item immediately (e.g., if a player throws their last pot/egg/cart on tick 1).
     */
    public static void observeSingleItem(ItemStack stack, KitProfile p) {
        if (stack == null || stack.isEmpty() || p == null) return;
        String id = itemId(stack);
        observeFlags(stack, id, p);
        if (stack.is(Items.TOTEM_OF_UNDYING) && p.peakTotems < 1) p.peakTotems = 1;
        else if (stack.is(Items.EXPERIENCE_BOTTLE) && p.peakXpBottles < 1) p.peakXpBottles = 1;
        else if ((stack.is(Items.GOLDEN_APPLE) || stack.is(Items.ENCHANTED_GOLDEN_APPLE)) && p.peakGapples < 1) {
            p.peakGapples = 1;
        } else if (stack.is(Items.ENDER_PEARL) && p.peakPearls < 1) {
            p.peakPearls = 1;
        } else if (stack.is(Items.SPLASH_POTION) || stack.is(Items.LINGERING_POTION)) {
            if (p.peakTotalSplashPots < 1) p.peakTotalSplashPots = 1;
            PotionKind kind = classifyPotion(stack);
            if (kind == PotionKind.HEAL && p.peakSplashHealPots < 1) p.peakSplashHealPots = 1;
            else if (kind == PotionKind.REGEN && p.peakSplashRegenPots < 1) p.peakSplashRegenPots = 1;
            else if (kind == PotionKind.BUFF && p.peakSplashBuffPots < 1) p.peakSplashBuffPots = 1;
            else if (kind == PotionKind.DEBUFF && p.peakSplashDebuffPots < 1) p.peakSplashDebuffPots = 1;
        } else if (stack.is(Items.POTION)) {
            PotionKind kind = classifyPotion(stack);
            if (kind == PotionKind.HEAL && p.peakDrinkHealPots < 1) p.peakDrinkHealPots = 1;
            else if (kind == PotionKind.BUFF && p.peakDrinkBuffPots < 1) p.peakDrinkBuffPots = 1;
        }
    }

    private static void observeFlags(ItemStack stack, String id, KitProfile p) {
        if (id.equals("minecraft:mace") || id.endsWith(":mace")) p.hasMace = true;
        if (id.contains("spear")) p.hasSpear = true;
        if (id.equals("minecraft:wind_charge") || id.endsWith(":wind_charge")) p.hasWindCharge = true;
        if (stack.is(Items.END_CRYSTAL)) p.hasCrystal = true;
        if (stack.is(Items.RESPAWN_ANCHOR)) p.hasAnchor = true;
        if (stack.is(Items.TNT_MINECART)) p.hasTntCart = true;
        if (id.contains("rail")) p.hasRail = true;
        if (stack.is(Items.FLINT_AND_STEEL)) p.hasFlintAndSteel = true;
        if (stack.is(Items.CREEPER_SPAWN_EGG) || id.contains("creeper_spawn_egg")) p.hasCreeperEgg = true;
        if (stack.is(Items.ELYTRA)) p.hasElytra = true;
        if (stack.is(Items.FIREWORK_ROCKET)) p.hasFireworks = true;

        if (stack.is(Items.SHIELD)) p.hasShield = true;
        if (id.endsWith("_axe")) p.hasAxe = true;
        if (id.endsWith("_sword")) p.hasSword = true;
        if (stack.is(Items.BOW)) p.hasBow = true;
        if (stack.is(Items.CROSSBOW)) p.hasCrossbow = true;
        if (id.endsWith("_pickaxe")) p.hasPickaxe = true;

        if (stack.is(Items.WATER_BUCKET)) p.hasWaterBucket = true;
        if (stack.is(Items.LAVA_BUCKET)) p.hasLavaBucket = true;
        if (stack.is(Items.COBWEB)) p.hasCobweb = true;
        if (stack.is(Items.ENDER_PEARL)) p.hasPearl = true;
        if (stack.is(Items.CHORUS_FRUIT)) p.hasChorusFruit = true;
        if (stack.is(Items.PLAYER_HEAD)) p.hasGoldenHead = true;
        if (id.endsWith("_planks") || id.endsWith("_log") || stack.is(Items.COBBLESTONE) || stack.is(Items.OBSIDIAN)) {
            p.hasBlocks = true;
        }

        if (isArmorPieceId(id)) {
            if (id.contains("netherite_")) p.hasNetheriteArmor = true;
            else if (id.contains("diamond_")) p.hasDiamondArmor = true;
            else if (id.contains("iron_")) p.hasIronArmor = true;
            else if (id.contains("chainmail_")) p.hasChainmailArmor = true;
        }
    }

    private static boolean isArmorPieceId(String id) {
        return id.endsWith("_helmet") || id.endsWith("_chestplate")
                || id.endsWith("_leggings") || id.endsWith("_boots");
    }

    /**
     * Classifies a potion stack strictly by its actual MobEffects (never confusing Strength/Speed/FireRes with Instant Health).
     */
    public static PotionKind classifyPotion(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return PotionKind.NONE;
        PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
        boolean hasHeal = false;
        boolean hasRegen = false;
        boolean hasBuff = false;
        boolean hasDebuff = false;
        boolean sawAnyEffect = false;

        if (contents != null) {
            for (MobEffectInstance eff : contents.getAllEffects()) {
                sawAnyEffect = true;
                Holder<MobEffect> type = eff.getEffect();
                if (type.is(MobEffects.INSTANT_HEALTH)) {
                    hasHeal = true;
                } else if (type.is(MobEffects.REGENERATION)) {
                    hasRegen = true;
                } else if (type.is(MobEffects.STRENGTH)
                        || type.is(MobEffects.SPEED)
                        || type.is(MobEffects.FIRE_RESISTANCE)
                        || type.is(MobEffects.RESISTANCE)
                        || type.is(MobEffects.JUMP_BOOST)
                        || type.is(MobEffects.ABSORPTION)) {
                    hasBuff = true;
                } else if (type.is(MobEffects.INSTANT_DAMAGE)
                        || type.is(MobEffects.POISON)
                        || type.is(MobEffects.WEAKNESS)
                        || type.is(MobEffects.SLOWNESS)) {
                    hasDebuff = true;
                }
            }
        }

        if (hasHeal) return PotionKind.HEAL;
        if (hasBuff) return PotionKind.BUFF; // Turtle Master (Resistance + Slowness) counts as BUFF
        if (hasRegen) return PotionKind.REGEN;
        if (hasDebuff) return PotionKind.DEBUFF;
        if (sawAnyEffect) return PotionKind.OTHER;

        // Fallback for custom server potions without vanilla MobEffects (inspect display name)
        String name = stack.getHoverName().getString().toLowerCase(Locale.ROOT);
        if (name.contains("healing") || name.contains("instant health") || name.contains("health ii")) {
            return PotionKind.HEAL;
        }
        if (name.contains("strength") || name.contains("swiftness") || name.contains("speed")
                || name.contains("fire resistance") || name.contains("turtle master")) {
            return PotionKind.BUFF;
        }
        if (name.contains("regeneration") || name.contains("regen")) {
            return PotionKind.REGEN;
        }
        if (name.contains("harming") || name.contains("poison")
                || name.contains("weakness") || name.contains("slowness")) {
            return PotionKind.DEBUFF;
        }
        return PotionKind.OTHER;
    }

    /**
     * Pure deterministic kit + combat + server-hint classifier (fully unit-testable without Minecraft).
     */
    public static PvPMode classify(KitProfile k, FightMetrics m, PvPMode serverHint) {
        if (k == null) return PvPMode.DUEL;

        // 0. Live server hint (scoreboard "Kit:" / "Mode:" or match-start chat),
        //    accepted only when it does not contradict physical items in the player's kit.
        if (serverHint != null && serverHint != PvPMode.DUEL && !contradictsKit(serverHint, k, m)) {
            return serverHint;
        }

        // 1. SpearMace (Netherite/custom Spear + Mace / Wind Charges)
        if (k.hasSpear || (m != null && (m.spearThrusts > 0 || m.spearCharges > 0))) {
            return PvPMode.SPEARMACE;
        }

        // 2. Mace (Density/Breach Mace, Elytra, Wind Charges, Str/Spd buffs)
        if (k.hasMace || (m != null && m.maceSmashes > 0)) {
            return PvPMode.MACE;
        }

        // 3. Cart PvP (HT Cart adds Crossbow / Flint & Steel / Elytra; LT Cart is Bow + Rail + TNT Cart)
        if ((m != null && (m.tntCartsPlaced > 0 || m.tntCartsDetonated > 0))
                || (k.hasTntCart && k.hasRail)) {
            if (k.hasCrossbow || k.hasFlintAndSteel || k.hasElytra) {
                return PvPMode.CART_HT;
            }
            return PvPMode.CART_LT;
        }

        // 4. Creeper PvP (Creeper Spawn Eggs; checked before Crystal/Pot/SMP since it carries TNT, webs, shield, totems, splash pots)
        if (k.hasCreeperEgg || (m != null && m.creeperEggsUsed > 0)) {
            return PvPMode.CREEPER;
        }

        // 5. Crystal / Vanilla CPvP (End Crystals or Respawn Anchors; carries totems, pearls, XP, shield, axe)
        if (k.hasCrystal || k.hasAnchor
                || (m != null && (m.crystalsPlaced > 0 || m.crystalsDetonated > 0 || m.anchorsDetonated > 0))) {
            return PvPMode.CRYSTAL;
        }

        // 6. NethPot / DiaPot / Debuff — MUST be driven by actual Instant Health (or Debuff) splash pots,
        //    NEVER by Strength/Speed/FireRes buff pots (SMP carries 21-27 buff splash pots with 0 Instant Health!),
        //    and NEVER on kits carrying SMP-exclusive gear (Shield, Axe, Netherite+Pearls, or DiaSMP Totem/XP/Chorus/Gapples).
        int healPots = Math.max(k.peakSplashHealPots, m != null ? m.healPotsThrown : 0);
        boolean noSurvivalTerrain = !k.hasCobweb && !k.hasLavaBucket && !k.hasWaterBucket;
        boolean hasSmpExclusive = k.hasShield
                || k.hasAxe
                || (k.hasNetheriteArmor && k.hasPearl)
                || (k.hasDiamondArmor && (k.peakTotems > 0 || k.peakXpBottles > 0 || k.hasChorusFruit || k.peakGapples >= 16));
        boolean hasPureHealPotKit = noSurvivalTerrain
                && !hasSmpExclusive
                && healPots >= 3;
        boolean hasDebuffPotKit = noSurvivalTerrain
                && !hasSmpExclusive
                && (k.peakSplashDebuffPots >= 4 || (k.peakDrinkHealPots >= 2 && k.peakSplashRegenPots >= 2));
        // Safety net ONLY if a server completely strips all PotionContents metadata on a pure shieldless/axeless/pearlless pot kit
        boolean hasUnlabelledPurePotKit = noSurvivalTerrain
                && !hasSmpExclusive
                && !k.hasPearl
                && k.peakGapples < 96
                && k.peakTotalSplashPots >= 10
                && k.peakSplashBuffPots == 0
                && k.peakSplashHealPots == 0
                && k.peakSplashDebuffPots == 0
                && k.peakSplashRegenPots == 0;

        if (hasPureHealPotKit || hasDebuffPotKit || hasUnlabelledPurePotKit) {
            return k.hasNetheriteArmor ? PvPMode.NETHPOT : PvPMode.DIAPOT;
        }

        // 7. SMP & DiaSMP:
        //    - Official SMP: Netherite armor, Shield, 2x Sword, Axe, 32 Pearls, 1+ Totem, 64 XP, 128 Gapples, 27 Str/Spd/FireRes splash pots (0 Heal)
        //    - Official DiaSMP: Diamond armor, Shield, Sword, Axe, 12 Pearls, 1 Totem, 48 Cobwebs, 4 Water, 3 Chorus, 64 XP, 21 Str/Spd/FireRes splash pots (0 Heal)
        //    Note: UHC has 0 totems, 0 pearls, 0 XP, 0 chorus fruit, and 0 buff pots — so UHC never enters this branch.
        int buffPots = k.peakSplashBuffPots + k.peakDrinkBuffPots;
        boolean hasSmpUtility = k.peakTotems > 0
                || k.hasPearl
                || k.peakXpBottles > 0
                || k.hasChorusFruit
                || buffPots >= 2;
        if (hasSmpUtility && (k.hasNetheriteArmor
                || k.hasDiamondArmor
                || (k.hasIronArmor && (k.peakTotems > 0 || (k.hasPearl && k.hasShield))))) {
            return PvPMode.SMP;
        }

        // 8. UHC: Diamond armor, Shield, Sword, Axe, Pickaxe, Bow, Crossbow, Water/Lava buckets, Cobwebs, Gapples, Golden Heads (no totems/pearls/pots)
        if (k.hasLavaBucket || k.hasWaterBucket || k.hasCobweb || k.hasGoldenHead
                || (k.peakGapples > 0 && (k.hasBow || k.hasCrossbow || k.hasPickaxe || k.hasBlocks))) {
            return PvPMode.UHC;
        }

        // 9. Axe: Diamond/Iron armor, Shield + Axe (+ Sword, Bow, Crossbow, Arrows; no buckets/cobwebs/gapples/pots)
        if ((k.hasShield && k.hasAxe) || (k.hasAxe && !k.hasSword)) {
            return PvPMode.AXE;
        }

        // 10. Sword: Diamond/Iron armor + Sword only
        if (k.hasSword) {
            return PvPMode.SWORD;
        }

        return PvPMode.DUEL;
    }

    /**
     * Guards against stale server scoreboard/chat hints that contradict the player's actual physical kit.
     */
    static boolean contradictsKit(PvPMode hint, KitProfile k, FightMetrics m) {
        boolean hasSpear = k.hasSpear || (m != null && (m.spearThrusts > 0 || m.spearCharges > 0));
        boolean hasMace = k.hasMace || (m != null && m.maceSmashes > 0);
        boolean hasCart = (k.hasTntCart && k.hasRail) || (m != null && (m.tntCartsPlaced > 0 || m.tntCartsDetonated > 0));
        boolean hasCreeper = k.hasCreeperEgg || (m != null && m.creeperEggsUsed > 0);
        boolean hasCrystal = k.hasCrystal || k.hasAnchor
                || (m != null && (m.crystalsPlaced > 0 || m.crystalsDetonated > 0 || m.anchorsDetonated > 0));
        int healPots = Math.max(k.peakSplashHealPots, m != null ? m.healPotsThrown : 0);

        if (hasSpear && hint != PvPMode.SPEARMACE) return true;
        if (!hasSpear && hasMace && hint != PvPMode.MACE) return true;
        if (hasCart && hint != PvPMode.CART_HT && hint != PvPMode.CART_LT) return true;
        if (hasCreeper && hint != PvPMode.CREEPER) return true;
        if (hasCrystal && hint != PvPMode.CRYSTAL) return true;

        return switch (hint) {
            case SPEARMACE -> !hasSpear && !hasMace;
            case MACE -> !hasMace;
            case CART_HT, CART_LT -> !hasCart;
            case CREEPER -> !hasCreeper;
            case CRYSTAL -> !hasCrystal;
            case NETHPOT -> k.hasShield || k.hasAxe || k.hasPearl
                    || (k.hasDiamondArmor && !k.hasNetheriteArmor)
                    || (healPots == 0 && k.peakSplashDebuffPots == 0 && k.peakTotalSplashPots == 0)
                    || (healPots == 0 && k.peakSplashBuffPots >= 10);
            case DIAPOT -> k.hasShield || k.hasAxe || k.hasNetheriteArmor
                    || k.peakTotems > 0 || k.peakXpBottles > 0 || k.hasChorusFruit
                    || (healPots == 0 && k.peakSplashDebuffPots == 0 && k.peakTotalSplashPots == 0)
                    || (healPots == 0 && k.peakSplashBuffPots >= 10);
            case SMP -> healPots >= 10 && !k.hasShield && !k.hasAxe;
            case UHC -> k.peakTotems > 0 || k.hasPearl || healPots >= 4;
            case AXE -> k.peakTotems > 0 || k.hasPearl || healPots >= 1 || k.hasLavaBucket || k.hasWaterBucket || k.hasCobweb;
            case SWORD -> k.hasShield || k.hasAxe || k.peakTotems > 0 || k.hasPearl || healPots >= 1
                    || k.hasLavaBucket || k.hasWaterBucket || k.hasCobweb;
            case DUEL -> false;
        };
    }

    /**
     * Reads the live Minecraft sidebar scoreboard and extracts an explicit "Kit: / Mode: / Ladder:" label if present.
     */
    public static PvPMode extractScoreboardMode(Minecraft mc) {
        if (mc == null || mc.level == null) return null;
        try {
            Scoreboard sb = mc.level.getScoreboard();
            Objective sidebar = sb.getDisplayObjective(DisplaySlot.SIDEBAR);
            if (sidebar == null) return null;

            List<String> lines = new ArrayList<>();
            Component title = sidebar.getDisplayName();
            if (title != null) lines.add(stripFormatting(title.getString()));

            Collection<PlayerScoreEntry> entries = sb.listPlayerScores(sidebar);
            for (PlayerScoreEntry entry : entries) {
                if (entry == null || entry.isHidden()) continue;
                String line;
                Component customDisplay = entry.display();
                if (customDisplay != null) {
                    line = customDisplay.getString();
                } else {
                    String owner = entry.owner();
                    PlayerTeam team = sb.getPlayersTeam(owner);
                    line = PlayerTeam.formatNameForTeam(team, Component.literal(owner)).getString();
                }
                if (line != null && !line.isBlank()) {
                    lines.add(stripFormatting(line));
                }
            }
            return parseScoreboardLines(lines);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Pure helper for parsing stripped scoreboard sidebar lines (unit-testable).
     */
    public static PvPMode parseScoreboardLines(List<String> lines) {
        if (lines == null) return null;
        for (String raw : lines) {
            if (raw == null || raw.isBlank()) continue;
            String clean = stripFormatting(raw).trim();
            Matcher m = LABELED_MODE_PATTERN.matcher(clean);
            if (m.find()) {
                PvPMode parsed = parseModeLabel(m.group(1));
                if (parsed != null) return parsed;
            }
        }
        return null;
    }

    /**
     * Pure helper for parsing server match-start or duel-request chat lines (unit-testable).
     */
    public static ChatModeHint parseChatModeHint(String rawMessage) {
        if (rawMessage == null || rawMessage.isBlank()) return null;
        String clean = stripFormatting(rawMessage).trim();
        String lower = clean.toLowerCase(Locale.ROOT);
        if (lower.startsWith("[pvp tempo]") || lower.startsWith("[pvp review]")) return null;

        // 1. mcpvp.club duel request format: "⚔ Player sent you a (First to 1) Diamond SMP duel request!"
        Matcher req = DUEL_REQUEST_PATTERN.matcher(clean);
        if (req.find()) {
            String challenger = req.group(1).trim();
            PvPMode parsed = parseModeLabel(req.group(2));
            if (parsed != null) return new ChatModeHint(parsed, challenger);
        }

        // Ignore normal player chat lines (e.g. "<Steve> kit: nethpot" or "M4S3 > mode: nethpot")
        if (clean.matches("^<[^>]+>\\s.*")
                || clean.matches("^(?:\\[[^\\]]+\\]\\s*)*[a-zA-Z0-9_]{3,16}\\s*[>»]\\s.*")) {
            return null;
        }

        // 2. Explicit labeled line (e.g. "Kit: SMP", "Mode: Diamond SMP", "Ladder: NethPot")
        Matcher labeled = LABELED_MODE_PATTERN.matcher(clean);
        if (labeled.find()) {
            PvPMode parsed = parseModeLabel(labeled.group(1));
            if (parsed != null) return new ChatModeHint(parsed, null);
        }

        // 3. Starting / joined queue line (e.g. "Starting NethPot duel against ...")
        Matcher start = STARTING_DUEL_PATTERN.matcher(clean);
        if (start.find()) {
            PvPMode parsed = parseModeLabel(start.group(1));
            if (parsed != null) return new ChatModeHint(parsed, null);
        }

        return null;
    }

    /**
     * Maps a server kit/ladder display name to a PvPMode, or null if unrecognised.
     */
    public static PvPMode parseModeLabel(String rawLabel) {
        if (rawLabel == null) return null;
        // Trim trailing noise after brackets/parens/separators like "SMP - Unranked" or "NethPot (Ranked)"
        String trimmed = stripFormatting(rawLabel)
                .replaceAll("\\s+[-|/]\\s+.*$", "")
                .replaceAll("[\\(\\[\\{\\}\\],!?.].*$", "")
                .trim();
        String norm = trimmed.toLowerCase(Locale.ROOT).replaceAll("[\\s_\\-]+", "");
        if (norm.isEmpty()) return null;

        return switch (norm) {
            case "spearmace", "spear", "spmc", "spear&mace" -> PvPMode.SPEARMACE;
            case "mace", "macepvp", "elytramace" -> PvPMode.MACE;
            case "htcart", "cartht", "highcart", "hightiercart", "htminecart" -> PvPMode.CART_HT;
            case "ltcart", "cartlt", "lowcart", "lowtiercart", "cart", "minecart", "tntcart", "tntminecart", "cartpvp" -> PvPMode.CART_LT;
            case "creeper", "creeperpvp", "crpr" -> PvPMode.CREEPER;
            case "crystal", "cpvp", "crystalpvp", "vanilla", "vanillapvp", "anchor" -> PvPMode.CRYSTAL;
            case "nethpot", "nethop", "netheritepot", "netheriteop", "npot", "netheritepotion", "nethpvp" -> PvPMode.NETHPOT;
            case "diapot", "diamondpot", "pot", "potpvp", "dpot", "nodebuff", "oppot", "debuff" -> PvPMode.DIAPOT;
            case "smp", "netheritesmp", "nethsmp", "diasmp", "diamondsmp", "dsmp", "lifesteal", "smppvp" -> PvPMode.SMP;
            case "uhc", "builduhc", "uhcduel", "uhcpvp" -> PvPMode.UHC;
            case "axe", "axepvp", "axe&shield", "axeandshield", "shield", "axeshield" -> PvPMode.AXE;
            case "sword", "swordpvp", "diamondsword", "speedsword", "speed" -> PvPMode.SWORD;
            default -> null;
        };
    }

    public static String stripFormatting(String s) {
        if (s == null) return "";
        return s.replaceAll("§.", "");
    }

    public static String itemId(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return "";
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }
}
