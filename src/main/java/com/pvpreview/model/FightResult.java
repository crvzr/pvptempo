package com.pvpreview.model;

public enum FightResult {
    WIN("WIN", 0xFF55FF55),
    LOSS("LOSS", 0xFFFF5555),
    DRAW("DRAW", 0xFFFFFF55),
    LIVE("LIVE", 0xFF55FFFF),
    ENDED("ENDED", 0xFFAAAAAA);

    private final String label;
    private final int color;

    FightResult(String label, int color) {
        this.label = label;
        this.color = color;
    }

    public String getLabel() {
        return label;
    }

    public int getColor() {
        return color;
    }
}
