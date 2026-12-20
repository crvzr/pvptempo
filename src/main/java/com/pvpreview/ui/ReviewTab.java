package com.pvpreview.ui;

public enum ReviewTab {
    OVERVIEW("Overview"),
    DATA("Data"),
    REPLAY("Replay"),
    TACTICS("Practice");

    public enum DataSection {
        KEY("Key Stats"),
        PROGRESS("Progress"),
        COMBAT("Combat"),
        MOVEMENT("Movement"),
        ITEMS("Items"),
        TIMELINE("Timeline"),
        OPPONENTS("Opponents"),
        YOUR_STATS("Your Stats"),
        COMPARE("Compare");

        private final String label;

        DataSection(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    private final String label;

    ReviewTab(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
