package com.pvpreview.model;

/**
 * Modern Minecraft PvP modes supported by PvP Review.
 * Each mode carries mode-specific ideal combat spacing ranges and display styling.
 */
public enum PvPMode {
    SPEARMACE("SpearMace", "SPMC", 0xFF55FFFF, "minecraft:netherite_spear", 2.55, 4.45),
    MACE("Mace", "MACE", 0xFF55FFFF, "minecraft:mace", 2.55, 4.45),
    CRYSTAL("Crystal", "CPVP", 0xFFFF55FF, "minecraft:end_crystal", 2.40, 4.80),
    CART_HT("HT Cart", "HTCT", 0xFFFF5555, "minecraft:tnt_minecart", 2.50, 4.50),
    CART_LT("LT Cart", "LTCT", 0xFFFFAA00, "minecraft:tnt_minecart", 2.40, 4.20),
    CREEPER("Creeper", "CRPR", 0xFF55FF55, "minecraft:creeper_head", 2.40, 4.20),
    NETHPOT("NethPot", "NPOT", 0xFFAA00AA, "minecraft:splash_potion", 2.40, 3.05),
    DIAPOT("DiaPot", "DPOT", 0xFF55AAFF, "minecraft:splash_potion", 2.40, 3.05),
    AXE("Axe", "AXE", 0xFFAAAAAA, "minecraft:diamond_axe", 2.30, 3.05),
    UHC("UHC", "UHC", 0xFFFFFF55, "minecraft:golden_apple", 2.40, 3.15),
    SWORD("Sword", "SWRD", 0xFF55FF55, "minecraft:diamond_sword", 2.45, 3.05),
    SMP("SMP", "SMP", 0xFF00AAAA, "minecraft:ender_pearl", 2.40, 3.25),
    DUEL("Duel", "DUEL", 0xFFE0E0E0, "minecraft:iron_sword", 2.40, 3.10);

    private final String displayName;
    private final String badge;
    private final int color;
    private final String iconItemId;
    private final double idealMinRange;
    private final double idealMaxRange;

    PvPMode(String displayName, String badge, int color, String iconItemId,
            double idealMinRange, double idealMaxRange) {
        this.displayName = displayName;
        this.badge = badge;
        this.color = color;
        this.iconItemId = iconItemId;
        this.idealMinRange = idealMinRange;
        this.idealMaxRange = idealMaxRange;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getBadge() {
        return badge;
    }

    public int getColor() {
        return color;
    }

    public String getIconItemId() {
        return iconItemId;
    }

    public double getIdealMinRange() {
        return idealMinRange;
    }

    public double getIdealMaxRange() {
        return idealMaxRange;
    }
}
