package com.pvpreview.tracker;

import com.pvpreview.model.FightMetrics;
import com.pvpreview.model.PvPMode;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Classifies the active modern Minecraft 1.21.11 PvP mode from kit contents and observed combat events.
 */
public final class ModeDetector {
    private ModeDetector() {
    }

    public static PvPMode detect(Player player, FightMetrics m) {
        if (player == null) return PvPMode.DUEL;

        boolean hasMace = false;
        boolean hasSpear = false;
        boolean hasWindCharge = false;
        boolean hasCrystal = false;
        boolean hasAnchor = false;
        boolean hasTntCart = false;
        boolean hasRail = false;
        boolean hasCreeperEgg = false;
        boolean hasShield = false;
        boolean hasAxe = false;
        boolean hasSword = false;
        boolean hasBowOrCrossbow = false;
        boolean hasCrossbow = false;
        boolean hasElytra = false;
        boolean hasLavaOrWater = false;
        boolean hasCobweb = false;
        boolean hasPearl = false;
        boolean hasTotem = false;
        boolean hasXpBottle = false;
        int splashPots = 0;
        int gapples = 0;
        boolean hasNetheriteArmor = false;
        boolean hasDiamondArmor = false;

        Inventory inv = player.getInventory();
        int size = inv.getContainerSize();
        for (int i = 0; i < size; i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.isEmpty()) continue;
            String id = itemId(stack);

            if (stack.is(Items.MACE)) hasMace = true;
            if (id.contains("spear")) hasSpear = true;
            if (stack.is(Items.WIND_CHARGE)) hasWindCharge = true;
            if (stack.is(Items.END_CRYSTAL)) hasCrystal = true;
            if (stack.is(Items.RESPAWN_ANCHOR)) hasAnchor = true;
            if (stack.is(Items.TNT_MINECART)) hasTntCart = true;
            if (id.contains("rail")) hasRail = true;
            if (stack.is(Items.CREEPER_SPAWN_EGG) || id.contains("creeper_spawn_egg")) hasCreeperEgg = true;
            if (stack.is(Items.SHIELD)) hasShield = true;
            if (id.endsWith("_axe")) hasAxe = true;
            if (id.endsWith("_sword")) hasSword = true;
            if (stack.is(Items.BOW) || stack.is(Items.CROSSBOW)) hasBowOrCrossbow = true;
            if (stack.is(Items.CROSSBOW)) hasCrossbow = true;
            if (stack.is(Items.ELYTRA)) hasElytra = true;
            if (stack.is(Items.LAVA_BUCKET) || stack.is(Items.WATER_BUCKET)) hasLavaOrWater = true;
            if (stack.is(Items.COBWEB)) hasCobweb = true;
            if (stack.is(Items.ENDER_PEARL)) hasPearl = true;
            if (stack.is(Items.TOTEM_OF_UNDYING)) hasTotem = true;
            if (stack.is(Items.EXPERIENCE_BOTTLE)) hasXpBottle = true;
            if (stack.is(Items.SPLASH_POTION)) splashPots += stack.getCount();
            if (stack.is(Items.GOLDEN_APPLE) || stack.is(Items.ENCHANTED_GOLDEN_APPLE)) gapples += stack.getCount();
        }

        ItemStack offhand = player.getOffhandItem();
        if (offhand.is(Items.SHIELD)) hasShield = true;
        if (offhand.is(Items.TOTEM_OF_UNDYING)) hasTotem = true;
        if (offhand.is(Items.CROSSBOW)) {
            hasCrossbow = true;
            hasBowOrCrossbow = true;
        }
        if (offhand.is(Items.CREEPER_SPAWN_EGG) || itemId(offhand).contains("creeper_spawn_egg")) hasCreeperEgg = true;

        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack equipped = player.getItemBySlot(slot);
            if (equipped.is(Items.ELYTRA)) hasElytra = true;
            String armorId = itemId(equipped);
            if (armorId.contains("netherite")) hasNetheriteArmor = true;
            else if (armorId.contains("diamond")) hasDiamondArmor = true;
        }

        // Priority 1: SpearMace (has Spear) vs normal Mace (has Mace, no Spear)
        if ((m != null && (m.spearThrusts > 0 || m.spearCharges > 0)) || hasSpear) {
            return PvPMode.SPEARMACE;
        }
        if ((m != null && m.maceSmashes > 0) || hasMace) {
            return PvPMode.MACE;
        }

        // Priority 2: Cart PvP (HT Cart = Crossbow / Elytra; LT Cart = standard Bow + Rail + Cart)
        if ((m != null && (m.tntCartsPlaced > 0 || m.tntCartsDetonated > 0))
                || (hasTntCart && hasRail)) {
            if (hasCrossbow || hasElytra) {
                return PvPMode.CART_HT;
            }
            return PvPMode.CART_LT;
        }

        // Priority 2.5: Creeper PvP (must check before Crystal & NethPot/DiaPot since Creeper kits carry splash pots)
        if ((m != null && m.creeperEggsUsed > 0) || hasCreeperEgg) {
            return PvPMode.CREEPER;
        }

        // Priority 3: Crystal PvP
        if ((m != null && (m.crystalsPlaced > 0 || m.crystalsDetonated > 0 || m.anchorsDetonated > 0))
                || hasCrystal || hasAnchor) {
            return PvPMode.CRYSTAL;
        }

        // Priority 3.4: NethPot / DiaPot with high splash-pot count (10+ splash pots or 5+ heal pots thrown, no cobwebs/buckets).
        // Must run BEFORE SMP because standard NethPot kits on PvP Club / MCTiers include a totem and/or XP bottles + pearls.
        if (!hasCobweb && !hasLavaOrWater
                && (splashPots >= 10 || (m != null && (m.healPotsThrown >= 5 || m.potionsThrown >= 8)))) {
            return hasNetheriteArmor ? PvPMode.NETHPOT : PvPMode.DIAPOT;
        }

        // Priority 3.5: SMP / Diamond SMP (cobwebs/buckets/totems/shields + pearls/xp without a full pot inventory)
        if ((hasNetheriteArmor || hasDiamondArmor)
                && (hasTotem
                    || (hasShield && hasPearl)
                    || (hasCobweb && hasPearl)
                    || (hasXpBottle && hasPearl && (hasShield || hasCobweb || hasAxe)))) {
            return PvPMode.SMP;
        }

        // Priority 4: NethPot / DiaPot fallback (pure pot kits — low remaining pots late in fight)
        if (splashPots >= 4 || (m != null && m.potionsThrown >= 3)) {
            return hasNetheriteArmor ? PvPMode.NETHPOT : PvPMode.DIAPOT;
        }

        // Priority 5: UHC (gapples + lava/water/cobweb/bow, typically no totems/pots)
        if ((hasLavaOrWater || hasCobweb) && (gapples > 0 || hasBowOrCrossbow) && !hasTotem) {
            return PvPMode.UHC;
        }

        // Priority 6: Axe (Shield + Axe focused, no pots/crystals)
        if (hasShield && hasAxe && splashPots == 0 && !hasCrystal && !hasLavaOrWater) {
            return PvPMode.AXE;
        }

        // Priority 7: Classic modern Sword
        if (hasSword) {
            return PvPMode.SWORD;
        }

        return PvPMode.DUEL;
    }

    public static String itemId(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return "";
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }
}
