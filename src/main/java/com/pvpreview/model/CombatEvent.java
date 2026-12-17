package com.pvpreview.model;

/**
 * Single millisecond-precision combat telemetry event in a match timeline.
 * Nullable fields adhere to Trust Mode: unverified values remain null rather than fabricated 0s.
 */
public class CombatEvent {
    public CombatEventType type;
    public long relMs;
    public String detail;
    public Double distance;
    public Double hpBefore;
    public Double hpAfter;
    public Integer confirmLatencyMs;
    public String weaponId;
    public Double cooldownPct;
    public Double fallHeight;
    public boolean byOpponent;

    public CombatEvent() {
    }

    public CombatEvent(CombatEventType type, long relMs, String detail) {
        this.type = type;
        this.relMs = relMs;
        this.detail = detail;
    }

    public String formattedTimestamp() {
        long clamped = Math.max(0, relMs);
        long minutes = clamped / 60000;
        long seconds = (clamped % 60000) / 1000;
        long millis = clamped % 1000;
        return String.format("%02d:%02d.%03d", minutes, seconds, millis);
    }
}
